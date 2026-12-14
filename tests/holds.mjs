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
for(const migration of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort()) {
  await db.exec(readFileSync('supabase/migrations/'+migration,'utf8'))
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
async function verifyStack(device) {
  const {me,holds:[current]}=await hold(device,'list')
  const member=current.members.find(m=>m.person===me)
  const stack=current.roles.filter(r=>member.roles.includes(r.id)).sort((x,y)=>y.priority-x.priority)
  assert.equal(stack.at(-1).priority,0)
  for(const [key,value] of Object.entries(current.rights)) {
    const source=stack.find(r=>Object.hasOwn(r.rules,key))
    assert.ok(source,'missing default for '+key)
    assert.equal(value,current.keeper===me?2147483647:source.rules[key]?source.priority:-1,key)
  }
}
await verifyStack(a)
await verifyStack(b)
assert.equal((await rights()).loop,-1)
await rule(high,'unset')
await verifyStack(b)
assert.equal((await rights()).loop,1)
await rule(high,'yes','createRole')
await hold(b,'createRole',{h,title:'Below',color:1})
await assert.rejects(hold(b,'rules',{role:high,h,key:'loop',value:'yes'}))
await assert.rejects(rule(first.roles[0].id,'unset'))
for(const key of ['inviteRole','assign','review','deleteRole','reorder']) await rule(high,'yes',key)
const below=(await hold(a,'list')).holds[0].roles.find(r=>r.title==='Below').id
const delegated=await hold(b,'invite',{h,role:below,review:true,uses:1})
await rule(below,'yes','ban')
const disabled=(await hold(b,'list')).holds[0].invites.find(i=>i.code===delegated.code)
assert.equal(disabled.authorized,false)
await assert.rejects(hold(c,'join',{code:delegated.code}),/no longer authorized/)
await assert.rejects(hold(b,'invite',{h,role:below,review:true,uses:1}),/invite denied/)
await rule(below,'unset','ban')
const pending=await hold(c,'join',{code:delegated.code})
await rule(high,'no','assign')
const row=(await hold(b,'list')).holds[0].members.find(m=>m.person===pending.me)
assert.equal(row.keeperReview,true)
assert.equal(row.requestedTitle,'Below')
assert.equal(row.sponsor,undefined)
await assert.rejects(hold(b,'approve',{h,person:pending.me}),/sponsorship expired/)
await hold(a,'approve',{h,person:pending.me})
await rule(high,'yes','assign')
await hold(a,'assign',{h,role:below,person:pending.me,enabled:false})
await rule(below,'yes','ban')
await assert.rejects(hold(b,'assign',{h,role:below,person:pending.me,enabled:true}),/protected assignment/)
await rule(below,'no','ban')
await assert.rejects(hold(b,'deleteRole',{h,role:below}),/protected denial/)
await hold(a,'reorder',{h,role:high,other:low})
await verifyStack(b)
const automatic=await add('Automatic')
await hold(a,'editRole',{h,role:automatic,title:'Automatic',color:1,automatic:true,outside:false})
await rule(automatic,'no','send')
assert.equal((await rights()).send,-1)
await verifyStack(a)
await verifyStack(b)
await hold(a,'assign',{h,role:automatic,person,enabled:false})
assert.equal((await rights()).send,0)
await verifyStack(b)
await hold(a,'assign',{h,role:automatic,person,enabled:true})
assert.equal((await rights()).send,-1)
await hold(a,'deleteRole',{h,role:automatic})
await verifyStack(b)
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
// Seed the bulk rows locally, then exercise the last slot through the same RPC as Android.
await assert.rejects(hold(a,'create',{title:'Too large',capacity:1025}))
const large=await hold(a,'create',{title:'Large',capacity:1024})
const cap=large.selected
await db.exec('reset role')
await db.query("insert into qh_private.invites(h,creator,remaining,review,multiple) select $1,$2,1,false,false from generate_series(1,255)",[cap,large.me])
await db.exec('set role authenticated')
const last=await hold(a,'invite',{h:cap,uses:1,review:false})
assert.equal(last.holds[0].invites.length,256)
await assert.rejects(hold(a,'invite',{h:cap,uses:1,review:true}),/invite limit/)
await db.exec('reset role')
await db.query("insert into qh_private.members(h,person,nickname,status) select $1,gen_random_uuid(),'Test '||i,'active' from generate_series(1,1022) as i",[cap])
await db.exec('set role authenticated')
const joined=await hold(b,'join',{code:last.code})
assert.equal(joined.holds[0].members.length,1024)
assert.equal(joined.holds[0].members.filter(m=>m.person===large.me).length,1)
const replacement=await hold(a,'invite',{h:cap,uses:1,review:false})
await assert.rejects(hold(c,'join',{code:replacement.code}),/full/)
await hold(b,'leave',{h:cap})
const retry=await hold(c,'join',{code:replacement.code})
assert.equal(retry.holds[0].members.length,1024)
console.log('PASS 1024 members including Keeper, 256 invites, failed join preserves final use')
console.log('PASS membership, role priorities, 46 permissions, approval, invites, ban, return and transfer')
await db.close()
