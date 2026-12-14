-- Compare the revision captured when the form opened under the existing row lock.
-- Older clients submit no base revision. Packet sharing updates only payload.
create function qh_private.check_entry_revision() returns trigger
language plpgsql set search_path='' as $$
begin
 if new.payload ? 'baseSignature' then
   if new.payload->>'baseSignature' is distinct from old.payload->>'signature' then
     raise exception 'quest changed';
   end if;
   new.payload:=new.payload-'baseSignature';
 end if;
 return new;
end $$;

create trigger entry_revision before update of config on qh_private.entries
 for each row when (new.kind='quest') execute function qh_private.check_entry_revision();
