-- A completed quest can be reopened for 24 hours, only by the person who marked it done or its creator.
-- completed_by is the questee even when the Keeper marks the quest, so done_by keeps who really did it.
alter table qh_private.entries add column done_by uuid;
-- For assigned quests completed earlier it is unknown who marked them. Their creator can still reopen them.
update qh_private.entries set done_by=completed_by where kind='quest' and recipient is null and completed_by is not null;

create or replace function public.qh_game(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare answer jsonb; me uuid; g uuid:=(args->>'h')::uuid; eid uuid:=(args->>'id')::uuid; x qh_private.entries;
begin
  if op='undo' then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
    perform 1 from qh_private.holds where id=g for update;
    if not qh_private.can_read(g,me,null) then raise exception 'not member'; end if;
    select * into strict x from qh_private.entries e where e.id=eid and e.h=g and qh_private.visible(e,me) for update;
    if x.kind<>'quest' or x.state not in ('done','late') then raise exception 'quest action'; end if;
    if me is distinct from x.done_by and me<>x.creator then raise exception 'undo person'; end if;
    if x.changed<=now()-interval '24 hours' then raise exception 'undo time'; end if;
    -- The reward for this completion goes away unless it was already redeemed. Then it stays, and
    -- completing the quest again gives no second one. A penalty for a missed deadline always stays.
    delete from qh_private.entries where h=g and parent=eid and kind='reward' and state<>'redeemed';
    -- 'renewed' stays, so a repetition that already appeared is not created twice.
    update qh_private.entries set state='active',completed_by=null,done_by=null,changed=now() where id=eid;
    return '{}'::jsonb;
  end if;
  answer:=qh_private.qh_game(op,args);
  if op='complete' then
    select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
    update qh_private.entries set done_by=me where id=eid and h=g;
  end if;
  if op='list' and args ? 'tag' then return qh_private.tagged(answer,args->>'tag'); end if;
  return answer;
end $$;

-- Queued work accepts the new action too.
create or replace function qh_private.qh_sync(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 me uuid; g uuid:=(args->>'h')::uuid; job_id uuid:=(args->>'job')::uuid; typ text:=args->>'kind';
 command text:=args->>'command'; payload jsonb:=args->'data'; result jsonb; rid uuid:=(args->>'role')::uuid;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked for share;
 if not qh_private.can_read(g,me,null) then raise exception 'not a member'; end if;
 if op='commit' then
   insert into qh_private.operations(device,job) values(auth.uid(),job_id) on conflict do nothing;
   if not found then return jsonb_build_object('replayed',true); end if;
   if (payload->>'h')::uuid is distinct from g then raise exception 'wrong hold'; end if;
   if typ='game' and command in ('take','complete','start','contest','request','new','edit','cancel','shorten','finish','fail','remove','undo') then
     perform public.qh_game(command,payload);
   elsif typ='chat' and command in ('send','edit','delete','react','pin') then
     perform public.qh_chat(command,payload);
   else raise exception 'invalid action'; end if;
   return '{}'::jsonb;
 elsif op='typing' then
   if qh_private.access_level(g,me,'send')<0 then raise exception 'read only'; end if;
   if not qh_private.can_send_to(g,me,rid) then raise exception 'role'; end if;
   insert into qh_private.typing values(g,me,rid,clock_timestamp()) on conflict(h,person) do update set audience=excluded.audience,updated=excluded.updated;
   return '{}'::jsonb;
 elsif op='presence' then
   select jsonb_agg(m.nickname) into result from qh_private.typing t join qh_private.members m on m.h=g and m.person=t.person and m.status='active'
   where t.h=g and t.person<>me and t.updated>now()-interval '5 seconds' and qh_private.can_read(g,me,t.audience);
   return jsonb_build_object('names',result);
 end if;
 raise exception 'unknown operation';
end $$;
