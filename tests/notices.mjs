import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db = new PGlite()
// b2 is the second device of person b.
const [a,b,c,d,b2] = Array.from({length:5}, () => randomUUID())
await db.exec(`create role anon; create role authenticated; create role service_role;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'),('${b}'),('${c}'),('${d}'),('${b2}');`)
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort())
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
const admin=async sql=>{ await db.exec('reset role; '+sql+'; set role authenticated') }
await admin('select 1')
const call=async(user,name,op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query(`select public.qh_${name}($1,$2) as r`,[op,JSON.stringify(args)])).rows[0].r
}
const names={[a]:'Ala',[b]:'Bob',[c]:'Cat',[d]:'Dan'}
for(const id of [a,b,c,d]) await call(id,'device','register',{key:id,label:'A'})
const hold=(user,op,args={})=>call(user,'board',op,{nick:names[user],...args})
const {selected:h,me:keeper}=await hold(a,'create',{title:'Alpha'})
await admin(`insert into qh_private.devices(device,owner_id,label,public_key) select '${b2}',owner_id,'B2','${b2}' from qh_private.devices where device='${b}'`)
for(const device of [a,b,c,d,b2]) await call(device,'chat','publish',{bundle:JSON.stringify({device,identity:device})})

// Each device keeps its own place, like the app does.
const seen={}
const news=async(user,g=h)=>{
  const key=user+g
  const answer=await call(user,'notify','list',{h:g||null,after:seen[key]??null})
  seen[key]=answer.latest
  return answer.items
}
const short=items=>items.map(i=>`${i.type}/${i.event}`).sort()
const expect=async(user,...wanted)=>assert.deepEqual(short(await news(user)),wanted.sort(),names[user])
const quiet=async(...users)=>{ for(const user of users) await news(user) }

// Everything is on for a new Hold.
const first=await hold(a,'list')
assert.deepEqual([first.muted,first.mutedHolds,first.holds[0].silenced],[undefined,undefined,[]])

// Membership. The keeper learns about requests, the person about the decision.
const {code}=await hold(a,'invite',{h,uses:-1,review:true})
await news(a);await news(b,'')
const bob=(await hold(b,'join',{code})).me
const asked=await news(a)
assert.deepEqual([short(asked),asked[0].subject],[['request/new'],'Bob'])
await hold(a,'approve',{h,person:bob})
await expect(b,'access/accepted')
await expect(b2,'access/accepted')
await expect(b)
const cat=(await hold(c,'join',{code})).me
await expect(b)
await hold(a,'approve',{h,person:cat})
await expect(b,'member/joined')
await quiet(c,b2)
await news(d,'')
const dan=(await hold(d,'join',{code})).me
await hold(a,'reject',{h,person:dan})
assert.deepEqual((await news(d,'')).map(i=>[i.event,i.title]),[['declined','Alpha']])
await assert.rejects(news(d),/not a member/)
await expect(a)

// Quests reach those who can see them, never the person acting.
const payload=(user,id,signature='s')=>({source:user,key:user,ref:id,signature,packets:{}})
const entry=async(user,args={})=>{
  const id=args.id??randomUUID()
  await call(user,'game',args.id?'edit':'new',{h,kind:'quest',visibility:'all',config:{},...args,id,payload:payload(user,id,args.sign)})
  return id
}
const game=(user,op,id,args={})=>call(user,'game',op,{h,id,...args})
const open=await entry(a)
await expect(a);await expect(b,'quest_new/new');await expect(b2,'quest_new/new');await expect(c,'quest_new/new')
await game(b,'take',open)
await expect(a,'quest_changed/taken');await expect(c)
await game(b,'take',open)
await expect(a)
const mine=await entry(a,{recipient:bob,visibility:'private'})
await expect(b,'quest_assigned/new');await expect(c)
await entry(a,{id:mine,sign:'2',recipient:cat,visibility:'private'})
await expect(b);await expect(c,'quest_assigned/new')
await entry(a,{id:open,sign:'2'})
await expect(b,'quest_changed/edited')
await game(b,'complete',open)
await game(b,'undo',open)
await expect(a,'quest_done/done','quest_done/undone')
await expect(b);await quiet(c)
await game(a,'cancel',open)
await expect(b,'quest_changed/cancelled')
await quiet(c)
await game(a,'remove',mine)
await expect(c,'quest_changed/removed');await expect(b)

// Deadlines, outcomes and repetitions come from the server, also when someone's own request settles them.
const due=await entry(a,{recipient:bob,deadline:new Date(Date.now()+3600000),config:{penalty:true,penaltyStart:'now'}})
await quiet(a,b,c)
await admin(`update qh_private.entries set deadline=now()-interval '1 hour' where id='${due}'`)
await call(b,'game','list',{h})
await expect(b,'quest_missed/overdue','penalty_new/new')
await expect(a,'quest_missed/overdue');await expect(c,'quest_missed/overdue')
const paid=await entry(a,{recipient:bob,config:{reward:true,rewardStart:'them',validDays:5}})
await quiet(b,c)
await game(b,'complete',paid)
await expect(b);await expect(a,'quest_done/done')
const reward=(await call(b,'game','list',{h})).entries.find(e=>e.parent===paid).id
await game(b,'request',reward)
await expect(a,'reward_progress/requested')
await quiet(c)
await game(a,'start',reward)
await expect(b,'reward_progress/review')
await admin(`update qh_private.entries set finish=now()-interval '1 minute' where id='${reward}'`)
await call(b,'game','list',{h})
await expect(b,'reward_progress/redeemed');await expect(a,'reward_progress/redeemed');await expect(c)
await entry(a,{kind:'penalty',recipient:bob,visibility:'private',config:{penaltyStart:'me',minutes:60}})
await expect(b,'penalty_new/new');await expect(c)
// Handing over an overdue quest takes its penalty back, and undoing returns it.
const hand=(recipient,sign,restore)=>entry(a,{id:due,sign,recipient,deadline:'2020-01-01',config:{penalty:true,penaltyStart:'now'},restore})
await hand(cat,'3')
await expect(b,'penalty_progress/removed','quest_changed/edited');await expect(c,'quest_assigned/new')
await hand(bob,'4',true)
await expect(b,'penalty_new/new','quest_assigned/new');await expect(c,'quest_changed/edited')
await admin(`update qh_private.entries set state='executed' where parent='${due}'`)
await quiet(b,c)
await hand(cat,'5')
await hand(bob,'6',true)
await expect(b,'quest_assigned/new','quest_changed/edited');await quiet(c)
assert.equal((await call(b,'game','list',{h})).entries.find(e=>e.parent===due).state,'executed')
// One that starts at once is a single event. Otherwise the recipient asks and the giver starts it.
await entry(a,{kind:'penalty',recipient:bob,visibility:'private',config:{penaltyStart:'now'}})
await expect(b,'penalty_new/new')
const later=await entry(a,{kind:'reward',recipient:bob,visibility:'private',config:{rewardStart:'me',validDays:1}})
await quiet(a,b)
await game(b,'request',later)
await expect(a,'reward_progress/requested')
await game(a,'start',later)
await expect(b,'reward_progress/started')
await admin(`update qh_private.entries set finish=now()-interval '1 minute' where id='${later}'`)
await call(b,'game','list',{h})
await expect(b,'reward_progress/redeemed');await expect(a,'reward_progress/redeemed')

// Chat respects roles and stops once the message was read.
const role=(await hold(a,'createRole',{h,title:'Team',color:1})).holds[0].roles.find(r=>r.title==='Team').id
await hold(a,'assign',{h,role,person:bob,enabled:true})
const roles=await news(b)
assert.deepEqual([short(roles),roles[0].item],[['access/role_added'],role])
await quiet(a,c,b2)
const text='x'.repeat(40)
const send=async(user,args={})=>{
  const id=randomUUID()
  await call(user,'chat','send',{h,id,body:text,signature:text,packets:Object.fromEntries([a,b,b2].map(k=>[k,text])),...args})
  return id
}
const secret=await send(a,{role})
await expect(b,'message/new');await expect(b2,'message/new');await expect(c);await expect(a)
const read=await send(a)
await call(b,'chat','receipts',{h,states:{[read]:'read'}})
await expect(b);await expect(b2);await expect(c,'message/new')
await call(b,'chat','react',{h,id:read,emoji:'🎉'})
await expect(a,'reaction/new');await expect(c)
await call(a,'chat','pin',{h,id:secret})
await expect(b,'pin/pinned');await expect(c)
// Losing the role before the device asks also loses the event.
await send(a,{role})
await hold(a,'assign',{h,role,person:bob,enabled:false})
await expect(b,'access/role_removed')
// A long conversation must not push out other events.
await quiet(a,b,c)
await entry(c)
for(let i=0;i<35;i++) await send(c)
const long=await news(b)
assert.equal(long.filter(i=>i.type==='message').length,30)
assert.equal(long.filter(i=>i.type==='quest_new').length,1)

// Only the Keeper turns a type off, for everyone in that Hold. Nobody chooses for themselves.
const set=(user,op,type,on,g)=>call(user,'notify',op,{type,on,h:g})
await assert.rejects(set(b,'send','quest_new',false,h),/denied/)
await assert.rejects(set(d,'send','quest_new',false,h),/not a member/)
await assert.rejects(set(a,'send','quest_new',false),/denied/)
await assert.rejects(set(a,'send','nothing',false,h),/invalid action/)
await assert.rejects(set(a,'send','quest_new',null,h),/invalid action/)
for(const user of [a,b]) for(const g of [h,undefined]) await assert.rejects(set(user,'receive','quest_new',false,g),/invalid action/)
const {selected:other}=await hold(a,'create',{title:'Beta'})
const {code:enter}=await hold(a,'invite',{h:other,uses:-1,review:false})
await hold(b,'join',{code:enter})
await quiet(a,b,b2,c);await news(b,other);await news(b2,other)
const both=async()=>{ await entry(a);await entry(a,{h:other}) }

await set(a,'send','quest_new',false,h)
await both()
await expect(b);await expect(c)
assert.deepEqual(short(await news(b,other)),['quest_new/new'])
await set(a,'send','quest_new',true,h)
await expect(b)

// A type turned off before the device asks is not delivered either.
await both()
await set(a,'send','quest_new',false,h)
await expect(b);await expect(b2)
await set(a,'send','quest_new',true,h)
await quiet(c)

// The Keeper's choice wakes every member.
const woken=async()=>{
  await db.exec('reset role; set role service_role')
  const batch=(await db.query('select public.qh_dispatch() as r')).rows[0].r
  await db.query('select public.qh_dispatch($1)',[JSON.stringify(batch)])
  await db.exec('reset role; set role authenticated')
  return batch.map(i=>i.token).sort()
}
for(const [device,token] of [[a,'a'],[b,'b'],[b2,'b2'],[c,'c']]) {
  await db.query("select set_config('qh.user',$1,false)",[device])
  await db.query('select public.qh_register_push($1)',[token])
}
await woken()
await set(a,'send','pin',false,h)
assert.deepEqual(await woken(),['b','b2','c'])
await call(b,'chat','react',{h,id:read,emoji:'😂'})
assert.deepEqual(await woken(),['a'])

// People hear that they lost a Hold, although they can no longer read it.
await news(b,'');await news(c,'');await quiet(a,b,c)
await hold(a,'transfer',{h,person:bob})
await expect(b,'access/keeper');await expect(c,'member/keeper')
await hold(b,'kick',{h,person:cat})
assert.deepEqual((await news(c,'')).map(i=>i.event),['removed'])
await expect(a,'member/removed')
await news(a,'')
await hold(b,'delete',{h})
assert.deepEqual((await news(a,'')).map(i=>[i.event,i.title]),[['deleted','Alpha']])
await assert.rejects(db.query('select * from qh_private.notices'),/permission denied/)
console.log('PASS notification defaults, audiences, Keeper choices, linked devices and lost Holds')
await db.close()
