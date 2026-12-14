-- Only the joining device can cancel its own ticket. A delayed cancellation
-- must not invalidate a newer QR or touch a completed device registration.
create function public.qh_cancel_pairing(op text,args jsonb default '{}') returns jsonb
language plpgsql security definer set search_path='' as $$
begin
 if op is distinct from 'cancel' or auth.uid() is null then raise exception 'invalid request'; end if;
 delete from qh_private.links where target=auth.uid() and ticket=(args->>'ticket')::uuid;
 return '{}'::jsonb;
end $$;
revoke all on function public.qh_cancel_pairing(text,jsonb) from public,anon;
grant execute on function public.qh_cancel_pairing(text,jsonb) to authenticated;
