-- Editing a repeating quest changes the chosen day and the later ones, and deleting asks for one, the later ones or all.
-- A series can now have several parts, each with its own schedule: 'series_end' is the first day a part no longer
-- covers. The state 'removed' marks a deleted day, so its schedule goes on but does not create that day again.
alter table qh_private.entries add column series_end timestamptz;

-- The place of a row in its series.
create function qh_private.series_at(e qh_private.entries) returns timestamptz language sql immutable set search_path='' as $$
  select coalesce(e.series_slot,e.deadline,e.created)
$$;
create function qh_private.same_rule(a jsonb,b jsonb) returns boolean language sql immutable set search_path='' as $$
  select (a->>'unit',a->>'every',a->>'schedule') is not distinct from (b->>'unit',b->>'every',b->>'schedule')
$$;

-- The row of a day in the schedule, created when it has none yet.
create function qh_private.series_day(args jsonb,me uuid,becomes text) returns uuid
language plpgsql set search_path='' as $$
declare g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; wanted timestamptz:=(args->>'occurrence')::timestamptz;
  step int:=(args->>'step')::int; x qh_private.entries; tail qh_private.entries; root uuid; due timestamptz;
begin
  select * into x from qh_private.entries e where e.id=(args->>'source')::uuid and e.h=g and qh_private.visible(e,me);
  if not found then raise exception 'occurrence'; end if;
  root:=coalesce(x.series,x.id);
  -- Another device or the schedule can have created this day first.
  select * into tail from qh_private.entries e where e.h=g and coalesce(e.series,e.id)=root and qh_private.visible(e,me)
    and qh_private.same_slot(coalesce(e.series_slot,e.deadline),wanted,x.config) order by e.state='active' desc,e.created desc limit 1;
  if found then return tail.id; end if;
  if step is null or step>20000 then raise exception 'occurrence'; end if;
  for tail in select * from qh_private.entries e where e.h=g and coalesce(e.series,e.id)=root and not e.renewed and e.series_index<step
    and e.config ? 'unit' and e.config->>'schedule'='fixed' and coalesce(e.series_slot,e.deadline) is not null and qh_private.visible(e,me) loop
    due:=qh_private.advance_date(coalesce(tail.series_anchor,tail.deadline),tail.config,step);
    -- The schedule may have changed since the app showed this day. Two hours allow for a clock change.
    if due not between wanted-interval '2 hours' and wanted+interval '2 hours' or due>=tail.series_end then continue; end if;
    insert into qh_private.entries(id,h,creator,giver,recipient,visibility,audience,config,payload,deadline,series,series_slot,series_anchor,
        series_index,renewed,state,revision_since)
      values(eid,g,tail.creator,tail.giver,tail.recipient,tail.visibility,tail.audience,tail.config,tail.payload,due,root,due,
        coalesce(tail.series_anchor,tail.deadline),step,true,becomes,case when becomes='removed' then now() end);
    -- Only what happens to it is news.
    delete from qh_private.notices n where n.h=g and n.item=eid and n.event='new' and n.at=now();
    return eid;
  end loop;
  raise exception 'occurrence';
end $$;

-- Applies an edit of x, which is already saved, to the later days of its series. Earlier ones stay as they were.
create function qh_private.edit_ahead(x qh_private.entries,me uuid) returns void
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
    update qh_private.entries set series_end=case when same then place else least(place,s.deadline) end where id=e.id;
  end loop;
  if same then
    if takes then update qh_private.entries set renewed=false,series_end=ends where id=x.id; end if;
  else
    start:=coalesce(s.deadline,s.created);
    if s.config->>'schedule'='fixed' then
      -- Days that have already passed do not come back with the new schedule.
      while step<20000 and qh_private.advance_date(start,s.config,step+1)<=now() loop step:=step+1; end loop;
    end if;
    -- Someone else's later part of the series stays theirs.
    select min(qh_private.series_at(o)) into ends from qh_private.entries o where o.h=x.h and coalesce(o.series,o.id)=root
      and o.giver<>me and not o.renewed and o.config ? 'unit' and qh_private.series_at(o)>place;
    update qh_private.entries set renewed=false,series_end=ends,series_slot=deadline,series_index=step,
      series_anchor=case when step>0 then start end where id=x.id;
  end if;

  for e in select * from qh_private.entries o where o.h=x.h and coalesce(o.series,o.id)=root and o.id<>x.id and o.giver=me
    and qh_private.series_at(o)>place order by qh_private.series_at(o) for update loop
    if not same and e.state in ('active','removed') and (qh_private.series_at(e)>now() or e.state='removed') then
      -- The new schedule replaces it.
      delete from qh_private.entries where id=e.id;
      touched:=touched||e.id;
    elsif e.state in ('active','removed') then
      cfg:=s.config;
      if same then cfg:=(cfg-array['repeat','unit','every','schedule','zone'])
        ||(select coalesce(jsonb_object_agg(k,v),'{}') from jsonb_each(e.config) c(k,v) where k in ('repeat','unit','every','schedule','zone')); end if;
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

-- Deletes one day of a series, it and the later ones, or all of them.
create function qh_private.remove_days(args jsonb,me uuid,boss boolean) returns void
language plpgsql set search_path='' as $$
declare g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; scope text:=args->>'scope'; x qh_private.entries;
  root uuid; place timestamptz;
begin
  if scope not in ('one','future','all') then raise exception 'invalid action'; end if;
  select * into x from qh_private.entries e where e.id=coalesce((args->>'source')::uuid,eid) and e.h=g and qh_private.visible(e,me);
  if not found then
    if args ? 'occurrence' then raise exception 'occurrence'; end if;
    raise no_data_found using message='query returned no rows';
  end if;
  if not boss and qh_private.access_level(g,me,case when x.creator=me then 'deleteOwn' else 'deleteAll' end)<0 then raise exception 'remove'; end if;
  root:=coalesce(x.series,x.id);
  if args ? 'occurrence' then
    eid:=qh_private.series_day(args,me,'removed');
    select * into strict x from qh_private.entries where id=eid;
  end if;
  if scope='one' then
    if x.state='removed' then return; end if;
    if x.config ? 'unit' and (not x.renewed or qh_private.series_at(x)>now()) then
      insert into qh_private.event_history(h,entry,deleted,snapshot) values(g,x.id,true,to_jsonb(x));
      update qh_private.entries set state='removed',changed=case when state='active' then now() else changed end,
        completed_by=null,done_by=null,volunteers='{}',revision_since=now() where id=x.id;
    else
      delete from qh_private.entries where id=x.id;
    end if;
    return;
  end if;
  place:=qh_private.series_at(x);
  if scope='future' then
    update qh_private.entries e set series_end=place where e.h=g and coalesce(e.series,e.id)=root and qh_private.visible(e,me)
      and not e.renewed and qh_private.series_at(e)<place and (e.series_end is null or e.series_end>place);
  end if;
  delete from qh_private.entries e where e.h=g and coalesce(e.series,e.id)=root and qh_private.visible(e,me)
    and (scope='all' or e.id=x.id or qh_private.series_at(e)>=place);
  -- One notification for each group of people is enough.
  delete from qh_private.notices n where n.h=g and n.event='removed' and n.at=now() and exists(select from qh_private.notices o
    where o.h=g and o.event='removed' and o.at=now() and o.people is not distinct from n.people and o.seq<n.seq);
end $$;

-- A deleted day was already recorded as deleted when it became 'removed'.
create or replace function qh_private.keep_event_revision() returns trigger
language plpgsql set search_path='' as $$
begin
  if old.state='removed' then
    if tg_op='DELETE' then return old; end if;
    return new;
  end if;
  if tg_op='UPDATE' then
    new.revision_since:=now();
  elsif not exists(select from qh_private.holds where id=old.h) then
    return old;
  end if;
  insert into qh_private.event_history(h,entry,deleted,snapshot)
    values(old.h,old.id,tg_op='DELETE',to_jsonb(old));
  if tg_op='DELETE' then return old; end if;
  return new;
end $$;

create or replace function qh_private.note_entry() returns trigger
language plpgsql security definer set search_path='' as $$
declare me uuid:=qh_private.current_person(); named uuid[];
begin
  if tg_op='DELETE' then
    if old.state<>'active' or not exists(select from qh_private.holds where id=old.h) then return null; end if;
    -- Without the quest, access cannot be checked later.
    named:=array(select p from unnest(qh_private.concerned(old)) p where qh_private.visible(old,p));
    perform qh_private.note(old.h,'quest_changed','removed',old.id,me,named);
    return null;
  end if;

  named:=qh_private.concerned(new);
  if tg_op='INSERT' then
    -- Repetitions are created by the server, whoever happens to be connected.
    if new.payload->>'ref' is distinct from new.id::text then me:=null; end if;
    perform qh_private.note(new.h,case when new.recipient is null then 'quest_new' else 'quest_assigned' end,'new',new.id,me,named);
    return null;
  end if;

  if new.state<>old.state then
    if new.state in ('done','late') then
      perform qh_private.note(new.h,'quest_done','done',new.id,me,named||new.creator);
    elsif new.state='active' then
      perform qh_private.note(new.h,'quest_done','undone',new.id,me,named);
    elsif new.state='cancelled' then
      perform qh_private.note(new.h,'quest_changed','cancelled',new.id,me,named);
    elsif new.state='removed' then
      if old.state='active' then perform qh_private.note(new.h,'quest_changed','removed',new.id,me,qh_private.concerned(old)); end if;
    elsif new.state='failed' then
      perform qh_private.note(new.h,'quest_missed','failed',new.id,case when new.overdue=old.overdue then me end,named||new.creator);
    end if;
  elsif new.overdue and not old.overdue then
    perform qh_private.note(new.h,'quest_missed','overdue',new.id,null,named||new.creator);
  elsif new.state<>'removed' and new.payload-'packets' is distinct from old.payload-'packets' then
    if new.recipient is not null and new.recipient is distinct from old.recipient then
      perform qh_private.note(new.h,'quest_assigned','new',new.id,me,named);
    else
      perform qh_private.note(new.h,'quest_changed','edited',new.id,me,named);
    end if;
  elsif cardinality(new.volunteers)>cardinality(old.volunteers) then
    perform qh_private.note(new.h,'quest_changed','taken',new.id,me,named);
  end if;
  return null;
end $$;

create or replace function qh_private.tick(g uuid) returns void language plpgsql set search_path='' as $$
declare x qh_private.entries; anchor timestamptz; occurrence int; base timestamptz; nxt timestamptz; own timestamptz;
begin
 for x in select * from qh_private.entries where h=g and state='active' and not overdue and deadline<now() for update loop
   update qh_private.entries set overdue=true,changed=now(),state=case when config->>'autoFail'='true' then 'failed' else state end where id=x.id;
 end loop;
 for x in select * from qh_private.entries where h=g and not renewed and config ? 'unit' and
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
   -- This part of the series is over.
   if coalesce(nxt,base)>=x.series_end then
     update qh_private.entries set renewed=true where id=x.id;
     continue;
   end if;
   if base>now() then continue; end if;
   insert into qh_private.entries(h,creator,giver,recipient,visibility,audience,config,payload,deadline,created,series,series_slot,series_anchor,series_index,series_end)
     values(g,x.creator,x.giver,x.recipient,x.visibility,x.audience,x.config,x.payload,nxt,base,coalesce(x.series,x.id),nxt,anchor,occurrence,x.series_end);
   update qh_private.entries set renewed=true where id=x.id;
 end loop;
 -- Deleted days are kept for a week, because changes prepared offline may still start from them.
 delete from qh_private.entries e where e.h=g and e.state='removed' and e.renewed and qh_private.series_at(e)<now()-interval '7 days'
   and e.changed<now()-interval '7 days';
end $$;

create or replace function public.qh_game(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  answer jsonb; me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; x qh_private.entries;
  cfg jsonb; boss boolean;
begin
  if op in ('undo','edit','remove') or args ? 'occurrence' then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
    select keeper=me into strict boss from qh_private.holds where id=g for update;
    if not qh_private.can_read(g,me,null) then raise exception 'not member'; end if;
    if op<>'undo' then perform qh_private.tick(g); end if;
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
    if me is distinct from x.done_by and me<>x.creator then raise exception 'undo person'; end if;
    if x.changed<=now()-interval '24 hours' then raise exception 'undo time'; end if;
    -- 'renewed' stays, so a repetition that already appeared is not created twice.
    update qh_private.entries set state='active',completed_by=null,done_by=null,changed=now() where id=eid;
    return '{}'::jsonb;
  end if;

  if op='edit' then
    if x.giver<>me then raise exception 'edit'; end if;
    cfg:=coalesce(args->'config','{}');
    perform qh_private.qh_game(op,args);
    if args->>'scope'='future' then
      perform qh_private.edit_ahead(x,me);
    elsif args->>'once'='true' and x.config->>'schedule'='fixed' and coalesce(x.series_slot,x.deadline) is not null
      and (x.config->>'unit',x.config->>'every',x.config->>'schedule') is not distinct from (cfg->>'unit',cfg->>'every',cfg->>'schedule') then
      -- Only this day moves. The others keep their dates.
      update qh_private.entries set series_anchor=coalesce(x.series_anchor,x.deadline),series_index=x.series_index,
        series_slot=coalesce(x.series_slot,x.deadline) where id=eid;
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

revoke all on function qh_private.series_at(qh_private.entries),qh_private.same_rule(jsonb,jsonb),qh_private.series_day(jsonb,uuid,text),
  qh_private.edit_ahead(qh_private.entries,uuid),qh_private.remove_days(jsonb,uuid,boolean) from public,anon,authenticated;

-- Older versions would show deleted days, and their form would change only one day.
create or replace function qh_private.minimum_app() returns integer language sql immutable set search_path='' as $$ select 106 $$;
