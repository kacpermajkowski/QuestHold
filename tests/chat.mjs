// Message decryption happens on clients and is covered in ChatCryptoTest.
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
const role=(await hold(a,'createRole',{h,title:'Private',color:1})).holds[0].roles[0].id
const id=randomUUID(), signature='s'.repeat(64), body='x'.repeat(100)
const msg={id,role,signature,body,packets:{[a]:body}}
await assert.rejects(chat(b,'send',msg))
await assert.rejects(chat(a,'send',{...msg,packets:{[b]:body}}))
await chat(a,'send',msg)
const first=async user=>(await chat(user,'list')).items[0]
assert.equal((await first(a)).body,body)
assert.equal((await first(c)).body,undefined)
await hold(a,'assign',{h,role,person,enabled:true})
assert.equal((await first(b)).packet,null)
await chat(a,'share',{id,signature,packets:{[b]:body}})
assert.equal((await first(b)).packet,body)
// A device may discard only its own unreadable session packet.
{
  const m={id:randomUUID(),signature,body,packets:{[a]:body,[b]:'qh2.v.s.'+body,[c]:body}}
  await chat(a,'send',m)
  const packet=async who=>(await chat(who,'list')).items.find(x=>x.id===m.id).packet
  await chat(b,'lost',{id:m.id,signature:'other'})
  await chat(a,'lost',{id:m.id,signature})
  await chat(c,'lost',{id:m.id,signature})
  assert.ok(await packet(a) && await packet(b) && await packet(c))
  await chat(b,'lost',{id:m.id,signature})
  assert.equal(await packet(b),null)
  assert.ok(await packet(a) && await packet(c))
  await chat(a,'share',{id:m.id,signature,packets:{[b]:body}})
  assert.equal(await packet(b),body)
  await chat(a,'delete',{id:m.id})
}
const report=(viewer,state,version=signature)=>chat(viewer,'receipts',{states:{[id]:state},versions:{[id]:version}})
await report(c,'read')
await report(b,'read','outdated')
assert.equal((await first(a)).receipts,null)
await report(b,'delivered')
assert.equal((await first(a)).receipts[0].seen,false)
await report(b,'read')
await report(b,'delivered')
assert.equal((await first(a)).receipts[0].seen,true)
assert.equal((await first(a)).receipts[0].keeper,false)
assert.equal((await first(c)).receipts,undefined)
await chat(b,'react',{id,emoji:'👍'})
assert.equal((await first(a)).receipts[0].emoji,'👍')
await chat(b,'react',{id,emoji:'🔥'})
assert.equal((await first(a)).receipts[0].emoji,'🔥')
await assert.rejects(chat(b,'react',{id,emoji:'unsupported'}))
await chat(b,'react',{id,emoji:''})
assert.equal((await first(a)).receipts[0].emoji,null)
await report(a,'delivered')
assert.equal((await first(b)).receipts.some(r=>r.keeper),false)
await report(a,'read')
assert.equal((await first(b)).receipts.filter(r=>r.keeper && r.seen).length,1)
await chat(a,'pin',{id})
assert.equal((await first(b)).pin,true)
await hold(a,'assign',{h,role,person,enabled:false})
assert.equal((await first(b)).packet,undefined)
await assert.rejects(chat(b,'react',{id,emoji:'❤️'}))
await chat(a,'edit',{...msg,body:'edited'+body,signature:'e'.repeat(64)})
await report(a,'read')
assert.equal((await first(a)).receipts,null)
assert.equal((await first(a)).edited,true)
await chat(a,'delete',{id})
assert.equal((await chat(b,'list')).items.length,0)
const def=(await hold(a,'list')).holds[0].roles.at(-1).id
await hold(a,'rules',{h,role:def,key:'send',value:'no'})
await assert.rejects(chat(b,'send',{...msg,role:null}))
console.log('PASS membership, role envelope isolation, history, revocation, read receipts, reactions, pin/edit/delete, read-only')
await db.close()
