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
 await game(a,'new',{kind:'quest',visibility:'all',config,id,payload:{source:a,key:a,ref:id,packets:{}},...opts})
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
for(const kind of ['reward','penalty']) {
  const config={[kind+'Start']:'them'}
  await assert.rejects(create(config,{kind,recipient:owner}),/yourself/)
  await assert.rejects(create({[kind]:true,...config},{recipient:owner,deadline:'2030-01-01'}),/self-assigned/)
}
await assert.rejects(create({rewardStart:'them'},{kind:'reward',giver:person,recipient:owner}),/yourself/)
await assert.rejects(create({rewardStart:'them'},{kind:'reward',giver:person,recipient:person}),/yourself/)
const editable=await create()
const edit=(baseSignature,signature)=>game(a,'edit',{
  id:editable,kind:'quest',visibility:'all',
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
const open=await create({reward:true,rewardStart:'them'})
await game(a,'complete',{id:open})
assert.ok(!(await list()).some(x=>x.parent===open))
const delegated=await create({},{giver:person})
await assert.rejects(game(a,'cancel',{id:delegated}))
await game(b,'cancel',{id:delegated})
const id=await create({reward:true,rewardStart:'them'})
await game(b,'take',{id})
await game(c,'complete',{id})
await assert.rejects(game(b,'complete',{id}))
const reward=(await list()).find(x=>x.kind==='reward')
assert.ok(reward)
await game(a,'start',{id:reward.id})
await game(c,'contest',{id:reward.id})
await game(c,'start',{id:reward.id})
assert.equal((await list()).find(x=>x.kind==='reward').state,'redeemed')
const late=await create({reward:true,penalty:true,rewardStart:'them',penaltyStart:'me',minutes:120},{recipient:person,deadline:'2020-01-01',visibility:'private'})
assert.ok(!(await list(c)).some(x=>x.id===late))
const penalty=(await list()).find(x=>x.kind==='penalty')
await assert.rejects(game(b,'start',{id:penalty.id}),/start/)
await game(a,'start',{id:penalty.id})
await assert.rejects(game(a,'shorten',{id:penalty.id,minutes:130}))
await game(a,'shorten',{id:penalty.id,minutes:60})
await game(a,'finish',{id:penalty.id})
await game(b,'complete',{id:late})
assert.equal((await list()).find(x=>x.id===late).state,'late')
assert.equal((await list()).filter(x=>x.kind==='penalty').length,1)
assert.equal((await list()).filter(x=>x.parent===late && x.kind==='reward').length,0)
const overdueAt=(await list()).find(x=>x.id===late).overdue_at
assert.equal(Date.parse(overdueAt),Date.parse('2020-01-01'))
const shortened=await create({penaltyStart:'me',minutes:30},{kind:'penalty',recipient:person,visibility:'private'})
await game(a,'start',{id:shortened})
await game(a,'shorten',{id:shortened,minutes:0})
await db.exec('reset role')
const immediate=await db.query('select state from qh_private.entries where id=$1',[shortened])
assert.equal(immediate.rows[0].state,'executed')
await db.exec('set role authenticated')
await assert.rejects(game(a,'finish',{id:shortened}))
assert.equal((await list()).find(x=>x.id===shortened).state,'executed')
const timed=await create({penaltyStart:'them',minutes:120},{kind:'penalty',recipient:person,visibility:'private'})
await game(b,'start',{id:timed})
async function advancePastFinish(id) {
 await db.exec('reset role')
 await db.query("update qh_private.entries set finish=now()-interval '1 second' where id=$1",[id])
 await db.exec('set role authenticated')
}
const running=(await list()).find(x=>x.id===timed)
assert.equal(running.state,'running')
assert.equal(Date.parse(running.finish)-Date.parse(running.changed),120*60000)
await assert.rejects(game(b,'start',{id:timed}))
await advancePastFinish(timed)
assert.equal((await list()).find(x=>x.id===timed).state,'executed')
const expires=await create({rewardStart:'them',validDays:1},{kind:'reward',recipient:person,visibility:'private'})
await db.exec('reset role')
await db.query("update qh_private.entries set deadline=now()-interval '1 second' where id=$1",[expires])
await db.exec('set role authenticated')
assert.equal((await list()).find(x=>x.id===expires).state,'expired')
const later=await create({rewardStart:'them'},{kind:'reward',recipient:person,visibility:'private'})
await game(a,'start',{id:later})
const review=(await list()).find(x=>x.id===later)
assert.equal(review.state,'review')
assert.equal(Date.parse(review.finish)-Date.parse(review.changed),14*86400000)
await advancePastFinish(later)
assert.equal((await list()).find(x=>x.id===later).state,'redeemed')
const settings=retry=>hold(a,'settings',{h,title:'Alpha',icon:'',description:'',capacity:8,retry})
const crossing=await create({rewardStart:'them',validDays:1},{kind:'reward',recipient:person,visibility:'private'})
await game(a,'start',{id:crossing})
await db.exec('reset role')
await db.query("update qh_private.entries set deadline=now()-interval '1 second' where id=$1",[crossing])
await db.exec('set role authenticated')
assert.equal((await list(b)).find(x=>x.id===crossing).state,'review')
await game(b,'contest',{id:crossing})
assert.equal((await list()).find(x=>x.id===crossing).state,'expired')
await assert.rejects(game(b,'start',{id:crossing}))
const cancelled=await create({penaltyStart:'me',minutes:10},{kind:'penalty',recipient:person,visibility:'private'})
await game(a,'start',{id:cancelled})
await assert.rejects(game(b,'cancel',{id:cancelled}))
await game(a,'cancel',{id:cancelled})
assert.equal((await list(b)).find(x=>x.id===cancelled).state,'cancelled')
await assert.rejects(game(a,'finish',{id:cancelled}))
await settings(false)
{
  const entry=await create({rewardStart:'them'},{kind:'reward',recipient:person,visibility:'private'})
  await game(b,'request',{id:entry})
  assert.equal((await list()).find(x=>x.id===entry).requested,true)
  await game(a,'start',{id:entry})
  await assert.rejects(game(a,'start',{id:entry}))
  await game(b,'contest',{id:entry})
  const restored=(await list()).find(x=>x.id===entry)
  assert.equal(restored.state,'active')
  assert.equal(restored.finish,null)
  assert.equal(restored.disputed,true)
  await assert.rejects(game(a,'start',{id:entry}))
  await settings(true)
  await game(a,'start',{id:entry})
  assert.equal((await list()).find(x=>x.id===entry).state,'review')
  await game(b,'start',{id:entry})
  assert.equal((await list()).find(x=>x.id===entry).state,'redeemed')
  await settings(false)
}
for(const [unit,max] of Object.entries({hour:167,day:30,week:53,month:11,year:1})) {
  await assert.rejects(create({repeat:true,unit,every:max+1,schedule:'fixed'}),/period/)
  await assert.rejects(create({repeat:true,unit,every:0,schedule:'fixed'}),/period/)
  await create({repeat:true,unit,every:max,schedule:'fixed'})
}
const cancelQuest=await create({penalty:true,reward:true,penaltyStart:'now',rewardStart:'them'},{recipient:person,deadline:new Date(Date.now()+3600000)})
await game(a,'cancel',{id:cancelQuest})
assert.ok(!(await list()).some(x=>x.parent===cancelQuest))
const alarm={id:randomUUID(),type:'cycle',min:20,sound:'quiet'}
const due=new Date(Date.now()-10000)
const series=await create({repeat:true,unit:'day',every:1,schedule:'fixed',autoFail:true,penalty:true,penaltyStart:'now',alarms:[alarm]},
  {recipient:person,deadline:due})
const occurrences=async id=>(await list()).filter(x=>x.kind==='quest' && x.data.ref===id)
const fixed=await occurrences(series)
assert.equal(fixed.length,2)
assert.equal(fixed.find(x=>x.id===series).state,'failed')
const next=fixed.find(x=>x.id!==series)
assert.equal(next.state,'active')
assert.equal(Date.parse(next.created),due.getTime())
assert.equal(Date.parse(next.deadline),due.getTime()+86400000)
assert.equal(Date.parse(next.config.alarms[0].started),Date.parse(next.created))
assert.equal((await occurrences(series)).length,2)
assert.equal((await list()).filter(x=>x.parent===series && x.kind==='penalty').length,1)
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

// Undo: only the person who marked the quest or its creator, within 24 hours.
const entry=async id=>(await list()).find(x=>x.id===id)
const age=async(id,span)=>{
  await db.exec('reset role')
  await db.query('update qh_private.entries set changed=now()-$2::interval where id=$1',[id,span])
  await db.exec('set role authenticated')
}
const rewards=async id=>(await list()).filter(x=>x.parent===id && x.kind==='reward')
const slip=await create({reward:true,rewardStart:'them'})
await assert.rejects(game(b,'undo',{id:slip}),/quest action/)
await game(b,'complete',{id:slip})
assert.equal((await rewards(slip)).length,1)
await assert.rejects(game(c,'undo',{id:slip}),/undo person/)
await game(b,'undo',{id:slip})
const back=await entry(slip)
assert.deepEqual([back.state,back.completed_by,back.done_by],['active',null,null])
assert.equal((await rewards(slip)).length,0)
await assert.rejects(game(b,'undo',{id:slip}),/quest action/)
// A redeemed reward stays, and completing again gives no second one.
await game(b,'complete',{id:slip})
await game(b,'start',{id:(await rewards(slip))[0].id})
await game(a,'undo',{id:slip})
assert.deepEqual((await rewards(slip)).map(x=>x.state),['redeemed'])
await game(b,'complete',{id:slip})
assert.equal((await rewards(slip)).length,1)
await age(slip,'24 hours 1 second')
for(const user of [a,b]) await assert.rejects(game(user,'undo',{id:slip}),/undo time/)
await age(slip,'23 hours 59 minutes')
await game(b,'undo',{id:slip})
// Being the Keeper, giver or questee is not enough.
const made=randomUUID()
await game(c,'new',{kind:'quest',visibility:'all',config:{},recipient:person,id:made,payload:{source:c,key:c,ref:made,packets:{}}})
await game(b,'complete',{id:made})
await assert.rejects(game(a,'undo',{id:made}),/undo person/)
await game(c,'undo',{id:made})
await game(a,'complete',{id:made})
assert.deepEqual([(await entry(made)).completed_by,(await entry(made)).done_by],[person,owner])
await assert.rejects(game(b,'undo',{id:made}),/undo person/)
await game(a,'undo',{id:made})
const lent=await create({},{giver:person})
await game(c,'complete',{id:lent})
await assert.rejects(game(b,'undo',{id:lent}),/undo person/)
await game(a,'undo',{id:lent})
// A late quest returns overdue with its one penalty. Other endings cannot be undone.
const missed=await create({penalty:true,penaltyStart:'now'},{recipient:person,deadline:'2020-01-01'})
await game(b,'complete',{id:missed})
await game(b,'undo',{id:missed})
assert.deepEqual([(await entry(missed)).state,(await entry(missed)).overdue],['active',true])
assert.equal((await list()).filter(x=>x.parent===missed).length,1)
await game(a,'cancel',{id:missed})
await assert.rejects(game(a,'undo',{id:missed}),/quest action/)
// A repetition that already appeared is not created again.
await game(b,'undo',{id:after})
await game(b,'complete',{id:after})
await age(after,'61 minutes')
assert.equal((await occurrences(after)).length,2)

// Only the giver edits, not even the Keeper.
const change=(user,id,opts={})=>game(user,'edit',{id,kind:'quest',visibility:'all',config:{},payload:{source:user,key:user,ref:id,packets:{}},...opts})
await assert.rejects(change(a,made),/edit/)
await change(c,made,{recipient:person})
await assert.rejects(change(b,made),/edit/)

// Someone else gets an overdue quest: the penalty goes away, the reward stays lost and no second penalty comes.
const other=(await hold(a,'list')).holds[0].members.find(m=>![owner,person].includes(m.person)).person
const penalties=async id=>(await list()).filter(x=>x.parent===id && x.kind==='penalty')
const stakes={reward:true,penalty:true,rewardStart:'them',penaltyStart:'now',minutes:1440,validDays:7}
const moved=await create(stakes,{recipient:person,deadline:'2020-01-01'})
const [given]=await penalties(moved)
assert.deepEqual([given.state,Date.parse(given.finish)-Date.parse(given.created)],['running',86400000])
await change(a,moved,{recipient:person,deadline:'2020-01-01',config:stakes})
assert.equal((await penalties(moved)).length,1)
await change(a,moved,{recipient:other,deadline:'2020-01-01',config:stakes})
assert.equal((await penalties(moved)).length,0)
const events=async()=>{
  await db.query("select set_config('qh.user',$1,false)",[b])
  const all=(await db.query('select public.qh_events($1,$2) as r',['list',JSON.stringify({h})])).rows[0].r.entries
  return all.filter(x=>x.id===given.id).map(x=>!!x.deleted)
}
// The chat keeps no trace of it.
assert.deepEqual(await events(),[])
// Nobody but the giver can bring it back, and only to the person who had it.
for(const user of [b,c]) await assert.rejects(change(user,moved,{recipient:person,deadline:'2020-01-01',config:stakes,restore:true}),/edit/)
// An immediate undo returns the same penalty, with the time it had left.
await change(a,moved,{recipient:person,deadline:'2020-01-01',config:stakes,restore:true})
assert.deepEqual((await penalties(moved)).map(x=>[x.id,x.recipient,x.state,x.finish]),[[given.id,person,'running',given.finish]])
assert.deepEqual(await events(),[false])
await change(a,moved,{recipient:other,deadline:'2020-01-01',config:stakes})
await change(a,moved,{recipient:null,config:{},restore:true})
await change(a,moved,{recipient:person,deadline:'2020-01-01',config:stakes,restore:true})
assert.equal((await penalties(moved)).length,0)
const erased=await create(stakes,{recipient:person,deadline:'2020-01-01'})
await game(a,'remove',{id:(await penalties(erased))[0].id})
await change(a,erased,{recipient:other,deadline:'2020-01-01',config:stakes})
await change(a,erased,{recipient:person,deadline:'2020-01-01',config:stakes,restore:true})
assert.equal((await penalties(erased)).length,0)
const stale=await create(stakes,{recipient:person,deadline:'2020-01-01'})
await change(a,stale,{recipient:other,deadline:'2020-01-01',config:stakes})
await db.exec('reset role')
await db.query("update qh_private.withdrawn set at=now()-interval '11 minutes'")
await db.exec('set role authenticated')
await change(a,stale,{recipient:person,deadline:'2030-01-01',config:stakes,restore:true})
assert.equal((await penalties(stale)).length,0)
await change(a,moved,{recipient:null,config:{reward:true,rewardStart:'them'}})
assert.equal((await entry(moved)).overdue,true)
await game(c,'complete',{id:moved})
assert.equal((await rewards(moved)).length,0)
await assert.rejects(create(stakes,{deadline:'2030-01-01'}),/penalty/)

// Who starts a reward or penalty, and how long it runs.
const day=86400000
const grant=(kind,mode,config={})=>create({[kind+'Start']:mode,...config},{kind,recipient:person})
for(const kind of ['reward','penalty']) {
  const days=kind==='reward'?{validDays:3}:{minutes:3*1440}
  const now=await entry(await grant(kind,'now',days))
  assert.deepEqual([now.state,now.deadline,Date.parse(now.finish)-Date.parse(now.created)],['running',null,3*day])
  const endless=await grant(kind,'now')
  assert.deepEqual([(await entry(endless)).state,(await entry(endless)).finish],['running',null])
  await assert.rejects(game(c,'finish',{id:endless}))
  await game(a,'finish',{id:endless})
  assert.equal((await entry(endless)).state,kind==='reward'?'redeemed':'executed')
  await advancePastFinish(now.id)
  assert.equal((await entry(now.id)).state,kind==='reward'?'redeemed':'executed')
  // The giver starts it. The recipient can only ask, and nothing expires before.
  const mine=await grant(kind,'me',days)
  assert.deepEqual([(await entry(mine)).state,(await entry(mine)).deadline],['active',null])
  await assert.rejects(game(b,'start',{id:mine}),/start/)
  await game(b,'request',{id:mine})
  assert.equal((await entry(mine)).requested,true)
  await game(a,'start',{id:mine})
  const started=await entry(mine)
  assert.deepEqual([started.state,Date.parse(started.finish)-Date.parse(started.changed)],['running',3*day])
  await assert.rejects(game(a,'start',{id:mine}))
}
// The recipient of a running reward can end it, the one of a running penalty cannot.
const strict=await grant('penalty','now')
await assert.rejects(game(b,'finish',{id:strict}))
const enjoyed=await grant('reward','now')
await game(b,'finish',{id:enjoyed})
assert.equal((await entry(enjoyed)).state,'redeemed')
// The Keeper starts what someone else gave, unless it is theirs.
const lend=async (config,kind,recipient)=>{
  const id=randomUUID()
  await game(c,'new',{kind,visibility:'all',config,recipient,id,payload:{source:c,key:c,ref:id,packets:{}}})
  return id
}
const theirs=await lend({penaltyStart:'me'},'penalty',person)
await game(a,'start',{id:theirs})
assert.equal((await entry(theirs)).state,'running')
for(const kind of ['penalty','reward']) {
  const own=await lend({[kind+'Start']:'me'},kind,owner)
  await assert.rejects(game(a,'start',{id:own}),/start/)
}
// The recipient decides, at once and without a review.
const free=await grant('penalty','them',{minutes:1440})
await assert.rejects(game(a,'start',{id:free}),/start/)
await assert.rejects(game(a,'request',{id:free}))
await game(b,'start',{id:free})
assert.equal((await entry(free)).state,'running')
const waiting=await entry(await grant('reward','them',{validDays:2}))
assert.deepEqual([waiting.state,Date.parse(waiting.deadline)-Date.parse(waiting.created)],['active',2*day])
await game(b,'start',{id:waiting.id})
assert.equal((await entry(waiting.id)).state,'redeemed')
// The same choices for the reward of a quest. Undoing takes back a running one.
for(const [mode,state] of [['now','running'],['them','active'],['me','active']]) {
  const id=await create({reward:true,rewardStart:mode,validDays:2})
  await game(b,'complete',{id})
  const [prize]=await rewards(id)
  assert.deepEqual([prize.state,!!prize.deadline,!!prize.finish],[state,mode==='them',mode==='now'])
  await game(b,'undo',{id})
  assert.equal((await rewards(id)).length,0)
}
for(const kind of ['reward','penalty']) await assert.rejects(create({},{kind,recipient:person}),/start mode/)
for(const config of [{reward:true},{penalty:true},{rewardStart:'later'},{penaltyStart:null},{penaltyStart:'now',minutes:0},{penaltyStart:'now',minutes:99999999},{rewardStart:'now',validDays:0},{rewardStart:'now',validDays:99999}])
  await assert.rejects(create(config),/start mode|duration/)
console.log('PASS completion, undo, reward, objection, timed penalty, late finish, visibility, start choices, reassigning, recurrence bounds, DST and reminder renewal')
await db.close()
