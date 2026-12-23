-- Every API request carries the app's version code. PostgREST runs this check before the request itself.
-- A migration that breaks older versions redefines qh_private.minimum_app() with the first version code that works.
create or replace function qh_private.minimum_app() returns integer language sql immutable set search_path='' as $$ select 0 $$;

create or replace function public.qh_check_app() returns void
language plpgsql stable security definer set search_path='' as $$
declare sent text; needed integer:=qh_private.minimum_app();
begin
  -- Edge Functions use the service key and are deployed with the database.
  if current_setting('role',true)='service_role' then return; end if;
  sent:=nullif(current_setting('request.headers',true),'')::json->>'x-questhold-version';
  -- Versions before 0.8.40 send nothing and count as 0.
  if (case when sent ~ '^-?[0-9]{1,9}$' then sent::integer else 0 end)<needed then
    raise sqlstate 'PT426' using message='update required',detail=needed::text;
  end if;
end $$;
revoke all on function qh_private.minimum_app() from public;
revoke all on function public.qh_check_app() from public;
grant execute on function public.qh_check_app() to anon,authenticated,service_role;

do $$ begin
  if exists(select from pg_roles where rolname='authenticator') then
    alter role authenticator set pgrst.db_pre_request='public.qh_check_app';
  end if;
end $$;
notify pgrst,'reload config';
