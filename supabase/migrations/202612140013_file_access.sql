-- Only opaque file IDs are routed in the clear. Names, file keys and contents
-- stay inside the encrypted parent. Check live visibility on every read.
alter table qh_private.messages add column file_id uuid;
alter table qh_private.entries add column file_ids uuid[] not null default '{}';
create index chat_file on qh_private.messages(h,file_id) where file_id is not null;
create index quest_files on qh_private.entries using gin(file_ids) where kind='quest';

create function qh_private.uploaded_by(g uuid,fid uuid,actor uuid) returns boolean
language sql stable set search_path='' as $$
  select coalesce(bool_and(u.owner_id=actor),false) from (
    select owner_id from qh_private.media where h=g and id=fid
    union all select owner_id from qh_private.blobs where h=g and id=fid
  ) u
$$;

create function qh_private.file_visible(g uuid,fid uuid,actor uuid) returns boolean
language sql stable set search_path='' as $$
  select exists(select from qh_private.messages m where m.h=g and m.file_id=fid
       and qh_private.can_read(g,actor,m.audience))
    or exists(select from qh_private.entries e where e.h=g and e.kind='quest'
       and e.file_ids @> array[fid] and qh_private.visible(e,actor))
$$;

-- Keep the existing RPCs' checks for authors, devices, role changes and recovery.
-- Their implementations are no longer callable through PostgREST.
alter function public.qh_chat(text,jsonb) set schema qh_private;
alter function public.qh_blob(text,jsonb) set schema qh_private;
alter function public.qh_media(text,jsonb) set schema qh_private;
revoke all on function qh_private.qh_chat(text,jsonb),qh_private.qh_blob(text,jsonb),
  qh_private.qh_media(text,jsonb) from public,anon,authenticated;

create function public.qh_chat(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb; fid uuid; g uuid; me uuid;
begin
  answer:=qh_private.qh_chat(op,args);
  if op in ('send','edit') then
    g:=(args->>'h')::uuid;
    fid:=(args->>'fileId')::uuid;
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    if fid is not null and not qh_private.uploaded_by(g,fid,me) then raise exception 'attachment owner'; end if;
    update qh_private.messages set file_id=fid where id=(args->>'id')::uuid and h=g and author=me
      and file_id is distinct from fid;
  end if;
  return answer;
end $$;

-- The game RPC authenticates the payload source and requires ref=id for
-- user writes. Only the server creates recurrences with a different ref.
create function qh_private.route_quest_files() returns trigger
language plpgsql set search_path='' as $$
declare fid uuid; actor uuid; inherited uuid[]:='{}';
begin
  if new.kind<>'quest' then return new; end if;
  if tg_op='UPDATE' then inherited:=old.file_ids; end if;
  if tg_op='INSERT' and new.payload->>'ref'<>new.id::text then
    select e.file_ids into new.file_ids from qh_private.entries e where e.h=new.h and e.kind='quest'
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
create trigger route_quest_files before insert or update of config on qh_private.entries
  for each row execute function qh_private.route_quest_files();

-- Existing clients put file IDs inside ciphertext only. The original uploader
-- can supply them after opening the exact, still-visible version on a new client.
create function public.qh_files(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare g uuid:=(args->>'h')::uuid; me uuid; ref jsonb; fid uuid; parent uuid;
begin
  select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
  if not qh_private.can_read(g,me,null) then raise exception 'membership'; end if;
  if op is distinct from 'legacy' then raise exception 'invalid action'; end if;
  for ref in select value from jsonb_array_elements(args->'links') loop
    fid:=(ref->>'file')::uuid;
    parent:=(ref->>'parent')::uuid;
    if not qh_private.uploaded_by(g,fid,me) then continue; end if;
    if ref->>'kind'='chat' then
      update qh_private.messages m set file_id=fid where m.id=parent and m.h=g and m.author=me
        and m.signature=ref->>'signature' and m.file_id is null and qh_private.can_read(g,me,m.audience);
    elsif ref->>'kind'='quest' then
      update qh_private.entries e set file_ids=array_append(file_ids,fid)
        where e.id=parent and e.h=g and e.kind='quest' and e.payload->>'signature'=ref->>'signature'
          and not (e.payload ? 'fileIds') and not (fid=any(e.file_ids)) and qh_private.visible(e,me)
          and exists(select from qh_private.devices d where d.device=(e.payload->>'source')::uuid and d.owner_id=me);
    end if;
  end loop;
  return '{}';
end $$;

create function qh_private.require_file_access(args jsonb) returns void
language plpgsql set search_path='' as $$
declare actor uuid; g uuid:=(args->>'h')::uuid; fid uuid:=(args->>'id')::uuid;
begin
  select owner_id into strict actor from qh_private.devices where device=auth.uid() and not revoked for share;
  if not qh_private.file_visible(g,fid,actor) then raise exception 'attachment unavailable'; end if;
end $$;

create function public.qh_media(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
begin
  if op in ('get','request') then perform qh_private.require_file_access(args); end if;
  return qh_private.qh_media(op,args);
end $$;

create function public.qh_blob(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
begin
  if op='get' then perform qh_private.require_file_access(args); end if;
  return qh_private.qh_blob(op,args);
end $$;

revoke all on function public.qh_media(text,jsonb),public.qh_blob(text,jsonb),
  public.qh_chat(text,jsonb),public.qh_files(text,jsonb) from public,anon;
grant execute on function public.qh_media(text,jsonb),public.qh_blob(text,jsonb),
  public.qh_chat(text,jsonb),public.qh_files(text,jsonb) to authenticated;
