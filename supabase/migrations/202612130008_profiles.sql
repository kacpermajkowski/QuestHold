create table qh_private.profiles(
 owner_id uuid primary key, revision uuid not null, envelope text not null check(length(envelope) between 40 and 1500000)
);
alter table qh_private.profiles enable row level security;

create function public.qh_profile(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 me uuid; value qh_private.profiles;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
 if op='put' then
   insert into qh_private.profiles values(me,gen_random_uuid(),args->>'envelope')
     on conflict(owner_id) do update set revision=excluded.revision,envelope=excluded.envelope;
 elsif op='init' then
   insert into qh_private.profiles values(me,gen_random_uuid(),args->>'envelope') on conflict do nothing;
 elsif op is distinct from 'get' then raise exception 'profile operation'; end if;
 select * into value from qh_private.profiles where owner_id=me;
 return jsonb_build_object('rev',value.revision,'envelope',case when value.revision::text is distinct from args->>'rev' then value.envelope end);
end $$;

create function public.qh_board(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare response jsonb; counts jsonb;
begin
 response:=public.qh_hold(op,args);
 select jsonb_object_agg(c.person,c.n) into counts from (
   select d.owner_id as person,count(*) as n from qh_private.devices d
   where not d.revoked and d.owner_id in (
      select (member->>'person')::uuid from jsonb_array_elements(response->'holds') h,
         jsonb_array_elements(h->'members') member where member->>'status'='active')
   group by d.owner_id
 ) c;
 return response||jsonb_build_object('deviceCounts',coalesce(counts,'{}'::jsonb));
end $$;
revoke all on function public.qh_profile(text,jsonb),public.qh_board(text,jsonb) from public,anon;
grant execute on function public.qh_profile(text,jsonb),public.qh_board(text,jsonb) to authenticated;
