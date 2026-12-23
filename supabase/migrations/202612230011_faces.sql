-- Profile pictures for the people someone shares a Hold with. The server stores only ciphertext:
-- one picture per person, and a packet with its key for each device that may open it.
create table qh_private.faces(
  person uuid primary key,
  id uuid not null,
  source uuid not null references qh_private.devices on delete cascade,
  body text not null check(length(body)<=40000),
  signature text not null check(length(signature)<=200)
);
create table qh_private.face_packets(
  person uuid not null references qh_private.faces on delete cascade,
  device uuid not null references qh_private.devices on delete cascade,
  origin uuid not null references qh_private.devices on delete cascade,
  packet text not null check(length(packet)<=16384),
  primary key(person,device)
);
create index face_packets_device on qh_private.face_packets(device);
alter table qh_private.faces enable row level security;
alter table qh_private.face_packets enable row level security;

-- Members of the same Hold see each other. A person who waits is seen by those who can review requests.
create function qh_private.face_viewers(whose uuid) returns setof uuid
language sql stable set search_path='' as $$
  select whose
  union
  select v.person from qh_private.members m join qh_private.members v on v.h=m.h and v.status='active'
    where m.person=whose and (m.status='active'
      or (m.status='pending' and qh_private.access_level(v.h,v.person,'review')>=0))
$$;

create function qh_private.face_store(whose uuid,packets jsonb) returns void
language plpgsql set search_path='' as $$
begin
  if packets is null or jsonb_typeof(packets)<>'object' then raise exception 'invalid action'; end if;
  -- Someone may have left since the device asked who can see the picture. Skip their devices.
  insert into qh_private.face_packets(person,device,origin,packet)
    select whose,d.device,auth.uid(),p.value from jsonb_each_text(packets) p
    join qh_private.devices d on d.device=p.key::uuid and not d.revoked and d.chat_bundle is not null
    where d.owner_id in (select qh_private.face_viewers(whose))
    on conflict(person,device) do nothing;
end $$;

create function public.qh_faces(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare me uuid; answer jsonb;
begin
  select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
  if op='get' then
    if jsonb_array_length(args->'people')>50 then raise exception 'size'; end if;
    select jsonb_agg(jsonb_build_object('person',f.person,'id',f.id,'source',f.source,'key',s.public_key,'body',f.body,
        'signature',f.signature,'packet',p.packet,'origin',p.origin,'originKey',o.public_key)) into answer
      from qh_private.faces f join qh_private.face_packets p on p.person=f.person and p.device=auth.uid()
      join qh_private.devices s on s.device=f.source join qh_private.devices o on o.device=p.origin
      where f.person in (select value::uuid from jsonb_array_elements_text(args->'people'))
        and me in (select qh_private.face_viewers(f.person));
    return jsonb_build_object('items',coalesce(answer,'[]'::jsonb));
  elsif op='targets' then
    -- With 'all' for a new picture, otherwise only devices that still wait for the key.
    select jsonb_agg(jsonb_build_object('id',d.device,'bundle',d.chat_bundle,'key',d.public_key)) into answer
      from qh_private.devices d where d.owner_id in (select qh_private.face_viewers(me))
        and not d.revoked and d.chat_bundle is not null and (args ? 'all'
          or not exists(select from qh_private.face_packets p where p.person=me and p.device=d.device));
    return jsonb_build_object('devices',coalesce(answer,'[]'::jsonb));
  elsif op='put' then
    delete from qh_private.faces where person=me;
    insert into qh_private.faces values(me,(args->>'id')::uuid,auth.uid(),args->>'body',args->>'signature');
    perform qh_private.face_store(me,args->'packets');
  elsif op='share' then
    perform from qh_private.faces where person=me and id=(args->>'id')::uuid for update;
    if not found then raise exception 'changed'; end if;
    perform qh_private.face_store(me,args->'packets');
  elsif op='clear' then
    delete from qh_private.faces where person=me;
  else raise exception 'invalid action'; end if;
  return '{}'::jsonb;
end $$;
revoke all on function public.qh_faces(text,jsonb) from public,anon;
grant execute on function public.qh_faces(text,jsonb) to authenticated;

-- 'faces' names the current picture of each person this device can open, 'faceWaiting' counts devices
-- that may see the caller's picture but have no key yet.
create or replace function public.qh_board(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb; me uuid; pictures jsonb; waiting int:=0;
begin
  answer:=qh_private.qh_board(op,args);
  if answer ? 'holds' then
    me:=(answer->>'me')::uuid;
    select jsonb_object_agg(f.person,f.id) into pictures from qh_private.face_packets p
      join qh_private.faces f on f.person=p.person
      where p.device=auth.uid() and me in (select qh_private.face_viewers(f.person));
    if exists(select from qh_private.faces where person=me) then
      select count(*) into waiting from qh_private.devices d
        where d.owner_id in (select qh_private.face_viewers(me)) and not d.revoked and d.chat_bundle is not null
          and not exists(select from qh_private.face_packets p where p.person=me and p.device=d.device);
    end if;
    answer:=answer||jsonb_build_object('faces',coalesce(pictures,'{}'::jsonb),'faceWaiting',waiting);
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

-- When the inviter can no longer give the requested role, only the Keeper decides. Before, others could decline.
create or replace function public.qh_hold(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare passed text; result jsonb; me uuid; g uuid:=(args->>'h')::uuid;
begin
  if op in ('approve','reject') then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    perform from qh_private.holds where id=g for update;
    if qh_private.access_level(g,me,'review')>=0 and exists(select from qh_private.members m
      join qh_private.holds t on t.id=m.h where m.h=g and m.person=(args->>'person')::uuid and m.status='pending'
        and t.keeper<>me and m.requested is not null and not qh_private.may_invite(g,m.sponsor,m.requested,false,true))
      then raise exception 'role sponsorship expired'; end if;
  end if;
  if op is distinct from 'reorder' or not args ? 'others' then return qh_private.qh_hold(op,args); end if;
  if jsonb_typeof(args->'others')<>'array' or jsonb_array_length(args->'others')=0 then raise exception 'invalid action'; end if;
  for passed in select value from jsonb_array_elements_text(args->'others') with ordinality order by ordinality loop
    result:=qh_private.qh_hold('reorder',(args-'others')||jsonb_build_object('other',passed));
    -- A role in between means that the order is no longer the one the person saw.
    if exists(select from qh_private.roles x join qh_private.roles a on a.h=x.h and a.id=(args->>'role')::uuid
      join qh_private.roles b on b.h=x.h and b.id=passed::uuid
      where x.priority>least(a.priority,b.priority) and x.priority<greatest(a.priority,b.priority)) then raise exception 'changed'; end if;
  end loop;
  return result;
end $$;

-- A link goes away as soon as its creator may no longer give what it offers. Before, it stayed and did not work.
create function qh_private.prune_invites(g uuid) returns void
language sql set search_path='' as $$
  delete from qh_private.invites i where i.h=g
    and not coalesce(qh_private.may_invite(g,i.creator,i.role_id,i.multiple,i.review),false)
$$;
create function qh_private.prune_after_access() returns trigger
language plpgsql security definer set search_path='' as $$
begin
  if tg_table_name='holds' then perform qh_private.prune_invites(new.id);
  elsif tg_table_name='roles' then perform qh_private.prune_invites(x.h) from (select distinct h from changed) x;
  else perform qh_private.prune_invites(x.h) from (select distinct r.h from changed c join qh_private.roles r on r.id=c.role_id) x;
  end if;
  return null;
end $$;
create trigger prune_keeper after update of keeper on qh_private.holds
  for each row execute function qh_private.prune_after_access();
create trigger prune_roles after update on qh_private.roles
  referencing new table as changed for each statement execute function qh_private.prune_after_access();
create trigger prune_deleted_roles after delete on qh_private.roles
  referencing old table as changed for each statement execute function qh_private.prune_after_access();
create trigger prune_assigned after insert on qh_private.exceptions
  referencing new table as changed for each statement execute function qh_private.prune_after_access();
create trigger prune_unassigned after delete on qh_private.exceptions
  referencing old table as changed for each statement execute function qh_private.prune_after_access();
select qh_private.prune_invites(id) from qh_private.holds;
