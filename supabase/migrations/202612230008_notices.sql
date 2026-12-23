-- Notifications. Each event is stored once with who caused it and whom it concerns, never with private text.
-- A device asks for the events after the last one it saw, adds titles it can decrypt and shows them.
-- An event reaches a person only when the Hold sends its type, the person receives it both in the profile and
-- in this Hold, and the person can still see the item. Everything is on until someone turns it off.
create function qh_private.notice_types() returns text[] language sql immutable set search_path='' as $$
  select array['quest_assigned','quest_new','quest_changed','quest_done','quest_missed','reminder',
    'reward_new','reward_progress','penalty_new','penalty_progress','message','reaction','pin','request','member','access']
$$;
-- Types the Keeper turned off for the whole Hold. Every member sees them with the Hold.
alter table qh_private.holds add column silenced text[] not null default '{}';
-- Types a person turned off. A row without a Hold applies to the whole profile.
create table qh_private.notice_choices(
  person uuid not null, h uuid references qh_private.holds on delete cascade, muted text[] not null default '{}',
  unique nulls not distinct (person,h)
);
-- 'h' has no reference, because news about a deleted Hold must outlive it. 'people' limits the event to
-- those named. Without it, everyone who can see the item gets it, except 'skip'.
create table qh_private.notices(
  seq bigint generated always as identity primary key, h uuid not null, type text not null, event text not null,
  item uuid, actor uuid, people uuid[], skip uuid, subject uuid, title text, at timestamptz not null default now()
);
create index notices_hold on qh_private.notices(h,seq);
create index notices_age on qh_private.notices(at);
alter table qh_private.notice_choices enable row level security;
alter table qh_private.notices enable row level security;

create function qh_private.wants(g uuid,who uuid,typ text) returns boolean
language sql stable set search_path='' as $$
  select not exists(select from qh_private.holds where id=g and typ=any(silenced))
    and not exists(select from qh_private.notice_choices c where c.person=who and (c.h is null or c.h=g) and typ=any(c.muted))
$$;

create function qh_private.current_person() returns uuid
language sql stable set search_path='' as $$ select owner_id from qh_private.devices where device=auth.uid() $$;

create function qh_private.wake(who uuid[]) returns void language sql set search_path='' as $$
  insert into qh_private.push_queue(device)
    select d.device from qh_private.devices d join qh_private.push_devices p using(device)
    where d.owner_id=any(who) and not d.revoked and d.device is distinct from auth.uid()
    order by d.device
    on conflict(device) do update set marked=clock_timestamp()
$$;

create function qh_private.note(g uuid,typ text,ev text,about uuid,who uuid,named uuid[] default null,
  except_for uuid default null,whom uuid default null,name text default null) returns void
language plpgsql set search_path='' as $$
declare quiet text[];
begin
  -- Deleting a Hold also deletes its content. That is one event, not many.
  select silenced into quiet from qh_private.holds where id=g;
  if not found or typ=any(quiet) then return; end if;
  if named is not null then
    named:=array(select distinct p from unnest(named) p where p is not null and p is distinct from who);
    if cardinality(named)=0 then return; end if;
  end if;
  delete from qh_private.notices where seq in (select seq from qh_private.notices
    where at<now()-interval '7 days' order by at limit 100 for update skip locked);
  insert into qh_private.notices(h,type,event,item,actor,people,skip,subject,title)
    values(g,typ,ev,about,who,named,except_for,whom,name);
  if named is not null then perform qh_private.wake(named); end if;
end $$;

create function qh_private.note_entry() returns trigger
language plpgsql security definer set search_path='' as $$
declare me uuid:=qh_private.current_person(); ev text; named uuid[];
begin
  if tg_op='DELETE' then
    if old.state not in ('active','review','running') or not exists(select from qh_private.holds where id=old.h) then return null; end if;
    if old.kind='quest' then
      -- The item is gone when the event is read, so its audience is fixed now.
      named:=array(select m.person from qh_private.members m where m.h=old.h and m.status='active' and qh_private.visible(old,m.person));
      perform qh_private.note(old.h,'quest_changed','removed',old.id,me,named);
    else
      named:=case when old.parent is null then array[old.giver,old.recipient] else array[old.recipient] end;
      perform qh_private.note(old.h,old.kind||'_progress','removed',old.id,me,named);
    end if;
    return null;
  end if;

  if tg_op='INSERT' then
    if new.kind='quest' then
      -- Repetitions are created by the server, whoever happens to be connected.
      if new.payload->>'ref' is distinct from new.id::text then me:=null; end if;
      if new.recipient is not null then
        perform qh_private.note(new.h,'quest_assigned','new',new.id,me,array[new.recipient]);
      end if;
      perform qh_private.note(new.h,'quest_new','new',new.id,me,null,new.recipient);
    elsif new.parent is null then
      perform qh_private.note(new.h,new.kind||'_new','new',new.id,me,array[new.giver,new.recipient]);
    else
      -- A deadline gives the penalty. A completion gives the reward, and the giver already hears about that.
      perform qh_private.note(new.h,new.kind||'_new','new',new.id,case when new.kind='reward' then me end,array[new.recipient]);
    end if;
    return null;
  end if;

  if new.kind='quest' then
    if new.state<>old.state then
      if new.state in ('done','late') then
        perform qh_private.note(new.h,'quest_done','done',new.id,me);
      elsif new.state='active' then
        perform qh_private.note(new.h,'quest_done','undone',new.id,me);
      elsif new.state='cancelled' then
        perform qh_private.note(new.h,'quest_changed','cancelled',new.id,me);
      elsif new.state='failed' then
        perform qh_private.note(new.h,'quest_missed','failed',new.id,case when new.overdue=old.overdue then me end);
      end if;
    elsif new.overdue and not old.overdue then
      perform qh_private.note(new.h,'quest_missed','overdue',new.id,null);
    elsif new.payload-'packets' is distinct from old.payload-'packets' then
      if new.recipient is not null and new.recipient is distinct from old.recipient then
        perform qh_private.note(new.h,'quest_assigned','new',new.id,me,array[new.recipient]);
        perform qh_private.note(new.h,'quest_changed','edited',new.id,me,null,new.recipient);
      else
        perform qh_private.note(new.h,'quest_changed','edited',new.id,me);
      end if;
    elsif cardinality(new.volunteers)>cardinality(old.volunteers) then
      perform qh_private.note(new.h,'quest_changed','taken',new.id,me,array[new.giver]);
    end if;
    return null;
  end if;

  ev:=case
    when new.state<>old.state then case new.state
      when 'review' then 'review' when 'running' then 'started' when 'executed' then 'finished'
      when 'redeemed' then 'redeemed' when 'cancelled' then 'cancelled' when 'active' then 'contested'
      -- An objection after the reward's own deadline.
      when 'expired' then case when old.state='review' then 'contested' else 'expired' end end
    when new.requested and not old.requested then 'requested'
    when new.config->>'minutes' is distinct from old.config->>'minutes' then 'shortened' end;
  if ev is null then return null; end if;
  -- Every action settles passed deadlines first, so a passed one here means that nobody did this by hand.
  if ev='expired' or (old.state in ('review','running') and old.finish<=now()) then me:=null; end if;
  perform qh_private.note(new.h,new.kind||'_progress',ev,new.id,me,array[new.giver,new.recipient]);
  return null;
end $$;
create trigger note_entry after insert or update or delete on qh_private.entries
  for each row execute function qh_private.note_entry();

create function qh_private.note_message() returns trigger
language plpgsql security definer set search_path='' as $$
begin
  if tg_op='INSERT' then perform qh_private.note(new.h,'message','new',new.id,new.author);
  else perform qh_private.note(new.h,'pin','pinned',new.id,qh_private.current_person()); end if;
  return null;
end $$;
create trigger note_message after insert on qh_private.messages
  for each row execute function qh_private.note_message();
create trigger note_pin after update of pinned on qh_private.messages
  for each row when (new.pinned and not old.pinned) execute function qh_private.note_message();

create function qh_private.note_reaction() returns trigger
language plpgsql security definer set search_path='' as $$
declare m qh_private.messages;
begin
  select * into m from qh_private.messages where id=new.msg;
  if found then perform qh_private.note(m.h,'reaction','new',m.id,new.viewer,array[m.author]); end if;
  return null;
end $$;
create trigger note_reaction after update of reaction on qh_private.receipts
  for each row when (new.reaction is not null and new.reaction is distinct from old.reaction)
  execute function qh_private.note_reaction();

create function qh_private.note_member() returns trigger
language plpgsql security definer set search_path='' as $$
declare me uuid:=qh_private.current_person(); was text; group_name text;
begin
  if tg_op='UPDATE' then
    was:=old.status;
    if was=new.status then return null; end if;
  end if;
  select title into group_name from qh_private.holds where id=new.h and keeper<>new.person;
  if not found then return null; end if;
  if new.status='pending' then
    perform qh_private.note(new.h,'request','new',null,new.person,null,null,new.person);
  elsif new.status='active' then
    perform qh_private.note(new.h,'member','joined',null,me,null,new.person,new.person);
    if was='pending' then perform qh_private.note(new.h,'access','accepted',null,me,array[new.person]); end if;
  elsif was='active' then
    perform qh_private.note(new.h,'member',case when me=new.person then 'left' else 'removed' end,null,me,null,new.person,new.person);
    perform qh_private.note(new.h,'access','removed',null,me,array[new.person],null,null,group_name);
  elsif was='pending' then
    perform qh_private.note(new.h,'access','declined',null,me,array[new.person],null,null,group_name);
  end if;
  return null;
end $$;
create trigger note_member after insert or update of status on qh_private.members
  for each row execute function qh_private.note_member();

create function qh_private.note_hold() returns trigger
language plpgsql security definer set search_path='' as $$
declare me uuid:=qh_private.current_person(); named uuid[];
begin
  if tg_op='UPDATE' then
    perform qh_private.note(new.id,'access','keeper',null,me,array[new.keeper]);
    perform qh_private.note(new.id,'member','keeper',null,me,null,new.keeper,new.keeper);
    return new;
  end if;
  delete from qh_private.notices where h=old.id and event not in ('removed','declined');
  -- Personal choices for this Hold disappear with it, so they are applied now.
  named:=array(select person from qh_private.members where h=old.id and status='active' and qh_private.wants(old.id,person,'access'));
  perform qh_private.note(old.id,'access','deleted',null,me,named,null,null,old.title);
  return old;
end $$;
create trigger note_keeper after update of keeper on qh_private.holds
  for each row when (new.keeper is distinct from old.keeper) execute function qh_private.note_hold();
create trigger note_deletion before delete on qh_private.holds
  for each row execute function qh_private.note_hold();

create function qh_private.note_role() returns trigger
language plpgsql security definer set search_path='' as $$
declare r qh_private.roles; who uuid;
begin
  who:=case when tg_op='DELETE' then old.person else new.person end;
  select * into r from qh_private.roles where id=case when tg_op='DELETE' then old.role_id else new.role_id end;
  if not found then return null; end if;
  -- A role that came with joining needs no second notification.
  if exists(select from qh_private.notices n where n.h=r.h and n.at=now() and n.type='member' and n.subject=who)
    or not exists(select from qh_private.members where h=r.h and person=who and status='active') then return null; end if;
  -- An exception adds a person to a manual role and removes them from an automatic one.
  perform qh_private.note(r.h,'access',case when (tg_op='INSERT')<>r.automatic then 'role_added' else 'role_removed' end,
    r.id,qh_private.current_person(),array[who]);
  return null;
end $$;
create trigger note_role after insert or delete on qh_private.exceptions
  for each row execute function qh_private.note_role();

-- 'receive' changes the caller's own choice, for the profile or for one Hold. 'send' is the Keeper's choice for
-- the Hold. 'list' returns events after 'after' for one Hold or, without a Hold, news about Holds the person lost.
create function public.qh_notify(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare me uuid; g uuid:=(args->>'h')::uuid; typ text:=args->>'type'; turn_on boolean:=(args->>'on')::boolean;
  since bigint:=(args->>'after')::bigint; latest bigint; items jsonb;
begin
  select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
  if g is not null and not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
  if op in ('receive','send') then
    if typ is null or turn_on is null or not typ=any(qh_private.notice_types()) then raise exception 'invalid action'; end if;
    if op='send' then
      update qh_private.holds set silenced=case when turn_on then array_remove(silenced,typ)
        else array_append(array_remove(silenced,typ),typ) end where id=g and keeper=me;
      if not found then raise exception 'denied'; end if;
      perform qh_private.wake(array(select person from qh_private.members where h=g and status='active'));
    else
      insert into qh_private.notice_choices as c(person,h,muted) values(me,g,case when turn_on then '{}' else array[typ] end)
        on conflict(person,h) do update set muted=case when turn_on then array_remove(c.muted,typ)
          else array_append(array_remove(c.muted,typ),typ) end;
      perform qh_private.wake(array[me]);
    end if;
    return '{}';
  elsif op is distinct from 'list' then raise exception 'invalid action'; end if;

  if g is null then
    select max(n.seq),jsonb_agg(jsonb_build_object('h',n.h,'type',n.type,'event',n.event,'title',n.title) order by n.seq)
        filter(where n.seq>since and qh_private.wants(n.h,me,n.type)) into latest,items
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
        and qh_private.wants(g,me,e.type)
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
revoke all on function public.qh_notify(text,jsonb) from public,anon;
grant execute on function public.qh_notify(text,jsonb) to authenticated;

-- The person's own choices travel with the Holds, so every linked device has them. 'silenced' is part of each Hold.
create or replace function public.qh_board(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb; me uuid;
begin
  answer:=qh_private.qh_board(op,args);
  if answer ? 'holds' then
    me:=(answer->>'me')::uuid;
    answer:=answer||jsonb_build_object(
      'muted',coalesce((select to_jsonb(muted) from qh_private.notice_choices where person=me and h is null),'[]'),
      'mutedHolds',coalesce((select jsonb_object_agg(h,muted) from qh_private.notice_choices where person=me and h is not null),'{}'));
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;
