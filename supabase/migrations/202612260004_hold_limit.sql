-- A Hold has at most 32 seats. The Keeper still chooses the number, from 8 up.
-- qh_hold locks the Hold before it counts active members, so every way of joining obeys the capacity, also at the same time.
do $$
declare crowded int;
begin
  -- Nobody can join between the check and the new limit.
  lock table qh_private.holds in access exclusive mode;
  select count(*) into crowded from (select from qh_private.members where status='active' group by h having count(*)>32) x;
  if crowded>0 then
    raise exception 'Holds with more than 32 active members: %. Nothing was changed and nobody was removed.',crowded;
  end if;
  alter table qh_private.holds drop constraint holds_capacity_check;
  update qh_private.holds set capacity=32 where capacity>32;
  alter table qh_private.holds add constraint holds_capacity_check check(capacity between 8 and 32);
end $$;

-- Refuses with a code the app can explain. The constraint alone would give a technical message.
create function qh_private.check_capacity() returns trigger language plpgsql set search_path='' as $$
begin
  if new.capacity is null or new.capacity not between 8 and 32 then raise exception 'capacity'; end if;
  return new;
end $$;
create trigger check_capacity before insert or update of capacity on qh_private.holds
  for each row execute function qh_private.check_capacity();
