-- The person who gives a quest chooses when its reward or penalty starts, separately for each:
-- 'now' as soon as it is given, 'them' when the recipient decides, 'me' when the giver decides.
-- Entries without the choice, also those from older app versions, keep the earlier rules.
-- Only the giver edits a quest, and giving it to someone else takes back a penalty already given for it.

-- The last penalty taken back from a quest, so an immediate undo can return it. Rows leave with their quest.
create table qh_private.withdrawn(
  quest uuid primary key references qh_private.entries on delete cascade,
  penalty jsonb not null, at timestamptz not null default now()
);
alter table qh_private.withdrawn enable row level security;

-- How long a reward or penalty runs. Null means until someone ends it.
create function qh_private.outcome_span(k text,cfg jsonb) returns interval
language sql immutable set search_path='' as $$
  select case when k='reward' then make_interval(days=>(cfg->>'validDays')::int)
    when (cfg->>'minutes')::int>0 then make_interval(mins=>(cfg->>'minutes')::int) end
$$;

-- Applies the choice while the row is created, so starting at once causes no second notification.
create function qh_private.begin_outcome() returns trigger
language plpgsql set search_path='' as $$
declare mode text:=new.config->>(new.kind||'Start');
begin
  if mode is null or new.state<>'active' then return new; end if;
  -- Only a reward that waits for its recipient can expire unused.
  new.deadline:=case when new.kind='reward' and mode='them' then now()+qh_private.outcome_span('reward',new.config) end;
  if mode='now' then
    new.state:='running';
    new.finish:=now()+qh_private.outcome_span(new.kind,new.config);
  end if;
  return new;
end $$;
create trigger begin_outcome before insert on qh_private.entries
  for each row when (new.kind<>'quest') execute function qh_private.begin_outcome();

create or replace function public.qh_game(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  answer jsonb; me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; x qh_private.entries;
  cfg jsonb; mode text; boss boolean; target uuid; former jsonb;
begin
  if op in ('new','edit') then
    cfg:=coalesce(args->'config','{}');
    if (cfg ? 'rewardStart' and coalesce(cfg->>'rewardStart','') not in ('now','them','me')) or
       (cfg ? 'penaltyStart' and coalesce(cfg->>'penaltyStart','') not in ('now','them','me')) then raise exception 'start mode'; end if;
    -- A penalty can start inside tick, where a value out of range would block the whole Hold.
    if (cfg ? 'rewardStart' and (cfg->>'validDays')::int not between 1 and 3650) or
       (cfg ? 'penaltyStart' and (cfg->>'minutes')::int not between 1 and 5256000) then raise exception 'duration'; end if;
  end if;
  if op in ('undo','edit','start','request','finish','shorten') then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
    select keeper=me into strict boss from qh_private.holds where id=g for update;
    if not qh_private.can_read(g,me,null) then raise exception 'not member'; end if;
    if op<>'undo' then perform qh_private.tick(g); end if;
    select * into strict x from qh_private.entries e where e.id=eid and e.h=g and qh_private.visible(e,me) for update;
  end if;

  if op='undo' then
    if x.kind<>'quest' or x.state not in ('done','late') then raise exception 'quest action'; end if;
    if me is distinct from x.done_by and me<>x.creator then raise exception 'undo person'; end if;
    if x.changed<=now()-interval '24 hours' then raise exception 'undo time'; end if;
    -- The reward for this completion goes away unless it was already redeemed. Then it stays, and
    -- completing the quest again gives no second one. A penalty for a missed deadline always stays.
    delete from qh_private.entries where h=g and parent=eid and kind='reward' and state<>'redeemed';
    -- 'renewed' stays, so a repetition that already appeared is not created twice.
    update qh_private.entries set state='active',completed_by=null,done_by=null,changed=now() where id=eid;
    return '{}'::jsonb;
  end if;

  if op='edit' then
    if x.giver<>me then raise exception 'edit'; end if;
    target:=(args->>'recipient')::uuid;
    perform qh_private.qh_game(op,args);
    if target is distinct from x.recipient then
      if args->>'restore'='true' then
        select w.penalty into former from qh_private.withdrawn w where w.quest=eid and w.at>now()-interval '10 minutes'
          and (w.penalty->>'recipient')::uuid is not distinct from target;
      end if;
      delete from qh_private.withdrawn where quest=eid;
      if former is not null then
        insert into qh_private.entries select (jsonb_populate_record(null::qh_private.entries,former)).* on conflict do nothing;
        -- One that already ended is not news.
        delete from qh_private.notices n where n.h=g and n.item=(former->>'id')::uuid and n.event='new' and n.at=now()
          and former->>'state' not in ('active','running');
      else
        delete from qh_private.entries e where e.h=g and e.parent=eid and e.kind='penalty' returning to_jsonb(e) into former;
        if former is not null then
          insert into qh_private.withdrawn(quest,penalty) values(eid,former);
          -- Taken back completely, so the chat does not keep it as a deleted penalty either.
          delete from qh_private.event_history r where r.h=g and r.entry=(former->>'id')::uuid;
        end if;
      end if;
    end if;
    return '{}'::jsonb;
  end if;

  if op in ('start','request','finish') and x.kind<>'quest' then
    mode:=x.config->>(x.kind||'Start');
    -- A reward that waits for its recipient is redeemed or reported as before.
    if op='start' and x.state='active' and mode is not null and not (x.kind='reward' and mode='them') then
      if (mode='them' and me<>x.recipient) or (mode<>'them' and me<>x.giver and (not boss or me=x.recipient)) then
        raise exception 'start';
      end if;
      update qh_private.entries set state='running',changed=now(),finish=now()+qh_private.outcome_span(x.kind,x.config) where id=eid;
      return '{}'::jsonb;
    elsif op='request' and x.state='active' and mode='me' and x.kind='penalty' and me=x.recipient then
      update qh_private.entries set requested=true,changed=now() where id=eid;
      return '{}'::jsonb;
    elsif op='finish' and x.kind='reward' and x.state='running' then
      if me<>x.recipient and me<>x.giver and not boss then raise exception 'invalid action'; end if;
      update qh_private.entries set state='redeemed',changed=now(),finish=null where id=eid;
      return '{}'::jsonb;
    end if;
  end if;

  -- Zero would mean no end for a penalty that has not started yet.
  if op='shorten' and x.state='active' and x.config ? 'penaltyStart' and coalesce((args->>'minutes')::int,0)<1 then raise exception 'duration'; end if;

  answer:=qh_private.qh_game(op,args);
  if op='complete' then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    update qh_private.entries set done_by=me where id=eid and h=g;
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

-- As before, and a running reward ends as redeemed when its time is up.
create or replace function qh_private.tick(g uuid) returns void language plpgsql set search_path='' as $$
declare x qh_private.entries; anchor timestamptz; occurrence int; base timestamptz; nxt timestamptz;
begin
 for x in select * from qh_private.entries where h=g and kind='quest' and state='active' and not overdue and deadline<now() for update loop
   if x.config->>'penalty'='true' and x.recipient is not null then perform qh_private.award(x,'penalty',x.recipient); end if;
   update qh_private.entries set overdue=true,changed=now(),state=case when config->>'autoFail'='true' then 'failed' else state end where id=x.id;
 end loop;
 for x in select * from qh_private.entries where h=g and kind='quest' and not renewed and config ? 'unit' and
   (config->>'schedule'='fixed' or state<>'active') for update loop
   anchor:=coalesce(x.series_anchor,x.deadline,x.created);
   occurrence:=x.series_index+1;
   if x.config->>'schedule'='after' then
     base:=qh_private.advance_date(x.changed,x.config,1);
     nxt:=case when x.deadline is not null then base+greatest(x.deadline-x.created,interval '1 minute') end;
   else
     base:=coalesce(x.deadline,qh_private.advance_date(anchor,x.config,occurrence));
     nxt:=case when x.deadline is not null then qh_private.advance_date(anchor,x.config,occurrence) end;
   end if;
   if base>now() then continue; end if;
   insert into qh_private.entries(h,kind,creator,giver,recipient,visibility,audience,config,payload,deadline,created,series_anchor,series_index)
     values(g,'quest',x.creator,x.giver,x.recipient,x.visibility,x.audience,x.config,x.payload,nxt,base,anchor,occurrence);
   update qh_private.entries set renewed=true where id=x.id;
 end loop;
 update qh_private.entries set state=case when kind='reward' then 'redeemed' when coalesce((config->>'minutes')::int,0)>0 then 'running' else 'executed' end,
   changed=finish,finish=case when kind='penalty' then finish+make_interval(mins=>coalesce((config->>'minutes')::int,0)) end
   where h=g and state='review' and finish<=now();
 update qh_private.entries set state=case when kind='reward' then 'redeemed' else 'executed' end,changed=finish
   where h=g and kind<>'quest' and state='running' and finish<=now();
 update qh_private.entries set state='expired',changed=deadline where h=g and kind='reward' and state='active' and deadline<=now();
end $$;

revoke all on function qh_private.outcome_span(text,jsonb),qh_private.begin_outcome() from public,anon,authenticated;
