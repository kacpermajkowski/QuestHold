-- Only the Keeper decides which notifications a Hold sends. Personal choices no longer apply.
-- The table qh_private.notice_choices stays with its rows, but nothing reads or writes it.
create function qh_private.sends(g uuid,typ text) returns boolean
language sql stable set search_path='' as $$
  select not exists(select from qh_private.holds where id=g and typ=any(silenced))
$$;

create or replace function qh_private.note_hold() returns trigger
language plpgsql security definer set search_path='' as $$
declare me uuid:=qh_private.current_person(); named uuid[];
begin
  if tg_op='UPDATE' then
    perform qh_private.note(new.id,'access','keeper',null,me,array[new.keeper]);
    perform qh_private.note(new.id,'member','keeper',null,me,null,new.keeper,new.keeper);
    return new;
  end if;
  delete from qh_private.notices where h=old.id and event not in ('removed','declined');
  named:=array(select person from qh_private.members where h=old.id and status='active');
  perform qh_private.note(old.id,'access','deleted',null,me,named,null,null,old.title);
  return old;
end $$;

-- 'send' is the Keeper's choice for the Hold. 'list' returns events after 'after' for one Hold or, without a Hold,
-- news about Holds the person lost.
create or replace function public.qh_notify(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare me uuid; g uuid:=(args->>'h')::uuid; typ text:=args->>'type'; turn_on boolean:=(args->>'on')::boolean;
  since bigint:=(args->>'after')::bigint; latest bigint; items jsonb;
begin
  select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
  if g is not null and not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  if op='send' then
    if typ is null or turn_on is null or not typ=any(qh_private.notice_types()) then raise exception 'invalid action'; end if;
    update qh_private.holds set silenced=case when turn_on then array_remove(silenced,typ)
      else array_append(array_remove(silenced,typ),typ) end where id=g and keeper=me;
    if not found then raise exception 'denied'; end if;
    perform qh_private.wake(array(select person from qh_private.members where h=g and status='active'));
    return '{}';
  elsif op is distinct from 'list' then raise exception 'invalid action'; end if;

  if g is null then
    select max(n.seq),jsonb_agg(jsonb_build_object('h',n.h,'type',n.type,'event',n.event,'title',n.title) order by n.seq)
        filter(where n.seq>since and qh_private.sends(n.h,n.type)) into latest,items
      from qh_private.notices n where n.type='access' and n.event in ('removed','declined','deleted') and me=any(n.people);
    return jsonb_build_object('latest',coalesce(latest,0),'items',coalesce(items,'[]'));
  end if;
  select max(seq) into latest from qh_private.notices where h=g;
  -- A device that asks for the first time gets no old events, only that the person was admitted.
  select jsonb_agg(jsonb_build_object('seq',n.seq,'type',n.type,'event',n.event,'item',n.item,
      'actor',(select nickname from qh_private.members where h=g and person=n.actor),
      'subject',(select nickname from qh_private.members where h=g and person=n.subject)) order by n.seq) into items
    from (select e.*,row_number() over(partition by e.type='message' order by e.seq desc) as place
      from qh_private.notices e where e.h=g
        and (e.seq>since or (since is null and e.event='accepted' and e.at>now()-interval '1 day'))
        and e.event not in ('declined','deleted') and not (e.type='access' and e.event='removed')
        and e.actor is distinct from me and e.skip is distinct from me and (e.people is null or me=any(e.people))
        and qh_private.sends(g,e.type)
        -- Access may have changed since the event.
        and case
          when e.type in ('message','reaction','pin') then exists(select from qh_private.messages m
            where m.id=e.item and m.h=g and qh_private.can_read(g,me,m.audience)
              and (e.type<>'message' or not exists(select from qh_private.receipts r where r.msg=m.id and r.viewer=me and r.seen)))
          when e.type='request' then qh_private.access_level(g,me,'review')>=0
            and exists(select from qh_private.members where h=g and person=e.subject and status='pending')
          when e.type in ('member','access') or e.event='removed' then true
          else exists(select from qh_private.entries x where x.id=e.item and x.h=g and qh_private.visible(x,me)) end
    ) n where n.place<=30;
  return jsonb_build_object('latest',coalesce(latest,0),'items',coalesce(items,'[]'));
end $$;

create or replace function public.qh_board(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb;
begin
  answer:=qh_private.qh_board(op,args);
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

drop function qh_private.wants(uuid,uuid,text);
