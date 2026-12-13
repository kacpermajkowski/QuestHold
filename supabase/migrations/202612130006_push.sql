-- Validate alarm capabilities even if a modified client omits the UI flags.
create function qh_private.validate_alerts() returns trigger language plpgsql set search_path='' as $$
declare who uuid; alarm jsonb; typ text;
begin
 if new.kind<>'quest' or not(new.config ? 'alarms') then return new; end if;
 if tg_op='INSERT' and new.payload->>'ref'<>new.id::text then return new; end if;
 if tg_op='UPDATE' and old.payload->>'signature'=new.payload->>'signature' then return new; end if;
 select owner_id into strict who from qh_private.devices where device=auth.uid() and not revoked;
 for alarm in select * from jsonb_array_elements(new.config->'alarms') loop
   typ:=alarm->>'type';
   if typ is null or typ not in ('before','cycle','lasting') or
     (typ='before' and new.deadline is null) or (typ<>'lasting' and coalesce((alarm->>'min')::int,0)<1)
      or qh_private.access_level(new.h,who,case when typ='lasting' then 'lasting' else 'notify' end)<0
      or (alarm->>'loop'='true' and (typ<>'lasting' or qh_private.access_level(new.h,who,'loop')<0))
      or (alarm->>'sound'='custom' and qh_private.access_level(new.h,who,'sound')<0)
      or (alarm->>'only'='true' and new.recipient is null) then raise exception 'alarm'; end if;
 end loop;
 return new;
end $$;
create trigger check_alerts before insert or update of config on qh_private.entries for each row execute function qh_private.validate_alerts();

create table qh_private.push_devices(device uuid primary key references qh_private.devices on delete cascade, token text unique);
create table qh_private.push_queue(device uuid primary key references qh_private.push_devices on delete cascade, marked timestamptz not null default now());
create function public.qh_register_push(token text) returns void language plpgsql security definer set search_path='' as $$
begin
 if not exists(select from qh_private.devices where device=auth.uid() and not revoked) or length(token)>4096 then raise exception 'device'; end if;
 insert into qh_private.push_devices values(auth.uid(),token) on conflict(device) do update set token=excluded.token;
end $$;
revoke all on function public.qh_register_push(text) from public,anon;
grant execute on function public.qh_register_push(text) to authenticated;
create function qh_private.queue_push() returns trigger language plpgsql security definer set search_path='' as $$
declare g uuid;
begin
 g:=case when tg_op='DELETE' then old.h else new.h end;
 insert into qh_private.push_queue(device)
 select d.device from qh_private.push_devices p join qh_private.devices d on d.device=p.device
 join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
 where not d.revoked and d.device is distinct from auth.uid()
 on conflict(device) do update set marked=now();
 return null;
end $$;
create trigger push_entries after insert or update of state,config,giver,recipient,deadline or delete on qh_private.entries for each row execute function qh_private.queue_push();
create trigger push_chat after insert on qh_private.messages for each row execute function qh_private.queue_push();
create function public.qh_dispatch(ack jsonb default '[]') returns jsonb language plpgsql security definer set search_path='' as $$
declare batch jsonb; g uuid;
begin
 delete from qh_private.push_queue q using jsonb_to_recordset(ack) a(device uuid,marked timestamptz) where q.device=a.device and q.marked=a.marked;
 for g in select distinct h from qh_private.entries where state in ('active','review','running') and
  (deadline<=now() or finish<=now() or config ? 'unit') loop
   perform 1 from qh_private.holds where id=g for update;
   perform qh_private.tick(g);
 end loop;
 select jsonb_agg(to_jsonb(b)) into batch from (select d.device,p.token,q.marked from qh_private.push_queue q
   join qh_private.devices d using(device) join qh_private.push_devices p using(device)
   where not d.revoked order by q.marked limit 50) b;
 return coalesce(batch,'[]');
end $$;
revoke all on function public.qh_dispatch(jsonb) from public,anon,authenticated;
grant execute on function public.qh_dispatch(jsonb) to service_role;
