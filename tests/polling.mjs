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
const call=async(user,name,op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query(`select public.qh_${name}($1,$2) as r`,[op,JSON.stringify(args)])).rows[0].r
}
for(const id of [a,b,c]) await call(id,'device','register',{key:id,label:'A'})
const {selected:h,me:owner}=await call(a,'board','create',{nick:'a',title:'Alpha'})
const {code}=await call(a,'hold','invite',{h,uses:-1,review:false})
const person=(await call(b,'hold','join',{code,nick:'b'})).me
await call(c,'hold','join',{code,nick:'c'})
for(const device of [a,b,c]) await call(device,'chat','publish',{bundle:JSON.stringify({device,identity:device})})
const group=await call(a,'hold','createRole',{h,title:'Team',color:1,nick:'a'})
const role=group.holds[0].roles.find(r=>r.title==='Team').id
const assign=enabled=>call(a,'hold','assign',{h,role,person,enabled,nick:'a'})
await assign(true)
const size=value=>JSON.stringify(value).length

const packets=Object.fromEntries([a,b].map(d=>[d,{packet:'p'.repeat(400),origin:a,originKey:a}]))
const payload=(ref,signature,extra={})=>({ref,source:a,key:a,signature,body:'x'.repeat(600),packets,...extra})
const save=(op,id,signature,options={})=>call(a,'game',op,{h,id,kind:'quest',visibility:'all',config:{},payload:payload(id,signature),...options})
const open=randomUUID(), team=randomUUID(), secret=randomUUID()
await save('new',open,'0')
await save('new',team,'team',{visibility:'role',role})
await save('new',secret,'secret',{visibility:'private',recipient:owner})
await save('edit',team,'team2',{visibility:'role',role})
await save('edit',secret,'secret2',{visibility:'private',recipient:owner})
const revisions=Number(process.env.QH_REVISIONS??100)
for(let i=1;i<=revisions;i++) await save('edit',open,String(i))

// Old clients keep the complete, untagged answer.
const legacy=await call(b,'events','list',{h})
assert.ok(!('tag' in legacy) && !('more' in legacy))
assert.ok(!('tag' in await call(b,'game','list',{h})))

for(const [name,args] of [['game',{h}],['chat',{h,limit:60}],['board',{nick:'b'}]]) {
  const first=await call(b,name,'list',{...args,tag:''})
  assert.match(first.tag,/^[0-9a-f]{32}$/)
  assert.deepEqual(await call(b,name,'list',{...args,tag:first.tag}),{unchanged:true,tag:first.tag})
}

const poll=(user,args={})=>call(user,'events','list',{h,paged:true,size:30,...args})
async function pages(user) {
  const result=[await poll(user)]
  while(result.at(-1).more) result.push(await poll(user,result.at(-1).cursor))
  return result
}
const all=await pages(b)
const history=all.flatMap(p=>p.history)
assert.equal(new Set(history.map(r=>r.revision)).size,history.length)
assert.deepEqual(history.map(r=>r.revision).sort(),legacy.entries.filter(r=>r.revision).map(r=>r.revision).sort())
assert.deepEqual(all[0].live.entries.map(e=>e.id).sort(),[open,team].sort())
assert.ok(all.slice(1).every(p=>!('live' in p)))
assert.ok(!JSON.stringify(all).includes(secret))

const first=all[0]
const idle=await poll(b,{tag:first.tag,liveTag:first.live.tag})
assert.deepEqual(idle,{unchanged:true,tag:first.tag,live:{unchanged:true,tag:first.live.tag}})
console.log(`${revisions} revisions: full ${size(legacy)} bytes, first page ${size(first)}, unchanged ${size(idle)}`)
// A completion changes only the live list.
await call(b,'game','complete',{h,id:open})
const changed=await poll(b,{tag:first.tag,liveTag:first.live.tag})
assert.ok(changed.unchanged && changed.live.entries.length===2)

// Losing the role hides content on every page but keeps opaque placeholders, exactly once.
await assign(false)
const outside=await pages(b)
assert.ok(outside.every(p=>p.history.every(r=>r.id!==team)) && outside[0].live.entries.every(e=>e.id!==team))
const placeholders=outside.flatMap(p=>p.hidden)
const before=await call(b,'events','list',{h})
assert.deepEqual(placeholders.map(p=>p.id).sort(),before.hidden.map(p=>p.id).sort())
assert.equal(new Set(placeholders.map(p=>p.id)).size,placeholders.length)
assert.ok(placeholders.length>0 && placeholders.every(p=>p.role===role))
assert.ok(outside.flatMap(p=>p.hidden).every(p=>Object.keys(p).length===3))

// C has no packets. Only a device that can open a revision is asked to share it.
const pending=await poll(b,{pending:true,size:5})
assert.ok(pending.history.length===5 && pending.more && pending.history.every(r=>r.missing.includes(c)) && !('live' in pending))
assert.equal((await poll(c,{pending:true})).history.length,0)
await call(b,'events','share',{h,id:pending.history[0].revision,signature:pending.history[0].data.signature,packets:{[c]:'shared'}})
assert.ok(!(await poll(b,{pending:true,size:5})).history.some(r=>r.revision===pending.history[0].revision))

// Cached files follow the current message or quest.
const [file,loose,foreign]=[randomUUID(),randomUUID(),randomUUID()]
for(const id of [file,loose]) await call(a,'blob','put',{h,id,cipher:'c'.repeat(60)})
const attached=randomUUID()
await save('new',attached,'file',{visibility:'role',role,payload:payload(attached,'file',{fileIds:[file]})})
const check=(user,ids=[file,loose,foreign])=>call(user,'files','check',{h,ids})
assert.deepEqual(await check(a),{visible:[file],recover:[file,loose]})
assert.deepEqual(await check(b),{visible:[],recover:[]})
await assign(true)
assert.deepEqual(await check(b),{visible:[file],recover:[]})
await db.exec("reset role; update qh_private.blobs set saved=now()-interval '31 days'; set role authenticated")
assert.deepEqual(await check(a),{visible:[file],recover:[file]})
await call(b,'hold','leave',{h,nick:'b'})
await assert.rejects(check(b),/membership/)
await assert.rejects(poll(b),/not a member/)
for(const name of ['game','board','events','files'])
  await assert.rejects(db.query(`select qh_private.qh_${name}('list','{}')`),/permission denied/)
console.log('PASS unchanged polls, paged events, role loss, revision sharing and cached file checks')
await db.close()
