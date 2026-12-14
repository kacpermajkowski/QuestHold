-- A newly paired phone may publish its bundle after the Hold join push.
create function qh_private.wake_history_sources() returns trigger
language plpgsql security definer set search_path='' as $$
begin
  insert into qh_private.push_queue(device)
    select distinct d.device from qh_private.members mine
    join qh_private.members peer on peer.h=mine.h and peer.status='active'
    join qh_private.devices d on d.owner_id=peer.person and not d.revoked
    join qh_private.push_devices p on p.device=d.device
    where mine.person=new.owner_id and mine.status='active' and d.device<>new.device
    on conflict(device) do update set marked=now();
  return null;
end $$;
create trigger wake_history_sources after update of chat_bundle on qh_private.devices
  for each row when (old.chat_bundle is null and new.chat_bundle is not null)
  execute function qh_private.wake_history_sources();

create function public.qh_history(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare dev uuid:=auth.uid(); me uuid; g uuid:=(args->>'h')::uuid; boss uuid; epoch uuid;
        batch jsonb; item jsonb; recipients uuid[]:='{}';
begin
  select owner_id into strict me from qh_private.devices where device=dev and not revoked for share;
  select keeper,key_epoch into strict boss,epoch from qh_private.holds where id=g for update;
  if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  if epoch is distinct from (args->>'epoch')::uuid then raise exception 'audience changed'; end if;
  if op='pending' then
    -- A device can forward only the keys it already possesses and can still use.
    with targets as materialized (
      select d.device,d.owner_id,array(select id from qh_private.stack(g,d.owner_id)) roles
      from qh_private.devices d join qh_private.members p on p.person=d.owner_id and p.h=g and p.status='active'
      where not d.revoked and d.chat_bundle is not null and d.device<>dev
    ), work as (
      select m.id,m.sent,m.audience as role,m.body,m.signature,m.source,s.public_key as key,
        e.packet,e.origin,o.public_key as "originKey",missing.ids as targets
      from qh_private.messages m
      join qh_private.envelopes e on e.msg=m.id and e.recipient=dev
      join qh_private.devices s on s.device=m.source
      join qh_private.devices o on o.device=e.origin
      cross join lateral (select array(select t.device from targets t
        where (m.audience is null or t.owner_id=boss or m.audience=any(t.roles))
          and not exists(select from qh_private.envelopes z where z.msg=m.id and z.recipient=t.device)
        order by t.device limit 32) ids) missing
      where m.h=g and qh_private.can_read(g,me,m.audience) and cardinality(missing.ids)>0
        and (args->>'after' is null or (m.sent,m.id)>((args->>'after')::timestamptz,(args->>'afterId')::uuid))
      order by m.sent,m.id limit 12
    )
    select jsonb_agg(to_jsonb(w) order by w.sent,w.id) into batch from work w;
    return jsonb_build_object('items',coalesce(batch,'[]'));
  elsif op='share' then
    if jsonb_array_length(args->'items')>12 then raise exception 'batch too large'; end if;
    for item in select value from jsonb_array_elements(args->'items') loop
      -- Reuse the same signature, source envelope and current recipient checks as foreground sharing.
      select recipients||coalesce(array_agg(k::uuid),'{}'::uuid[]) into recipients
        from jsonb_object_keys(item->'packets') k where not exists(
          select from qh_private.envelopes where msg=(item->>'id')::uuid and recipient=k::uuid);
      perform public.qh_chat('share',item||jsonb_build_object('h',g));
    end loop;
    insert into qh_private.push_queue(device)
      select device from qh_private.push_devices where device=any(recipients)
      on conflict(device) do update set marked=now();
    return '{}';
  end if;
  raise exception 'invalid action';
end $$;
revoke all on function public.qh_history(text,jsonb) from public,anon;
grant execute on function public.qh_history(text,jsonb) to authenticated;
