-- Quests keep only plain reminders a time before the deadline. This deletes recurring and persistent reminders, custom
-- and silent sounds, the choice of who gets a reminder, and the permissions for them. Texts of chat reminders and the
-- keys of sound files inside an encrypted quest cannot be reached here. They disappear when the quest is next edited.
-- Every notification about a quest now goes to the assigned person, otherwise to the volunteers, otherwise to everyone
-- who can see it. The creator also hears that it was completed, became overdue or failed.
drop trigger stamp_alarms on qh_private.entries;
drop function qh_private.stamp_alarms();
drop trigger route_quest_files on qh_private.entries;
drop function qh_private.route_quest_files();

create function qh_private.plain_alarms(config jsonb) returns jsonb language sql immutable set search_path='' as $$
  select (config-'alarms')||coalesce((select jsonb_build_object('alarms',
      jsonb_agg(jsonb_build_object('id',a->'id','type','before','min',a->'min') order by n)) from (
    -- Two reminders for the same time differed only in what is gone now.
    select a,n,row_number() over(partition by (a->>'min')::int order by n) as same
      from jsonb_array_elements(config->'alarms') with ordinality r(a,n) where a->>'type'='before') p
    where same=1 having count(*)>0),'{}')
$$;
-- Nobody did this, so it leaves no history, notifications or sync signals.
do $$
begin
  alter table qh_private.entries disable trigger user;
  alter table qh_private.roles disable trigger user;
  update qh_private.entries set config=qh_private.plain_alarms(config) where config ? 'alarms';
  update qh_private.event_history set snapshot=jsonb_set(snapshot,'{config}',qh_private.plain_alarms(snapshot->'config'))
    where snapshot->'config' ? 'alarms';
  update qh_private.event_history set snapshot=snapshot-'file_ids' where snapshot ? 'file_ids';
  update qh_private.roles set rules=rules-array['lasting','sound','loop'];
  alter table qh_private.entries enable trigger user;
  alter table qh_private.roles enable trigger user;
end $$;
drop function qh_private.plain_alarms(jsonb);

-- Only reminder sounds were files of a quest.
drop index qh_private.quest_files;
alter table qh_private.entries drop column file_ids;
create or replace function qh_private.file_visible(g uuid,fid uuid,actor uuid) returns boolean
language sql stable set search_path='' as $$
  select exists(select from qh_private.messages m where m.h=g and m.file_id=fid
       and qh_private.can_read(g,actor,m.audience))
$$;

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
      or exists(select from qh_private.media u where u.id=f.id and u.h=g and u.saved>now()-interval '30 days')
      or exists(select from qh_private.blobs u where u.id=f.id and u.h=g and u.saved>now()-interval '30 days')))
    into visible,recover from (select value::uuid as id from jsonb_array_elements_text(args->'ids')) f;
  return jsonb_build_object('visible',coalesce(visible,'[]'::jsonb),'recover',coalesce(recover,'[]'::jsonb));
end $$;

create or replace function qh_private.validate_alerts() returns trigger language plpgsql set search_path='' as $$
declare who uuid; alarm jsonb; plain jsonb:='[]'; ids text[]:='{}';
begin
 if not(new.config ? 'alarms') then return new; end if;
 if tg_op='INSERT' and new.payload->>'ref'<>new.id::text then return new; end if;
 if tg_op='UPDATE' and old.payload->>'signature'=new.payload->>'signature' then return new; end if;
 select owner_id into strict who from qh_private.devices where device=auth.uid() and not revoked;
 if new.deadline is null or qh_private.access_level(new.h,who,'notify')<0 then raise exception 'alarm'; end if;
 for alarm in select * from jsonb_array_elements(new.config->'alarms') loop
   if alarm->>'type' is distinct from 'before' or coalesce((alarm->>'min')::int,0)<1 or coalesce(alarm->>'id','')=''
     or alarm->>'id'=any(ids) then raise exception 'alarm'; end if;
   ids:=array_append(ids,alarm->>'id');
   plain:=plain||jsonb_build_object('id',alarm->>'id','type','before','min',(alarm->>'min')::int);
 end loop;
 new.config:=jsonb_set(new.config,'{alarms}',plain);
 return new;
end $$;

-- Volunteers who can still see the quest. Someone who left must not keep a notification from everyone else.
create function qh_private.present_volunteers(x qh_private.entries) returns uuid[]
language sql stable set search_path='' as $$
  select array(select v from unnest(x.volunteers) with ordinality r(v,n) where qh_private.visible(x,v) order by n)
$$;
-- Who gets the notifications about a quest. Entry.concerns in the app applies the same rule to reminders.
create function qh_private.concerned(x qh_private.entries) returns uuid[]
language sql stable set search_path='' as $$
  select case
    when x.recipient is not null then array[x.recipient]
    when cardinality(qh_private.present_volunteers(x))>0 then qh_private.present_volunteers(x)
    else array(select m.person from qh_private.members m where m.h=x.h and m.status='active' and qh_private.visible(x,m.person)) end
$$;

-- The people are fixed when something happens. 'list' in qh_notify still leaves out those who can no longer see the quest.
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
    elsif new.state='failed' then
      perform qh_private.note(new.h,'quest_missed','failed',new.id,case when new.overdue=old.overdue then me end,named||new.creator);
    end if;
  elsif new.overdue and not old.overdue then
    perform qh_private.note(new.h,'quest_missed','overdue',new.id,null,named||new.creator);
  elsif new.payload-'packets' is distinct from old.payload-'packets' then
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
   if not qh_private.can_read(g,who,null) or (target is not null and not qh_private.can_read(g,target,null)) then raise exception 'member'; end if;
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
   elsif op='cancel' and x.giver=me then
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

create or replace function qh_private.qh_hold(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid := (args->>'h')::uuid; target uuid := (args->>'person')::uuid;
 rid uuid := (args->>'role')::uuid; nick text := args->>'nick';
 defaults constant jsonb := '{"edit":false,"limit":false,"kick":false,"ban":false,"unban":false,"createRole":false,"editRole":false,"rules":false,"reorder":false,"deleteRole":false,"assign":false,"invite":true,"multi":false,"instant":false,"inviteRole":false,"cancelInvite":true,"manageInvites":false,"review":false,"quest":true,"giver":false,"target":true,"visibility":true,"repeat":true,"notify":true,"failOwn":true,"failAll":false,"deleteOwn":false,"deleteAll":false,"send":true,"sendRole":true,"attach":true,"react":true,"editMessage":true,"removeMessage":true,"moderate":false,"pin":false}';
 hold qh_private.holds; role_row qh_private.roles; inv qh_private.invites;
 boss boolean; lev int; other int; dest int; selected uuid; needed text; rule text;
 result jsonb; code_out text; state text; pending boolean:=false; inviter uuid;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
 if op='create' then
   insert into qh_private.holds(keeper,title,icon,description,capacity)
   values(me,trim(args->>'title'),coalesce(args->>'icon','🏠'),coalesce(args->>'description',''),coalesce((args->>'capacity')::int,8)) returning id into g;
   insert into qh_private.roles(h,title,priority,rules) values(g,'Default',0,defaults);
   insert into qh_private.members(h,person,nickname,status) values(g,me,nick,'active');
 elsif op='join' then
   select h into strict g from qh_private.invites where code=args->>'code';
 end if;
 if op <> 'list' then
   select * into strict hold from qh_private.holds where id=g for update;
   boss:=hold.keeper=me;
   select status into state from qh_private.members where person=me and h=g;
   if op='join' then
     if state in ('active','pending','banned') then raise exception 'unavailable'; end if;
     select * into strict inv from qh_private.invites where h=g and code=args->>'code' and remaining<>0 and (expires is null or expires>now()) for update;
     if not qh_private.may_invite(g,inv.creator,inv.role_id,inv.multiple,inv.review) then
       raise exception 'invite no longer authorized';
     end if;
     pending:=inv.review;
     insert into qh_private.members(h,person,nickname,status,requested,sponsor)
     values(g,me,nick,case when pending then 'pending' else 'active' end,inv.role_id,inv.creator)
     on conflict(h,person) do update set status=excluded.status,nickname=excluded.nickname,requested=excluded.requested,sponsor=excluded.sponsor;
     if inv.remaining>0 then update qh_private.invites set remaining=remaining-1 where code=inv.code; end if;
     if not pending then selected:=inv.role_id; target:=me; end if;
   elsif state is distinct from 'active' then raise exception 'not a member';
   elsif op='create' then null;
   elsif op='settings' then
     if qh_private.access_level(g,me,'edit')>=0 then
       update qh_private.holds set title=trim(args->>'title'),icon=args->>'icon',description=args->>'description' where id=g;
     end if;
     if qh_private.access_level(g,me,'limit')>=0 then
       update qh_private.holds set capacity=(args->>'capacity')::int where id=g;
     end if;
   elsif op='delete' and boss then delete from qh_private.holds where id=g;
   elsif op='leave' and not boss then
     update qh_private.members set status='left' where h=g and person=me;
     delete from qh_private.invites where h=g and creator=me;
   elsif op='transfer' and boss and target<>me and exists(select from qh_private.members where h=g and person=target and status='active') then
     update qh_private.holds set keeper=target where id=g;
   elsif op in ('kick','ban','unban') and target<>me and target<>hold.keeper then
     select max(priority) into other from qh_private.stack(g,target);
     if qh_private.access_level(g,me,op)<0 or (not boss and (select max(priority) from qh_private.stack(g,me))<=other) then raise exception 'rank'; end if;
     update qh_private.members set status=case when op='ban' then 'banned' else 'left' end
       where person=target and h=g and status=case when op='unban' then 'banned' else 'active' end;
     delete from qh_private.invites where h=g and creator=target;
   elsif op='invite' and qh_private.access_level(g,me,'invite')>=0 then
     delete from qh_private.invites where h=g and (remaining=0 or expires<=now());
     if (select count(*) from qh_private.invites where h=g)>=256 then raise exception 'invite limit'; end if;
     if (args->>'uses')::int=0 or not qh_private.may_invite(g,me,rid,(args->>'uses')::int<>1,(args->>'review')::boolean)
       then raise exception 'invite denied'; end if;
     insert into qh_private.invites(h,creator,remaining,review,expires,role_id,multiple)
     values(g,me,(args->>'uses')::int,(args->>'review')::boolean,now()+make_interval(days=>(args->>'days')::int),rid,(args->>'uses')::int<>1) returning code into code_out;
   elsif op='cancel' then
     delete from qh_private.invites where h=g and code=args->>'code' and
       (qh_private.access_level(g,me,'manageInvites')>=0 or (creator=me and qh_private.access_level(g,me,'cancelInvite')>=0));
   elsif op in ('approve','reject') and qh_private.access_level(g,me,'review')>=0 then
     update qh_private.members set status=case when op='approve' then 'active' else 'left' end
       where person=target and h=g and status='pending' returning requested,sponsor into strict selected,inviter;
     if op='reject' then selected:=null; end if;
     if selected is not null and not boss and not qh_private.may_invite(g,inviter,selected,false,true)
       then raise exception 'role sponsorship expired'; end if;
   elsif op='createRole' then
     lev:=qh_private.access_level(g,me,'createRole');
     if lev<=0 then raise exception 'rank'; end if;
     select coalesce(max(priority),0)+1 into dest from qh_private.roles where h=g and priority<lev;
     update qh_private.roles set priority=priority+1 where h=g and priority>=dest;
     insert into qh_private.roles(h,title,priority,color) values(g,args->>'title',dest,(args->>'color')::int);
   elsif op in ('rules','editRole','deleteRole','assign','reorder') then
     select * into strict role_row from qh_private.roles where id=rid and h=g;
     lev:=qh_private.access_level(g,me,op);
     if lev<=role_row.priority or (role_row.priority=0 and not (boss and op='rules')) then raise exception 'rank'; end if;
     if not boss and exists(select from qh_private.stack(g,me) where id=rid) then raise exception 'self role'; end if;
     if op='rules' then
       rule:=args->>'key';
       if not(defaults ? rule) or args->>'value' not in ('yes','no','unset') or args->>'value' is null
         or (role_row.priority=0 and args->>'value'='unset') or (not boss and qh_private.access_level(g,me,rule)<0)
         then raise exception 'rule'; end if;
       update qh_private.roles set rules=case when args->>'value'='unset' then rules-rule
        else rules||jsonb_build_object(rule,args->>'value'='yes') end where id=rid;
     elsif op='editRole' then
       if not boss and role_row.automatic<>(args->>'automatic')::boolean then raise exception 'self assignment'; end if;
       update qh_private.roles set title=args->>'title',color=(args->>'color')::int,automatic=(args->>'automatic')::boolean,
         outside=(args->>'outside')::boolean where id=rid;
     elsif op='deleteRole' then
       if not boss and exists(select from jsonb_each_text(role_row.rules) p
         where p.value='false' and qh_private.access_level(g,me,p.key)<0)
         then raise exception 'protected denial'; end if;
       delete from qh_private.roles where id=rid;
     elsif op='reorder' then
       select priority into strict dest from qh_private.roles where h=g and id=(args->>'other')::uuid and priority>0 and priority<lev;
       if not boss and exists(select from qh_private.stack(g,me) where priority between least(dest,role_row.priority) and greatest(dest,role_row.priority)) then raise exception 'self order'; end if;
       if not boss and exists(select from qh_private.roles r,jsonb_object_keys(r.rules) k
          where r.h=g and r.priority in (dest,role_row.priority) and qh_private.access_level(g,me,k)<0)
          then raise exception 'protected order'; end if;
       update qh_private.roles set priority=case when priority=dest then role_row.priority else dest end where h=g and priority in (dest,role_row.priority);
     elsif op='assign' then
       if (not boss and target in (me,hold.keeper)) or not exists(select from qh_private.members where person=target and h=g and status='active') then raise exception 'invalid target'; end if;
       if args->>'enabled' is null or not qh_private.may_delegate(g,me,rid,(args->>'enabled')::boolean)
         then raise exception 'protected assignment'; end if;
       if (args->>'enabled')::boolean<>role_row.automatic then
         insert into qh_private.exceptions values(rid,target) on conflict do nothing;
       else delete from qh_private.exceptions where role_id=rid and person=target; end if;
     end if;
   else raise exception 'denied'; end if;
   if selected is not null then
     insert into qh_private.exceptions select id,target from qh_private.roles where id=selected and h=g and not automatic on conflict do nothing;
     delete from qh_private.exceptions where role_id=selected and person=target and exists(select from qh_private.roles where id=selected and automatic);
   end if;
   if (select count(*) from qh_private.members where h=g and status='active')>(select capacity from qh_private.holds where id=g)
     then raise exception 'full'; end if;
 end if;
 update qh_private.members set nickname=nick where person=me and nickname<>nick and status='active';
 select jsonb_agg(to_jsonb(t)||jsonb_build_object(
   'rights',(select jsonb_object_agg(k,qh_private.access_level(t.id,me,k)) from jsonb_object_keys(defaults) k),
   'members',(select jsonb_agg((to_jsonb(m)-'sponsor')||jsonb_build_object(
     'requestedTitle',case when m.status='pending' then (select title from qh_private.roles where id=m.requested) end,
     'keeperReview',case when m.status='pending' and m.requested is not null then
        not qh_private.may_invite(t.id,m.sponsor,m.requested,false,true) and me<>t.keeper else false end,
     'roles',
     (select jsonb_agg(id) from qh_private.stack(t.id,m.person))) order by m.person=t.keeper desc,m.nickname) from qh_private.members m where m.h=t.id and
     (m.status='active' or (m.status='pending' and qh_private.access_level(t.id,me,'review')>=0) or (m.status='banned' and qh_private.access_level(t.id,me,'unban')>=0))),
   'roles',(select jsonb_agg(to_jsonb(r) order by priority desc) from qh_private.roles r where r.h=t.id),
   'invites',(select jsonb_agg(to_jsonb(i)||jsonb_build_object('authorized',qh_private.may_invite(t.id,i.creator,i.role_id,i.multiple,i.review))) from qh_private.invites i where i.h=t.id and i.remaining<>0 and (i.expires is null or i.expires>now()) and
       (i.creator=me or qh_private.access_level(t.id,me,'manageInvites')>=0))
 ) order by t.title) into result from qh_private.holds t join qh_private.members mine on t.id=mine.h and mine.person=me and mine.status='active';
 return jsonb_build_object('holds',coalesce(result,'[]'::jsonb),'me',me,'code',code_out,'pending',pending,'selected',g);
end $$;

create or replace function qh_private.minimum_app() returns integer language sql immutable set search_path='' as $$ select 105 $$;
