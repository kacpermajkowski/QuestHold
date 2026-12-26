-- The Keeper can do everything with anyone's quest: edit, move, hand over, cancel and undo it. Until now only its giver
-- could. The app offers this, and whatever else their roles would not allow, only in Host mode. That mode guards
-- against accidents and is not a boundary, so the server does not know it.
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
      perform qh_private.edit_ahead(x,x.giver);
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

create or replace function qh_private.qh_game(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; boss boolean;
 who uuid:=(args->>'giver')::uuid; target uuid:=(args->>'recipient')::uuid;
 vis text:=args->>'visibility'; role_id uuid:=(args->>'role')::uuid;
 due timestamptz:=(args->>'deadline')::timestamptz; cfg jsonb:=coalesce(args->'config','{}'); incoming jsonb:=args->'payload';
 x qh_private.entries; person uuid; period int; arr jsonb; dev record;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
 select keeper=me into strict boss from qh_private.holds where id=g for update;
 if not qh_private.can_read(g,me,null) then raise exception 'not member'; end if;
 perform qh_private.tick(g);
 if op not in ('list','new') then
   select * into strict x from qh_private.entries e where e.id=eid and e.h=g and qh_private.visible(e,me) for update;
   if op='edit' and (x.state<>'active' or (x.giver<>me and not boss)) then raise exception 'edit'; end if;
 end if;
 if op in ('new','edit') then
   -- An older app may still have a reward or penalty queued. It must not become a quest.
   if args->>'kind'<>'quest' then raise exception 'invalid action'; end if;
   who:=coalesce(who,me);
   -- The Keeper can edit a quest from someone who has left.
   if ((op='edit' and who=x.giver) is not true and not qh_private.can_read(g,who,null)) or (target is not null and not qh_private.can_read(g,target,null)) then raise exception 'member'; end if;
   if vis='role' and (not exists(select from qh_private.roles r where r.h=g and r.id=role_id) or
     (target is not null and not qh_private.can_read(g,target,role_id))) then raise exception 'role'; end if;
   if vis='private' and target is null then raise exception 'recipient'; end if;
   if vis<>'role' then role_id:=null; end if;
   if op='new' and qh_private.access_level(g,me,'quest')<0 then raise exception 'create'; end if;
   if who<>me and qh_private.access_level(g,me,'giver')<0 then raise exception 'giver'; end if;
   if target is not null and qh_private.access_level(g,me,'target')<0 then raise exception 'target'; end if;
   if vis<>'all' and qh_private.access_level(g,me,'visibility')<0 then raise exception 'scope'; end if;
   if cfg->>'repeat'='true' and qh_private.access_level(g,me,'repeat')<0 then raise exception 'permission repeat'; end if;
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
   if incoming->>'source' is distinct from auth.uid()::text or incoming->>'ref' is distinct from eid::text
      or incoming->>'key' is distinct from (select public_key from qh_private.devices where device=auth.uid()) then raise exception 'origin'; end if;
   if op='new' then
     insert into qh_private.entries(id,h,creator,giver,recipient,visibility,audience,deadline,payload,config)
       values(eid,g,me,who,target,vis,role_id,due,incoming,cfg);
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
   if boss or qh_private.access_level(g,me,case when x.creator=me then 'deleteOwn' else 'deleteAll' end)>=0
    then delete from qh_private.entries where id=eid; else raise exception 'remove'; end if;
 elsif op='list' then null;
 elsif x.state='active' then
   if op='take' and (x.recipient is null or x.recipient=me) then
     update qh_private.entries set volunteers=case when me=any(volunteers) then array_remove(volunteers,me) else array_append(volunteers,me) end where id=eid;
   elsif op='complete' and (x.recipient is null or x.recipient=me or boss) then
     person:=coalesce(x.recipient,me);
     update qh_private.entries set state=case when overdue then 'late' else 'done' end,completed_by=person,changed=now() where id=eid;
   elsif op='cancel' and (x.giver=me or boss) then
     update qh_private.entries set state='cancelled',changed=now() where id=eid;
   elsif op='fail' and qh_private.access_level(g,me,case when x.creator=me then 'failOwn' else 'failAll' end)>=0 then
     update qh_private.entries set state='failed',changed=now() where id=eid;
   else raise exception 'quest action'; end if;
 else raise exception 'closed'; end if;
 if op<>'list' then return '{}'::jsonb; end if;
 select jsonb_agg((to_jsonb(e)-'payload')||jsonb_build_object('data',
   (e.payload-'packets')||coalesce(e.payload->'packets'->auth.uid()::text,'{}'::jsonb),
   'volunteers',qh_private.present_volunteers(e),
   'missing',(select jsonb_agg(d.device) from qh_private.devices d where not d.revoked and chat_bundle is not null
     and qh_private.visible(e,d.owner_id) and not ((e.payload->'packets') ? d.device::text)))
   order by e.created desc) into arr from qh_private.entries e where e.h=g and qh_private.visible(e,me);
 return jsonb_build_object('entries',coalesce(arr,'[]'::jsonb));
end $$;

-- The giver hears when someone else edits or cancels their quest.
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
      perform qh_private.note(new.h,'quest_changed','cancelled',new.id,me,named||new.giver);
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
      if old.giver<>new.recipient then perform qh_private.note(new.h,'quest_changed','edited',new.id,me,array[old.giver]); end if;
    else
      perform qh_private.note(new.h,'quest_changed','edited',new.id,me,named||old.giver);
    end if;
  elsif cardinality(new.volunteers)>cardinality(old.volunteers) then
    perform qh_private.note(new.h,'quest_changed','taken',new.id,me,named);
  end if;
  return null;
end $$;

create or replace function public.qh_board(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb; me uuid; pictures jsonb; houses jsonb; waiting int:=0;
begin
  answer:=qh_private.qh_board(op,args);
  if answer ? 'holds' then
    me:=(answer->>'me')::uuid;
    select jsonb_object_agg(f.person,f.id) into pictures from qh_private.face_packets p
      join qh_private.faces f on f.person=p.person
      where p.device=auth.uid() and me in (select qh_private.face_viewers(f.person));
    if exists(select from qh_private.faces where person=me) then
      select count(*) into waiting from qh_private.devices d
        where d.owner_id in (select qh_private.face_viewers(me)) and not d.revoked and d.chat_bundle is not null
          and not exists(select from qh_private.face_packets p where p.person=me and p.device=d.device);
    end if;
    -- Whether a member who may only review would have to leave a request to the Keeper. The app needs it while Host mode is off.
    select jsonb_agg(case when t->>'keeper'<>me::text then t else t||jsonb_build_object('members',(
        select jsonb_agg(case when p.status='pending' and p.requested is not null
            and not qh_private.may_invite(p.h,p.sponsor,p.requested,false,true) then m||'{"hostReview":true}' else m end order by n)
          from jsonb_array_elements(t->'members') with ordinality r(m,n)
          join qh_private.members p on p.h=(t->>'id')::uuid and p.person=(m->>'person')::uuid)) end order by place) into houses
      from jsonb_array_elements(answer->'holds') with ordinality s(t,place);
    answer:=answer||jsonb_build_object('holds',coalesce(houses,'[]'::jsonb),'faces',coalesce(pictures,'{}'::jsonb),'faceWaiting',waiting);
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;
