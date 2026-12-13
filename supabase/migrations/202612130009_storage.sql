-- Local PGlite has no Storage schema. An installed Storage service uses a private bucket.
do $bucket$
begin
 if to_regclass('storage.buckets') is not null then
   insert into storage.buckets(id,name,public,file_size_limit)
      values('questhold-private','questhold-private',false,8388636)
      on conflict(id) do nothing;
   if exists(select from storage.buckets where id='questhold-private' and public)
     then raise exception 'QuestHold requires a private bucket'; end if;
 end if;
end $bucket$;

create table qh_private.media(
 id uuid primary key,h uuid not null references qh_private.holds on delete cascade,owner_id uuid not null,
 saved timestamptz not null default now(), wanted boolean not null default false, missing boolean not null default false
);
alter table qh_private.media enable row level security;

create function public.qh_media(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid:=(args->>'h')::uuid; fid uuid:=(args->>'id')::uuid;
 item qh_private.media; todo jsonb;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
 if not qh_private.can_read(g,me,null) then raise exception 'membership'; end if;
 if op='put' then
   if qh_private.access_level(g,me,'attach')<0 then raise exception 'permission'; end if;
   insert into qh_private.media(id,h,owner_id) values(fid,g,me);
 elsif op='requests' then
   select jsonb_agg(id) into todo from qh_private.media where h=g and owner_id=me and wanted;
   return jsonb_build_object('ids',todo);
 else
   select * into strict item from qh_private.media where id=fid and h=g;
   if op='get' then return jsonb_build_object('missing',item.missing);
   elsif op='request' then update qh_private.media set wanted=true where id=fid;
   elsif op='restore' and item.owner_id=me and item.wanted then
     update qh_private.media set wanted=false,missing=false,saved=now() where id=fid;
   elsif op='missing' and item.owner_id=me and item.wanted then
     update qh_private.media set missing=true where id=fid;
   else raise exception 'invalid action'; end if;
 end if;
 return '{}'::jsonb;
end $$;
revoke all on function public.qh_media(text,jsonb) from public,anon;
grant execute on function public.qh_media(text,jsonb) to authenticated;

-- Clear orphaned and expired objects using the Storage API in the scheduled function.
create function public.qh_expired_objects() returns jsonb language plpgsql security definer set search_path='' as $$
declare names jsonb;
begin
 if to_regclass('storage.objects') is null then return '[]'; end if;
 select jsonb_agg(d.name) into names from (
    select o.name from storage.objects o where o.bucket_id='questhold-private'
      and o.created_at<now()-interval '30 days' order by o.created_at limit 100
 ) d;
 return coalesce(names,'[]');
end $$;
revoke all on function public.qh_expired_objects() from public,anon,authenticated;
grant execute on function public.qh_expired_objects() to service_role;
