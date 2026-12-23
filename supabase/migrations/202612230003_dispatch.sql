-- The scheduled push job must never make a person's action fail. It skips Holds and queue rows that are
-- in use. A skipped Hold settles with the action using it or on the next run. A skipped acknowledgment
-- only repeats a sync signal.
create or replace function qh_private.queue_push() returns trigger language plpgsql security definer set search_path='' as $$
declare g uuid;
begin
 g:=case when tg_op='DELETE' then old.h else new.h end;
 insert into qh_private.push_queue(device)
 select d.device from qh_private.push_devices p join qh_private.devices d on d.device=p.device
 join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
 where not d.revoked and d.device is distinct from auth.uid()
 order by d.device
 on conflict(device) do update set marked=now();
 return null;
end $$;

create or replace function public.qh_dispatch(ack jsonb default '[]') returns jsonb language plpgsql security definer
set search_path='' set lock_timeout='100ms' as $$
declare batch jsonb; g uuid;
begin
 for g in select distinct h from qh_private.entries where
  (state in ('active','review','running') and (deadline<=now() or finish<=now()))
  or (kind='quest' and not renewed and config ? 'unit') loop
   begin
     perform 1 from qh_private.holds where id=g for update skip locked;
     if found then perform qh_private.tick(g); end if;
   exception when lock_not_available or deadlock_detected then null;
   end;
 end loop;
 delete from qh_private.push_queue where device in (
   select q.device from qh_private.push_queue q
   join jsonb_to_recordset(ack) a(device uuid,marked timestamptz) on q.device=a.device and q.marked=a.marked
   for update of q skip locked);
 select jsonb_agg(to_jsonb(b)) into batch from (select d.device,p.token,q.marked from qh_private.push_queue q
   join qh_private.devices d using(device) join qh_private.push_devices p using(device)
   where not d.revoked order by q.marked limit 50) b;
 return coalesce(batch,'[]');
end $$;
