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
const id=await create({reward:true})
await game(b,'take',{id})
await game(c,'complete',{id})
await assert.rejects(game(b,'complete',{id}))
const reward=(await list()).find(x=>x.kind==='reward')
assert.ok(reward)
await game(a,'start',{id:reward.id})
await game(c,'contest',{id:reward.id})
await game(c,'start',{id:reward.id})
assert.equal((await list()).find(x=>x.kind==='reward').state,'redeemed')
const late=await create({penalty:true,minutes:120},{recipient:person,deadline:'2020-01-01',visibility:'private'})
assert.ok(!(await list(c)).some(x=>x.id===late))
const penalty=(await list()).find(x=>x.kind==='penalty')
await game(b,'start',{id:penalty.id})
assert.equal((await list()).find(x=>x.id===penalty.id).state,'review')
await game(a,'start',{id:penalty.id})
await assert.rejects(game(a,'shorten',{id:penalty.id,minutes:130}))
await game(a,'shorten',{id:penalty.id,minutes:60})
await game(a,'finish',{id:penalty.id})
await game(b,'complete',{id:late})
assert.equal((await list()).find(x=>x.id===late).state,'late')
assert.equal((await list()).filter(x=>x.kind==='penalty').length,1)
await assert.rejects(create({repeat:true,unit:'hour',every:168}))
await create({repeat:true,unit:'day',every:1,schedule:'fixed',autoFail:true},{deadline:new Date(Date.now()-10000)})
assert.ok((await list()).some(x=>x.state==='failed'))
console.log('PASS completion race, reward, objection, timed penalty, late finish, visibility, recurrence')
await db.close()
