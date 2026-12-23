-- One drag can pass several roles. 'others' lists them, nearest first, and all swaps succeed or none.
-- Every swap goes through the original function, so its access checks apply to each passed role.
alter function public.qh_hold(text,jsonb) set schema qh_private;
revoke all on function qh_private.qh_hold(text,jsonb) from public,anon,authenticated;

create function public.qh_hold(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
declare passed text; result jsonb;
begin
  if op is distinct from 'reorder' or not args ? 'others' then return qh_private.qh_hold(op,args); end if;
  if jsonb_typeof(args->'others')<>'array' or jsonb_array_length(args->'others')=0 then raise exception 'invalid action'; end if;
  for passed in select value from jsonb_array_elements_text(args->'others') with ordinality order by ordinality loop
    result:=qh_private.qh_hold('reorder',(args-'others')||jsonb_build_object('other',passed));
    -- A role in between means that the order is no longer the one the person saw.
    if exists(select from qh_private.roles x join qh_private.roles a on a.h=x.h and a.id=(args->>'role')::uuid
      join qh_private.roles b on b.h=x.h and b.id=passed::uuid
      where x.priority>least(a.priority,b.priority) and x.priority<greatest(a.priority,b.priority)) then raise exception 'changed'; end if;
  end loop;
  return result;
end $$;
revoke all on function public.qh_hold(text,jsonb) from public,anon;
grant execute on function public.qh_hold(text,jsonb) to authenticated;
