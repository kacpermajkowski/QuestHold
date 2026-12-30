// Client upgrades need installed app versions. This fixture checks the SQL migration alone.
// What the migration that leaves only quests deletes, and what it must keep.
import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db=new PGlite()
const [a,b]=Array.from({length:2},()=>randomUUID())
await db.exec(`create role anon; create role authenticated; create role service_role;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'),('${b}');`)
const files=readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort()
const apply=async names=>{ for(const name of names) await db.exec(readFileSync('supabase/migrations/'+name,'utf8')) }
const place=files.indexOf('202612260001_quests_only.sql')
await apply(files.slice(0,place))
const call=async(user,name,op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query(`select public.qh_${name}($1,$2) as r`,[op,JSON.stringify(args)])).rows[0].r
}
const rows=async(sql,args)=>(await db.query(sql,args)).rows
for(const id of [a,b]) await call(id,'device','register',{key:id,label:'A'})
const {selected:h}=await call(a,'hold','create',{title:'Alpha',nick:'a'})
const {code}=await call(a,'hold','invite',{h,uses:-1,review:false,nick:'a'})
const person=(await call(b,'hold','join',{code,nick:'b'})).me
const make=async(config,args={},id=randomUUID(),op='new')=>{
  await call(a,'game',op,{h,id,kind:'quest',visibility:'all',config,payload:{source:a,key:a,ref:id,packets:{},signature:randomUUID()},...args})
  return id
}
const alarm={id:randomUUID(),type:'cycle',min:20}
const stakes={reward:true,penalty:true,rewardStart:'them',penaltyStart:'now',validDays:3,rewardDays:2,minutes:60}
const series=await make({...stakes,repeat:true,unit:'day',every:1,schedule:'fixed',zone:'UTC',autoFail:true,alarms:[alarm]},{recipient:person,deadline:new Date(Date.now()+3600000)})
const paid=await make(stakes,{recipient:person,deadline:'2030-01-01'})
await call(b,'game','complete',{h,id:paid})
const late=await make(stakes,{recipient:person,deadline:'2020-01-01'})
await make({...stakes,autoFail:true},{recipient:person,deadline:'2020-01-01'},late,'edit')
const given=await make({penaltyStart:'now',minutes:60},{kind:'penalty',recipient:person})
await call(a,'game','remove',{h,id:given})
for(const type of ['reward_new','pin']) await call(a,'notify','send',{h,type,on:false})
const quests=`select id,creator,giver,recipient,visibility,state,deadline,changed,payload,overdue,overdue_at,completed_by,done_by,series,series_slot from qh_private.entries where id=any($1) order by id`
const before=await rows(quests,[[series,paid,late]])
const count=async where=>(await rows(`select count(*)::int as n from ${where}`))[0].n
assert.ok(await count("qh_private.entries where kind<>'quest'")>=2)
assert.ok(await count("qh_private.event_history where snapshot->>'kind'='penalty'")>=1)
const kept=await count("qh_private.event_history where snapshot->>'kind'='quest'")
const news=await count("qh_private.notices where type not like 'reward%' and type not like 'penalty%'")
const total=await count("qh_private.entries where kind='quest'")
const {key_epoch}=(await rows('select key_epoch from qh_private.holds'))[0]

await apply(files.slice(place,place+1))
assert.deepEqual(await rows(quests,[[series,paid,late]]),before)
assert.equal(await count('qh_private.entries'),total)
assert.equal(await count('qh_private.event_history'),kept)
assert.equal(await count('qh_private.notices'),news)
const [quest]=await rows('select config from qh_private.entries where id=$1',[series])
assert.deepEqual(Object.keys(quest.config).sort(),['alarms','autoFail','every','repeat','schedule','unit','zone'])
assert.equal(quest.config.alarms[0].id,alarm.id)
const [state]=await rows('select key_epoch,silenced from qh_private.holds')
assert.deepEqual(state,{key_epoch,silenced:['pin']})
const [role]=await rows('select rules from qh_private.roles')
assert.equal(Object.keys(role.rules).length,39)
assert.ok(!Object.keys(role.rules).some(key=>/reward|penalty|otherGiver/i.test(key)))
const {entries}=await call(b,'game','list',{h})
assert.ok(entries.every(e=>!['kind','parent','disputed','finish','requested','prior_loss'].some(key=>key in e)))
assert.ok((await call(b,'events','list',{h,paged:true})).history.every(e=>!('kind' in e) && !Object.keys(e.config).some(key=>/reward|penalty/i.test(key))))
const left=await rows(`select p.proname from pg_proc p join pg_namespace n on n.oid=p.pronamespace
  where n.nspname in ('public','qh_private') and p.prosrc ~* '(reward|penalt|disputed|prior_loss|\\mretry\\M)' order by 1`)
assert.deepEqual(left.map(x=>x.proname),['qh_game'])
console.log('PASS deleted rewards and penalties, kept quests, history, reminders and settings')
await db.close()
