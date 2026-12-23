-- Accept queued Hold administration. qh_hold rechecks access when the command arrives.
-- 'was' holds the values the person saw, so an older queued change never overwrites a newer one.
alter function public.qh_sync(text,jsonb) set schema qh_private;
revoke all on function qh_private.qh_sync(text,jsonb) from public,anon,authenticated;

create function public.qh_sync(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  me uuid; g uuid:=(args->>'h')::uuid; command text:=args->>'command'; payload jsonb:=args->'data';
  was jsonb:=args->'data'->'was'; now_is jsonb;
begin
  if op is distinct from 'commit' or args->>'kind' is distinct from 'hold' then return qh_private.qh_sync(op,args); end if;
  select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
  insert into qh_private.operations(device,job) values(auth.uid(),(args->>'job')::uuid) on conflict do nothing;
  if not found then return jsonb_build_object('replayed',true); end if;
  if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  if (payload->>'h')::uuid is distinct from g then raise exception 'wrong hold'; end if;
  if command is null or command not in ('settings','leave','kick','ban','unban','cancel','approve','reject',
    'rules','editRole','deleteRole','assign') then raise exception 'invalid action'; end if;
  perform 1 from qh_private.holds where id=g for update;
  if command='settings' then
    select to_jsonb(s) into now_is from (select title,icon,description,capacity,retry from qh_private.holds where id=g) s;
  elsif command='editRole' then
    select to_jsonb(s) into now_is from (select title,color,automatic,outside from qh_private.roles
      where h=g and id=(payload->>'role')::uuid) s;
  elsif command='rules' then
    select jsonb_build_object('value',case rules->>(payload->>'key') when 'true' then 'yes' when 'false' then 'no' else 'unset' end)
      into now_is from qh_private.roles where h=g and id=(payload->>'role')::uuid;
  end if;
  if was is not null and jsonb_typeof(was)='object' and now_is is distinct from was then raise exception 'changed'; end if;
  perform public.qh_hold(command,payload-'was');
  return '{}';
end $$;
revoke all on function public.qh_sync(text,jsonb) from public,anon;
grant execute on function public.qh_sync(text,jsonb) to authenticated;

-- Files of a deleted Hold can never be opened again, so remove them without waiting 30 days.
create or replace function public.qh_expired_objects() returns jsonb language plpgsql security definer set search_path='' as $$
declare names jsonb;
begin
 if to_regclass('storage.objects') is null then return '[]'; end if;
 select jsonb_agg(d.name) into names from (
    select o.name from storage.objects o where o.bucket_id='questhold-private'
      and (o.created_at<now()-interval '30 days'
        or not exists(select from qh_private.holds h where h.id::text=split_part(o.name,'/',1)))
      order by o.created_at limit 100
 ) d;
 return coalesce(names,'[]');
end $$;
