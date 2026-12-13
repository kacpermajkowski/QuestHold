create schema if not exists qh_private;
revoke all on schema qh_private from public, anon, authenticated;

create table qh_private.devices (
  device uuid primary key references auth.users(id) on delete cascade,
  owner_id uuid not null,
  label text not null check (length(label) between 1 and 80),
  public_key text not null unique,
  last_seen timestamptz not null default now(),
  revoked boolean not null default false
);
create index devices_owner on qh_private.devices(owner_id);
create table qh_private.links (
  target uuid primary key references auth.users(id) on delete cascade,
  ticket uuid unique not null default gen_random_uuid(),
  label text not null,
  bundle text not null check (length(bundle) between 100 and 6000),
  sender uuid references qh_private.devices(device) on delete cascade,
  envelope text check (length(envelope) <= 8192),
  expires timestamptz not null default now() + interval '5 minutes'
);
alter table qh_private.devices enable row level security;
alter table qh_private.links enable row level security;

create function public.qh_device(op text, args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  me uuid := auth.uid();
  owner uuid;
  link qh_private.links;
  result jsonb;
begin
  if me is null then raise exception 'Authentication required'; end if;
  perform 1 from auth.users where id=me for update;
  select owner_id into owner from qh_private.devices where device=me and not revoked for update;
  if exists(select from qh_private.devices where device=me and revoked) then
    raise exception 'Device revoked';
  end if;
  if op = 'register' and owner is null then
    owner := gen_random_uuid();
    insert into qh_private.devices(device,owner_id,label,public_key)
      values(me,owner,args->>'label',args->>'key');
    delete from qh_private.links where target=me;
  elsif op = 'start' and owner is null then
    delete from qh_private.links where expires <= now() or target=me;
    if ((args->>'bundle')::jsonb->>'device')::uuid is distinct from me then
      raise exception 'Device mismatch';
    end if;
    insert into qh_private.links(target,label,bundle)
      values(me,left(args->>'label',80),args->>'bundle') returning * into link;
    return jsonb_build_object('ticket',link.ticket);
  elsif op = 'poll' and owner is null then
    select * into strict link from qh_private.links where target=me and ticket=(args->>'ticket')::uuid and expires>now();
    if link.sender is not null and not exists(select from qh_private.devices where device=link.sender and not revoked)
      then raise exception 'Sender revoked'; end if;
    return jsonb_build_object('sender',link.sender,'envelope',link.envelope);
  elsif op = 'accept' and owner is null then
    select * into strict link from qh_private.links where target=me and ticket=(args->>'ticket')::uuid
      and expires>now() and envelope is not null for update;
    select owner_id into strict owner from qh_private.devices where device=link.sender and not revoked for update;
    insert into qh_private.devices(device,owner_id,label,public_key)
      values(me,owner,link.label,link.bundle::jsonb->>'identity');
    delete from qh_private.links where target=me;
  elsif owner is null then
    raise exception 'Device not linked';
  elsif op = 'inspect' then
    select * into strict link from qh_private.links where ticket=(args->>'ticket')::uuid and expires>now() and sender is null;
    return jsonb_build_object('bundle',link.bundle,'label',link.label);
  elsif op = 'grant' then
    update qh_private.links set sender=me,envelope=args->>'envelope'
      where ticket=(args->>'ticket')::uuid and expires>now() and sender is null and args->>'envelope' is not null;
    if not found then raise exception 'Invalid ticket'; end if;
  elsif op = 'revoke' then
    update qh_private.devices set revoked=true where device=(args->>'device')::uuid
      and device<>me and owner_id=owner and not revoked;
    if not found then raise exception 'Cannot revoke device'; end if;
  elsif op not in ('list','register','accept') or op is null then
    raise exception 'Unknown operation';
  end if;
  update qh_private.devices set last_seen=now() where device=me;
  select jsonb_agg(jsonb_build_object('device',device,'label',label,'seen',last_seen,'key',public_key)
    order by device=me desc,last_seen desc) into result from qh_private.devices where owner_id=owner and not revoked;
  return jsonb_build_object('owner',owner,'devices',result);
end $$;
revoke all on function public.qh_device(text,jsonb) from public, anon;
grant execute on function public.qh_device(text,jsonb) to authenticated;
