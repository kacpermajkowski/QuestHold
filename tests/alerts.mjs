// Firebase delivery is outside PGlite. These checks stop at push dispatch and acknowledgment.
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
await db.exec('create role service_role')
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort()) {
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
}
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

await game(b,'list')
await db.query("select public.qh_register_push('btoken')")
// Only plain reminders before a deadline, whatever a modified app sends.
const plain={id:'a',type:'before',min:10}
const memberQuest=(alarms,deadline='2100-01-01')=>{
  const q=randomUUID()
  return game(b,'new',{visibility:'all',config:{alarms},id:q,deadline,payload:{source:b,key:b,ref:q,packets:{}}}).then(()=>q)
}
for(const alarm of [{...plain,type:'cycle'},{...plain,type:'lasting'},{...plain,type:undefined},{...plain,min:0},{...plain,id:''}])
  await assert.rejects(memberQuest([alarm]),/alarm/)
await assert.rejects(memberQuest([plain],null),/alarm/)
await assert.rejects(memberQuest([plain,plain]),/alarm/)
const set=await memberQuest([{...plain,sound:'custom',only:true,loop:true},{...plain,id:'b',min:20}])
assert.deepEqual((await list()).find(row=>row.id===set).config.alarms,[plain,{...plain,id:'b',min:20}])
const defaults=(await hold(a,'list')).holds[0].roles.find(r=>r.priority===0).id
await hold(a,'rules',{h,role:defaults,key:'notify',value:'no'})
await assert.rejects(memberQuest([plain]),/alarm/)
await hold(a,'rules',{h,role:defaults,key:'notify',value:'yes'})
for(const key of ['lasting','sound','loop']) await assert.rejects(hold(a,'rules',{h,role:defaults,key,value:'yes'}),/rule/)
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
console.log('PASS only plain reminders, their permission, push queued, admin-only dispatch, acknowledgment')
await db.close()
