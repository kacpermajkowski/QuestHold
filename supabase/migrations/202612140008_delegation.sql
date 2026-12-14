alter table qh_private.members add column sponsor uuid;
alter table qh_private.invites add column multiple boolean;
update qh_private.invites set multiple=remaining<>1;
alter table qh_private.invites alter column multiple set not null;

create function qh_private.may_delegate(g uuid,actor uuid,rid uuid,enabled boolean) returns boolean
language sql stable set search_path='' as $$
 select exists(select from qh_private.roles r where r.h=g and r.id=rid and r.priority>0
   and r.priority<qh_private.access_level(g,actor,'assign')
   and not exists(select from jsonb_each_text(r.rules) p
     where p.value::boolean=enabled and qh_private.access_level(g,actor,p.key)<0))
$$;

create function qh_private.may_invite(g uuid,actor uuid,rid uuid,multiple boolean,review boolean) returns boolean
language sql stable set search_path='' as $$
 select qh_private.can_read(g,actor,null)
   and qh_private.access_level(g,actor,'invite')>=0
   and (not multiple or qh_private.access_level(g,actor,'multi')>=0)
   and (review or qh_private.access_level(g,actor,'instant')>=0)
   and (rid is null or (qh_private.access_level(g,actor,'inviteRole')>=0
     and qh_private.may_delegate(g,actor,rid,true)))
$$;

create or replace function public.qh_hold(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid := (args->>'h')::uuid; target uuid := (args->>'person')::uuid;
 rid uuid := (args->>'role')::uuid; nick text := args->>'nick';
 defaults constant jsonb := '{"edit":false,"limit":false,"kick":false,"ban":false,"unban":false,"createRole":false,"editRole":false,"rules":false,"reorder":false,"deleteRole":false,"assign":false,"invite":true,"multi":false,"instant":false,"inviteRole":false,"cancelInvite":true,"manageInvites":false,"review":false,"quest":true,"giver":false,"target":true,"visibility":true,"reward":true,"penalty":true,"repeat":true,"notify":true,"lasting":true,"sound":true,"loop":false,"failOwn":true,"failAll":false,"deleteOwn":false,"deleteAll":false,"giveReward":true,"otherGiver":false,"removeReward":false,"removeAnyReward":false,"givePenalty":true,"send":true,"sendRole":true,"attach":true,"react":true,"editMessage":true,"removeMessage":true,"moderate":false,"pin":false}';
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
     if boss then update qh_private.holds set retry=(args->>'retry')::boolean where id=g; end if;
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
