-- The live entry is the latest revision. Retain its encrypted predecessor only
-- when replacing the content or deleting the entry, never for a receipt or tick.
alter table qh_private.entries add column revision_since timestamptz;
alter table qh_private.entries add column prior_loss boolean not null default false;

create table qh_private.event_history (
  revision uuid primary key default gen_random_uuid(),
  h uuid not null references qh_private.holds on delete cascade,
  entry uuid not null,
  retired timestamptz not null default now(),
  deleted boolean not null,
  snapshot jsonb not null
);
alter table qh_private.event_history enable row level security;
create index event_history_hold on qh_private.event_history(h,entry);
create unique index event_history_deleted on qh_private.event_history(h,entry) where deleted;

create function qh_private.keep_event_revision() returns trigger
language plpgsql set search_path='' as $$
begin
  if tg_op='UPDATE' then
    if old.kind<>'quest' then return new; end if;
    new.revision_since:=now();
    new.prior_loss:=old.overdue;
  elsif old.kind='reward' or not exists(select from qh_private.holds where id=old.h) then
    return old;
  end if;
  insert into qh_private.event_history(h,entry,deleted,snapshot)
    values(old.h,old.id,tg_op='DELETE',to_jsonb(old));
  if tg_op='DELETE' then return old; end if;
  return new;
end $$;

create trigger keep_event_revision before update of config or delete on qh_private.entries
  for each row execute function qh_private.keep_event_revision();

-- Require the audience of the original event AND of the final or live version.
create function qh_private.history_visible(r qh_private.event_history,person uuid)
returns boolean language sql stable set search_path='' as $$
  select qh_private.visible(jsonb_populate_record(null::qh_private.entries,r.snapshot),person)
    and coalesce(
      (select qh_private.visible(jsonb_populate_record(null::qh_private.entries,d.snapshot),person)
         from qh_private.event_history d where d.h=r.h and d.entry=r.entry and d.deleted),
      (select qh_private.visible(e,person) from qh_private.entries e where e.h=r.h and e.id=r.entry),
      false)
$$;

create function public.qh_events(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  g uuid:=(args->>'h')::uuid; me uuid; dev uuid:=auth.uid(); origin_key text;
  live jsonb; history jsonb; hidden jsonb; item qh_private.event_history; target record;
begin
  select owner_id,public_key into strict me,origin_key from qh_private.devices where device=dev and not revoked for share;
  if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  if op='share' then
    perform 1 from qh_private.holds where id=g for update;
    select * into strict item from qh_private.event_history where revision=(args->>'id')::uuid and h=g for update;
    if not coalesce(qh_private.history_visible(item,me),false)
       or item.snapshot#>>'{payload,signature}' is distinct from args->>'signature'
       or (item.snapshot#>array['payload','packets',dev::text,'packet']) is null then
      raise exception 'unavailable revision';
    end if;
    for target in select * from jsonb_each_text(args->'packets') loop
      if not exists(select from qh_private.devices d where d.device=target.key::uuid and not d.revoked
        and qh_private.history_visible(item,d.owner_id)) then raise exception 'target'; end if;
      update qh_private.event_history set snapshot=jsonb_set(snapshot,array['payload','packets',target.key],
        jsonb_build_object('packet',target.value,'origin',dev,'originKey',origin_key))
        where revision=item.revision and not ((snapshot#>'{payload,packets}') ? target.key);
    end loop;
    return '{}';
  end if;
  if op is distinct from 'list' then raise exception 'invalid action'; end if;
  live:=public.qh_game('list',args);
  select jsonb_agg((r.snapshot-'payload')||jsonb_build_object(
    'revision',r.revision,'retired',r.retired,'deleted',r.deleted,
    'data',((r.snapshot->'payload')-'packets')||coalesce(r.snapshot#>array['payload','packets',dev::text],'{}'::jsonb),
    'missing',(select jsonb_agg(d.device) from qh_private.devices d
      join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
      where not d.revoked and d.chat_bundle is not null and not ((r.snapshot#>'{payload,packets}') ? d.device::text)
        and qh_private.history_visible(r,d.owner_id))
    ) order by r.retired desc,r.revision)
    into history from qh_private.event_history r where r.h=g and qh_private.history_visible(r,me);

  -- Outside a role show only its name requirement, a stable opaque ID and time.
  -- Private events never appear outside their participants.
  with restricted as (
    select e.id,e.audience,e.created,e.revision_since,e.prior_loss,e.overdue_at,e.config,e.state,e.changed,e.kind
      from qh_private.entries e where e.h=g and e.kind<>'reward' and e.visibility='role'
        and not coalesce(qh_private.visible(e,me),false)
    union all
    select s.id,s.audience,s.created,s.revision_since,s.prior_loss,s.overdue_at,s.config,s.state,s.changed,s.kind
      from qh_private.event_history r cross join lateral jsonb_populate_record(null::qh_private.entries,r.snapshot) s
      where r.h=g and s.visibility='role' and not coalesce(qh_private.visible(s,me),false)
  )
  select jsonb_agg(jsonb_build_object('id',md5(x.id::text||v.tag),'sent',v.at_time,'role',x.audience))
    into hidden from restricted x cross join lateral (values
      ('new',case when x.revision_since is null then x.created end),
      ('lost',case when not x.prior_loss and x.config->>'reward'='true' then x.overdue_at end),
      ('end',case when x.kind='quest' and x.state<>'active' then x.changed end)
    ) v(tag,at_time) where v.at_time is not null;
  return jsonb_build_object('entries',(live->'entries')||coalesce(history,'[]'::jsonb),'hidden',coalesce(hidden,'[]'::jsonb));
end $$;
revoke all on function public.qh_events(text,jsonb) from public,anon;
grant execute on function public.qh_events(text,jsonb) to authenticated;
