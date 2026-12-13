create or replace function public.qh_hold(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid := (args->>'h')::uuid; target uuid := (args->>'person')::uuid;
 rid uuid := (args->>'role')::uuid; nick text := args->>'nick';
 defaults constant jsonb := '{"edit":false,"limit":false,"kick":false,"ban":false,"unban":false,"createRole":false,"editRole":false,"rules":false,"reorder":false,"deleteRole":false,"assign":false,"invite":true,"multi":false,"instant":false,"inviteRole":false,"cancelInvite":true,"manageInvites":false,"review":false,"quest":true,"giver":false,"target":true,"visibility":true,"reward":true,"penalty":true,"repeat":true,"notify":true,"lasting":true,"sound":true,"loop":false,"failOwn":true,"failAll":false,"deleteOwn":false,"deleteAll":false,"giveReward":true,"otherGiver":false,"removeReward":false,"removeAnyReward":false,"givePenalty":true,"send":true,"sendRole":true,"attach":true,"react":true,"editMessage":true,"removeMessage":true,"moderate":false,"pin":false}';
 hold qh_private.holds; role_row qh_private.roles; inv qh_private.invites;
 boss boolean; lev int; other int; dest int; selected uuid; needed text; rule text;
 result jsonb; code_out text; state text; pending boolean:=false;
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
     pending:=inv.review;
     insert into qh_private.members(h,person,nickname,status,requested)
     values(g,me,nick,case when pending then 'pending' else 'active' end,inv.role_id)
     on conflict(h,person) do update set status=excluded.status,nickname=excluded.nickname,requested=excluded.requested;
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
     if (args->>'uses')::int=0 or ((args->>'uses')::int<>1 and qh_private.access_level(g,me,'multi')<0)
       or (not (args->>'review')::boolean and qh_private.access_level(g,me,'instant')<0) then raise exception 'invite denied'; end if;
     if rid is not null then
       select * into strict role_row from qh_private.roles where h=g and id=rid and priority>0;
       if qh_private.access_level(g,me,'inviteRole')<0 or qh_private.access_level(g,me,'assign')<=role_row.priority then raise exception 'role denied'; end if;
     end if;
     insert into qh_private.invites(h,creator,remaining,review,expires,role_id)
     values(g,me,(args->>'uses')::int,(args->>'review')::boolean,now()+make_interval(days=>(args->>'days')::int),rid) returning code into code_out;
   elsif op='cancel' then
     delete from qh_private.invites where h=g and code=args->>'code' and
       (qh_private.access_level(g,me,'manageInvites')>=0 or (creator=me and qh_private.access_level(g,me,'cancelInvite')>=0));
   elsif op in ('approve','reject') and qh_private.access_level(g,me,'review')>=0 then
     update qh_private.members set status=case when op='approve' then 'active' else 'left' end
       where person=target and h=g and status='pending' returning requested into strict selected;
     if op='reject' then selected:=null; end if;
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
     elsif op='deleteRole' then delete from qh_private.roles where id=rid;
     elsif op='reorder' then
       select priority into strict dest from qh_private.roles where h=g and id=(args->>'other')::uuid and priority>0 and priority<lev;
       if not boss and exists(select from qh_private.stack(g,me) where priority between least(dest,role_row.priority) and greatest(dest,role_row.priority)) then raise exception 'self order'; end if;
       update qh_private.roles set priority=case when priority=dest then role_row.priority else dest end where h=g and priority in (dest,role_row.priority);
     elsif op='assign' then
       if (not boss and target in (me,hold.keeper)) or not exists(select from qh_private.members where person=target and h=g and status='active') then raise exception 'invalid target'; end if;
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
   'members',(select jsonb_agg(to_jsonb(m)||jsonb_build_object('roles',
     (select jsonb_agg(id) from qh_private.stack(t.id,m.person))) order by m.person=t.keeper desc,m.nickname) from qh_private.members m where m.h=t.id and
     (m.status='active' or (m.status='pending' and qh_private.access_level(t.id,me,'review')>=0) or (m.status='banned' and qh_private.access_level(t.id,me,'unban')>=0))),
   'roles',(select jsonb_agg(to_jsonb(r) order by priority desc) from qh_private.roles r where r.h=t.id),
   'invites',(select jsonb_agg(to_jsonb(i)) from qh_private.invites i where i.h=t.id and i.remaining<>0 and (i.expires is null or i.expires>now()) and
       (i.creator=me or qh_private.access_level(t.id,me,'manageInvites')>=0))
 ) order by t.title) into result from qh_private.holds t join qh_private.members mine on t.id=mine.h and mine.person=me and mine.status='active';
 return jsonb_build_object('holds',coalesce(result,'[]'::jsonb),'me',me,'code',code_out,'pending',pending,'selected',g);
end $$;

-- Preserve the signed audience of older messages sent explicitly to Default.
create function qh_private.can_send_to(g uuid,person_id uuid,scope_id uuid) returns boolean
language sql stable set search_path='' as $$
 select scope_id is null or exists(select from qh_private.roles r where r.h=g and r.id=scope_id
 and (r.priority=0 or (qh_private.access_level(g,person_id,'sendRole')>=0
   and (r.outside or qh_private.can_read(g,person_id,scope_id)))))
$$;

create or replace function public.qh_chat(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
 dev uuid:=auth.uid(); me uuid; g uuid:=(args->>'h')::uuid; mid uuid:=(args->>'id')::uuid;
 scope_id uuid:=(args->>'role')::uuid; boss uuid; item qh_private.messages; entry record;
 data jsonb; devices jsonb; can_send boolean; ident text; n int;
begin
 select owner_id, public_key into strict me,ident from qh_private.devices where device=dev and not revoked for share;
 if op='publish' then
   if (args->>'bundle')::jsonb->>'identity' is distinct from ident or
      (args->>'bundle')::jsonb->>'device' is distinct from dev::text then raise exception 'key mismatch'; end if;
   update qh_private.devices set chat_bundle=args->>'bundle' where device=dev and chat_bundle is null;
   if not exists(select from qh_private.devices where device=dev and chat_bundle=args->>'bundle') then raise exception 'key changed'; end if;
   return '{}'::jsonb;
 end if;
 select keeper into strict boss from qh_private.holds where id=g for update;
 if not qh_private.can_read(g,me,null) then raise exception 'membership'; end if;
 can_send:=qh_private.access_level(g,me,'send')>=0;
 if op in ('delete','pin','react','share','edit') then
   select * into strict item from qh_private.messages where id=mid and h=g;
   scope_id:=item.audience;
   if not qh_private.can_read(g,me,scope_id) then raise exception 'audience'; end if;
 end if;
 if op='send' or op='edit' then
   if not can_send then raise exception 'read only'; end if;
   if not qh_private.can_send_to(g,me,scope_id) then raise exception 'role'; end if;
   if op='edit' then
     if (args->>'role')::uuid is distinct from scope_id then raise exception 'audience changed'; end if;
   end if;
   if op='send' then
     insert into qh_private.messages(id,h,author,source,audience,body,signature)
       values(mid,g,me,dev,scope_id,args->>'body',args->>'signature');
   else
     if item.author<>me or qh_private.access_level(g,me,'editMessage')<0 then raise exception 'edit'; end if;
     update qh_private.messages set body=args->>'body',signature=args->>'signature',source=dev,edited=now() where id=mid;
     delete from qh_private.envelopes where msg=mid;
     delete from qh_private.receipts where msg=mid;
   end if;
 elsif op='delete' then
   if qh_private.access_level(g,me,case when item.author=me then 'removeMessage' else 'moderate' end)<0 then raise exception 'delete'; end if;
   delete from qh_private.messages where id=mid;
 elsif op='pin' and qh_private.access_level(g,me,'pin')>=0 then
   update qh_private.messages set pinned=not pinned where id=mid;
 elsif op='react' and can_send and qh_private.access_level(g,me,'react')>=0 then
   update qh_private.receipts set reaction=nullif(args->>'emoji','') where msg=mid and viewer=me and seen;
 elsif op='share' then
   if item.signature is distinct from args->>'signature' or not exists(select from qh_private.envelopes where msg=mid and recipient=dev)
      then raise exception 'stale'; end if;
 elsif op='receipts' then
   insert into qh_private.receipts(msg,viewer,seen,keeper_read)
    select m.id,me,r.value='read',me=boss and r.value='read' from jsonb_each_text(args->'states') r
    join qh_private.messages m on m.id=r.key::uuid and m.h=g
    join qh_private.envelopes e on e.msg=m.id and e.recipient=dev
    where qh_private.can_read(g,me,m.audience)
      and (not (args ? 'versions') or args->'versions'->>r.key=m.signature)
    on conflict(msg,viewer) do update set seen=qh_private.receipts.seen or excluded.seen,
       keeper_read=qh_private.receipts.keeper_read or excluded.keeper_read;
 elsif op is distinct from 'list' then raise exception 'denied';
 end if;
 if op in ('send','share','edit') then
   for entry in select * from jsonb_each_text(args->'packets') loop
     if not exists(select from qh_private.devices d where device=entry.key::uuid and not revoked
       and chat_bundle is not null and qh_private.can_read(g,owner_id,scope_id)) then raise exception 'invalid recipient'; end if;
     insert into qh_private.envelopes values(mid,entry.key::uuid,dev,entry.value) on conflict do nothing;
   end loop;
   if op<>'share' and not exists(select from qh_private.envelopes where msg=mid) then raise exception 'no recipient'; end if;
 end if;
 if op<>'list' then return '{}'::jsonb; end if;
 n:=least(500,greatest(1,coalesce((args->>'limit')::int,60)));
 select jsonb_agg(jsonb_build_object('id',d.device,'owner',d.owner_id,'bundle',d.chat_bundle,'key',d.public_key,
   'roles',(select jsonb_agg(id) from qh_private.stack(g,d.owner_id)))) into devices from qh_private.devices d
   join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
   where not d.revoked and d.chat_bundle is not null;
 select jsonb_agg(jsonb_build_object('id',m.id,'role',m.audience,'sent',m.sent,'access',m.allowed) ||
   case when m.allowed then jsonb_build_object(
    'author',m.author,'name',u.nickname,'source',m.source,'key',s.public_key,'signature',m.signature,'body',m.body,
    'edited',m.edited is not null,'pin',m.pinned,'packet',e.packet,'origin',e.origin,'originKey',o.public_key,
    'covered',(select jsonb_agg(recipient) from qh_private.envelopes where msg=m.id),
    'receipts',(select jsonb_agg(jsonb_build_object('id',v.viewer,'name',p.nickname,'seen',v.seen,'keeper',v.keeper_read,'emoji',v.reaction))
      from qh_private.receipts v join qh_private.members p on p.h=g and p.person=v.viewer where v.msg=m.id)
   ) else '{}'::jsonb end order by m.sent desc,m.id desc) into data
 from (select *,qh_private.can_read(g,me,audience) allowed from qh_private.messages where h=g
   and (args->>'before' is null or (sent,id)<((args->>'before')::timestamptz,(args->>'beforeId')::uuid))
   order by sent desc,id desc limit n) m
 join qh_private.members u on u.h=g and u.person=m.author
 join qh_private.devices s on s.device=m.source
 left join qh_private.envelopes e on e.msg=m.id and e.recipient=dev
 left join qh_private.devices o on o.device=e.origin;
 return jsonb_build_object('devices',coalesce(devices,'[]'::jsonb),'items',coalesce(data,'[]'::jsonb),'keeper',boss,
   'defaultRole',(select id from qh_private.roles where h=g and priority=0));
end $$;

create or replace function public.qh_sync(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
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
   if typ='game' and command in ('take','complete','start','contest','request','new','edit','cancel','shorten','finish','fail','remove') then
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

create or replace function qh_private.award(x qh_private.entries,k text,person uuid) returns void language plpgsql set search_path='' as $$
begin
 if person in (x.creator,x.giver) then return; end if;
 insert into qh_private.entries(h,kind,creator,giver,recipient,visibility,audience,config,payload,parent,deadline)
 values(x.h,k,x.giver,x.giver,person,x.visibility,x.audience,x.config,x.payload,x.id,
 case when k='reward' then now()+make_interval(days=>(x.config->>'validDays')::int) end)
 on conflict(parent,kind) do nothing;
end $$;

alter table qh_private.entries add column series_anchor timestamptz,
 add column series_index int not null default 0;

create or replace function public.qh_game(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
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
   if op='contest' and x.state='review' and ((x.kind='reward' and x.recipient=me) or (x.kind='penalty' and x.giver=me) or boss) then
     update qh_private.entries set state=case when kind='reward' and deadline<=now() then 'expired' else 'active' end,disputed=true,finish=null,changed=now() where id=eid;
   elsif op='request' and x.kind='reward' and x.recipient=me and x.state='active' then
     update qh_private.entries set requested=true,changed=now() where id=eid;
   elsif op='start' and x.state in ('active','review') then
     if (x.kind='reward' and me=x.recipient) or (x.kind='penalty' and me=x.giver) then
       update qh_private.entries set state=case when kind='reward' then 'redeemed' when duration>0 then 'running' else 'executed' end,
         changed=now(),finish=case when kind='penalty' and duration>0 then now()+make_interval(mins=>duration) end where id=eid;
     elsif x.state='active' and (not x.disputed or again) and ((x.kind='reward' and (me=x.giver or boss)) or (x.kind='penalty' and me=x.recipient)) then
       update qh_private.entries set state='review',changed=now(),finish=now()+interval '14 days' where id=eid;
     elsif boss and me<>x.recipient and me<>x.giver and x.kind='penalty' then
       update qh_private.entries set state=case when duration>0 then 'running' else 'executed' end,
         changed=now(),finish=case when duration>0 then now()+make_interval(mins=>duration) end where id=eid;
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

create or replace function public.qh_dispatch(ack jsonb default '[]') returns jsonb language plpgsql security definer set search_path='' as $$
declare batch jsonb; g uuid;
begin
 delete from qh_private.push_queue q using jsonb_to_recordset(ack) a(device uuid,marked timestamptz) where q.device=a.device and q.marked=a.marked;
 for g in select distinct h from qh_private.entries where
  (state in ('active','review','running') and (deadline<=now() or finish<=now()))
  or (kind='quest' and not renewed and config ? 'unit') loop
   perform 1 from qh_private.holds where id=g for update;
   perform qh_private.tick(g);
 end loop;
 select jsonb_agg(to_jsonb(b)) into batch from (select d.device,p.token,q.marked from qh_private.push_queue q
   join qh_private.devices d using(device) join qh_private.push_devices p using(device)
   where not d.revoked order by q.marked limit 50) b;
 return coalesce(batch,'[]');
end $$;
