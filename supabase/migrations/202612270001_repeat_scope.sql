-- Moving or handing over a day of a repeating quest changes only that day, or that day and the later ones.
-- The row that is not 'renewed' gives its content to all later days. When it changes alone, a row in the state 'removed'
-- takes its place in the series and keeps the old content for them.

-- The days of a series before its last edit, so that undoing it brings all of them back.
create table qh_private.series_edits(
  entry uuid primary key,
  h uuid not null references qh_private.holds on delete cascade,
  person uuid not null,
  root uuid not null,
  at timestamptz not null default now(),
  signature text,
  rows jsonb not null
);
alter table qh_private.series_edits enable row level security;
create index series_edits_hold on qh_private.series_edits(h);

-- Takes back the last edit of a series, for the person who made it, unless something else has happened to it since.
create function qh_private.restore_series(g uuid,eid uuid,me uuid,boss boolean) returns void
language plpgsql set search_path='' as $$
declare u qh_private.series_edits; e qh_private.entries; old qh_private.entries; touched uuid[]:='{}'; gone uuid[];
begin
  select * into u from qh_private.series_edits s where s.entry=eid and s.h=g and s.person=me and s.at>now()-interval '24 hours';
  if not found or not exists(select from qh_private.entries x where x.id=eid and x.h=g and x.state='active'
      and x.payload->>'signature' is not distinct from u.signature)
    or exists(select from qh_private.entries x where x.h=g and coalesce(x.series,x.id)=u.root and x.changed>u.at
      and (x.state<>'active' or (x.payload->>'signature' is distinct from u.signature
        and not exists(select from jsonb_array_elements(u.rows) r where r->'payload'->>'signature'=x.payload->>'signature')))) then
    raise exception 'quest changed';
  end if;
  if not boss and not exists(select from jsonb_array_elements(u.rows) r where (r->>'giver')::uuid=me) then raise exception 'edit'; end if;

  -- Days that got a row since then, also from the schedule, which creates them again when their time comes.
  gone:=array(select x.id from qh_private.entries x where x.h=g and coalesce(x.series,x.id)=u.root
    and not exists(select from jsonb_array_elements(u.rows) r where (r->>'id')::uuid=x.id));
  delete from qh_private.entries where id=any(gone);
  delete from qh_private.event_history where h=g and entry=any(gone);
  touched:=gone;
  for old in select r.* from jsonb_array_elements(u.rows) v cross join lateral jsonb_populate_record(null::qh_private.entries,v) r loop
    select * into e from qh_private.entries where id=old.id;
    if not found then
      insert into qh_private.entries select old.*;
      delete from qh_private.event_history where h=g and entry=old.id and deleted and retired>=u.at;
      touched:=touched||old.id;
    elsif e is distinct from old then
      update qh_private.entries set giver=old.giver,recipient=old.recipient,visibility=old.visibility,audience=old.audience,config=old.config,
        payload=old.payload,deadline=old.deadline,volunteers=old.volunteers,overdue=old.overdue,overdue_at=old.overdue_at,renewed=old.renewed,
        series=old.series,series_slot=old.series_slot,series_anchor=old.series_anchor,series_index=old.series_index,series_end=old.series_end,
        changed=case when old.state='active' then now() else old.changed end where id=old.id;
      if old.id<>eid then touched:=touched||old.id; end if;
    end if;
  end loop;
  delete from qh_private.series_edits where entry=eid;
  -- One change is one piece of news.
  delete from qh_private.notices n where n.h=g and n.item=any(touched) and n.at=now() and n.event in ('new','edited','removed');
end $$;

-- "began" is when the new schedule starts, if this day is due later than that because its hour has already passed.
drop function qh_private.edit_ahead(qh_private.entries,uuid);
create function qh_private.edit_ahead(x qh_private.entries,me uuid,began timestamptz) returns void
language plpgsql set search_path='' as $$
declare s qh_private.entries; e qh_private.entries; place timestamptz:=qh_private.series_at(x); root uuid:=coalesce(x.series,x.id);
  same boolean; ends timestamptz; takes boolean:=false; start timestamptz; step int:=0; cfg jsonb; touched uuid[]:='{}';
begin
  select * into strict s from qh_private.entries where id=x.id;
  same:=s.deadline is not distinct from x.deadline and qh_private.same_rule(s.config,x.config);
  -- The part of the series before this day ends here, and this row continues from now on.
  for e in select * from qh_private.entries o where o.h=x.h and coalesce(o.series,o.id)=root and o.id<>x.id and o.giver=me and not o.renewed
    and o.config ? 'unit' and qh_private.series_at(o)<place and (o.series_end is null or o.series_end>place) order by qh_private.series_at(o) desc loop
    if not takes then ends:=e.series_end;takes:=true; end if;
    update qh_private.entries set series_end=case when same then place else least(place,began,s.deadline) end where id=e.id;
  end loop;
  if same then
    if takes then update qh_private.entries set renewed=false,series_end=ends where id=x.id; end if;
  else
    start:=coalesce(began,s.deadline,s.created);
    if s.config->>'schedule'='fixed' then
      -- Days that have already passed do not come back with the new schedule.
      while step<20000 and qh_private.advance_date(start,s.config,step+1)<=now() loop step:=step+1; end loop;
    end if;
    -- Someone else's later part of the series stays theirs.
    select min(qh_private.series_at(o)) into ends from qh_private.entries o where o.h=x.h and coalesce(o.series,o.id)=root
      and o.giver<>me and not o.renewed and o.config ? 'unit' and qh_private.series_at(o)>place;
    update qh_private.entries set renewed=false,series_end=ends,series_slot=coalesce(began,deadline),series_index=step,
      series_anchor=case when step>0 or began is not null then start end where id=x.id;
  end if;

  for e in select * from qh_private.entries o where o.h=x.h and coalesce(o.series,o.id)=root and o.id<>x.id and o.giver=me
    -- A removed row in the same place continues the series after this day.
    and (qh_private.series_at(o)>place or (qh_private.series_at(o)=place and o.state='removed')) order by qh_private.series_at(o) for update loop
    if not same and e.state in ('active','removed') and (qh_private.series_at(e)>now() or e.state='removed') then
      -- The new schedule replaces it.
      delete from qh_private.entries where id=e.id;
      touched:=touched||e.id;
    elsif e.state in ('active','removed') then
      cfg:=s.config;
      if same then cfg:=(cfg-array['repeat','unit','every','schedule','zone'])
        ||(select coalesce(jsonb_object_agg(k,v),'{}') from jsonb_each(e.config) c(k,v) where k in ('repeat','unit','every','schedule','zone')); end if;
      -- A day without a deadline has no reminders and cannot fail, which says nothing about the others.
      if s.deadline is null then cfg:=(cfg-array['alarms','autoFail'])
        ||(select coalesce(jsonb_object_agg(k,v),'{}') from jsonb_each(e.config) c(k,v) where k in ('alarms','autoFail')); end if;
      if e.deadline is null then cfg:=(cfg-'alarms')||'{"autoFail":false}'; end if;
      update qh_private.entries set recipient=s.recipient,giver=s.giver,visibility=s.visibility,audience=s.audience,payload=s.payload,config=cfg,
        renewed=renewed or not same,changed=case when state='active' then now() else changed end,
        volunteers=case when s.recipient is not distinct from recipient then volunteers else '{}'::uuid[] end where id=e.id;
      touched:=touched||e.id;
    elsif not e.renewed and not same then
      update qh_private.entries set renewed=true where id=e.id;
    elsif not e.renewed and qh_private.same_rule(e.config,s.config)
      and coalesce(e.series_anchor,e.series_slot,e.deadline) is not distinct from coalesce(s.series_anchor,s.series_slot,s.deadline) then
      -- A finished day stays as it was, so this row continues the schedule after it.
      update qh_private.entries set renewed=true where id=e.id;
      update qh_private.entries set renewed=false,series_index=e.series_index,series_end=e.series_end,
        series_anchor=coalesce(s.series_anchor,s.series_slot,s.deadline) where id=x.id;
    end if;
  end loop;
  -- One edit is one piece of news.
  delete from qh_private.notices n where n.h=x.h and n.item=any(touched) and n.at=now() and n.event in ('new','edited','removed');
end $$;

create or replace function public.qh_game(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  answer jsonb; me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; x qh_private.entries;
  cfg jsonb; boss boolean; root uuid; rest uuid:=(args->>'rest')::uuid; began timestamptz:=(args->>'start')::timestamptz;
begin
  if op in ('undo','edit','remove','restore') or args ? 'occurrence' then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
    select keeper=me into strict boss from qh_private.holds where id=g for update;
    if not qh_private.can_read(g,me,null) then raise exception 'not member'; end if;
    if op not in ('undo','restore') then perform qh_private.tick(g); end if;
  end if;
  if op='restore' then
    perform qh_private.restore_series(g,eid,me,boss);
    return '{}'::jsonb;
  end if;
  if op='edit' and (args->>'scope'='future' or args->>'once'='true') then
    -- Undoing brings back every day as it is now.
    select coalesce(e.series,e.id) into root from qh_private.entries e
      where e.h=g and e.id in (eid,(args->>'source')::uuid) and qh_private.visible(e,me) limit 1;
    delete from qh_private.series_edits where entry=eid or (h=g and at<now()-interval '1 day');
    insert into qh_private.series_edits(entry,h,person,root,signature,rows)
      select eid,g,me,root,args->'payload'->>'signature',jsonb_agg(to_jsonb(e)) from qh_private.entries e
        where e.h=g and coalesce(e.series,e.id)=root having count(*)>0;
  end if;
  if op='remove' and args ? 'scope' then
    perform qh_private.remove_days(args,me,boss);
    return '{}'::jsonb;
  end if;
  -- A later day of a repeating quest gets its own row with the first thing that happens to it. The checks below then apply to it.
  if op in ('complete','cancel','edit') and args ? 'occurrence' then
    if op<>'edit' and (args->>'occurrence')::timestamptz>now()+interval '366 days' then raise exception 'occurrence'; end if;
    eid:=qh_private.series_day(args,me,'active');
    -- The new content is sealed for the row the app asked for.
    if op='edit' and eid<>(args->>'id')::uuid then raise exception 'quest changed'; end if;
    args:=jsonb_set(args,'{id}',to_jsonb(eid));
  end if;
  if op in ('undo','edit') then
    select * into strict x from qh_private.entries e where e.id=eid and e.h=g and qh_private.visible(e,me) for update;
  end if;

  if op='undo' then
    if x.state not in ('done','late') then raise exception 'quest action'; end if;
    if not boss and me is distinct from x.done_by and me<>x.creator then raise exception 'undo person'; end if;
    if x.changed<=now()-interval '24 hours' then raise exception 'undo time'; end if;
    -- 'renewed' stays, so a repetition that already appeared is not created twice.
    update qh_private.entries set state='active',completed_by=null,done_by=null,changed=now() where id=eid;
    return '{}'::jsonb;
  end if;

  if op='edit' then
    if x.giver<>me then
      if not boss then raise exception 'edit'; end if;
      -- It stays a quest from the same person.
      args:=args||jsonb_build_object('giver',x.giver);
    end if;
    cfg:=coalesce(args->'config','{}');
    perform qh_private.qh_game(op,args);
    if args->>'scope'='future' then
      -- The parts of the series from this giver change, whoever edits.
      if began>(args->>'deadline')::timestamptz or began<=(args->>'deadline')::timestamptz-interval '25 hours' then raise exception 'invalid action'; end if;
      perform qh_private.edit_ahead(x,x.giver,began);
    elsif args->>'once'='true' and x.config->>'schedule'='fixed' and coalesce(x.series_slot,x.deadline) is not null
      and (x.config->>'unit',x.config->>'every',x.config->>'schedule') is not distinct from (cfg->>'unit',cfg->>'every',cfg->>'schedule') then
      -- Only this day moves. The others keep their dates.
      update qh_private.entries set series_anchor=coalesce(x.series_anchor,x.deadline),series_index=x.series_index,
        series_slot=coalesce(x.series_slot,x.deadline),renewed=x.renewed or rest is not null where id=eid;
      if rest is not null and not x.renewed then
        -- The later days come from this row, so they keep the person and settings that this day had.
        insert into qh_private.entries(id,h,creator,giver,recipient,visibility,audience,config,payload,deadline,series,series_slot,series_anchor,
            series_index,series_end,state,created,changed,revision_since)
          values(rest,g,x.creator,x.giver,x.recipient,x.visibility,x.audience,x.config,x.payload,coalesce(x.series_slot,x.deadline),
            coalesce(x.series,x.id),coalesce(x.series_slot,x.deadline),coalesce(x.series_anchor,x.series_slot,x.deadline),
            x.series_index,x.series_end,'removed',x.created,x.created,now());
        delete from qh_private.notices n where n.h=g and n.item=rest and n.event='new' and n.at=now();
      end if;
    elsif not x.renewed and ((args->>'deadline')::timestamptz is distinct from x.deadline
      or (x.config->>'unit',x.config->>'every',x.config->>'schedule') is distinct from (cfg->>'unit',cfg->>'every',cfg->>'schedule')) then
      update qh_private.entries set series_slot=deadline where id=eid;
    end if;
    return '{}'::jsonb;
  end if;

  answer:=qh_private.qh_game(op,args);
  if op='complete' then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    update qh_private.entries set done_by=me where id=eid and h=g;
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

create or replace function qh_private.qh_sync(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid:=(args->>'h')::uuid; job_id uuid:=(args->>'job')::uuid; typ text:=args->>'kind';
 command text:=args->>'command'; payload jsonb:=args->'data'; result jsonb; rid uuid:=(args->>'role')::uuid;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
 if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
 if op='commit' then
   insert into qh_private.operations(device,job) values(auth.uid(),job_id) on conflict do nothing;
   if not found then return jsonb_build_object('replayed',true); end if;
   if (payload->>'h')::uuid is distinct from g then raise exception 'wrong hold'; end if;
   if typ='game' and command in ('take','complete','new','edit','cancel','fail','remove','undo','restore') then
     perform public.qh_game(command,payload);
   elsif typ='chat' and command in ('send','edit','delete','react','pin') then
     perform public.qh_chat(command,payload);
   else raise exception 'invalid action'; end if;
   return '{}'::jsonb;
 elsif op='typing' then
   if qh_private.access_level(g,me,'send')<0 then raise exception 'read only'; end if;
   if not qh_private.can_send_to(g,me,rid) then raise exception 'role'; end if;
   insert into qh_private.typing values(g,me,rid,clock_timestamp()) on conflict(h,person) do update set audience=excluded.audience,updated=excluded.updated;
   return '{}'::jsonb;
 elsif op='presence' then
   select jsonb_agg(m.nickname) into result from qh_private.typing t join qh_private.members m on m.h=g and m.person=t.person and m.status='active'
   where t.h=g and t.person<>me and t.updated>now()-interval '5 seconds' and qh_private.can_read(g,me,t.audience);
   return jsonb_build_object('names',result);
 end if;
 raise exception 'unknown operation';
end $$;

revoke all on function qh_private.restore_series(uuid,uuid,uuid,boolean),qh_private.edit_ahead(qh_private.entries,uuid,timestamptz) from public,anon,authenticated;
revoke all on table qh_private.series_edits from public,anon,authenticated;
