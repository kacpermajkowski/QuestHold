-- A device can only report on its own local copy.
alter table qh_private.media add column unavailable uuid[] not null default '{}';
alter table qh_private.blobs add column unavailable uuid[] not null default '{}';

create function qh_private.no_sender_copy(sender uuid, unavailable uuid[]) returns boolean
language sql stable set search_path='' as $$
 select not exists(select from qh_private.devices where owner_id=sender and not revoked
   and not (device=any(unavailable)))
$$;

create or replace function public.qh_media(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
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
   -- The edge function authorizes before uploading. Only Storage can confirm success.
   update qh_private.media m set wanted=false,missing=false,unavailable='{}',saved=o.created_at
     from storage.objects o where m.h=g and m.owner_id=me and m.wanted
       and o.bucket_id='questhold-private' and o.name=g::text||'/'||m.id::text;
   select jsonb_agg(id order by saved,id) into todo from qh_private.media
     where h=g and owner_id=me and wanted and not (auth.uid()=any(unavailable));
   return jsonb_build_object('ids',todo);
 else
   select * into strict item from qh_private.media where id=fid and h=g for update;
   if op='get' then
     return jsonb_build_object('missing',item.wanted and qh_private.no_sender_copy(item.owner_id,item.unavailable));
   elsif op='request' then
     if not item.wanted then
       update qh_private.media set wanted=true where id=fid;
       insert into qh_private.push_queue(device)
       select d.device from qh_private.devices d join qh_private.push_devices p using(device)
       where d.owner_id=item.owner_id and not d.revoked
       on conflict(device) do update set marked=now();
     end if;
   elsif op='restore' and item.owner_id=me and item.wanted then
     update qh_private.media set unavailable=array_remove(unavailable,auth.uid()),saved=now() where id=fid;
   elsif op='missing' and item.owner_id=me then
     update qh_private.media set unavailable=array_append(unavailable,auth.uid())
       where id=fid and wanted and not (auth.uid()=any(unavailable));
   else raise exception 'invalid action'; end if;
 end if;
 return '{}'::jsonb;
end $$;

create or replace function public.qh_blob(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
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
   return jsonb_build_object('cipher',file.cipher,'missing',file.cipher is null and qh_private.no_sender_copy(file.owner_id,file.unavailable));
 elsif op='requests' then
   update qh_private.blobs set cipher=null where h=g and saved<now()-interval '30 days' and cipher is not null;
   select jsonb_agg(id) into todo from qh_private.blobs where h=g and owner_id=me and wanted and not (auth.uid()=any(unavailable));
   return jsonb_build_object('ids',todo);
 elsif op='restore' then
   update qh_private.blobs set cipher=args->>'cipher',wanted=false,unavailable='{}',saved=now(),missing=false where h=g and owner_id=me and id=fid and wanted;
 elsif op='missing' then
   update qh_private.blobs set unavailable=array_append(unavailable,auth.uid())
     where h=g and owner_id=me and id=fid and wanted and not (auth.uid()=any(unavailable));
 else raise exception 'unknown request'; end if;
 return '{}'::jsonb;
end $$;
