// Screenshot compression runs on the client and is covered in FeedbackTest.
import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db = new PGlite()
const [a,b,stranger] = Array.from({length:3}, () => randomUUID())
await db.exec(`create role anon; create role authenticated; create role service_role;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'),('${b}'),('${stranger}');
create schema storage; create table storage.buckets(id text primary key,name text,public boolean,file_size_limit bigint,allowed_mime_types text[]);
create table storage.objects(bucket_id text,name text,created_at timestamptz default now());`)
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort())
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
const as=async(role,work)=>{ await db.exec('set role '+role);try { return await work() } finally { await db.exec('reset role') } }
const call=(user,name,op,args)=>as('authenticated',async()=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query(`select public.qh_${name}($1,$2) as r`,[op,JSON.stringify(args)])).rows[0].r
})
for(const id of [a,b]) await call(id,'device','register',{key:id,label:'A'})
const report=(extra={})=>({id:randomUUID(),kind:'bug',place:'board',text:'It broke',name:'Ola',phone:'Pixel 8',android:'15',app:'1 (1)',language:'pl',logs:'x',picture:false,...extra})
const rows=async()=>(await db.query('select * from feedback.reports order by sent')).rows

// A repeated report replaces itself and answers with nothing.
const first=report({picture:true})
assert.deepEqual(await call(a,'report','check',{id:first.id}),{})
assert.equal((await rows()).length,0)
assert.deepEqual(await call(a,'report','send',first),{})
await call(a,'report','send',{...first,text:'It broke twice'})
assert.deepEqual((await rows()).map(x=>[x.text,x.picture]),[['It broke twice',first.id+'.jpg']])

// Nobody can write over another report, and only linked devices send.
await assert.rejects(call(b,'report','send',first),/denied/)
await assert.rejects(call(b,'report','check',{id:first.id}),/denied/)
await assert.rejects(call(stranger,'report','send',report()),/no rows/)
await assert.rejects(call(a,'report','list',{id:first.id}),/invalid action/)
await assert.rejects(call(a,'report','send',report({text:'x'.repeat(4001)})),/size/)
await assert.rejects(call(a,'report','send',report({kind:'spam'})))

// The API roles reach neither the table nor the cleanup.
for(const role of ['anon','authenticated','service_role'])
  for(const sql of ['select * from feedback.reports','delete from feedback.reports',"update feedback.reports set text=''"])
    await assert.rejects(as(role,()=>db.query(sql)),/permission denied/)
await assert.rejects(as('anon',()=>db.query("select public.qh_report('check','{}')")),/permission denied/)
await assert.rejects(as('authenticated',()=>db.query('select public.qh_report_cleanup()')),/permission denied/)

// Ten a day for a person, also over several calls.
for(let i=1;i<10;i++) await call(a,'report','send',report())
await assert.rejects(call(a,'report','check',{id:randomUUID()}),/report limit/)
await call(a,'report','send',first)
await call(b,'report','send',report())

// A limit for everyone together.
await db.exec(`insert into feedback.reports select gen_random_uuid(),now(),'bug','other','',null,'','','','','','',gen_random_uuid() from generate_series(1,89)`)
await assert.rejects(call(b,'report','send',report()),/reports full/)

// After 30 days a report goes, and then its picture. A picture just uploaded waits for its report.
await db.exec(`insert into storage.objects values('feedback','${first.id}.jpg',now()-interval '40 days'),('feedback','new.jpg',now()),('questhold-private','x',now()-interval '2 days')`)
const clean=()=>as('service_role',async()=>(await db.query('select public.qh_report_cleanup() as r')).rows[0].r)
assert.deepEqual(await clean(),[])
await db.query("update feedback.reports set sent=now()-interval '31 days' where id=$1",[first.id])
assert.deepEqual(await clean(),[first.id+'.jpg'])
assert.equal((await rows()).some(x=>x.id===first.id),false)
console.log('Feedback passed')
