create table qh_private.entries(
 id uuid primary key default gen_random_uuid(), h uuid references qh_private.holds on delete cascade not null,
 kind text not null check(kind in ('quest','reward','penalty')), creator uuid not null, giver uuid not null, recipient uuid,
 visibility text not null check(visibility in ('all','role','private')), audience uuid,
 state text not null default 'active', created timestamptz not null default now(), deadline timestamptz, changed timestamptz default now(),
 config jsonb not null, payload jsonb not null, parent uuid, volunteers uuid[] not null default '{}', completed_by uuid,
 overdue boolean not null default false, renewed boolean not null default false, disputed boolean not null default false,
 finish timestamptz, requested boolean not null default false, unique(parent,kind)
);
alter table qh_private.entries enable row level security;
create index entry_hold on qh_private.entries(h,created desc);
create function qh_private.visible(x qh_private.entries,actor uuid) returns boolean language sql stable set search_path='' as $$
 select qh_private.can_read(x.h,actor,null) and (
   actor=x.giver or actor=x.recipient or actor=(select keeper from qh_private.holds where id=x.h)
   or x.visibility='all' or (x.visibility='role' and x.audience is not null and qh_private.can_read(x.h,actor,x.audience)))
$$;
create function qh_private.award(x qh_private.entries,k text,person uuid) returns void language plpgsql set search_path='' as $$
begin
 insert into qh_private.entries(h,kind,creator,giver,recipient,visibility,audience,config,payload,parent,deadline)
 values(x.h,k,x.giver,x.giver,person,x.visibility,x.audience,x.config,x.payload,x.id,
 case when k='reward' then now()+make_interval(days=>(x.config->>'validDays')::int) end)
 on conflict(parent,kind) do nothing;
end $$;
create function qh_private.tick(g uuid) returns void language plpgsql set search_path='' as $$
declare x qh_private.entries; span interval; base timestamptz; nxt timestamptz;
begin
 for x in select * from qh_private.entries where h=g and kind='quest' and state='active' and not overdue and deadline<now() for update loop
   if x.config->>'penalty'='true' and x.recipient is not null then perform qh_private.award(x,'penalty',x.recipient); end if;
   update qh_private.entries set overdue=true,changed=now(),state=case when config->>'autoFail'='true' then 'failed' else state end where id=x.id;
 end loop;
 for x in select * from qh_private.entries where h=g and kind='quest' and not renewed and config ? 'unit' and
   ((config->>'schedule'='fixed' and coalesce(deadline,created+((config->>'every')||' '||(config->>'unit'))::interval)<=now())
    or (config->>'schedule'='after' and state<>'active' and changed+((config->>'every')||' '||(config->>'unit'))::interval<=now())) for update loop
   span:=((x.config->>'every')||' '||(x.config->>'unit'))::interval;
   base:=case when x.config->>'schedule'='after' then x.changed+span else coalesce(x.deadline,x.created+span) end;
   nxt:=case when x.deadline is null then null when x.config->>'schedule'='fixed' then x.deadline+span else base+greatest(x.deadline-x.created,interval '1 minute') end;
   insert into qh_private.entries(h,kind,creator,giver,recipient,visibility,audience,config,payload,deadline,created)
     values(g,'quest',x.creator,x.giver,x.recipient,x.visibility,x.audience,x.config,x.payload,nxt,base);
   update qh_private.entries set renewed=true where id=x.id;
 end loop;
 update qh_private.entries set state=case when kind='reward' then 'redeemed' when coalesce((config->>'minutes')::int,0)>0 then 'running' else 'executed' end,
   changed=finish,finish=case when kind='penalty' then finish+make_interval(mins=>coalesce((config->>'minutes')::int,0)) end
   where h=g and state='review' and finish<=now();
 update qh_private.entries set state='executed',changed=finish where h=g and kind='penalty' and state='running' and finish<=now();
 update qh_private.entries set state='expired',changed=deadline where h=g and kind='reward' and state='active' and deadline<=now();
end $$;
create function public.qh_game(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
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
   if k='quest' then
     if target is not null and qh_private.access_level(g,me,'target')<0 then raise exception 'target'; end if;
     if vis<>'all' and qh_private.access_level(g,me,'visibility')<0 then raise exception 'scope'; end if;
     if cfg->>'penalty'='true' and (target is null or due is null) then raise exception 'penalty'; end if;
     foreach rule in array array['reward','penalty','repeat','notify','lasting','sound','loop'] loop
       if cfg->>rule='true' and qh_private.access_level(g,me,rule)<0 then raise exception 'permission %',rule; end if;
     end loop;
     if cfg ? 'unit' then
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
       changed=now(),volunteers=case when target is null then volunteers else '{}'::uuid[] end where id=eid;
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
   if op='take' and x.recipient is null then
     update qh_private.entries set volunteers=case when me=any(volunteers) then array_remove(volunteers,me) else array_append(volunteers,me) end where id=eid;
   elsif op='complete' and (x.recipient is null or x.recipient=me or boss) then
     person:=coalesce(x.recipient,me);
     update qh_private.entries set state=case when overdue then 'late' else 'done' end,completed_by=person,changed=now() where id=eid;
     if x.config->>'reward'='true' and not x.overdue then perform qh_private.award(x,'reward',person); end if;
   elsif op='cancel' and (boss or x.giver=me) then
     update qh_private.entries set state='cancelled',changed=now() where id=eid;
   elsif op='fail' and qh_private.access_level(g,me,case when x.creator=me then 'failOwn' else 'failAll' end)>=0 then
     update qh_private.entries set state='failed',changed=now() where id=eid;
   else raise exception 'quest action'; end if;
 elsif x.kind in ('penalty','reward') and x.state in ('active','review','running') then
   duration:=coalesce((x.config->>'minutes')::int,0);
   if op='contest' and x.state='review' and ((x.kind='reward' and x.recipient=me) or (x.kind='penalty' and x.giver=me) or boss) then
     update qh_private.entries set state='active',disputed=true,finish=null,changed=now() where id=eid;
   elsif op='request' and x.kind='reward' and x.recipient=me and x.state='active' then
     update qh_private.entries set requested=true,changed=now() where id=eid;
   elsif op='start' and x.state in ('active','review') then
     if (x.kind='reward' and me=x.recipient) or (x.kind='penalty' and me=x.giver) then
       update qh_private.entries set state=case when kind='reward' then 'redeemed' when duration>0 then 'running' else 'executed' end,
         changed=now(),finish=case when kind='penalty' and duration>0 then now()+make_interval(mins=>duration) end where id=eid;
     elsif x.state='active' and (not x.disputed or again) and ((x.kind='reward' and me=x.giver) or (x.kind='penalty' and me=x.recipient)) then
       update qh_private.entries set state='review',changed=now(),finish=now()+interval '14 days' where id=eid;
     elsif boss and me<>x.recipient and me<>x.giver then
       update qh_private.entries set state=case when kind='reward' then 'redeemed' else 'executed' end,changed=now() where id=eid;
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
revoke all on function public.qh_game(text,jsonb) from public,anon;
grant execute on function public.qh_game(text,jsonb) to authenticated;
