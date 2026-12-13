-- A fresh epoch also distinguishes removal followed by rejoining with the same devices.
alter table qh_private.devices add column sender_keys boolean not null default false;
alter table qh_private.holds add column key_epoch uuid not null default gen_random_uuid();

create function qh_private.rotate_epoch() returns trigger language plpgsql set search_path='' as $$
declare group_id uuid;
begin
 case tg_table_name
 when 'holds' then
   new.key_epoch:=gen_random_uuid();
   return new;
 when 'devices' then
   update qh_private.holds set key_epoch=gen_random_uuid()
     where id in (select h from qh_private.members where person=new.owner_id and status='active');
   return null;
 when 'exceptions' then
   select h into group_id from qh_private.roles where id=coalesce(new.role_id,old.role_id);
 else group_id:=coalesce(new.h,old.h);
 end case;
 update qh_private.holds set key_epoch=gen_random_uuid() where id=group_id;
 return null;
end $$;

create trigger epoch_keeper before update of keeper on qh_private.holds
 for each row execute function qh_private.rotate_epoch();
create trigger epoch_members after insert or update of status or delete on qh_private.members
 for each row execute function qh_private.rotate_epoch();
create trigger epoch_roles after update of automatic or delete on qh_private.roles
 for each row execute function qh_private.rotate_epoch();
create trigger epoch_assignment after insert or delete on qh_private.exceptions
 for each row execute function qh_private.rotate_epoch();
create trigger epoch_devices after update of revoked,chat_bundle on qh_private.devices
 for each row execute function qh_private.rotate_epoch();

create or replace function public.qh_chat(op text,args jsonb default '{}') returns jsonb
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
   if args->>'senderKeys'='true' then
     update qh_private.devices set sender_keys=true where device=dev and not sender_keys;
   end if;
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
   if args ? 'epoch' and (args->>'epoch')::uuid is distinct from
      (select key_epoch from qh_private.holds where id=g) then raise exception 'audience changed'; end if;
   if not can_send then raise exception 'read only'; end if;
   if not qh_private.can_send_to(g,me,scope_id) then raise exception 'role'; end if;
   if op='edit' then
     if (args->>'role')::uuid is distinct from scope_id then raise exception 'audience changed'; end if;
   end if;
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
      and (not (args ? 'versions') or args->'versions'->>r.key=m.signature)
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
 select jsonb_agg(jsonb_build_object('id',d.device,'owner',d.owner_id,'bundle',d.chat_bundle,'key',d.public_key,'senderKeys',d.sender_keys,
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
   ) else '{}'::jsonb end order by m.sent desc,m.id desc) into data
 from (select *,qh_private.can_read(g,me,audience) allowed from qh_private.messages where h=g
   and (args->>'before' is null or (sent,id)<((args->>'before')::timestamptz,(args->>'beforeId')::uuid))
   order by sent desc,id desc limit n) m
 join qh_private.members u on u.h=g and u.person=m.author
 join qh_private.devices s on s.device=m.source
 left join qh_private.envelopes e on e.msg=m.id and e.recipient=dev
 left join qh_private.devices o on o.device=e.origin;
 return jsonb_build_object('devices',coalesce(devices,'[]'::jsonb),'items',coalesce(data,'[]'::jsonb),'keeper',boss,
   'epoch',(select key_epoch from qh_private.holds where id=g),
   'defaultRole',(select id from qh_private.roles where h=g and priority=0));
end $$;
