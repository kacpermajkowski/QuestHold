-- The server owns the start of each rule, including copies in recurring quests.
create function qh_private.stamp_alarms() returns trigger language plpgsql set search_path='' as $$
declare
 alarm jsonb; previous jsonb; result jsonb:='[]'; ids text[]:='{}';
 identifier text; started timestamptz;
begin
 if new.kind<>'quest' or not (new.config ? 'alarms') then return new; end if;
 for alarm in select value from jsonb_array_elements(new.config->'alarms') loop
   identifier:=coalesce(nullif(alarm->>'id',''),gen_random_uuid()::text);
   if identifier=any(ids) then raise exception 'duplicate reminder'; end if;
   ids:=array_append(ids,identifier);
   started:=new.created;
   if tg_op='UPDATE' then
     select value into previous from jsonb_array_elements(old.config->'alarms')
       where value->>'id'=identifier;
     if previous-'started' = alarm-'started' then
       started:=coalesce((previous->>'started')::timestamptz,old.created);
     else
       started:=now();
     end if;
   end if;
   result:=result||jsonb_build_array(alarm||jsonb_build_object('id',identifier,'started',started));
 end loop;
 new.config:=jsonb_set(new.config,'{alarms}',result);
 return new;
end $$;

create trigger stamp_alarms before insert or update of config on qh_private.entries
 for each row execute function qh_private.stamp_alarms();
