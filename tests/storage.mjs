import { PGlite } from '@electric-sql/pglite'
import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db = new PGlite()
const [a,b,c] = Array.from({length:3}, () => randomUUID())
await db.exec(`create role anon; create role authenticated;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'), ('${b}'), ('${c}');`)
await db.exec(readFileSync('supabase/migrations/202612130001_devices.sql','utf8'))
await db.exec(readFileSync('supabase/migrations/202612130002_holds.sql','utf8'))
await db.exec(readFileSync('supabase/migrations/202612130003_chat.sql','utf8'))
await db.exec(readFileSync('supabase/migrations/202612130005_files.sql','utf8'))
await db.exec('create role service_role; create schema storage; create table storage.buckets(id text primary key,name text,public boolean,file_size_limit bigint); create table storage.objects(name text,bucket_id text,created_at timestamptz)')
await db.exec(readFileSync('supabase/migrations/202612130009_storage.sql','utf8'))
for(const migration of ['202612130004_entries','202612130006_push','202612140003_recovery']) {
  await db.exec(readFileSync('supabase/migrations/'+migration+'.sql','utf8'))
}
assert.equal((await db.query('select public from storage.buckets')).rows[0].public,false)
await db.exec('set role authenticated')
async function run(user,op,args={}) {
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query('select public.qh_device($1,$2) as r',[op,JSON.stringify(args)])).rows[0].r
}
const hold = async (user,op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query('select public.qh_hold($1,$2) as r',[op,JSON.stringify({nick:user[0],...args})])).rows[0].r
}
for(const id of [a,b,c]) await run(id,'register',{key:id,label:'A'})
const {selected:h}=await hold(a,'create',{title:'Alpha'})

const chat=async (user,op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query('select public.qh_chat($1,$2) as r',[op,JSON.stringify({h,...args})])).rows[0].r
}
for(const device of [a,b,c]) await chat(device,'publish',{bundle:JSON.stringify({device,identity:device})})
await assert.rejects(chat(b,'list'))
const {code}=await hold(a,'invite',{h,uses:-1,review:false})
const person=(await hold(b,'join',{code})).me
await hold(c,'join',{code})


const id=randomUUID()
const media=async(user,op,group=h)=>{
 await db.query("select set_config('qh.user',$1,false)",[user])
 return (await db.query('select public.qh_media($1,$2) as r',[op,JSON.stringify({h:group,id})])).rows[0].r
}
await media(a,'put')
await assert.rejects(media(b,'get',randomUUID()))
await db.exec('reset role')
await db.query('update qh_private.devices set owner_id=(select owner_id from qh_private.devices where device=$1) where device=$2',[a,c])
await db.query("insert into qh_private.push_devices values ($1,'sender')",[a])
await db.exec('set role authenticated')
await media(b,'request')
await media(c,'missing')
assert.equal((await media(c,'requests')).ids,null)
assert.equal((await media(b,'get')).missing,false)
await assert.rejects(media(b,'restore'))
assert.deepEqual((await media(a,'requests')).ids,[id])
await media(a,'restore')
assert.deepEqual((await media(a,'requests')).ids,[id])
await media(a,'missing')
assert.equal((await media(b,'get')).missing,true)
await media(a,'restore')
await db.exec('reset role')
assert.equal((await db.query('select count(*)::int as n from qh_private.push_queue')).rows[0].n,1)
await db.query("insert into storage.objects values ($1,'questhold-private',now())",[h+'/'+id])
await db.exec('set role authenticated')
assert.equal((await media(a,'requests')).ids,null)
await assert.rejects(db.query('select public.qh_expired_objects()'))
await db.exec("reset role; insert into storage.objects values ('old','questhold-private',now()-interval '31 days'),('new','questhold-private',now()),('other','public',now()-interval '32 days'); set role service_role")
assert.deepEqual((await db.query('select public.qh_expired_objects() as result')).rows[0].result,['old'])
console.log('PASS private bucket, isolated restore, scoped expiration')
await db.close()
