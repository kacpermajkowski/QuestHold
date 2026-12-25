-- Only quests and chat remain. This deletes every reward and penalty with its history, notifications, settings and
-- permissions, and everything on the server that existed only for them. Texts of rewards and penalties inside an
-- encrypted quest cannot be reached here. They disappear when the quest is next edited.
drop trigger begin_outcome on qh_private.entries;
drop trigger redeem_duration on qh_private.entries;
drop trigger sync_claims on qh_private.entries;
drop trigger record_event_times on qh_private.entries;
drop trigger entry_revision on qh_private.entries;
drop function qh_private.begin_outcome();
drop function qh_private.redeem_duration();
drop function qh_private.award(qh_private.entries,text,uuid);
drop function qh_private.outcome_span(text,jsonb);
drop table qh_private.withdrawn;

-- Nobody did this, so it leaves no history, notifications or sync signals.
do $$
declare gone constant text[]:=array['reward','penalty','rewardStart','penaltyStart','validDays','rewardDays','minutes'];
begin
  alter table qh_private.entries disable trigger user;
  alter table qh_private.roles disable trigger user;
  delete from qh_private.entries where kind<>'quest';
  update qh_private.entries set config=config-gone where config ?| gone;
  delete from qh_private.event_history where snapshot->>'kind'<>'quest';
  update qh_private.event_history set snapshot=jsonb_set(snapshot,'{config}',(snapshot->'config')-gone)
    -array['kind','parent','disputed','finish','requested','prior_loss'];
  delete from qh_private.notices where type in ('reward_new','reward_progress','penalty_new','penalty_progress');
  update qh_private.holds set silenced=array(select t from unnest(silenced) t
    where t not in ('reward_new','reward_progress','penalty_new','penalty_progress')) where cardinality(silenced)>0;
  update qh_private.roles set rules=rules-array['reward','penalty','giveReward','otherGiver','removeReward','removeAnyReward','givePenalty'];
  alter table qh_private.entries enable trigger user;
  alter table qh_private.roles enable trigger user;
end $$;

alter table qh_private.entries drop constraint reward_days_range;
drop index qh_private.quest_files;
drop index qh_private.entry_series;
alter table qh_private.entries drop column kind,drop column parent,drop column disputed,drop column finish,
  drop column requested,drop column prior_loss;
alter table qh_private.holds drop column retry;
create index quest_files on qh_private.entries using gin(file_ids);
create index entry_series on qh_private.entries(h,(coalesce(series,id)));
create trigger sync_claims after update of volunteers on qh_private.entries
  for each row execute function qh_private.queue_push();
create trigger record_event_times before update of overdue on qh_private.entries
  for each row execute function qh_private.record_event_times();
create trigger entry_revision before update of config on qh_private.entries
  for each row execute function qh_private.check_entry_revision();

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
   if base>now() then continue; end if;
   insert into qh_private.entries(h,creator,giver,recipient,visibility,audience,config,payload,deadline,created,series,series_slot,series_anchor,series_index)
     values(g,x.creator,x.giver,x.recipient,x.visibility,x.audience,x.config,x.payload,nxt,base,coalesce(x.series,x.id),nxt,anchor,occurrence);
   update qh_private.entries set renewed=true where id=x.id;
 end loop;
end $$;

create or replace function qh_private.qh_game(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; boss boolean;
 who uuid:=(args->>'giver')::uuid; target uuid:=(args->>'recipient')::uuid;
 vis text:=args->>'visibility'; role_id uuid:=(args->>'role')::uuid;
 due timestamptz:=(args->>'deadline')::timestamptz; cfg jsonb:=coalesce(args->'config','{}'); incoming jsonb:=args->'payload';
 x qh_private.entries; person uuid; rule text; feature text; period int; arr jsonb; dev record;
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
   foreach rule in array array['repeat','notify','lasting','sound','loop'] loop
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
   'missing',(select jsonb_agg(d.device) from qh_private.devices d where not d.revoked and chat_bundle is not null
     and qh_private.visible(e,d.owner_id) and not ((e.payload->'packets') ? d.device::text)))
   order by e.created desc) into arr from qh_private.entries e where e.h=g and qh_private.visible(e,me);
 return jsonb_build_object('entries',coalesce(arr,'[]'::jsonb));
end $$;

create or replace function public.qh_game(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  answer jsonb; me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; x qh_private.entries;
  cfg jsonb;
  root uuid; tail qh_private.entries; wanted timestamptz; due timestamptz; step int;
begin
  if op in ('undo','edit') then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
    perform 1 from qh_private.holds where id=g for update;
    if not qh_private.can_read(g,me,null) then raise exception 'not member'; end if;
    if op='edit' then perform qh_private.tick(g); end if;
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
    select * into strict x from qh_private.entries e where e.id=(args->>'source')::uuid and e.h=g and qh_private.visible(e,me);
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
      insert into qh_private.entries(id,h,creator,giver,recipient,visibility,audience,config,payload,deadline,series,series_slot,series_anchor,series_index,renewed)
        values(eid,g,tail.creator,tail.giver,tail.recipient,tail.visibility,tail.audience,tail.config,tail.payload,due,root,due,
          coalesce(tail.series_anchor,tail.deadline),step,true);
      -- Only what happens to it is news.
      delete from qh_private.notices n where n.h=g and n.item=eid and n.event='new' and n.at=now();
    end if;
    args:=jsonb_set(args,'{id}',to_jsonb(eid));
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
    if args->>'once'='true' and x.config->>'schedule'='fixed' and coalesce(x.series_slot,x.deadline) is not null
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
   if typ='game' and command in ('take','complete','new','edit','cancel','fail','remove','undo') then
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

create or replace function qh_private.sync_command(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  me uuid; g uuid:=(args->>'h')::uuid; command text:=args->>'command'; payload jsonb:=args->'data';
  was jsonb:=args->'data'->'was'; now_is jsonb;
begin
  if op is distinct from 'commit' or args->>'kind' is distinct from 'hold' then return qh_private.qh_sync(op,args); end if;
  select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
  insert into qh_private.operations(device,job) values(auth.uid(),(args->>'job')::uuid) on conflict do nothing;
  if not found then return jsonb_build_object('replayed',true); end if;
  if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  if (payload->>'h')::uuid is distinct from g then raise exception 'wrong hold'; end if;
  if command is null or command not in ('settings','leave','kick','ban','unban','cancel','approve','reject',
    'rules','editRole','deleteRole','assign') then raise exception 'invalid action'; end if;
  perform 1 from qh_private.holds where id=g for update;
  if command='settings' then
    select to_jsonb(s) into now_is from (select title,icon,description,capacity from qh_private.holds where id=g) s;
  elsif command='editRole' then
    select to_jsonb(s) into now_is from (select title,color,automatic,outside from qh_private.roles
      where h=g and id=(payload->>'role')::uuid) s;
  elsif command='rules' then
    select jsonb_build_object('value',case rules->>(payload->>'key') when 'true' then 'yes' when 'false' then 'no' else 'unset' end)
      into now_is from qh_private.roles where h=g and id=(payload->>'role')::uuid;
  end if;
  if was is not null and jsonb_typeof(was)='object' and now_is is distinct from was then raise exception 'changed'; end if;
  perform public.qh_hold(command,payload-'was');
  return '{}';
end $$;

create or replace function qh_private.qh_hold(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid := (args->>'h')::uuid; target uuid := (args->>'person')::uuid;
 rid uuid := (args->>'role')::uuid; nick text := args->>'nick';
 defaults constant jsonb := '{"edit":false,"limit":false,"kick":false,"ban":false,"unban":false,"createRole":false,"editRole":false,"rules":false,"reorder":false,"deleteRole":false,"assign":false,"invite":true,"multi":false,"instant":false,"inviteRole":false,"cancelInvite":true,"manageInvites":false,"review":false,"quest":true,"giver":false,"target":true,"visibility":true,"repeat":true,"notify":true,"lasting":true,"sound":true,"loop":false,"failOwn":true,"failAll":false,"deleteOwn":false,"deleteAll":false,"send":true,"sendRole":true,"attach":true,"react":true,"editMessage":true,"removeMessage":true,"moderate":false,"pin":false}';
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

create or replace function qh_private.note_entry() returns trigger
language plpgsql security definer set search_path='' as $$
declare me uuid:=qh_private.current_person(); named uuid[];
begin
  if tg_op='DELETE' then
    if old.state<>'active' or not exists(select from qh_private.holds where id=old.h) then return null; end if;
    -- The item is gone when the event is read, so its audience is fixed now.
    named:=array(select m.person from qh_private.members m where m.h=old.h and m.status='active' and qh_private.visible(old,m.person));
    perform qh_private.note(old.h,'quest_changed','removed',old.id,me,named);
    return null;
  end if;

  if tg_op='INSERT' then
    -- Repetitions are created by the server, whoever happens to be connected.
    if new.payload->>'ref' is distinct from new.id::text then me:=null; end if;
    if new.recipient is not null then
      perform qh_private.note(new.h,'quest_assigned','new',new.id,me,array[new.recipient]);
    end if;
    perform qh_private.note(new.h,'quest_new','new',new.id,me,null,new.recipient);
    return null;
  end if;

  if new.state<>old.state then
    if new.state in ('done','late') then
      perform qh_private.note(new.h,'quest_done','done',new.id,me);
    elsif new.state='active' then
      perform qh_private.note(new.h,'quest_done','undone',new.id,me);
    elsif new.state='cancelled' then
      perform qh_private.note(new.h,'quest_changed','cancelled',new.id,me);
    elsif new.state='failed' then
      perform qh_private.note(new.h,'quest_missed','failed',new.id,case when new.overdue=old.overdue then me end);
    end if;
  elsif new.overdue and not old.overdue then
    perform qh_private.note(new.h,'quest_missed','overdue',new.id,null);
  elsif new.payload-'packets' is distinct from old.payload-'packets' then
    if new.recipient is not null and new.recipient is distinct from old.recipient then
      perform qh_private.note(new.h,'quest_assigned','new',new.id,me,array[new.recipient]);
      perform qh_private.note(new.h,'quest_changed','edited',new.id,me,null,new.recipient);
    else
      perform qh_private.note(new.h,'quest_changed','edited',new.id,me);
    end if;
  elsif cardinality(new.volunteers)>cardinality(old.volunteers) then
    perform qh_private.note(new.h,'quest_changed','taken',new.id,me,array[new.giver]);
  end if;
  return null;
end $$;

create or replace function qh_private.notice_types() returns text[] language sql immutable set search_path='' as $$
  select array['quest_assigned','quest_new','quest_changed','quest_done','quest_missed','reminder',
    'message','reaction','pin','request','member','access']
$$;

create or replace function qh_private.validate_alerts() returns trigger language plpgsql set search_path='' as $$
declare who uuid; alarm jsonb; typ text;
begin
 if not(new.config ? 'alarms') then return new; end if;
 if tg_op='INSERT' and new.payload->>'ref'<>new.id::text then return new; end if;
 if tg_op='UPDATE' and old.payload->>'signature'=new.payload->>'signature' then return new; end if;
 select owner_id into strict who from qh_private.devices where device=auth.uid() and not revoked;
 for alarm in select * from jsonb_array_elements(new.config->'alarms') loop
   typ:=alarm->>'type';
   if typ is null or typ not in ('before','cycle','lasting') or
     (typ='before' and new.deadline is null) or (typ<>'lasting' and coalesce((alarm->>'min')::int,0)<1)
      or qh_private.access_level(new.h,who,case when typ='lasting' then 'lasting' else 'notify' end)<0
      or (alarm->>'loop'='true' and (typ<>'lasting' or qh_private.access_level(new.h,who,'loop')<0))
      or (alarm->>'sound'='custom' and qh_private.access_level(new.h,who,'sound')<0)
      or (alarm->>'only'='true' and new.recipient is null) then raise exception 'alarm'; end if;
 end loop;
 return new;
end $$;

create or replace function qh_private.stamp_alarms() returns trigger language plpgsql set search_path='' as $$
declare
 alarm jsonb; previous jsonb; result jsonb:='[]'; ids text[]:='{}';
 identifier text; started timestamptz;
begin
 if not (new.config ? 'alarms') then return new; end if;
 for alarm in select value from jsonb_array_elements(new.config->'alarms') loop
   identifier:=coalesce(nullif(alarm->>'id',''),gen_random_uuid()::text);
   if identifier=any(ids) then raise exception 'duplicate reminder'; end if;
   ids:=array_append(ids,identifier);
   started:=new.created;
   if tg_op='UPDATE' then
     select value into previous from jsonb_array_elements(old.config->'alarms')
       where value->>'id'=identifier;
     if previous-'started' = alarm-'started' then
       started:=coalesce((previous->>'started')::timestamptz,old.created);
     else
       started:=now();
     end if;
   end if;
   result:=result||jsonb_build_array(alarm||jsonb_build_object('id',identifier,'started',started));
 end loop;
 new.config:=jsonb_set(new.config,'{alarms}',result);
 return new;
end $$;

create or replace function qh_private.record_event_times() returns trigger
language plpgsql set search_path='' as $$
begin
 if new.overdue and not old.overdue then
   new.overdue_at:=coalesce(new.deadline,now());
   if new.state='failed' then new.changed:=new.overdue_at; end if;
 end if;
 return new;
end $$;

create or replace function qh_private.keep_event_revision() returns trigger
language plpgsql set search_path='' as $$
begin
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

create or replace function qh_private.route_quest_files() returns trigger
language plpgsql set search_path='' as $$
declare fid uuid; actor uuid; inherited uuid[]:='{}';
begin
  if tg_op='UPDATE' then inherited:=old.file_ids; end if;
  if tg_op='INSERT' and new.payload->>'ref'<>new.id::text then
    select e.file_ids into new.file_ids from qh_private.entries e where e.h=new.h
      and e.payload->>'signature'=new.payload->>'signature' and e.payload->>'ref'=new.payload->>'ref'
      order by e.created desc limit 1;
    new.file_ids:=coalesce(new.file_ids,'{}');
    return new;
  end if;
  select owner_id into actor from qh_private.devices where device=auth.uid() and not revoked;
  new.file_ids:='{}';
  for fid in select distinct value::uuid from jsonb_array_elements_text(new.payload->'fileIds') loop
    if fid is null or (not (fid=any(inherited)) and not qh_private.uploaded_by(new.h,fid,actor))
      then raise exception 'attachment owner'; end if;
    new.file_ids:=array_append(new.file_ids,fid);
  end loop;
  return new;
end $$;

create or replace function qh_private.file_visible(g uuid,fid uuid,actor uuid) returns boolean
language sql stable set search_path='' as $$
  select exists(select from qh_private.messages m where m.h=g and m.file_id=fid
       and qh_private.can_read(g,actor,m.audience))
    or exists(select from qh_private.entries e where e.h=g
       and e.file_ids @> array[fid] and qh_private.visible(e,actor))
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
      or exists(select from qh_private.entries e where e.h=g and e.file_ids @> array[f.id])
      or exists(select from qh_private.media u where u.id=f.id and u.h=g and u.saved>now()-interval '30 days')
      or exists(select from qh_private.blobs u where u.id=f.id and u.h=g and u.saved>now()-interval '30 days')))
    into visible,recover from (select value::uuid as id from jsonb_array_elements_text(args->'ids')) f;
  return jsonb_build_object('visible',coalesce(visible,'[]'::jsonb),'recover',coalesce(recover,'[]'::jsonb));
end $$;

create or replace function public.qh_dispatch(ack jsonb default '[]') returns jsonb language plpgsql security definer
set search_path='' set lock_timeout='100ms' as $$
declare batch jsonb; g uuid;
begin
 for g in select distinct h from qh_private.entries where
  (state='active' and not overdue and deadline<now())
  or (not renewed and config ? 'unit') loop
   begin
     perform 1 from qh_private.holds where id=g for update skip locked;
     if found then perform qh_private.tick(g); end if;
   exception when lock_not_available or deadlock_detected then null;
   end;
 end loop;
 delete from qh_private.push_queue where device in (
   select q.device from qh_private.push_queue q
   join jsonb_to_recordset(ack) a(device uuid,marked timestamptz) on q.device=a.device and q.marked=a.marked
   for update of q skip locked);
 select jsonb_agg(to_jsonb(b)) into batch from (select d.device,p.token,q.marked from qh_private.push_queue q
   join qh_private.devices d using(device) join qh_private.push_devices p using(device)
   where not d.revoked order by q.marked limit 50) b;
 return coalesce(batch,'[]');
end $$;

create or replace function qh_private.qh_events(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  g uuid:=(args->>'h')::uuid; me uuid; dev uuid:=auth.uid(); origin_key text;
  live jsonb; history jsonb; hidden jsonb; item qh_private.event_history; target record;
begin
  select owner_id,public_key into strict me,origin_key from qh_private.devices where device=dev and not revoked for share;
  if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  if op='share' then
    perform 1 from qh_private.holds where id=g for update;
    select * into strict item from qh_private.event_history where revision=(args->>'id')::uuid and h=g for update;
    if not coalesce(qh_private.history_visible(item,me),false)
       or item.snapshot#>>'{payload,signature}' is distinct from args->>'signature'
       or (item.snapshot#>array['payload','packets',dev::text,'packet']) is null then
      raise exception 'unavailable revision';
    end if;
    for target in select * from jsonb_each_text(args->'packets') loop
      if not exists(select from qh_private.devices d where d.device=target.key::uuid and not d.revoked
        and qh_private.history_visible(item,d.owner_id)) then raise exception 'target'; end if;
      update qh_private.event_history set snapshot=jsonb_set(snapshot,array['payload','packets',target.key],
        jsonb_build_object('packet',target.value,'origin',dev,'originKey',origin_key))
        where revision=item.revision and not ((snapshot#>'{payload,packets}') ? target.key);
    end loop;
    return '{}';
  end if;
  if op is distinct from 'list' then raise exception 'invalid action'; end if;
  live:=public.qh_game('list',args);
  select jsonb_agg((r.snapshot-'payload')||jsonb_build_object(
    'revision',r.revision,'retired',r.retired,'deleted',r.deleted,
    'data',((r.snapshot->'payload')-'packets')||coalesce(r.snapshot#>array['payload','packets',dev::text],'{}'::jsonb),
    'missing',(select jsonb_agg(d.device) from qh_private.devices d
      join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
      where not d.revoked and d.chat_bundle is not null and not ((r.snapshot#>'{payload,packets}') ? d.device::text)
        and qh_private.history_visible(r,d.owner_id))
    ) order by r.retired desc,r.revision)
    into history from qh_private.event_history r where r.h=g and qh_private.history_visible(r,me);

  -- Outside a role show only its name requirement, a stable opaque ID and time.
  -- Private events never appear outside their participants.
  with restricted as (
    select e.id,e.audience,e.created,e.revision_since,e.state,e.changed
      from qh_private.entries e where e.h=g and e.visibility='role'
        and not coalesce(qh_private.visible(e,me),false)
    union all
    select s.id,s.audience,s.created,s.revision_since,s.state,s.changed
      from qh_private.event_history r cross join lateral jsonb_populate_record(null::qh_private.entries,r.snapshot) s
      where r.h=g and s.visibility='role' and not coalesce(qh_private.visible(s,me),false)
  )
  select jsonb_agg(jsonb_build_object('id',md5(x.id::text||v.tag),'sent',v.at_time,'role',x.audience))
    into hidden from restricted x cross join lateral (values
      ('new',case when x.revision_since is null then x.created end),
      ('end',case when x.state<>'active' then x.changed end)
    ) v(tag,at_time) where v.at_time is not null;
  return jsonb_build_object('entries',(live->'entries')||coalesce(history,'[]'::jsonb),'hidden',coalesce(hidden,'[]'::jsonb));
end $$;

create or replace function public.qh_events(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  g uuid:=(args->>'h')::uuid; me uuid; dev uuid:=auth.uid();
  first boolean:=not args ? 'before' and not args ? 'pending'; size int;
  live jsonb; page jsonb; hidden jsonb; restricted jsonb; answer jsonb;
begin
  if op<>'list' or not args ? 'paged' then return qh_private.qh_events(op,args); end if;
  select owner_id into strict me from qh_private.devices where device=dev and not revoked for share;
  if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  size:=greatest(1,least(200,coalesce((args->>'size')::int,50)));
  if first then
    -- Settle deadlines before reading the events they may create.
    live:=public.qh_game('list',jsonb_build_object('h',g,'tag',coalesce(args->>'liveTag','')));
    select jsonb_agg(jsonb_build_object('id',md5(x.id::text||v.tag),'sent',v.at_time,'role',x.audience) order by v.at_time desc,x.id,v.tag)
      into restricted from qh_private.entries x cross join lateral (values
        ('new',case when x.revision_since is null then x.created end),
        ('end',case when x.state<>'active' then x.changed end)
      ) v(tag,at_time)
      where x.h=g and x.visibility='role' and v.at_time is not null
        and not coalesce(qh_private.visible(x,me),false);
  end if;
  with rows as (
    select r.revision,r.retired,r.deleted,r.snapshot,coalesce(qh_private.history_visible(r,me),false) as readable
      from qh_private.event_history r cross join lateral jsonb_populate_record(null::qh_private.entries,r.snapshot) s
      where r.h=g and (not args ? 'before'
          or (r.retired,r.revision)<((args->>'before')::timestamptz,(args->>'beforeId')::uuid))
        and case when args ? 'pending' then
          coalesce(qh_private.history_visible(r,me),false) and (r.snapshot#>array['payload','packets',dev::text,'packet']) is not null
          and exists(select from qh_private.devices d join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
            where not d.revoked and d.chat_bundle is not null and not ((r.snapshot#>'{payload,packets}') ? d.device::text)
              and qh_private.history_visible(r,d.owner_id))
        else coalesce(qh_private.history_visible(r,me),false)
          or (s.visibility='role' and not coalesce(qh_private.visible(s,me),false)) end
      order by r.retired desc,r.revision desc limit size+1
  ), numbered as (select *,row_number() over(order by retired desc,revision desc) as n from rows)
  select jsonb_build_object(
    'more',count(*)>size,
    'cursor',(select jsonb_build_object('before',l.retired,'beforeId',l.revision) from numbered l where l.n=size),
    'history',coalesce(jsonb_agg((r.snapshot-'payload')||jsonb_build_object(
        'revision',r.revision,'retired',r.retired,'deleted',r.deleted,
        'data',((r.snapshot->'payload')-'packets')||coalesce(r.snapshot#>array['payload','packets',dev::text],'{}'::jsonb),
        'missing',(select jsonb_agg(d.device order by d.device) from qh_private.devices d
          join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
          where not d.revoked and d.chat_bundle is not null and not ((r.snapshot#>'{payload,packets}') ? d.device::text)
            and qh_private.history_visible((select v from qh_private.event_history v where v.revision=r.revision),d.owner_id))
      ) order by r.n) filter(where r.readable and r.n<=size),'[]'::jsonb),
    'hidden',coalesce((select jsonb_agg(jsonb_build_object('id',md5(s.id::text||v.tag),'sent',v.at_time,'role',s.audience) order by l.n,v.tag)
        from numbered l cross join lateral jsonb_populate_record(null::qh_private.entries,l.snapshot) s
        cross join lateral (values
          ('new',case when s.revision_since is null then s.created end),
          ('end',case when s.state<>'active' then s.changed end)
        ) v(tag,at_time)
        where l.n<=size and s.visibility='role' and v.at_time is not null
          and not coalesce(qh_private.visible(s,me),false)),'[]'::jsonb)
  ) into page from numbered r;
  if not first then return page; end if;
  hidden:=(page->'hidden')||coalesce(restricted,'[]'::jsonb);
  answer:=qh_private.tagged(page||jsonb_build_object('hidden',hidden,
    -- Access changes rotate the epoch, so clients also refresh the older pages they hold.
    'epoch',(select key_epoch from qh_private.holds where id=g)),coalesce(args->>'tag',''));
  return answer||jsonb_build_object('live',live);
end $$;

create or replace function qh_private.minimum_app() returns integer language sql immutable set search_path='' as $$ select 100 $$;
