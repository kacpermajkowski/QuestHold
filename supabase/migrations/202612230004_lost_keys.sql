-- A device that cannot open its session packet discards it. Devices with access then see the message
-- as uncovered and share its key again. Only the caller's own packet goes, never the last one.
create or replace function public.qh_chat(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb; fid uuid; g uuid; me uuid;
begin
  if op='lost' then
    g:=(args->>'h')::uuid;
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    perform from qh_private.holds where id=g for update;
    delete from qh_private.envelopes e using qh_private.messages m
      where e.msg=m.id and m.id=(args->>'id')::uuid and m.h=g and m.signature=args->>'signature'
        and qh_private.can_read(g,me,m.audience) and e.recipient=auth.uid() and e.packet like 'qh2.%'
        and exists(select from qh_private.envelopes o where o.msg=m.id and o.recipient<>e.recipient);
    return '{}'::jsonb;
  end if;
  answer:=qh_private.qh_chat(op,args);
  if op in ('send','edit') then
    g:=(args->>'h')::uuid;
    fid:=(args->>'fileId')::uuid;
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    if fid is not null and not qh_private.uploaded_by(g,fid,me) then raise exception 'attachment owner'; end if;
    update qh_private.messages set file_id=fid where id=(args->>'id')::uuid and h=g and author=me
      and file_id is distinct from fid;
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;
