create table qh_private.blobs(
 id uuid primary key,h uuid not null references qh_private.holds on delete cascade, owner_id uuid not null,
 cipher text check(length(cipher) between 40 and 12000000), saved timestamptz not null default now(),wanted boolean not null default false,
 missing boolean not null default false
);
alter table qh_private.blobs enable row level security;
create function public.qh_blob(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 g uuid:=(args->>'h')::uuid; fid uuid:=(args->>'id')::uuid; me uuid; file qh_private.blobs; todo jsonb;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
 if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
 if op='put' then
   if qh_private.access_level(g,me,'attach')<0 then raise exception 'attachment denied'; end if;
   if args->>'cipher' is null then raise exception 'no data'; end if;
   insert into qh_private.blobs(id,h,owner_id,cipher) values(fid,g,me,args->>'cipher');
 elsif op='get' then
   select * into strict file from qh_private.blobs where id=fid and h=g;
   if file.cipher is null then update qh_private.blobs set wanted=true where id=fid; end if;
   return jsonb_build_object('cipher',file.cipher,'missing',file.missing);
 elsif op='requests' then
   update qh_private.blobs set cipher=null where h=g and saved<now()-interval '30 days' and cipher is not null;
   select jsonb_agg(id) into todo from qh_private.blobs where h=g and owner_id=me and wanted;
   return jsonb_build_object('ids',todo);
 elsif op='restore' then
   update qh_private.blobs set cipher=args->>'cipher',wanted=false,saved=now(),missing=false where h=g and owner_id=me and id=fid and wanted;
 elsif op='missing' then
   update qh_private.blobs set missing=true where h=g and owner_id=me and id=fid and wanted;
 else raise exception 'unknown request'; end if;
 return '{}'::jsonb;
end $$;
revoke all on function public.qh_blob(text,jsonb) from public,anon;
grant execute on function public.qh_blob(text,jsonb) to authenticated;
