// Local alarm scheduling needs Android and is tested separately in ReminderScheduleTest.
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
const dates=await db.query(`select
  qh_private.advance_date('2024-01-31 12:00Z','{"unit":"month","every":1}',2)='2024-03-31 12:00Z' as march,
  qh_private.advance_date('2024-03-30 12:00Z','{"unit":"day","every":1,"zone":"Europe/Warsaw"}',1)='2024-03-31 11:00Z' as dst`)
assert.deepEqual(dates.rows[0],{march:true,dst:true})
for(const [start,unit,every,steps,expected] of [
  ['2024-02-29 12:00Z','year',1,1,'2025-02-28 12:00Z'],
  ['2024-02-29 12:00Z','year',1,4,'2028-02-29 12:00Z'],
  ['2024-01-31 12:00Z','month',1,1,'2024-02-29 12:00Z'],
  ['2024-03-24 12:00Z','week',1,1,'2024-03-31 11:00Z'],
  ['2024-10-26 12:00Z','day',1,1,'2024-10-27 13:00Z'],
  ['2024-03-31 00:30Z','hour',1,1,'2024-03-31 01:30Z']
]) {
  const {rows}=await db.query('select qh_private.advance_date($1,$2,$3)=$4::timestamptz as ok',
    [start,JSON.stringify({unit,every,zone:'Europe/Warsaw'}),steps,expected])
  assert.ok(rows[0].ok,unit+' '+start)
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
const board=await hold(a,'list')
const owner=board.me
const def=board.holds[0].roles.at(-1).id
assert.ok(board.holds[0].members.find(m=>m.person===owner).roles.includes(def))
await hold(a,'rules',{h,role:def,key:'sendRole',value:'no'})
assert.ok((await hold(a,'list')).holds[0].rights.sendRole>0)
const everyone={id:randomUUID(),role:def,body:'x'.repeat(64),signature:'s'.repeat(64),packets:{[a]:'a'.repeat(64)}}
const priorEpoch=(await chat(a,'list')).epoch
const team=(await hold(a,'createRole',{h,title:'Team',color:1})).holds[0].roles[0].id
await hold(a,'assign',{h,role:team,person,enabled:true})
await hold(a,'assign',{h,role:team,person,enabled:false})
await hold(a,'assign',{h,role:team,person,enabled:true})
const scopedId=randomUUID()
await chat(a,'send',{...everyone,id:scopedId,role:team,packets:{[a]:everyone.body,[b]:'qh2.'+everyone.body}})
assert.ok((await chat(b,'list')).items[0].packet)
await hold(a,'assign',{h,role:team,person,enabled:false})
await hold(a,'assign',{h,role:team,person,enabled:true})
assert.equal((await chat(b,'list')).items[0].packet,null)
const epoch=(await chat(a,'list')).epoch
assert.ok(epoch && epoch!==priorEpoch)
await assert.rejects(chat(b,'send',{...everyone,epoch:priorEpoch}),/audience changed/)
await chat(b,'send',{...everyone,epoch})
assert.equal((await chat(a,'list')).defaultRole,def)
const first=(await chat(a,'list')).items[0]
await chat(a,'receipts',{states:{[first.id]:'read'},versions:{[first.id]:'older revision'}})
assert.equal((await chat(a,'list')).items[0].receipts,null)
await chat(a,'send',{...everyone,id:randomUUID(),role:null})
const newest=(await chat(a,'list',{limit:1})).items[0]
const older=await chat(a,'list',{limit:1,before:newest.sent,beforeId:newest.id})
assert.equal(older.items[0].id,first.id)
const editable=await create()
const edit=(baseSignature,signature)=>game(a,'edit',{
  id:editable,visibility:'all',
  payload:{ref:editable,source:a,key:a,packets:{},baseSignature,signature}
})
await edit(undefined,'first')
await edit('first','second')
await assert.rejects(edit('first','stale'),/quest changed/)
const saved=(await list()).find(x=>x.id===editable).data
assert.equal(saved.signature,'second')
assert.ok(!('baseSignature' in saved))
const personal=await create({},{recipient:owner})
await game(a,'take',{id:personal})
await game(a,'complete',{id:personal})
const delegated=await create({},{giver:person})
await assert.rejects(game(c,'cancel',{id:delegated}),/quest action/)
await game(b,'cancel',{id:delegated})
const id=await create()
await game(b,'take',{id})
await game(c,'complete',{id})
await assert.rejects(game(b,'complete',{id}))
const late=await create({},{recipient:person,deadline:'2020-01-01',visibility:'private'})
assert.ok(!(await list(c)).some(x=>x.id===late))
assert.equal((await list()).find(x=>x.id===late).overdue,true)
await game(b,'complete',{id:late})
assert.equal((await list()).find(x=>x.id===late).state,'late')
const overdueAt=(await list()).find(x=>x.id===late).overdue_at
assert.equal(Date.parse(overdueAt),Date.parse('2020-01-01'))
// Only quests exist, also for a request from an older app.
for(const kind of ['reward','penalty']) await assert.rejects(create({[kind+'Start']:'them'},{kind,recipient:person}),/invalid action/)
for(const op of ['start','request','contest','shorten','finish']) await assert.rejects(game(a,op,{id:editable}),/quest action/)
for(const [unit,max] of Object.entries({hour:167,day:30,week:53,month:11,year:1})) {
  await assert.rejects(create({repeat:true,unit,every:max+1,schedule:'fixed'}),/period/)
  await assert.rejects(create({repeat:true,unit,every:0,schedule:'fixed'}),/period/)
  await create({repeat:true,unit,every:max,schedule:'fixed'})
}
const alarm={id:randomUUID(),type:'before',min:20}
const due=new Date(Date.now()-10000)
const series=await create({repeat:true,unit:'day',every:1,schedule:'fixed',autoFail:true,alarms:[alarm]},
  {recipient:person,deadline:due})
const occurrences=async id=>(await list()).filter(x=>x.data.ref===id)
const fixed=await occurrences(series)
assert.equal(fixed.length,2)
assert.equal(fixed.find(x=>x.id===series).state,'failed')
const next=fixed.find(x=>x.id!==series)
assert.equal(next.state,'active')
assert.equal(Date.parse(next.created),due.getTime())
assert.equal(Date.parse(next.deadline),due.getTime()+86400000)
assert.deepEqual(next.config.alarms,[alarm])
assert.equal((await occurrences(series)).length,2)
const after=await create({repeat:true,unit:'hour',every:1,schedule:'after'})
await game(b,'complete',{id:after})
assert.equal((await occurrences(after)).length,1)
await db.exec('reset role')
await db.query("update qh_private.entries set changed=now()-interval '61 minutes' where id=$1",[after])
await db.exec('set role authenticated')
const reopened=await occurrences(after)
assert.equal(reopened.length,2)
assert.equal(reopened.find(x=>x.id!==after).state,'active')
assert.equal(reopened.find(x=>x.id!==after).deadline,null)

// Undo: only the person who marked the quest, its creator or the Keeper, within 24 hours.
const entry=async id=>(await list()).find(x=>x.id===id)
const age=async(id,span)=>{
  await db.exec('reset role')
  await db.query('update qh_private.entries set changed=now()-$2::interval where id=$1',[id,span])
  await db.exec('set role authenticated')
}
const slip=await create()
await assert.rejects(game(b,'undo',{id:slip}),/quest action/)
await game(b,'complete',{id:slip})
await assert.rejects(game(c,'undo',{id:slip}),/undo person/)
await game(b,'undo',{id:slip})
const back=await entry(slip)
assert.deepEqual([back.state,back.completed_by,back.done_by],['active',null,null])
await assert.rejects(game(b,'undo',{id:slip}),/quest action/)
await game(b,'complete',{id:slip})
await age(slip,'24 hours 1 second')
for(const user of [a,b]) await assert.rejects(game(user,'undo',{id:slip}),/undo time/)
await age(slip,'23 hours 59 minutes')
await game(b,'undo',{id:slip})
// Being the giver or questee is not enough. Being the Keeper is.
const made=randomUUID()
await game(c,'new',{visibility:'all',config:{},recipient:person,id:made,payload:{source:c,key:c,ref:made,packets:{}}})
await game(b,'complete',{id:made})
await game(a,'undo',{id:made})
await game(b,'complete',{id:made})
await game(c,'undo',{id:made})
await game(a,'complete',{id:made})
assert.deepEqual([(await entry(made)).completed_by,(await entry(made)).done_by],[person,owner])
await assert.rejects(game(b,'undo',{id:made}),/undo person/)
await game(a,'undo',{id:made})
const lent=await create({},{giver:person})
await game(c,'complete',{id:lent})
await assert.rejects(game(b,'undo',{id:lent}),/undo person/)
await game(a,'undo',{id:lent})
// A late quest returns overdue. Other endings cannot be undone.
const missed=await create({},{recipient:person,deadline:'2020-01-01'})
await game(b,'complete',{id:missed})
await game(b,'undo',{id:missed})
assert.deepEqual([(await entry(missed)).state,(await entry(missed)).overdue],['active',true])
await game(a,'cancel',{id:missed})
await assert.rejects(game(a,'undo',{id:missed}),/quest action/)
// A repetition that already appeared is not created again.
await game(b,'undo',{id:after})
await game(b,'complete',{id:after})
await age(after,'61 minutes')
assert.equal((await occurrences(after)).length,2)

// Only the giver and the Keeper edit.
const change=(user,id,opts={})=>game(user,'edit',{id,visibility:'all',config:{},payload:{source:user,key:user,ref:id,packets:{}},...opts})
await change(c,made,{recipient:person})
await assert.rejects(change(b,made),/edit/)
await assert.rejects(game(b,'cancel',{id:made}),/quest action/)
// The quest stays from its giver, also when the request names someone else. The content is signed by the Keeper.
const maker=(await hold(c,'list')).me
for(const giver of [undefined,owner,person]) {
  await change(a,made,{recipient:owner,deadline:'2126-01-01',...(giver?{giver}:{})})
  const row=await entry(made)
  assert.deepEqual([row.giver,row.creator,row.recipient,row.data.source],[maker,maker,owner,a])
}
// The payload must still come from the device that sends it.
await assert.rejects(change(a,made,{payload:{source:c,key:c,ref:made,packets:{}}}),/origin/)
// The giver can go on editing it, and the Keeper can cancel it.
await change(c,made,{recipient:person})
await game(a,'cancel',{id:made})
assert.equal((await entry(made)).state,'cancelled')
await assert.rejects(change(a,made),/edit/)

// Someone else gets an overdue quest. It stays overdue and only the new person can complete it.
const other=(await hold(a,'list')).holds[0].members.find(m=>![owner,person].includes(m.person)).person
const moved=await create({},{recipient:person,deadline:'2020-01-01'})
await game(a,'list')
await change(a,moved,{recipient:other,deadline:'2020-01-01'})
assert.deepEqual([(await entry(moved)).recipient,(await entry(moved)).overdue],[other,true])
await assert.rejects(game(b,'complete',{id:moved}),/quest action/)
await game(c,'complete',{id:moved})
assert.equal((await entry(moved)).state,'late')
// The Keeper can edit a quest from someone who left. Nobody who left can be made a giver.
const orphan=await create({},{giver:other})
await hold(c,'leave',{h})
await change(a,orphan,{recipient:person})
assert.deepEqual([(await entry(orphan)).giver,(await entry(orphan)).recipient],[other,person])
await assert.rejects(create({},{giver:other}),/member/)
console.log('PASS completion, undo, late finish, visibility, reassigning, recurrence bounds, DST and reminder renewal')
await db.close()
