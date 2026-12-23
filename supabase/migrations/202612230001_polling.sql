-- Clients that send a tag receive only {unchanged,tag} while the answer is the same.
-- Requests without a tag keep the previous behavior for older APKs.
create function qh_private.tagged(answer jsonb,known text) returns jsonb
language sql immutable set search_path='' as $$
  select case when md5(answer::text)=known then jsonb_build_object('unchanged',true,'tag',known)
    else answer||jsonb_build_object('tag',md5(answer::text)) end
$$;

alter function public.qh_game(text,jsonb) set schema qh_private;
alter function public.qh_board(text,jsonb) set schema qh_private;
alter function public.qh_events(text,jsonb) set schema qh_private;
revoke all on function qh_private.qh_game(text,jsonb),qh_private.qh_board(text,jsonb),
  qh_private.qh_events(text,jsonb) from public,anon,authenticated;

create function public.qh_game(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb;
begin
  answer:=qh_private.qh_game(op,args);
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

create function public.qh_board(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb;
begin
  answer:=qh_private.qh_board(op,args);
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

create or replace function public.qh_chat(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb; fid uuid; g uuid; me uuid;
begin
  answer:=qh_private.qh_chat(op,args);
  if op in ('send','edit') then
    g:=(args->>'h')::uuid;
    fid:=(args->>'fileId')::uuid;
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    if fid is not null and not qh_private.uploaded_by(g,fid,me) then raise exception 'attachment owner'; end if;
    update qh_private.messages set file_id=fid where id=(args->>'id')::uuid and h=g and author=me
      and file_id is distinct from fid;
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

create index event_history_page on qh_private.event_history(h,retired desc,revision desc);

-- With 'paged', return one page of retired revisions, newest first. The first page also carries the
-- complete live list, so reminders never depend on paging. 'pending' lists only revisions that this
-- device can share with others. Every page repeats both the historical and the current access checks.
create function public.qh_events(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare
  g uuid:=(args->>'h')::uuid; me uuid; dev uuid:=auth.uid();
  first boolean:=not args ? 'before' and not args ? 'pending'; size int;
  live jsonb; page jsonb; hidden jsonb; restricted jsonb; answer jsonb;
begin
  if op<>'list' or not args ? 'paged' then return qh_private.qh_events(op,args); end if;
  select owner_id into strict me from qh_private.devices where device=dev and not revoked for share;
  if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  size:=greatest(1,least(200,coalesce((args->>'size')::int,50)));
  if first then
    -- Settle deadlines before reading the events they may create.
    live:=public.qh_game('list',jsonb_build_object('h',g,'tag',coalesce(args->>'liveTag','')));
    select jsonb_agg(jsonb_build_object('id',md5(x.id::text||v.tag),'sent',v.at_time,'role',x.audience) order by v.at_time desc,x.id,v.tag)
      into restricted from qh_private.entries x cross join lateral (values
        ('new',case when x.revision_since is null then x.created end),
        ('lost',case when not x.prior_loss and x.config->>'reward'='true' then x.overdue_at end),
        ('end',case when x.kind='quest' and x.state<>'active' then x.changed end)
      ) v(tag,at_time)
      where x.h=g and x.kind<>'reward' and x.visibility='role' and v.at_time is not null
        and not coalesce(qh_private.visible(x,me),false);
  end if;
  with rows as (
    select r.revision,r.retired,r.deleted,r.snapshot,coalesce(qh_private.history_visible(r,me),false) as readable
      from qh_private.event_history r cross join lateral jsonb_populate_record(null::qh_private.entries,r.snapshot) s
      where r.h=g and (not args ? 'before'
          or (r.retired,r.revision)<((args->>'before')::timestamptz,(args->>'beforeId')::uuid))
        and case when args ? 'pending' then
          coalesce(qh_private.history_visible(r,me),false) and (r.snapshot#>array['payload','packets',dev::text,'packet']) is not null
          and exists(select from qh_private.devices d join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
            where not d.revoked and d.chat_bundle is not null and not ((r.snapshot#>'{payload,packets}') ? d.device::text)
              and qh_private.history_visible(r,d.owner_id))
        else coalesce(qh_private.history_visible(r,me),false)
          or (s.visibility='role' and not coalesce(qh_private.visible(s,me),false)) end
      order by r.retired desc,r.revision desc limit size+1
  ), numbered as (select *,row_number() over(order by retired desc,revision desc) as n from rows)
  select jsonb_build_object(
    'more',count(*)>size,
    'cursor',(select jsonb_build_object('before',l.retired,'beforeId',l.revision) from numbered l where l.n=size),
    'history',coalesce(jsonb_agg((r.snapshot-'payload')||jsonb_build_object(
        'revision',r.revision,'retired',r.retired,'deleted',r.deleted,
        'data',((r.snapshot->'payload')-'packets')||coalesce(r.snapshot#>array['payload','packets',dev::text],'{}'::jsonb),
        'missing',(select jsonb_agg(d.device order by d.device) from qh_private.devices d
          join qh_private.members m on m.person=d.owner_id and m.h=g and m.status='active'
          where not d.revoked and d.chat_bundle is not null and not ((r.snapshot#>'{payload,packets}') ? d.device::text)
            and qh_private.history_visible((select v from qh_private.event_history v where v.revision=r.revision),d.owner_id))
      ) order by r.n) filter(where r.readable and r.n<=size),'[]'::jsonb),
    'hidden',coalesce((select jsonb_agg(jsonb_build_object('id',md5(s.id::text||v.tag),'sent',v.at_time,'role',s.audience) order by l.n,v.tag)
        from numbered l cross join lateral jsonb_populate_record(null::qh_private.entries,l.snapshot) s
        cross join lateral (values
          ('new',case when s.revision_since is null then s.created end),
          ('lost',case when not s.prior_loss and s.config->>'reward'='true' then s.overdue_at end),
          ('end',case when s.kind='quest' and s.state<>'active' then s.changed end)
        ) v(tag,at_time)
        where l.n<=size and s.visibility='role' and v.at_time is not null
          and not coalesce(qh_private.visible(s,me),false)),'[]'::jsonb)
  ) into page from numbered r;
  if not first then return page; end if;
  hidden:=(page->'hidden')||coalesce(restricted,'[]'::jsonb);
  answer:=qh_private.tagged(page||jsonb_build_object('hidden',hidden,
    -- Access changes rotate the epoch, so clients also refresh the older pages they hold.
    'epoch',(select key_epoch from qh_private.holds where id=g)),coalesce(args->>'tag',''));
  return answer||jsonb_build_object('live',live);
end $$;

-- Tells a device which cached files it may keep. 'recover' holds the caller's own uploads that
-- others may still request. An unlinked upload counts for 30 days: its message may still be unsent,
-- or an older client may not have linked it yet.
alter function public.qh_files(text,jsonb) set schema qh_private;
revoke all on function qh_private.qh_files(text,jsonb) from public,anon,authenticated;
create function public.qh_files(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare g uuid:=(args->>'h')::uuid; me uuid; visible jsonb; recover jsonb;
begin
  if op is distinct from 'check' then return qh_private.qh_files(op,args); end if;
  select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
  if not qh_private.can_read(g,me,null) then raise exception 'membership'; end if;
  if jsonb_array_length(args->'ids')>500 then raise exception 'size'; end if;
  select jsonb_agg(f.id) filter(where qh_private.file_visible(g,f.id,me)),
    jsonb_agg(f.id) filter(where qh_private.uploaded_by(g,f.id,me) and (
      exists(select from qh_private.messages m where m.h=g and m.file_id=f.id)
      or exists(select from qh_private.entries e where e.h=g and e.kind='quest' and e.file_ids @> array[f.id])
      or exists(select from qh_private.media u where u.id=f.id and u.h=g and u.saved>now()-interval '30 days')
      or exists(select from qh_private.blobs u where u.id=f.id and u.h=g and u.saved>now()-interval '30 days')))
    into visible,recover from (select value::uuid as id from jsonb_array_elements_text(args->'ids')) f;
  return jsonb_build_object('visible',coalesce(visible,'[]'::jsonb),'recover',coalesce(recover,'[]'::jsonb));
end $$;

revoke all on function public.qh_game(text,jsonb),public.qh_board(text,jsonb),public.qh_chat(text,jsonb),
  public.qh_events(text,jsonb),public.qh_files(text,jsonb) from public,anon;
grant execute on function public.qh_game(text,jsonb),public.qh_board(text,jsonb),public.qh_chat(text,jsonb),
  public.qh_events(text,jsonb),public.qh_files(text,jsonb) to authenticated;
