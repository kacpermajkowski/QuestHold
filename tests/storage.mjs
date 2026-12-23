import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db = new PGlite()
const [a,b,c] = Array.from({length:3}, () => randomUUID())
await db.exec(`create role anon; create role authenticated;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'), ('${b}'), ('${c}');`)
await db.exec('create role service_role; create schema storage; create table storage.buckets(id text primary key,name text,public boolean,file_size_limit bigint); create table storage.objects(name text,bucket_id text,created_at timestamptz)')
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort()) {
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
}
assert.equal((await db.query('select public from storage.buckets')).rows[0].public,false)
// An 8 MiB original needs space for a 12-byte nonce and 16-byte GCM tag.
const bucket=(await db.query("select file_size_limit from storage.buckets where id='questhold-private'")).rows[0]
assert.equal(Number(bucket.file_size_limit),8*1024*1024+12+16)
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
await assert.rejects(media(b,'get'),/attachment unavailable/)
await assert.rejects(media(b,'request'),/attachment unavailable/)
const role=(await hold(a,'createRole',{h,title:'Crew',color:1})).holds[0].roles.find(r=>r.title==='Crew').id
const assign=enabled=>hold(a,'assign',{h,role,person,enabled})
const body='x'.repeat(100), signature='s'.repeat(64)
const message={id:randomUUID(),role,signature,body,fileId:id,packets:{[a]:body}}
await assert.rejects(chat(b,'send',{...message,role:null,packets:{[b]:body}}),/attachment owner/)
await chat(a,'send',message)
await assert.rejects(media(b,'request'),/attachment unavailable/)
await assign(true)
assert.equal((await media(b,'get')).missing,false)
await assign(false)
await assert.rejects(media(b,'get'),/attachment unavailable/)
await assert.rejects(media(b,'request'),/attachment unavailable/)
assert.equal((await media(a,'requests')).ids,null)
await assign(true)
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
await chat(a,'edit',{...message,fileId:undefined})
await assert.rejects(media(b,'get'),/attachment unavailable/)
await chat(a,'edit',message)
assert.equal((await media(b,'get')).missing,false)
await chat(a,'delete',{id:message.id})
await assert.rejects(media(b,'get'),/attachment unavailable/)
await assert.rejects(db.query("select qh_private.qh_media('get','{}')"))

const game=async(op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[a])
  return (await db.query('select public.qh_game($1,$2) as r',[op,JSON.stringify({h,...args})])).rows[0].r
}
const quest=randomUUID()
await game('new',{id:quest,kind:'quest',visibility:'all',
  config:{unit:'day',every:1,repeat:true,schedule:'fixed'},
  deadline:new Date(Date.now()-60000).toISOString(),
  payload:{ref:quest,source:a,key:a,fileIds:[id],signature,body,packets:{}}})
const repeated=(await game('list')).entries.find(e=>e.id!==quest)
assert.deepEqual(repeated.file_ids,[id])
await game('remove',{id:quest})
assert.equal((await media(b,'get')).missing,false)
await game('remove',{id:repeated.id})
await assert.rejects(media(b,'get'),/attachment unavailable/)
await assert.rejects(db.query('select public.qh_expired_objects()'))
await db.exec(`reset role; insert into storage.objects values ('${h}/old','questhold-private',now()-interval '31 days'),('${h}/new','questhold-private',now()),('${randomUUID()}/orphan','questhold-private',now()),('other','public',now()-interval '32 days'); set role service_role`)
assert.deepEqual((await db.query('select public.qh_expired_objects() as result')).rows[0].result.map(name=>name.split('/')[1]),['old','orphan'])
console.log('PASS private bucket, ownership, role loss, restore, edits, deletion, expiration')
await db.close()
