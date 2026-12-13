-- Calendar scheduling for existing and new series.

-- Count calendar steps from the original date so February does not shift March.
create function qh_private.advance_date(anchor timestamptz,cfg jsonb,steps int) returns timestamptz
language plpgsql stable set search_path='' as $$
declare zone text:=coalesce(cfg->>'zone','UTC'); span interval;
begin
 span:=((cfg->>'every')||' '||(cfg->>'unit'))::interval * steps;
 if cfg->>'unit'='hour' then return anchor+span; end if;
 return ((anchor at time zone zone)+span) at time zone zone;
end $$;

create or replace function qh_private.tick(g uuid) returns void language plpgsql set search_path='' as $$
declare x qh_private.entries; anchor timestamptz; occurrence int; base timestamptz; nxt timestamptz;
begin
 for x in select * from qh_private.entries where h=g and kind='quest' and state='active' and not overdue and deadline<now() for update loop
   if x.config->>'penalty'='true' and x.recipient is not null then perform qh_private.award(x,'penalty',x.recipient); end if;
   update qh_private.entries set overdue=true,changed=now(),state=case when config->>'autoFail'='true' then 'failed' else state end where id=x.id;
 end loop;
 for x in select * from qh_private.entries where h=g and kind='quest' and not renewed and config ? 'unit' and
   (config->>'schedule'='fixed' or state<>'active') for update loop
   anchor:=coalesce(x.series_anchor,x.deadline,x.created);
   occurrence:=x.series_index+1;
   if x.config->>'schedule'='after' then
     base:=qh_private.advance_date(x.changed,x.config,1);
     nxt:=case when x.deadline is not null then base+greatest(x.deadline-x.created,interval '1 minute') end;
   else
     base:=coalesce(x.deadline,qh_private.advance_date(anchor,x.config,occurrence));
     nxt:=case when x.deadline is not null then qh_private.advance_date(anchor,x.config,occurrence) end;
   end if;
   if base>now() then continue; end if;
   insert into qh_private.entries(h,kind,creator,giver,recipient,visibility,audience,config,payload,deadline,created,series_anchor,series_index)
     values(g,'quest',x.creator,x.giver,x.recipient,x.visibility,x.audience,x.config,x.payload,nxt,base,anchor,occurrence);
   update qh_private.entries set renewed=true where id=x.id;
 end loop;
 update qh_private.entries set state=case when kind='reward' then 'redeemed' when coalesce((config->>'minutes')::int,0)>0 then 'running' else 'executed' end,
   changed=finish,finish=case when kind='penalty' then finish+make_interval(mins=>coalesce((config->>'minutes')::int,0)) end
   where h=g and state='review' and finish<=now();
 update qh_private.entries set state='executed',changed=finish where h=g and kind='penalty' and state='running' and finish<=now();
 update qh_private.entries set state='expired',changed=deadline where h=g and kind='reward' and state='active' and deadline<=now();
end $$;
