-- A queued change to something that no longer exists raised P0002, which reaches the app as HTTP 500. The app takes that
-- for a lost connection and repeats the change forever. Raise an ordinary refusal instead: the app drops the change and
-- says so. The refused command still rolls back completely, including its row in qh_private.operations.
alter function public.qh_sync(text,jsonb) rename to sync_command;
alter function public.sync_command(text,jsonb) set schema qh_private;
revoke all on function qh_private.sync_command(text,jsonb) from public,anon,authenticated;

create function public.qh_sync(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
begin
  return qh_private.sync_command(op,args);
exception when no_data_found or too_many_rows then
  raise exception 'query returned no rows';
end $$;
revoke all on function public.qh_sync(text,jsonb) from public,anon;
grant execute on function public.qh_sync(text,jsonb) to authenticated;
