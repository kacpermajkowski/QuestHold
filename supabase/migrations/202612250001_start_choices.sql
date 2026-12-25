-- Every reward and penalty says who starts it. The server refuses new ones without that choice, and those given
-- without it are deleted. Only a reward can wait for an objection ('review').
create or replace function qh_private.award(x qh_private.entries,k text,person uuid) returns void language plpgsql set search_path='' as $$
begin
 if person in (x.creator,x.giver) then return; end if;
 insert into qh_private.entries(h,kind,creator,giver,recipient,visibility,audience,config,payload,parent)
 values(x.h,k,x.giver,x.giver,person,x.visibility,x.audience,x.config,x.payload,x.id)
 on conflict(parent,kind) do nothing;
end $$;

create or replace function qh_private.begin_outcome() returns trigger
language plpgsql set search_path='' as $$
declare mode text:=new.config->>(new.kind||'Start');
begin
  if new.state<>'active' then return new; end if;
  -- Only a reward that waits for its recipient can expire unused.
  new.deadline:=case when new.kind='reward' and mode='them' then now()+qh_private.outcome_span('reward',new.config) end;
  if mode='now' then
    new.state:='running';
    new.finish:=now()+qh_private.outcome_span(new.kind,new.config);
  end if;
  return new;
end $$;

create or replace function qh_private.tick(g uuid) returns void language plpgsql set search_path='' as $$
declare x qh_private.entries; anchor timestamptz; occurrence int; base timestamptz; nxt timestamptz; own timestamptz;
begin
 for x in select * from qh_private.entries where h=g and kind='quest' and state='active' and not overdue and deadline<now() for update loop
   if x.config->>'penalty'='true' and x.recipient is not null then perform qh_private.award(x,'penalty',x.recipient); end if;
   update qh_private.entries set overdue=true,changed=now(),state=case when config->>'autoFail'='true' then 'failed' else state end where id=x.id;
 end loop;
 for x in select * from qh_private.entries where h=g and kind='quest' and not renewed and config ? 'unit' and
   (config->>'schedule'='fixed' or state<>'active') for update loop
   own:=coalesce(x.series_slot,x.deadline);
   anchor:=coalesce(x.series_anchor,own,x.created);
   occurrence:=x.series_index+1;
   if x.config->>'schedule'='after' then
     base:=qh_private.advance_date(x.changed,x.config,1);
     nxt:=case when x.deadline is not null then base+greatest(x.deadline-x.created,interval '1 minute') end;
   elsif own is null then
     base:=qh_private.advance_date(anchor,x.config,occurrence);
     nxt:=null;
   else
     base:=own;
     nxt:=qh_private.advance_date(anchor,x.config,occurrence);
     -- Days that were completed or skipped early already have their row.
     while exists(select from qh_private.entries e where e.h=g and e.id<>x.id and coalesce(e.series,e.id)=coalesce(x.series,x.id)
       and qh_private.same_slot(coalesce(e.series_slot,e.deadline),nxt,x.config)) loop
       base:=nxt;
       occurrence:=occurrence+1;
       nxt:=qh_private.advance_date(anchor,x.config,occurrence);
     end loop;
   end if;
   if base>now() then continue; end if;
   insert into qh_private.entries(h,kind,creator,giver,recipient,visibility,audience,config,payload,deadline,created,series,series_slot,series_anchor,series_index)
     values(g,'quest',x.creator,x.giver,x.recipient,x.visibility,x.audience,x.config,x.payload,nxt,base,coalesce(x.series,x.id),nxt,anchor,occurrence);
   update qh_private.entries set renewed=true where id=x.id;
 end loop;
 update qh_private.entries set state='redeemed',changed=finish,finish=null
   where h=g and kind='reward' and state='review' and finish<=now();
 update qh_private.entries set state=case when kind='reward' then 'redeemed' else 'executed' end,changed=finish
   where h=g and kind<>'quest' and state='running' and finish<=now();
 update qh_private.entries set state='expired',changed=deadline where h=g and kind='reward' and state='active' and deadline<=now();
end $$;

-- public.qh_game checks the start choice and starts everything except a reward that waits for its recipient.
create or replace function qh_private.qh_game(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; boss boolean; again boolean;
 k text:=args->>'kind'; who uuid:=(args->>'giver')::uuid; target uuid:=(args->>'recipient')::uuid;
 vis text:=args->>'visibility'; role_id uuid:=(args->>'role')::uuid;
 due timestamptz:=(args->>'deadline')::timestamptz; cfg jsonb:=coalesce(args->'config','{}'); incoming jsonb:=args->'payload';
 x qh_private.entries; person uuid; rule text; feature text; period int; duration int; arr jsonb; info jsonb; dev record;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
 select keeper=me,retry into strict boss,again from qh_private.holds where id=g for update;
 if not qh_private.can_read(g,me,null) then raise exception 'not member'; end if;
 perform qh_private.tick(g);
 if op not in ('list','new') then
   select * into strict x from qh_private.entries e where e.id=eid and e.h=g and qh_private.visible(e,me) for update;
   if op='edit' and (x.kind<>'quest' or x.state<>'active' or (x.giver<>me and not boss)) then raise exception 'edit'; end if;
 end if;
 if op in ('new','edit') then
   who:=coalesce(who,me);
   if not qh_private.can_read(g,who,null) or (target is not null and not qh_private.can_read(g,target,null)) then raise exception 'member'; end if;
   if vis='role' and (not exists(select from qh_private.roles r where r.h=g and r.id=role_id) or
     (k='quest' and target is not null and not qh_private.can_read(g,target,role_id))) then raise exception 'role'; end if;
   if (vis='private' or k<>'quest') and target is null then raise exception 'recipient'; end if;
   if vis<>'role' then role_id:=null; end if;
   if op='new' and qh_private.access_level(g,me,case k when 'quest' then 'quest' when 'reward' then 'giveReward' else 'givePenalty' end)<0 then raise exception 'create'; end if;
   if who<>me and (k='penalty' or qh_private.access_level(g,me,case k when 'quest' then 'giver' else 'otherGiver' end)<0) then raise exception 'giver'; end if;
   if op='edit' and k is distinct from 'quest' then raise exception 'kind'; end if;
   if k<>'quest' and target in (me,who) then raise exception 'Cannot grant a reward or penalty to yourself'; end if;
   if k='quest' then
     if target is not null and qh_private.access_level(g,me,'target')<0 then raise exception 'target'; end if;
     if vis<>'all' and qh_private.access_level(g,me,'visibility')<0 then raise exception 'scope'; end if;
     if cfg->>'penalty'='true' and (target is null or due is null) then raise exception 'penalty'; end if;
     if target in (me,coalesce(x.creator,me),who) and (cfg->>'reward'='true' or cfg->>'penalty'='true') then
       raise exception 'A self-assigned quest cannot grant a reward or penalty';
     end if;
     foreach rule in array array['reward','penalty','repeat','notify','lasting','sound','loop'] loop
       if cfg->>rule='true' and qh_private.access_level(g,me,rule)<0 then raise exception 'permission %',rule; end if;
     end loop;
     if cfg ? 'unit' then
       if coalesce(cfg->>'schedule','') not in ('fixed','after') then raise exception 'schedule'; end if;
       if cfg ? 'zone' and not exists(select from pg_catalog.pg_timezone_names where name=cfg->>'zone') then
         raise exception 'timezone';
       end if;
       period:=(cfg->>'every')::int;
       if (cfg->>'repeat') is distinct from 'true' or period is null or period<1 or period>(case cfg->>'unit'
         when 'hour' then 167 when 'day' then 30 when 'week' then 53 when 'month' then 11 when 'year' then 1 else 0 end)
         then raise exception 'period'; end if;
     end if;
   end if;
   if coalesce((cfg->>'minutes')::int,0)<0 then raise exception 'duration'; end if;
   if incoming->>'source' is distinct from auth.uid()::text or incoming->>'ref' is distinct from eid::text
      or incoming->>'key' is distinct from (select public_key from qh_private.devices where device=auth.uid()) then raise exception 'origin'; end if;
   if op='new' then
     insert into qh_private.entries(id,h,kind,creator,giver,recipient,visibility,audience,deadline,payload,config)
       values(eid,g,k,me,who,target,vis,role_id,due,incoming,cfg);
   else
     update qh_private.entries set giver=who,recipient=target,visibility=vis,audience=role_id,deadline=due,payload=incoming,config=cfg,
       series_anchor=case when due is not distinct from deadline and cfg->>'unit'=config->>'unit'
         and cfg->>'every'=config->>'every' and cfg->>'schedule'=config->>'schedule' then series_anchor end,
       series_index=case when due is not distinct from deadline and cfg->>'unit'=config->>'unit'
         and cfg->>'every'=config->>'every' and cfg->>'schedule'=config->>'schedule' then series_index else 0 end,
       changed=now(),volunteers=case when target is not distinct from recipient then volunteers else '{}'::uuid[] end where id=eid;
   end if;
 elsif op='share' then
   if x.payload->>'signature' is distinct from args->>'signature' or not ((x.payload->'packets') ? auth.uid()::text) then raise exception 'stale'; end if;
   for dev in select * from jsonb_each_text(args->'packets') loop
     if not exists(select from qh_private.devices d where device=dev.key::uuid and not revoked and qh_private.visible(x,d.owner_id)) then raise exception 'target'; end if;
     if not ((x.payload->'packets') ? dev.key) then
       update qh_private.entries set payload=jsonb_set(payload,array['packets',dev.key],
         jsonb_build_object('packet',dev.value,'origin',auth.uid(),'originKey',(select public_key from qh_private.devices where device=auth.uid()))) where id=eid;
     end if;
   end loop;
 elsif op='remove' then
   if boss or (x.kind='penalty' and me=x.giver) or (x.kind='reward' and qh_private.access_level(g,me,case when x.giver=me then 'removeReward' else 'removeAnyReward' end)>=0)
    or (x.kind='quest' and qh_private.access_level(g,me,case when x.creator=me then 'deleteOwn' else 'deleteAll' end)>=0)
    then delete from qh_private.entries where id=eid; else raise exception 'remove'; end if;
 elsif op='list' then null;
 elsif x.kind='quest' and x.state='active' then
   if op='take' and (x.recipient is null or x.recipient=me) then
     update qh_private.entries set volunteers=case when me=any(volunteers) then array_remove(volunteers,me) else array_append(volunteers,me) end where id=eid;
   elsif op='complete' and (x.recipient is null or x.recipient=me or boss) then
     person:=coalesce(x.recipient,me);
     update qh_private.entries set state=case when overdue then 'late' else 'done' end,completed_by=person,changed=now() where id=eid;
     if x.config->>'reward'='true' and not x.overdue then perform qh_private.award(x,'reward',person); end if;
   elsif op='cancel' and x.giver=me then
     update qh_private.entries set state='cancelled',changed=now() where id=eid;
   elsif op='fail' and qh_private.access_level(g,me,case when x.creator=me then 'failOwn' else 'failAll' end)>=0 then
     update qh_private.entries set state='failed',changed=now() where id=eid;
   else raise exception 'quest action'; end if;
 elsif x.kind in ('penalty','reward') and x.state in ('active','review','running') then
   duration:=coalesce((x.config->>'minutes')::int,0);
   if op='contest' and x.state='review' and (x.recipient=me or boss) then
     update qh_private.entries set state=case when deadline<=now() then 'expired' else 'active' end,disputed=true,finish=null,changed=now() where id=eid;
   elsif op='request' and x.kind='reward' and x.recipient=me and x.state='active' then
     update qh_private.entries set requested=true,changed=now() where id=eid;
   elsif op='start' and x.kind='reward' and x.state in ('active','review') then
     if me=x.recipient then
       update qh_private.entries set state='redeemed',changed=now(),finish=null where id=eid;
     elsif x.state='active' and (not x.disputed or again) and (me=x.giver or boss) then
       update qh_private.entries set state='review',changed=now(),finish=now()+interval '14 days' where id=eid;
     else raise exception 'start'; end if;
   elsif x.kind='penalty' and (x.giver=me or boss) and op in ('cancel','finish','shorten') then
     if op='shorten' then
       period:=(args->>'minutes')::int;
       if period is null or period<0 or period>=duration then raise exception 'duration'; end if;
       update qh_private.entries set config=jsonb_set(config,'{minutes}',to_jsonb(period)),
         finish=case when state='running' then finish-make_interval(mins=>duration-period) else finish end where id=eid;
     else
       update qh_private.entries set state=case when op='cancel' then 'cancelled' else 'executed' end,changed=now(),finish=null where id=eid;
     end if;
   else raise exception 'invalid action'; end if;
 else raise exception 'closed'; end if;
 if op<>'list' then return '{}'::jsonb; end if;
 select jsonb_agg((to_jsonb(e)-'payload')||jsonb_build_object('data',
   (e.payload-'packets')||coalesce(e.payload->'packets'->auth.uid()::text,'{}'::jsonb),
   'missing',(select jsonb_agg(d.device) from qh_private.devices d where not d.revoked and chat_bundle is not null
     and qh_private.visible(e,d.owner_id) and not ((e.payload->'packets') ? d.device::text)))
   order by e.created desc) into arr from qh_private.entries e where e.h=g and qh_private.visible(e,me);
 return jsonb_build_object('entries',coalesce(arr,'[]'::jsonb));
end $$;

create or replace function public.qh_game(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  answer jsonb; me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; x qh_private.entries;
  cfg jsonb; mode text; boss boolean; target uuid; former jsonb;
  root uuid; tail qh_private.entries; wanted timestamptz; due timestamptz; step int;
begin
  if op in ('new','edit') then
    cfg:=coalesce(args->'config','{}');
    if ((cfg ? 'rewardStart' or args->>'kind'='reward' or cfg->>'reward'='true')
        and coalesce(cfg->>'rewardStart','') not in ('now','them','me')) or
       ((cfg ? 'penaltyStart' or args->>'kind'='penalty' or cfg->>'penalty'='true')
        and coalesce(cfg->>'penaltyStart','') not in ('now','them','me')) then raise exception 'start mode'; end if;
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

  -- A later day of a repeating quest gets its own row when someone completes or skips it. The checks below then apply to it.
  if op in ('complete','cancel') and args ? 'occurrence' then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
    perform 1 from qh_private.holds where id=g for update;
    if not qh_private.can_read(g,me,null) then raise exception 'not member'; end if;
    perform qh_private.tick(g);
    wanted:=(args->>'occurrence')::timestamptz;
    step:=(args->>'step')::int;
    select * into strict x from qh_private.entries e where e.id=(args->>'source')::uuid and e.h=g and e.kind='quest' and qh_private.visible(e,me);
    root:=coalesce(x.series,x.id);
    -- Another device or the schedule can have created this day first.
    select * into tail from qh_private.entries e where e.h=g and coalesce(e.series,e.id)=root and qh_private.visible(e,me)
      and qh_private.same_slot(coalesce(e.series_slot,e.deadline),wanted,x.config) order by e.state='active' desc,e.created desc limit 1;
    if found then eid:=tail.id;
    else
      select * into strict tail from qh_private.entries e where e.h=g and coalesce(e.series,e.id)=root and not e.renewed
        and e.config ? 'unit' and e.config->>'schedule'='fixed' and coalesce(e.series_slot,e.deadline) is not null and qh_private.visible(e,me);
      if step is null or step<=tail.series_index or step>20000 or wanted>now()+interval '366 days' then raise exception 'occurrence'; end if;
      due:=qh_private.advance_date(coalesce(tail.series_anchor,tail.deadline),tail.config,step);
      -- The schedule changed since the app showed this day. Two hours allow for a clock change.
      if due not between wanted-interval '2 hours' and wanted+interval '2 hours' then raise exception 'occurrence'; end if;
      insert into qh_private.entries(id,h,kind,creator,giver,recipient,visibility,audience,config,payload,deadline,series,series_slot,series_anchor,series_index,renewed)
        values(eid,g,'quest',tail.creator,tail.giver,tail.recipient,tail.visibility,tail.audience,tail.config,tail.payload,due,root,due,
          coalesce(tail.series_anchor,tail.deadline),step,true);
      -- Only what happens to it is news.
      delete from qh_private.notices n where n.h=g and n.item=eid and n.event='new' and n.at=now();
    end if;
    args:=jsonb_set(args,'{id}',to_jsonb(eid));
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
    if args->>'once'='true' and x.config->>'schedule'='fixed' and coalesce(x.series_slot,x.deadline) is not null
      and (x.config->>'unit',x.config->>'every',x.config->>'schedule') is not distinct from (cfg->>'unit',cfg->>'every',cfg->>'schedule') then
      -- Only this day moves. The others keep their dates.
      update qh_private.entries set series_anchor=coalesce(x.series_anchor,x.deadline),series_index=x.series_index,
        series_slot=coalesce(x.series_slot,x.deadline) where id=eid;
    elsif not x.renewed and ((args->>'deadline')::timestamptz is distinct from x.deadline
      or (x.config->>'unit',x.config->>'every',x.config->>'schedule') is distinct from (cfg->>'unit',cfg->>'every',cfg->>'schedule')) then
      update qh_private.entries set series_slot=deadline where id=eid;
    end if;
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
    -- A reward that waits for its recipient is redeemed or reported in qh_private.qh_game.
    if op='start' and x.state='active' and not (x.kind='reward' and mode='them') then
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
  if op='shorten' and x.state='active' and coalesce((args->>'minutes')::int,0)<1 then raise exception 'duration'; end if;

  answer:=qh_private.qh_game(op,args);
  if op='complete' then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    update qh_private.entries set done_by=me where id=eid and h=g;
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

-- Tells a device which cached files it may keep. 'recover' holds the caller's own uploads that
-- others may still request. An unlinked upload counts for 30 days, because its message may still be unsent.
create or replace function public.qh_files(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare g uuid:=(args->>'h')::uuid; me uuid; visible jsonb; recover jsonb;
begin
  if op is distinct from 'check' then raise exception 'invalid action'; end if;
  select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
  if not qh_private.can_read(g,me,null) then raise exception 'membership'; end if;
  if jsonb_array_length(args->'ids')>500 then raise exception 'size'; end if;
  select jsonb_agg(f.id) filter(where qh_private.file_visible(g,f.id,me)),
    jsonb_agg(f.id) filter(where qh_private.uploaded_by(g,f.id,me) and (
      exists(select from qh_private.messages m where m.h=g and m.file_id=f.id)
      or exists(select from qh_private.entries e where e.h=g and e.kind='quest' and e.file_ids @> array[f.id])
      or exists(select from qh_private.media u where u.id=f.id and u.h=g and u.saved>now()-interval '30 days')
      or exists(select from qh_private.blobs u where u.id=f.id and u.h=g and u.saved>now()-interval '30 days')))
    into visible,recover from (select value::uuid as id from jsonb_array_elements_text(args->'ids')) f;
  return jsonb_build_object('visible',coalesce(visible,'[]'::jsonb),'recover',coalesce(recover,'[]'::jsonb));
end $$;
drop function qh_private.qh_files(text,jsonb);

drop table qh_private.notice_choices;

-- Nobody did this, so it leaves no history, notifications or sync signals. Payloads stay as they were signed.
do $$ begin
  alter table qh_private.entries disable trigger user;
  delete from qh_private.entries where kind in ('reward','penalty') and not config ? (kind||'Start');
  update qh_private.entries set config=config-array['reward','validDays','rewardDays']
    where kind='quest' and config->>'reward'='true' and not config ? 'rewardStart';
  update qh_private.entries set config=config-array['penalty','minutes']
    where kind='quest' and config->>'penalty'='true' and not config ? 'penaltyStart';
  alter table qh_private.entries enable trigger user;
end $$;

create or replace function qh_private.minimum_app() returns integer language sql immutable set search_path='' as $$ select 95 $$;
