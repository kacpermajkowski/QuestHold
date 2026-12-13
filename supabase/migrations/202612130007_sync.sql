create table qh_private.operations (
 device uuid not null references qh_private.devices on delete cascade, job uuid not null,
 created timestamptz not null default now(), primary key(device,job)
);
create table qh_private.typing (
 h uuid references qh_private.holds on delete cascade, person uuid, audience uuid,
 updated timestamptz, primary key(h,person)
);
create function public.qh_sync(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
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
   if rid is not null and (qh_private.access_level(g,me,'sendRole')<0 or not exists(select from qh_private.roles r
      where r.id=rid and r.h=g and (r.outside or qh_private.can_read(g,me,rid)))) then raise exception 'role'; end if;
   insert into qh_private.typing values(g,me,rid,clock_timestamp()) on conflict(h,person) do update set audience=excluded.audience,updated=excluded.updated;
   return '{}'::jsonb;
 elsif op='presence' then
   select jsonb_agg(m.nickname) into result from qh_private.typing t join qh_private.members m on m.h=g and m.person=t.person and m.status='active'
   where t.h=g and t.person<>me and t.updated>now()-interval '5 seconds' and qh_private.can_read(g,me,t.audience);
   return jsonb_build_object('names',result);
 end if;
 raise exception 'unknown operation';
end $$;
revoke all on function public.qh_sync(text,jsonb) from public,anon;
grant execute on function public.qh_sync(text,jsonb) to authenticated;
