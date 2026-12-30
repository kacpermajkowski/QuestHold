// Alarm cancellation on phones requires Android. This fixture verifies migrated database rows.
// What the migration to simple notifications deletes, and what it must keep.
import { PGlite } from '@electric-sql/pglite'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const db=new PGlite()
const a=randomUUID()
await db.exec(`create role anon; create role authenticated; create role service_role;
create schema auth; create table auth.users(id uuid primary key);
create function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
insert into auth.users values ('${a}');`)
const files=readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort()
const place=files.indexOf('202612260002_simple_notifications.sql')
const apply=async names=>{ for(const name of names) await db.exec(readFileSync('supabase/migrations/'+name,'utf8')) }
await apply(files.slice(0,place))
await db.query("select set_config('qh.user',$1,false)",[a])
const call=async(name,op,args={})=>(await db.query(`select public.qh_${name}($1,$2) as r`,[op,JSON.stringify(args)])).rows[0].r
const rows=async sql=>(await db.query(sql)).rows
await call('device','register',{key:a,label:'A'})
const {selected:h}=await call('hold','create',{title:'Alpha',nick:'a'})
const deadline=new Date(Date.now()+86400000)
const save=async(alarms,op='new',id=randomUUID())=>{
  await call('game',op,{h,id,kind:'quest',visibility:'all',deadline,config:{autoFail:true,alarms},
    payload:{source:a,key:a,ref:id,packets:{},signature:randomUUID()}})
  return id
}
const plain={id:'plain',type:'before',min:60}
const mixed=await save([{...plain,sound:'custom',only:false,loop:false},{...plain,id:'twin',sound:'quiet'},{id:'c',type:'cycle',min:5},
  {id:'l',type:'lasting',loop:true},{...plain,id:'late',min:10}])
await save([{...plain,sound:'custom'}],'edit',mixed)
await save([{...plain,sound:'custom'},{...plain,id:'twin',sound:'quiet'},{id:'c',type:'cycle',min:5},{...plain,id:'late',min:10}],'edit',mixed)
const gone=await save([{id:'c',type:'cycle',min:5},{id:'l',type:'lasting'}])
const kept='select id,creator,recipient,state,deadline,changed,payload,overdue,revision_since from qh_private.entries order by id'
const before=await rows(kept)
const revisions=(await rows('select revision,retired from qh_private.event_history order by revision'))
const news=await rows('select * from qh_private.notices order by seq')

await apply(files.slice(place))
assert.deepEqual(await rows(kept),before)
assert.deepEqual(await rows('select revision,retired from qh_private.event_history order by revision'),revisions)
assert.deepEqual(await rows('select * from qh_private.notices order by seq'),news)
const config=async id=>(await rows(`select config from qh_private.entries where id='${id}'`))[0].config
assert.deepEqual(await config(mixed),{autoFail:true,alarms:[plain,{...plain,id:'late',min:10}]})
assert.deepEqual(await config(gone),{autoFail:true})
const old=(await rows('select snapshot from qh_private.event_history')).map(r=>r.snapshot)
assert.equal(old.length,2)
for(const one of old) {
  assert.ok(!('file_ids' in one))
  assert.ok(one.config.alarms.every(alarm=>Object.keys(alarm).sort().join()==='id,min,type' && alarm.type==='before'))
}
const [role]=await rows('select rules from qh_private.roles')
assert.equal(Object.keys(role.rules).length,36)
assert.ok(role.rules.notify)
assert.ok(!['lasting','sound','loop'].some(key=>key in role.rules))
// The rows still work with the new rules.
await save([plain],'edit',mixed)
assert.deepEqual((await config(mixed)).alarms,[plain])
console.log('PASS deleted recurring, persistent and custom reminders, kept plain ones, quests, history and notifications')
await db.close()
