-- Temporary collection point for reports sent with "Help improve Ganek". Everything is in the schema "feedback" and the
-- private bucket "feedback". Reports are readable, not encrypted, and only the dashboard shows them.
-- To remove it: empty and delete the bucket in the dashboard, delete the function "report", take its lines out of "deliver", then
--   drop schema feedback cascade; drop function public.qh_report(text,jsonb),public.qh_report_cleanup();
create schema feedback;
revoke all on schema feedback from public;
create table feedback.reports(
 id uuid primary key,
 sent timestamptz not null default now(),
 kind text not null check(kind in ('bug','idea')),
 place text not null check(place in ('board','chat','house','other')),
 text text not null,
 -- The file in the bucket "feedback".
 picture text,
 name text not null, phone text not null, android text not null, app text not null, language text not null,
 logs text not null,
 person uuid not null
);
create index on feedback.reports(sent);
alter table feedback.reports enable row level security;
revoke all on feedback.reports from public,anon,authenticated,service_role;

do $$ begin
 if to_regclass('storage.buckets') is not null then
   insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
     values('feedback','feedback',false,1572864,array['image/jpeg']);
 end if;
end $$;

-- "check" says whether a report may be sent, before its picture is stored. "send" saves it. Neither returns anything.
-- The app keeps the ID until it gets an answer, so a repeated report replaces itself.
create function public.qh_report(op text,args jsonb default '{}') returns jsonb language plpgsql security definer set search_path='' as $$
declare
 me uuid; rid uuid:=(args->>'id')::uuid; writer uuid;
begin
 select owner_id into strict me from qh_private.devices where device=auth.uid() and not revoked;
 if rid is null or op not in ('check','send') then raise exception 'invalid action'; end if;
 perform pg_advisory_xact_lock(hashtextextended('feedback',0));
 select person into writer from feedback.reports where id=rid;
 if writer<>me then raise exception 'denied'; end if;
 if writer is null then
   if (select count(*) from feedback.reports where person=me and sent>now()-interval '1 day')>=10 then raise exception 'report limit'; end if;
   -- New accounts are free, so there is also a limit for everyone together.
   if (select count(*) from feedback.reports where sent>now()-interval '1 day')>=100
     or (select count(*) from feedback.reports)>=500 then raise exception 'reports full'; end if;
 end if;
 if op='send' then
   if length(args->>'text')>4000 or length(args->>'logs')>60000 then raise exception 'size'; end if;
   insert into feedback.reports as r(id,kind,place,text,picture,name,phone,android,app,language,logs,person)
     values(rid,args->>'kind',args->>'place',coalesce(args->>'text',''),
       case when (args->>'picture')::boolean then rid||'.jpg' end,
       left(coalesce(args->>'name',''),80),left(coalesce(args->>'phone',''),120),left(coalesce(args->>'android',''),40),
       left(coalesce(args->>'app',''),40),left(coalesce(args->>'language',''),20),coalesce(args->>'logs',''),me)
   on conflict(id) do update set kind=excluded.kind,place=excluded.place,text=excluded.text,picture=excluded.picture,name=excluded.name,
     phone=excluded.phone,android=excluded.android,app=excluded.app,language=excluded.language,logs=excluded.logs;
 end if;
 return '{}';
end $$;
revoke all on function public.qh_report(text,jsonb) from public,anon;
grant execute on function public.qh_report(text,jsonb) to authenticated;

-- Deletes reports after 30 days. Returns pictures without a report, which the function "deliver" removes from the bucket.
create function public.qh_report_cleanup() returns jsonb language plpgsql security definer set search_path='' as $$
declare names jsonb;
begin
 delete from feedback.reports where sent<now()-interval '30 days';
 if to_regclass('storage.objects') is null then return '[]'; end if;
 select jsonb_agg(d.name) into names from (
   select o.name from storage.objects o where o.bucket_id='feedback' and o.created_at<now()-interval '1 hour'
     and not exists(select from feedback.reports r where r.picture=o.name) order by o.created_at limit 100
 ) d;
 return coalesce(names,'[]');
end $$;
revoke all on function public.qh_report_cleanup() from public,anon,authenticated;
grant execute on function public.qh_report_cleanup() to service_role;
