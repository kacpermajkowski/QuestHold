-- The relay sees routing, receipts and timestamps. Bodies and key envelopes are opaque.
alter table qh_private.devices add column chat_bundle text check(length(chat_bundle)<=8192);
create table qh_private.messages(
 id uuid primary key, h uuid not null references qh_private.holds on delete cascade,
 author uuid not null, source uuid not null references qh_private.devices,
 audience uuid, body text not null check(length(body) between 32 and 32000),
 signature text not null check(length(signature) between 32 and 128),
 sent timestamptz not null default clock_timestamp(), edited timestamptz, pinned boolean not null default false
);
create index messages_timeline on qh_private.messages(h,sent desc);
create table qh_private.envelopes(
 msg uuid references qh_private.messages on delete cascade, recipient uuid references qh_private.devices on delete cascade,
 origin uuid not null references qh_private.devices, packet text not null check(length(packet) between 32 and 12000),
 primary key(msg,recipient)
);
create table qh_private.receipts(
 msg uuid references qh_private.messages on delete cascade, viewer uuid, seen boolean not null default false,
 keeper_read boolean not null default false, reaction text check(reaction in ('👍','❤️','😂','🎉','😮','😢')),
 primary key(msg,viewer)
);
alter table qh_private.messages enable row level security;
alter table qh_private.envelopes enable row level security;
alter table qh_private.receipts enable row level security;

create function qh_private.can_read(g uuid,person_id uuid,scope_id uuid) returns boolean
language sql stable set search_path='' as $$
 select exists(select from qh_private.members m join qh_private.holds t on t.id=m.h
 where m.h=g and m.person=person_id and m.status='active' and
 (scope_id is null or t.keeper=person_id or exists(select from qh_private.stack(g,person_id) where id=scope_id)))
$$;

create function public.qh_chat(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
 dev uuid:=auth.uid(); me uuid; g uuid:=(args->>'h')::uuid; mid uuid:=(args->>'id')::uuid;
 scope_id uuid:=(args->>'role')::uuid; boss uuid; item qh_private.messages; entry record;
 data jsonb; devices jsonb; can_send boolean; ident text; n int;
begin
 select owner_id, public_key into strict me,ident from qh_private.devices where device=dev and not revoked for share;
 if op='publish' then
   if (args->>'bundle')::jsonb->>'identity' is distinct from ident or
      (args->>'bundle')::jsonb->>'device' is distinct from dev::text then raise exception 'key mismatch'; end if;
   update qh_private.devices set chat_bundle=args->>'bundle' where device=dev and chat_bundle is null;
   if not exists(select from qh_private.devices where device=dev and chat_bundle=args->>'bundle') then raise exception 'key changed'; end if;
   return '{}'::jsonb;
 end if;
 select keeper into strict boss from qh_private.holds where id=g for update;
 if not qh_private.can_read(g,me,null) then raise exception 'membership'; end if;
 can_send:=qh_private.access_level(g,me,'send')>=0;
 if op in ('delete','pin','react','share','edit') then
   select * into strict item from qh_private.messages where id=mid and h=g;
   scope_id:=item.audience;
   if not qh_private.can_read(g,me,scope_id) then raise exception 'audience'; end if;
 end if;
 if op='send' or op='edit' then
   if not can_send then raise exception 'read only'; end if;
   if scope_id is not null and (qh_private.access_level(g,me,'sendRole')<0 or not exists(
     select from qh_private.roles r where r.id=scope_id and r.h=g and
     (r.outside or qh_private.can_read(g,me,scope_id)))) then raise exception 'role'; end if;
   if op='send' then
     insert into qh_private.messages(id,h,author,source,audience,body,signature)
       values(mid,g,me,dev,scope_id,args->>'body',args->>'signature');
   else
     if item.author<>me or qh_private.access_level(g,me,'editMessage')<0 then raise exception 'edit'; end if;
     update qh_private.messages set body=args->>'body',signature=args->>'signature',source=dev,edited=now() where id=mid;
     delete from qh_private.envelopes where msg=mid;
     delete from qh_private.receipts where msg=mid;
   end if;
 elsif op='delete' then
   if qh_private.access_level(g,me,case when item.author=me then 'removeMessage' else 'moderate' end)<0 then raise exception 'delete'; end if;
   delete from qh_private.messages where id=mid;
 elsif op='pin' and qh_private.access_level(g,me,'pin')>=0 then
   update qh_private.messages set pinned=not pinned where id=mid;
 elsif op='react' and can_send and qh_private.access_level(g,me,'react')>=0 then
   update qh_private.receipts set reaction=nullif(args->>'emoji','') where msg=mid and viewer=me and seen;
 elsif op='share' then
   if item.signature is distinct from args->>'signature' or not exists(select from qh_private.envelopes where msg=mid and recipient=dev)
      then raise exception 'stale'; end if;
 elsif op='receipts' then
   insert into qh_private.receipts(msg,viewer,seen,keeper_read)
    select m.id,me,r.value='read',me=boss and r.value='read' from jsonb_each_text(args->'states') r
    join qh_private.messages m on m.id=r.key::uuid and m.h=g
    join qh_private.envelopes e on e.msg=m.id and e.recipient=dev
    where qh_private.can_read(g,me,m.audience)
    on conflict(msg,viewer) do update set seen=qh_private.receipts.seen or excluded.seen,
       keeper_read=qh_private.receipts.keeper_read or excluded.keeper_read;
 elsif op is distinct from 'list' then raise exception 'denied';
 end if;
 if op in ('send','share','edit') then
   for entry in select * from jsonb_each_text(args->'packets') loop
     if not exists(select from qh_private.devices d where device=entry.key::uuid and not revoked
       and chat_bundle is not null and qh_private.can_read(g,owner_id,scope_id)) then raise exception 'invalid recipient'; end if;
     insert into qh_private.envelopes values(mid,entry.key::uuid,dev,entry.value) on conflict do nothing;
   end loop;
   if op<>'share' and not exists(select from qh_private.envelopes where msg=mid) then raise exception 'no recipient'; end if;
 end if;
 if op<>'list' then return '{}'::jsonb; end if;
 n:=least(500,greatest(1,coalesce((args->>'limit')::int,60)));
 select jsonb_agg(jsonb_build_object('id',d.device,'owner',d.owner_id,'bundle',d.chat_bundle,'key',d.public_key,
   'roles',(select jsonb_agg(id) from qh_private.stack(g,d.owner_id)))) into devices from qh_private.devices d
   join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
   where not d.revoked and d.chat_bundle is not null;
 select jsonb_agg(jsonb_build_object('id',m.id,'role',m.audience,'sent',m.sent,'access',m.allowed) ||
   case when m.allowed then jsonb_build_object(
    'author',m.author,'name',u.nickname,'source',m.source,'key',s.public_key,'signature',m.signature,'body',m.body,
    'edited',m.edited is not null,'pin',m.pinned,'packet',e.packet,'origin',e.origin,'originKey',o.public_key,
    'covered',(select jsonb_agg(recipient) from qh_private.envelopes where msg=m.id),
    'receipts',(select jsonb_agg(jsonb_build_object('id',v.viewer,'name',p.nickname,'seen',v.seen,'keeper',v.keeper_read,'emoji',v.reaction))
      from qh_private.receipts v join qh_private.members p on p.h=g and p.person=v.viewer where v.msg=m.id)
   ) else '{}'::jsonb end order by m.sent desc) into data
 from (select *,qh_private.can_read(g,me,audience) allowed from qh_private.messages where h=g order by sent desc limit n) m
 join qh_private.members u on u.h=g and u.person=m.author
 join qh_private.devices s on s.device=m.source
 left join qh_private.envelopes e on e.msg=m.id and e.recipient=dev
 left join qh_private.devices o on o.device=e.origin;
 return jsonb_build_object('devices',coalesce(devices,'[]'::jsonb),'items',coalesce(data,'[]'::jsonb),'keeper',boss);
end $$;
revoke all on function public.qh_chat(text,jsonb) from public,anon;
grant execute on function public.qh_chat(text,jsonb) to authenticated;
