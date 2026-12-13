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
const first=(await hold(a,'list')).holds[0]
assert.equal(Object.keys(first.rights).length,46)
assert.equal(first.capacity,8)
const invite=await hold(a,'invite',{h,uses:1,review:true})
assert.equal((await hold(b,'join',{code:invite.code})).pending,true)
await assert.rejects(hold(c,'join',{code:invite.code}))
const person=(await hold(b,'list')).me
await hold(a,'approve',{h,person})
await assert.rejects(hold(b,'invite',{h,uses:1,review:false}))
await assert.rejects(hold(b,'delete',{h}))
const add=async title=>(await hold(a,'createRole',{h,title,color:16})).holds[0].roles[0].id
const low=await add('Low'), high=await add('High')
const rule=(role,value,key='loop')=>hold(a,'rules',{h,role,key,value})
await rule(low,'yes')
await rule(high,'no')
for(const role of [low,high]) await hold(a,'assign',{h,role,person,enabled:true})
const rights=async ()=>(await hold(b,'list')).holds[0].rights
assert.equal((await rights()).loop,-1)
await rule(high,'unset')
assert.equal((await rights()).loop,1)
await rule(high,'yes','createRole')
await hold(b,'createRole',{h,title:'Below',color:1})
await assert.rejects(hold(b,'rules',{role:high,h,key:'loop',value:'yes'}))
await assert.rejects(rule(first.roles[0].id,'unset'))
await hold(a,'reorder',{h,role:high,other:low})
await hold(a,'ban',{h,person})
const code=(await hold(a,'invite',{h,uses:-1,review:false})).code
await assert.rejects(hold(b,'join',{code}))
await hold(a,'unban',{h,person})
await hold(b,'join',{code})
assert.ok((await rights()).loop>0)
await hold(a,'transfer',{h,person})
await hold(a,'leave',{h})
await hold(b,'delete',{h})
assert.equal((await hold(b,'list')).holds.length,0)
console.log('PASS membership, role priorities, 46 permissions, approval, invites, ban, return and transfer')
await db.close()
