-- Refresh cached visibility and local alarms on every affected device,
-- including the former member whose row no longer matches an active-member join.
create function qh_private.access_sync() returns trigger
language plpgsql security definer set search_path='' as $$
declare group_id uuid; former uuid;
begin
 case tg_table_name
 when 'members' then
   group_id:=coalesce(new.h,old.h);
   if old.status='active' then former:=old.person; end if;
 when 'holds' then group_id:=new.id;
 when 'exceptions' then
   select h into group_id from qh_private.roles where id=coalesce(new.role_id,old.role_id);
   -- A deleted role has its own trigger.
   if group_id is null then return null; end if;
 end case;
 insert into qh_private.push_queue(device)
 select d.device from qh_private.devices d join qh_private.push_devices p using(device)
 where not d.revoked and (d.owner_id=former or exists(
   select from qh_private.members m where m.h=group_id and m.status='active' and m.person=d.owner_id))
 order by d.device
 on conflict(device) do update set marked=clock_timestamp();
 return null;
end $$;

create trigger sync_members after insert or update of status or delete on qh_private.members
 for each row execute function qh_private.access_sync();
create trigger sync_keeper after update of keeper on qh_private.holds
 for each row execute function qh_private.access_sync();
create trigger sync_assignments after insert or delete on qh_private.exceptions
 for each row execute function qh_private.access_sync();
create trigger sync_roles after insert or update or delete on qh_private.roles
 for each row execute function qh_private.queue_push();
create trigger sync_chat_changes after update of body,pinned or delete on qh_private.messages
 for each row execute function qh_private.queue_push();
create trigger sync_claims after update of requested,volunteers on qh_private.entries
 for each row execute function qh_private.queue_push();
