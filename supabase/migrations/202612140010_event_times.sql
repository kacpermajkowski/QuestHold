-- Retain the missed deadline even if the giver later reschedules an open quest.
alter table qh_private.entries add column overdue_at timestamptz;
update qh_private.entries set overdue_at=coalesce(deadline,changed) where kind='quest' and overdue;

create function qh_private.record_event_times() returns trigger
language plpgsql set search_path='' as $$
begin
 if new.kind='quest' and new.overdue and not old.overdue then
   new.overdue_at:=coalesce(new.deadline,now());
   if new.state='failed' then new.changed:=new.overdue_at; end if;
 elsif new.kind='penalty' and old.state='running' and new.state='running' and new.finish<=now() then
   -- Shortening below elapsed time ends execution in this transaction.
   new.state:='executed';
   new.finish:=now();
   new.changed:=new.finish;
 end if;
 return new;
end $$;

create trigger record_event_times before update of overdue,finish on qh_private.entries
 for each row execute function qh_private.record_event_times();
