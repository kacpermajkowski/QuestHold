// Real object transfer requires a storage service. PGlite checks metadata and recovery.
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

const id=randomUUID(), cipher='cipher'.repeat(100)
const blob=async (user,op,args={})=>{
 await db.query("select set_config('qh.user',$1,false)",[user])
 return (await db.query('select public.qh_blob($1,$2) as r',[op,JSON.stringify({h,id,...args})])).rows[0].r
}
await blob(a,'put',{cipher})
assert.equal((await blob(b,'get')).cipher,cipher)
await db.exec("reset role; update qh_private.blobs set saved=now()-interval '31 days'; set role authenticated")
await blob(a,'requests')
assert.equal((await blob(b,'get')).cipher,null)
assert.deepEqual((await blob(a,'requests')).ids,[id])
await blob(c,'restore',{cipher:'bad'.repeat(100)})
assert.equal((await blob(b,'get')).cipher,null)
await blob(a,'restore',{cipher})
assert.equal((await blob(b,'get')).cipher,cipher)
console.log('PASS expiry, waiting, original sender recovery')
await db.close()
