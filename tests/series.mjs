// Editing and deleting days of a repeating quest.
import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db=new PGlite()
const [a,b]=[randomUUID(),randomUUID()]
await db.exec(`create role anon; create role authenticated; create role service_role;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}'),('${b}');`)
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort())
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
await db.exec('set role authenticated')
const call=async(user,name,op,args={})=>{
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query(`select public.qh_${name}($1,$2) as r`,[op,JSON.stringify(args)])).rows[0].r
}
for(const id of [a,b]) await call(id,'device','register',{key:id,label:'A'})
const {selected:h}=await call(a,'hold','create',{title:'Alpha',nick:'a'})
const {code}=await call(a,'hold','invite',{h,uses:-1,review:false})
const bob=(await call(b,'hold','join',{code,nick:'b'})).me
const game=(op,args={},user=a)=>call(user,'game',op,{h,...args})
const admin=async(sql,args=[])=>{ await db.exec('reset role'); const r=await db.query(sql,args); await db.exec('set role authenticated'); return r.rows }
const DAY=86400000
const base=Date.now()+3600000
const at=n=>new Date(base+n*DAY).toISOString()
const daily={repeat:true,unit:'day',every:1,schedule:'fixed',zone:'UTC'}
const sealed=(id,name)=>({source:a,key:a,ref:id,packets:{},signature:name+id})
const write=async(op,id,name,n,config=daily,more={})=>{
  await game(op,{id,visibility:'all',deadline:n===null?null:at(n),config,payload:sealed(id,name),...more}); return id }
const make=(n=0,config=daily,more={})=>write('new',randomUUID(),'old',n,config,more)
const day=(source,n,step=n)=>({id:randomUUID(),source,step,occurrence:at(n)})
const family=async root=>(await game('list')).entries.filter(e=>(e.series??e.id)===root)
  .sort((x,y)=>Date.parse(x.series_slot??x.deadline??x.created)-Date.parse(y.series_slot??y.deadline??y.created))
const num=t=>t===null?null:Math.round((Date.parse(t)-base)/DAY)
const shape=async root=>(await family(root)).map(e=>[num(e.series_slot??e.deadline),e.state,e.data.signature.slice(0,3),e.renewed?'':'tail',num(e.series_end)])
// Moves the whole series into the past, as if the days went by.
const pass=async(root,days)=>{
  await admin(`update qh_private.entries set created=created-$2*interval '1 day',changed=changed-$2*interval '1 day',deadline=deadline-$2*interval '1 day',
    series_slot=series_slot-$2*interval '1 day',series_anchor=series_anchor-$2*interval '1 day',series_end=series_end-$2*interval '1 day' where coalesce(series,id)=$1`,[root,days])
  for(let i=0;i<=days+1;i++) await game('list')
}

// A future day has no row yet. Deleting it leaves the others.
let q=await make()
let d=day(q,2)
await game('remove',{...d,scope:'one'})
await game('remove',{...d,scope:'one'})
assert.deepEqual(await shape(q),[[0,'active','old','tail',null],[2,'removed','old','',null]])
await assert.rejects(game('complete',{...day(q,2)}),/closed/)
await pass(q,3)
assert.deepEqual((await shape(q)).map(r=>r.slice(0,2)),[[-3,'active'],[-2,'active'],[-1,'removed'],[0,'active']])

// Deleting the current day keeps the series, and it does not come back.
q=await make()
await game('remove',{id:q,scope:'one'})
assert.deepEqual(await shape(q),[[0,'removed','old','tail',null]])
await game('complete',day(q,1))
await assert.rejects(game('undo',{id:q}),/quest action/)
await pass(q,1)
assert.deepEqual((await shape(q)).map(r=>r.slice(0,2)),[[-1,'removed'],[0,'done']])

// This one and the later ones, also when one of those is finished.
q=await make()
await game('complete',day(q,4))
await game('remove',{...day(q,2),scope:'future'})
assert.deepEqual(await shape(q),[[0,'active','old','tail',2]])
await assert.rejects(game('complete',day(q,3)),/occurrence/)
await pass(q,4)
assert.deepEqual(await shape(q),[[-4,'active','old','',2-4],[-3,'active','old','',2-4]])

// All of them, chosen on a future day.
q=await make()
await game('complete',day(q,1))
await game('remove',{...day(q,3),scope:'all'})
assert.deepEqual(await shape(q),[])

// A new rule from a future day. Earlier days keep the old one.
q=await make()
d=day(q,3)
await write('edit',d.id,'new',3,{...daily,every:2},{...d,scope:'future'})
assert.deepEqual(await shape(q),[[0,'active','old','tail',3],[3,'active','new','tail',null]])
await game('complete',day(q,2))
await game('complete',day(d.id,5,1))
await assert.rejects(game('complete',day(q,4)),/occurrence/)
await assert.rejects(game('complete',day(d.id,4,1)),/occurrence/)
await pass(q,6)
assert.deepEqual((await shape(q)).map(r=>r.slice(0,3)),[[-6,'active','old'],[-5,'active','old'],[-4,'done','old'],[-3,'active','new'],[-1,'done','new'],[1,'active','new']])
// All days of both parts go together.
await game('remove',{id:q,scope:'all'})
assert.deepEqual(await shape(q),[])

// New content without a new schedule keeps the dates and what is finished.
q=await make()
await game('complete',day(q,4))
d=day(q,2)
await write('edit',d.id,'new',2,daily,{...d,scope:'future',recipient:bob})
assert.deepEqual(await shape(q),[[0,'active','old','tail',2],[2,'active','new','tail',null],[4,'done','old','',null]])
assert.deepEqual((await family(q)).map(e=>e.recipient),[null,bob,null])

// From an overdue day: the later days follow, and passed days do not multiply.
q=await make()
await pass(q,2)
assert.deepEqual((await shape(q)).map(r=>r.slice(0,2)),[[-2,'active'],[-1,'active'],[0,'active']])
await write('edit',q,'new',-2,daily,{scope:'future'})
assert.deepEqual((await shape(q)).map(r=>[r[0],r[2],r[3]]),[[-2,'new',''],[-1,'new',''],[0,'new','tail']])
await write('edit',q,'two',-2,{...daily,unit:'week'},{scope:'future'})
assert.deepEqual((await shape(q)).map(r=>[r[0],r[2],r[3]]),[[-2,'two',''],[-1,'two',''],[5,'two','tail']])

// Turning repetition off ends the later days only.
q=await make()
d=day(q,2)
await write('edit',d.id,'new',2,{},{...d,scope:'future'})
await pass(q,5)
assert.deepEqual((await shape(q)).map(r=>r.slice(0,3)),[[-5,'active','old'],[-4,'active','old'],[-3,'active','new']])

// A day moved alone, then a new rule and a deletion of it.
q=await make()
await write('edit',q,'old',1.5,daily,{once:true})
await write('edit',q,'new',1.5,daily,{scope:'future'})
let row=(await family(q))[0]
assert.deepEqual([num(row.series_slot),num(row.series_anchor),row.series_index],[0,0,0])
await game('remove',{id:q,scope:'one'})
await game('complete',day(q,1))
assert.deepEqual((await shape(q)).map(r=>r.slice(0,2)),[[0,'removed'],[1,'done']])

// One that renews after closing comes back after its period.
q=await make(0,{...daily,schedule:'after'})
await game('remove',{id:q,scope:'one'})
assert.equal((await family(q)).length,1)
await admin("update qh_private.entries set changed=changed-interval '25 hours' where id=$1",[q])
assert.deepEqual((await family(q)).map(e=>e.state).sort(),['active','removed'])
// Deleted days go away after a week.
await admin("update qh_private.entries set changed=now()-interval '8 days',series_slot=now()-interval '8 days' where id=$1",[q])
assert.deepEqual((await family(q)).map(e=>e.state),['active'])

// The Keeper edits, skips and deletes days of someone else's series. It stays from the same giver.
q=randomUUID()
await game('new',{id:q,visibility:'all',deadline:at(0),config:daily,payload:{...sealed(q,'old'),source:b,key:b}},b)
d=day(q,3)
await write('edit',d.id,'new',3,{...daily,every:2},{...d,scope:'future'})
assert.deepEqual(await shape(q),[[0,'active','old','tail',3],[3,'active','new','tail',null]])
await write('edit',q,'two',0,daily,{scope:'future'})
assert.deepEqual((await shape(q)).map(r=>r.slice(0,3)),[[0,'active','two'],[3,'active','two']])
await game('cancel',day(q,1))
await game('remove',{...day(q,2),scope:'one'})
assert.deepEqual((await shape(q)).map(r=>r.slice(0,2)),[[0,'active'],[1,'cancelled'],[2,'removed'],[3,'active']])
await write('edit',q,'one',0.4,daily,{once:true})
assert.deepEqual((await family(q)).map(e=>e.giver),[bob,bob,bob,bob])

// Access: only the giver and the Keeper edit, and deleting needs the permission.
q=await make()
await assert.rejects(game('remove',{...day(q,1),scope:'all'},b),/remove/)
d=day(q,1)
await assert.rejects(call(b,'game','edit',{h,...d,scope:'future',visibility:'all',config:daily,deadline:at(1),payload:{...sealed(d.id,'x'),source:b,key:b}}),/edit/)
await assert.rejects(write('edit',randomUUID(),'x',1,daily,{...day(randomUUID(),1),scope:'future'}),/occurrence/)
await assert.rejects(game('remove',{...day(q,1),scope:'some'}),/invalid action/)
// One notification for a whole series.
await game('complete',day(q,1))
await write('edit',q,'new',0,{...daily,alarms:[{id:'x',type:'before',min:5}]},{scope:'future'})
const mark=(await admin('select coalesce(max(seq),0) as s from qh_private.notices'))[0].s
d=day(q,3)
await write('edit',d.id,'new',3,{...daily,every:3},{...d,scope:'future'})
await game('remove',{id:q,scope:'all'})
assert.deepEqual((await admin('select event from qh_private.notices where seq>$1 order by seq',[mark])).map(n=>n.event),['edited','removed'])
await call(a,'events','list',{h,paged:true})
console.log('PASS edits and deletions of one, later and all days of a series')
await db.close()
