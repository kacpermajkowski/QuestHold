-- validDays remains the redemption window. Only new recipient-started rewards
-- have a separate lifetime after redemption (zero means no end).
alter table qh_private.entries add constraint reward_days_range check (
  not (config ? 'rewardDays') or
  (jsonb_typeof(config->'rewardDays')='number' and config->>'rewardDays' ~ '^([0-9]|[12][0-9]|30)$')
) not valid;

create function qh_private.redeem_duration() returns trigger
language plpgsql set search_path='' as $$
begin
  new.state:='running';
  new.finish:=new.changed+make_interval(days=>nullif((new.config->>'rewardDays')::int,0));
  new.deadline:=null;
  return new;
end $$;
revoke all on function qh_private.redeem_duration() from public,anon,authenticated;

-- qh_game checks the actor and expiry first. An accepted delivery report
-- follows the same path, including automatic acceptance in tick.
create trigger redeem_duration before update of state on qh_private.entries
  for each row when (new.kind='reward' and old.state in ('active','review')
    and new.state='redeemed' and new.config->>'rewardStart'='them' and new.config ? 'rewardDays')
  execute function qh_private.redeem_duration();
