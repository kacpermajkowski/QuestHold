// Image decoding belongs to Android. SQL tests check picture visibility and removal.
import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db = new PGlite()
// c2 is linked to person c later.
const [a,b,c,d,c2] = Array.from({length:5}, () => randomUUID())
await db.exec(`create role anon; create role authenticated; create role service_role;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'),('${b}'),('${c}'),('${d}'),('${c2}');`)
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort())
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
await db.exec('set role authenticated')
const call=async(user,name,op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query(`select public.qh_${name}($1,$2) as r`,[op,JSON.stringify(args)])).rows[0].r
}
const board=(user,op='list',args={})=>call(user,'board',op,{nick:user.slice(0,4),...args})
const publish=device=>call(device,'chat','publish',{bundle:JSON.stringify({device,identity:device})})
const people={}
for(const id of [a,b,c,d]) { await call(id,'device','register',{key:id,label:'A'});await publish(id);people[id]=(await board(id)).me }
const targets=async(user,args={})=>(await call(user,'faces','targets',args)).devices.map(x=>x.id).sort()
const get=async(user,...who)=>(await call(user,'faces','get',{people:who.map(x=>people[x])})).items
const put=async(user,extra={})=>{
  const id=randomUUID()
  await call(user,'faces','put',{id,body:'cipher',signature:'s',packets:Object.fromEntries((await targets(user,{all:true})).map(x=>[x,'k'])),...extra})
  return id
}

// Before joining, only the person's own devices see the picture.
const {selected:h}=await board(a,'create',{title:'Alpha'})
assert.deepEqual(await targets(b,{all:true}),[b])
await put(b,{packets:{[b]:'k',[a]:'stranger'}})
assert.deepEqual(await get(a,b),[])

// A person who waits is seen by those who can review requests, but sees nobody.
const face=await put(a)
const {code}=await board(a,'invite',{h,uses:-1,review:true})
assert.equal((await board(b,'join',{code})).faceWaiting,1)
await board(c,'join',{code});await board(a,'approve',{h,person:people[c]})
assert.deepEqual(await targets(b),[a])
await call(b,'faces','share',{id:(await board(b)).faces[people[b]],packets:{[a]:'k',[c]:'k',[d]:'k'}})
assert.deepEqual([(await get(a,b)).length,(await get(c,b)).length,(await get(d,b)).length,(await get(b,a)).length],[1,0,0,0])

// Members see each other once the owner's device shares the key.
assert.equal((await board(a)).faceWaiting,1)
assert.equal((await board(c)).faces[people[a]],undefined)
await call(a,'faces','share',{id:face,packets:{[c]:'k'}})
assert.equal((await board(c)).faces[people[a]],face)
assert.deepEqual(Object.keys((await get(c,a))[0]).sort(),['body','id','key','origin','originKey','packet','person','signature','source'])
await assert.rejects(call(a,'faces','share',{id:randomUUID(),packets:{}}),/changed/)

// A new linked device waits for the key as well.
await db.exec('reset role')
await db.query('insert into qh_private.devices(device,owner_id,label,public_key) values($1,$2,$3,$4)',[c2,people[c],'C2',c2])
await db.exec('set role authenticated')
await publish(c2)
assert.deepEqual(await targets(a),[c2])

// A new or removed picture changes the list, and leaving ends access.
const tag=(await board(c,'list',{tag:''})).tag
assert.equal((await board(c,'list',{tag})).unchanged,true)
const next=await put(a)
assert.equal((await board(c,'list',{tag})).faces[people[a]],next)
await call(a,'faces','clear')
assert.equal((await board(c)).faces[people[a]],undefined)
await put(a)
await board(a,'kick',{h,person:people[c]})
assert.deepEqual([await get(c,a),(await board(c)).faces],[[],{}])
await db.exec('set role anon')
await assert.rejects(get(a,a),/permission denied/)
await db.close()
console.log('PASS picture audiences, waiting people, new devices, changes and removal')
