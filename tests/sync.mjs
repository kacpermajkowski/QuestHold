// Device-side replay needs a client and is exercised separately in RepositoryJourneyTest.
import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db = new PGlite()
const [a,b,c] = Array.from({length:3}, () => randomUUID())
await db.exec(`create role anon; create role authenticated; create role service_role;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'), ('${b}'), ('${c}');`)
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort())
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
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

const game=async (user,op,args={})=>{
 await db.query("select set_config('qh.user',$1,false)",[user])
 return (await db.query('select public.qh_game($1,$2) as r',[op,JSON.stringify({h,...args})])).rows[0].r
}
const list=async (who=a)=>(await game(who,'list')).entries
const create=async (config={},opts={})=>{
 const id=randomUUID()
 await game(a,'new',{visibility:'all',config,id,payload:{source:a,key:a,ref:id,packets:{}},...opts})
 return id
}
const id=await create()

const sync=async(user,op,args={})=>{
 await db.query("select set_config('qh.user',$1,false)",[user])
 return (await db.query('select public.qh_sync($1,$2) as r',[op,JSON.stringify({h,...args})])).rows[0].r
}
const job={job:randomUUID(),kind:'game',command:'take',data:{h,id}}
await sync(b,'commit',job)
assert.equal((await sync(b,'commit',job)).replayed,true)
assert.equal((await list())[0].volunteers.length,1)
await sync(a,'typing')
assert.equal((await sync(b,'presence')).names.length,1)
const done={...job,command:'complete',job:randomUUID()}
await sync(c,'commit',done)
await assert.rejects(sync(b,'commit',done))
assert.equal((await list())[0].state,'done')
// Undo travels through the same queue, with the same checks.
const undo={...job,command:'undo',job:randomUUID()}
await assert.rejects(sync(b,'commit',undo),/undo person/)
await sync(c,'commit',undo)
assert.equal((await sync(c,'commit',undo)).replayed,true)
assert.deepEqual((await list()).map(x=>x.state),['active'])
// A change to something that no longer exists is an ordinary refusal and leaves no record, so the queue moves on.
const gone={...job,job:randomUUID(),data:{h,id:randomUUID()}}
const lost={code:'P0001',message:'query returned no rows'}
await assert.rejects(sync(b,'commit',gone),lost)
await assert.rejects(sync(b,'commit',gone),lost)
await assert.rejects(sync(b,'commit',{...gone,command:'nothing'}),{code:'P0001',message:'invalid action'})
await assert.rejects(db.query("select qh_private.sync_command('presence','{}')"),{code:'42501'})
await db.exec('reset role')
assert.equal((await db.query('select from qh_private.operations where job=$1',[gone.job])).rows.length,0)
console.log('PASS refusal, replay, undo, presence, offline race')
await db.close()
