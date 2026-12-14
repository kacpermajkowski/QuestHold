-- Preview never consumes a use. qh_hold('join') still rechecks availability under lock.
create or replace function public.qh_board(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare response jsonb; counts jsonb; requests jsonb; actor uuid;
begin
 if op='preview' then
   select owner_id into strict actor from qh_private.devices where device=auth.uid() and not revoked;
   select jsonb_build_object('title',h.title,'icon',h.icon,'role',r.title,
     'review',i.review,'expires',i.expires,'remaining',i.remaining,
     'full',(select count(*) from qh_private.members m where m.h=i.h and m.status='active')>=h.capacity)
     into response
   from qh_private.invites i join qh_private.holds h on h.id=i.h
   left join qh_private.roles r on r.id=i.role_id and r.h=h.id
   where i.code=args->>'code' and i.remaining<>0 and (i.expires is null or i.expires>now())
     and qh_private.may_invite(i.h,i.creator,i.role_id,i.multiple,i.review)
     and not exists(select from qh_private.members m where m.h=i.h and m.person=actor
                    and m.status in ('active','pending','banned'));
   return coalesce(response,'{}'::jsonb);
 end if;
 response:=public.qh_hold(op,args);
 select jsonb_object_agg(c.person,c.n) into counts from (
   select d.owner_id as person,count(*) as n from qh_private.devices d
   where not d.revoked and d.owner_id in (
      select (member->>'person')::uuid from jsonb_array_elements(response->'holds') h,
         jsonb_array_elements(h->'members') member where member->>'status'='active')
   group by d.owner_id
 ) c;
 select jsonb_agg(jsonb_build_object('title',h.title,'icon',h.icon,'role',r.title) order by h.title,h.id)
   into requests from qh_private.members m join qh_private.holds h on m.h=h.id
   left join qh_private.roles r on r.id=m.requested and r.h=h.id
   where m.person=(response->>'me')::uuid and m.status='pending';
 return response||jsonb_build_object('deviceCounts',coalesce(counts,'{}'::jsonb),
                                     'requests',coalesce(requests,'[]'::jsonb));
end $$;
revoke all on function public.qh_board(text,jsonb) from public,anon;
grant execute on function public.qh_board(text,jsonb) to authenticated;
