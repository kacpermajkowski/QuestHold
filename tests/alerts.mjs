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
await db.exec(readFileSync('supabase/migrations/202612130004_entries.sql','utf8'))
await db.exec('create role service_role')
await db.exec(readFileSync('supabase/migrations/202612130006_push.sql','utf8'))
await db.exec(readFileSync('supabase/migrations/202612140004_access_sync.sql','utf8'))
await db.exec(readFileSync('supabase/migrations/202612140009_alarm_times.sql','utf8'))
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
 await game(a,'new',{kind:'quest',visibility:'all',config,id,payload:{source:a,key:a,ref:id,packets:{}},...opts})
 return id
}

await game(b,'list')
await db.query("select public.qh_register_push('btoken')")
const q=randomUUID()
await assert.rejects(game(b,'new',{kind:'quest',visibility:'all',config:{alarms:[{type:'lasting',loop:true}]},id:q,payload:{source:b,key:b,ref:q,packets:{}}}))
const lasting={id:'lasting',type:'lasting',loop:true,started:'2000-01-01'}
const task=await create({alarms:[lasting]})
const original=(await list()).find(row=>row.id===task)
assert.equal(original.config.alarms[0].started,original.created)
const edit=alarms=>game(a,'edit',{id:task,kind:'quest',visibility:'all',config:{alarms},
  payload:{source:a,key:a,ref:task,packets:{},signature:randomUUID()}})
await assert.rejects(edit([lasting,lasting]),/duplicate reminder/)
await edit([{id:'repeat',type:'cycle',min:10},lasting])
const [addedRule,retained]=(await list()).find(row=>row.id===task).config.alarms
assert.equal(retained.started,original.created)
assert.ok(Date.parse(addedRule.started)>Date.parse(original.created))
await assert.rejects(db.query('select public.qh_dispatch()'))
await db.exec('reset role; set role service_role')
const result=(await db.query('select public.qh_dispatch() as batch')).rows[0].batch
assert.equal(result[0].token,'btoken')
assert.deepEqual((await db.query('select public.qh_dispatch($1) as batch',[JSON.stringify(result)])).rows[0].batch,[])
async function expectSync(action) {
  await db.exec('reset role; set role authenticated')
  const response=await action()
  await db.exec('reset role; set role service_role')
  const batch=(await db.query('select public.qh_dispatch() as batch')).rows[0].batch
  assert.deepEqual(batch.map(item=>item.token),['btoken'])
  await db.query('select public.qh_dispatch($1)',[JSON.stringify(batch)])
  return response
}
const added=await expectSync(()=>hold(a,'createRole',{h,title:'Team',color:1}))
const role=added.holds[0].roles[0].id
await expectSync(()=>hold(a,'assign',{h,role,person,enabled:true}))
await expectSync(()=>hold(a,'assign',{h,role,person,enabled:false}))
await expectSync(()=>hold(a,'kick',{h,person}))
console.log('PASS default loop denied, keeper allowed, push queued, admin-only dispatch, acknowledgment')
await db.close()
