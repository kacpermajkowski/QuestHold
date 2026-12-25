// Specified behavior that the other suites do not cover.
import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db = new PGlite()
const [a,b,c,b2] = Array.from({length:4}, () => randomUUID())
await db.exec(`create role anon; create role authenticated; create role service_role;
create schema storage; create table storage.buckets(id text primary key,name text,public boolean,file_size_limit bigint);
create table storage.objects(name text,bucket_id text,created_at timestamptz);
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'), ('${b}'), ('${c}'), ('${b2}');`)
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort())
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
await db.exec('set role authenticated')
const call=async(user,name,op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query(`select public.qh_${name}($1,$2) as r`,[op,JSON.stringify(args)])).rows[0].r
}
const admin=async(sql,args)=>{
  await db.exec('reset role')
  try { return (await db.query(sql,args)).rows } finally { await db.exec('set role authenticated') }
}
for(const id of [a,b,c]) await call(id,'device','register',{key:id,label:'A'})
const hold=(user,op,args={})=>call(user,'hold',op,{nick:user[0],...args})
const {selected:h,me:keeper}=await hold(a,'create',{title:'Rules',capacity:8})
const group=async user=>(await hold(user,'list')).holds.find(x=>x.id===h)
const status=async person=>(await admin('select status from qh_private.members where h=$1 and person=$2',[h,person]))[0]?.status

// A rejected request still spends its use. Leaving keeps role assignments for the return.
const once=(await hold(a,'invite',{h,uses:1,review:true})).code
const bob=(await hold(b,'join',{code:once})).me
await hold(a,'reject',{h,person:bob})
assert.equal(await status(bob),'left')
await assert.rejects(hold(b,'join',{code:once}))
const code=(await hold(a,'invite',{h,uses:-1,review:false})).code
await hold(b,'join',{code})
const team=(await hold(a,'createRole',{h,title:'Team',color:1})).holds[0].roles.find(r=>r.title==='Team').id
await hold(a,'assign',{h,role:team,person:bob,enabled:true})
await hold(b,'leave',{h})
await assert.rejects(call(b,'game','list',{h}))
await hold(b,'join',{code})
assert.ok((await group(b)).members.find(m=>m.person===bob).roles.includes(team))
await assert.rejects(hold(a,'leave',{h}))

// Capacity is checked again when a request is accepted, and the request survives the failure.
const ask=(await hold(a,'invite',{h,uses:1,review:true})).code
const carol=(await hold(c,'join',{code:ask})).me
await admin("insert into qh_private.members(h,person,nickname,status) select $1,gen_random_uuid(),'x','active' from generate_series(1,6)",[h])
await assert.rejects(hold(a,'approve',{h,person:carol}),/full/)
assert.equal(await status(carol),'pending')
await hold(a,'settings',{h,title:'Rules',icon:'',description:'',capacity:9,retry:true})
await hold(a,'approve',{h,person:carol})
assert.equal(await status(carol),'active')

// Writing to a role needs membership, or a role that accepts outside senders. Reading still needs membership.
for(const device of [a,b,c]) await call(device,'chat','publish',{bundle:JSON.stringify({device,identity:device})})
const message=(role,to)=>({h,id:randomUUID(),role,signature:'s'.repeat(64),body:'x'.repeat(100),packets:{[to]:'p'.repeat(100)}})
await assert.rejects(call(c,'chat','send',message(team,a)),/role/)
await hold(a,'editRole',{h,role:team,title:'Team',color:1,automatic:false,outside:true})
const outside=message(team,a)
await call(c,'chat','send',outside)
const seen=(await call(c,'chat','list',{h})).items.find(m=>m.id===outside.id)
assert.equal(seen.access,false)
assert.equal(seen.role,team)
assert.ok(!('body' in seen) && !('author' in seen))

const quest=(user,op,options={},id=randomUUID())=>call(user,'game',op,{h,id,kind:'quest',visibility:'all',config:{},
  payload:{source:user,key:user,ref:id,packets:{},signature:randomUUID()},...options}).then(()=>id)
const entries=async user=>(await call(user,'game','list',{h})).entries
const find=async(user,id)=>(await entries(user)).find(e=>e.id===id)

// Choosing another giver needs permission and gives the creator no extra visibility.
await assert.rejects(quest(b,'new',{giver:carol}),/giver/)
const def=(await group(a)).roles.find(r=>r.priority===0).id
await hold(a,'rules',{h,role:team,key:'giver',value:'yes'})
const hidden=await quest(b,'new',{giver:carol,recipient:keeper,visibility:'private'})
assert.equal(await find(b,hidden),undefined)
assert.ok(await find(c,hidden) && await find(a,hidden))
await assert.rejects(quest(b,'edit',{giver:carol,recipient:keeper,visibility:'private'},hidden))
// A questee must see the quest. The server refuses instead of widening the audience.
await assert.rejects(quest(a,'new',{recipient:carol,visibility:'role',role:team}),/role/)
await assert.rejects(quest(a,'new',{visibility:'private'}),/recipient/)

// Once applied, a penalty survives every edit and never repeats. A lost reward stays lost.
const stakes={penalty:true,reward:true,penaltyStart:'now',rewardStart:'them'}
const incurred=await quest(a,'new',{recipient:bob,deadline:'2020-01-01',config:stakes})
const penalties=async()=>(await entries(a)).filter(e=>e.parent===incurred)
assert.deepEqual((await penalties()).map(e=>e.kind),['penalty'])
const later=new Date(Date.now()+86400000).toISOString()
await quest(a,'edit',{recipient:bob,deadline:later,config:{reward:true,rewardStart:'them'}},incurred)
assert.equal((await penalties()).length,1)
await quest(a,'edit',{recipient:bob,deadline:'2021-01-01',config:stakes},incurred)
assert.equal((await penalties()).length,1)
await call(b,'game','complete',{h,id:incurred})
assert.equal((await find(a,incurred)).state,'late')
assert.equal((await penalties()).length,1)
await assert.rejects(quest(a,'edit',{recipient:bob},incurred))

// A penalty's terms cannot be rewritten, and its receiver cannot remove, cancel or shorten it.
const penalty=await quest(c,'new',{kind:'penalty',recipient:bob,visibility:'private',config:{penaltyStart:'me',minutes:60}})
await assert.rejects(quest(c,'edit',{kind:'penalty',recipient:bob,visibility:'private',config:{penaltyStart:'me',minutes:90}},penalty),/edit/)
for(const op of ['remove','cancel','finish']) await assert.rejects(call(b,'game',op,{h,id:penalty}))
await assert.rejects(call(b,'game','shorten',{h,id:penalty,minutes:5}))
await assert.rejects(call(c,'game','shorten',{h,id:penalty,minutes:60}),/duration/)

// Taking is reversible and reserves nothing. An assigned quest belongs to its questee.
const open=await quest(a,'new')
for(const user of [b,c]) await call(user,'game','take',{h,id:open})
assert.equal((await find(a,open)).volunteers.length,2)
await call(b,'game','take',{h,id:open})
assert.deepEqual((await find(a,open)).volunteers,[carol])
await call(b,'game','complete',{h,id:open})
assert.equal((await find(a,open)).completed_by,bob)
const assigned=await quest(a,'new',{recipient:bob})
await assert.rejects(call(c,'game','complete',{h,id:assigned}))
await assert.rejects(call(c,'game','take',{h,id:assigned}))

// Generated items keep the quest's audience.
const secret=await quest(a,'new',{recipient:bob,visibility:'private',config:{reward:true,rewardStart:'them',validDays:2}})
await call(b,'game','complete',{h,id:secret})
const reward=(await entries(b)).find(e=>e.parent===secret)
assert.equal(reward.visibility,'private')
assert.equal((await entries(c)).some(e=>e.parent===secret),false)
assert.ok(Math.abs(Date.parse(reward.deadline)-Date.now()-2*86400000)<60000)
await assert.rejects(call(b,'game','remove',{h,id:reward.id}))

// Losing a role closes its quests at once, including actions sent later.
const scoped=await quest(a,'new',{visibility:'role',role:team})
assert.ok(await find(b,scoped))
await hold(a,'assign',{h,role:team,person:bob,enabled:false})
assert.equal(await find(b,scoped),undefined)
await assert.rejects(call(b,'sync','commit',{h,job:randomUUID(),kind:'game',command:'complete',data:{h,id:scoped}}))

// A revoked device is refused everywhere, even while its token is still valid.
const link=await call(b2,'device','start',{label:'Two',bundle:JSON.stringify({device:b2,identity:'k'.repeat(100)})})
await call(b,'device','grant',{ticket:link.ticket,envelope:'e'})
await call(b2,'device','accept',{ticket:link.ticket})
await call(b2,'game','list',{h})
const counts=(await call(a,'board','list',{nick:'a'})).deviceCounts
assert.equal(counts[bob],2)
const endpoints=[['device','list'],['hold','list',{nick:'b'}],['board','list',{nick:'b'}],['game','list'],['chat','list'],
  ['events','list'],['files','check',{ids:[]}],['blob','requests'],['media','requests'],['history','pending',{epoch:(await call(b2,'chat','list',{h})).epoch}],['profile','get',{}],
  ['sync','presence']]
for(const [name,op,args] of endpoints) await call(b2,name,op,{h,...args})
await call(b,'device','revoke',{device:b2})
for(const [name,op,args] of [...endpoints,['sync','commit',{job:randomUUID(),kind:'hold',command:'leave',data:{h}}]])
  await assert.rejects(call(b2,name,op,{h,...args}),/no rows|revoked/i,name+' accepted a revoked device')
assert.ok(await call(b,'game','list',{h}))
assert.ok(def)
console.log('PASS requests, returns, capacity on approval, outside senders, delegated givers, lasting penalties, fixed terms, take, inherited audience, role loss and revoked sessions')
await db.close()
