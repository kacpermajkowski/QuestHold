// Races between real database sessions. PGlite has one session, so this suite needs Docker.
// It starts its own Postgres without network access and removes it afterwards.
import { spawn, spawnSync } from 'node:child_process'
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
const box='questhold-test-'+randomUUID().slice(0,8)
const docker=(...args)=>{
  const r=spawnSync('docker',args,{encoding:'utf8'})
  if(r.status) throw Error(`docker ${args[0]}: ${r.stderr||r.error}`)
  return r.stdout.trim()
}
const sleep=ms=>new Promise(done=>setTimeout(done,ms))
const psql=()=>spawn('docker',['exec','-i',box,'psql','-U','postgres','-qAtX','-v','ON_ERROR_STOP=1','-v','VERBOSITY=verbose'])
// Every call is a separate connection.
const session=sql=>new Promise((done,fail)=>{
  const child=psql()
  let out='',err=''
  child.stdout.on('data',x=>out+=x)
  child.stderr.on('data',x=>err+=x)
  child.on('error',fail)
  child.on('close',code=>{
    const [,state,message]=err.match(/ERROR: +(\w{5}): (.*)/)??[]
    done({ok:code===0,out:out.trim(),state,message:message??err.trim()})
  })
  child.stdin.end(sql)
})
const admin=async sql=>{
  const r=await session(sql)
  if(!r.ok) throw Error(r.message)
  return r.out
}
const text=value=>`'${String(value).replaceAll("'","''")}'`
const as=(user,name,op,args={})=>`\\o /dev/null
select set_config('qh.user',${text(user)},false); set role authenticated;
\\o
select public.qh_${name}(${text(op)},${text(JSON.stringify(args))}::jsonb);`
const call=async(...args)=>JSON.parse(await admin(as(...args)))

// Hold the row lock until the sessions wait for it, then let all of them go at once.
async function race(h,statements,expected=statements.length) {
  const gate=psql()
  let out=''
  gate.stdout.on('data',x=>out+=x)
  gate.stdin.write(`begin; select 'locked' from qh_private.holds where id=${text(h)} for update;\n`)
  while(!out.includes('locked')) await sleep(20)
  const running=statements.map(session)
  for(let i=0;;i++) {
    const waiting=Number(await admin("select count(*) from pg_stat_activity where wait_event_type='Lock'"))
    if(waiting===expected) break
    if(i>100) throw Error(`${waiting} of ${expected} sessions waiting`)
    await sleep(50)
  }
  gate.stdin.end('commit;\n')
  return Promise.all(running)
}
const wins=results=>results.filter(r=>r.ok).length
const reasons=results=>[...new Set(results.filter(r=>!r.ok).map(r=>r.message))].sort()

try {
  docker('run','-d','--rm','--name',box,'--network','none','--tmpfs','/var/lib/postgresql/data',
    '-e','POSTGRES_HOST_AUTH_METHOD=trust','postgres:17')
  // The image restarts Postgres once after initialization.
  for(let i=0;!spawnSync('docker',['logs',box],{encoding:'utf8'}).stdout.includes('init process complete');i++) {
    if(i>120) throw Error('Postgres did not start')
    await sleep(500)
  }
  while(!(await session('select 1')).ok) await sleep(200)
  const people=Array.from({length:7},()=>randomUUID())
  const [a,...others]=people
  await admin(`create role anon; create role authenticated; create role service_role;
    create schema auth; create table auth.users(id uuid primary key);
    create function auth.uid() returns uuid language sql as $$ select nullif(current_setting('qh.user',true),'')::uuid $$;
    insert into auth.users values ${people.map(p=>`(${text(p)})`).join()};`)
  for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort())
    await admin(readFileSync('supabase/migrations/'+name,'utf8'))
  for(const id of people) await call(id,'device','register',{key:id,label:'A'})
  const create=async(title,capacity)=>(await call(a,'hold','create',{nick:'a',title,capacity})).selected
  const invite=async(h,uses,review=false)=>(await call(a,'hold','invite',{nick:'a',h,uses,review})).code
  const join=code=>user=>as(user,'hold','join',{nick:'n',code})
  const active=h=>admin(`select count(*) from qh_private.members where h=${text(h)} and status='active'`).then(Number)

  // One free seat.
  const full=await create('Full',8)
  await admin(`insert into qh_private.members(h,person,nickname,status) select ${text(full)},gen_random_uuid(),'x','active' from generate_series(1,6)`)
  const seat=await race(full,others.map(join(await invite(full,-1))))
  assert.equal(wins(seat),1)
  assert.deepEqual(reasons(seat),['full'])
  assert.equal(await active(full),8)

  // Two uses left.
  const limited=await create('Limited',1024)
  const code=await invite(limited,2)
  assert.equal(wins(await race(limited,others.map(join(code)))),2)
  assert.equal(await active(limited),3)
  assert.equal(await admin(`select coalesce(max(remaining),0) from qh_private.invites where code=${text(code)}`),'0')

  // An approval and an instant invite compete for the last seat.
  const mixed=await create('Mixed',8)
  const pending=(await call(others[0],'hold','join',{nick:'n',code:await invite(mixed,1,true)})).me
  await admin(`insert into qh_private.members(h,person,nickname,status) select ${text(mixed)},gen_random_uuid(),'x','active' from generate_series(1,6)`)
  const instant=await invite(mixed,1)
  const last=await race(mixed,[as(a,'hold','approve',{nick:'a',h:mixed,person:pending}),join(instant)(others[1])])
  assert.equal(wins(last),1)
  assert.equal(await active(mixed),8)

  const h=await create('Quests',1024)
  const open=await invite(h,-1)
  const ids=[]
  for(const user of others) ids.push((await call(user,'hold','join',{nick:'n',code:open})).me)
  const payload=(id,extra={})=>({source:a,key:a,ref:id,packets:{},signature:randomUUID(),...extra})
  const quest=async(config={},options={})=>{
    const id=randomUUID()
    await call(a,'game','new',{h,id,kind:'quest',visibility:'all',config,payload:payload(id),...options})
    return id
  }
  const act=(user,op,id,extra={})=>as(user,'game',op,{h,id,...extra})
  const count=where=>admin(`select count(*) from qh_private.entries where h=${text(h)} and ${where}`).then(Number)
  const state=id=>admin(`select state from qh_private.entries where id=${text(id)}`)

  // Only the first completion counts and earns the reward.
  const prize=await quest({reward:true,rewardStart:'them'})
  const done=await race(h,others.map(user=>act(user,'complete',prize)))
  assert.equal(wins(done),1)
  assert.equal(await count(`parent=${text(prize)}`),1)
  assert.equal(await admin(`select r.recipient=q.completed_by from qh_private.entries r join qh_private.entries q on q.id=r.parent where q.id=${text(prize)}`),'t')

  // Cancelling and completing at once leaves one result and no stray reward.
  const contested=await quest({reward:true,rewardStart:'them'})
  const outcome=await race(h,[act(a,'cancel',contested),...others.map(user=>act(user,'complete',contested))])
  assert.equal(wins(outcome),1)
  assert.equal(await count(`parent=${text(contested)}`),await state(contested)==='done'?1:0)

  // A retried command runs once. Take switches on and off, so a second run would undo it.
  const taken=await quest()
  const commit=as(others[0],'sync','commit',{h,job:randomUUID(),kind:'game',command:'take',data:{h,id:taken}})
  const retried=await race(h,Array(5).fill(commit))
  assert.equal(wins(retried),5)
  assert.equal(retried.filter(r=>r.out.includes('replayed')).length,4)
  assert.equal(await admin(`select cardinality(volunteers) from qh_private.entries where id=${text(taken)}`),'1')

  // Readers settle a deadline together: one penalty and one new instance. The push job does not wait.
  const due=await quest({penalty:true,penaltyStart:'now'},{recipient:ids[0],deadline:new Date(Date.now()+3600000)})
  const series=await quest({repeat:true,unit:'day',every:1,schedule:'fixed'},{deadline:new Date(Date.now()+3600000)})
  await admin(`update qh_private.entries set deadline=now()-interval '1 minute' where id in (${text(due)},${text(series)})`)
  const settled=await race(h,[...others.map(user=>as(user,'game','list',{h})),'select public.qh_dispatch();'],others.length)
  assert.equal(wins(settled),7)
  assert.equal(await count(`parent=${text(due)}`),1)
  assert.equal(await count(`payload->>'ref'=${text(series)}`),2)

  // Edits based on the same version: the first one wins.
  const text1=await quest()
  const base=await admin(`select payload->>'signature' from qh_private.entries where id=${text(text1)}`)
  const edits=await race(h,Array.from({length:4},()=>act(a,'edit',text1,
    {kind:'quest',visibility:'all',config:{},payload:payload(text1,{baseSignature:base})})))
  assert.equal(wins(edits),1)
  assert.deepEqual(reasons(edits),['quest changed'])

  // Administration based on the same values: the first change wins.
  const was={title:'Quests',icon:'🏠',description:'',capacity:1024,retry:JSON.parse(await admin(`select to_jsonb(retry) from qh_private.holds where id=${text(h)}`))}
  const settings=await race(h,['One','Two','Three'].map(title=>as(a,'sync','commit',{h,job:randomUUID(),kind:'hold',
    command:'settings',data:{...was,h,nick:'a',title,was}})))
  assert.equal(wins(settings),1,JSON.stringify(settings))
  assert.deepEqual(reasons(settings),['changed'])
  console.log('PASS last seat, limited invites, approval, first completion, cancellation, retries, settlement, edits and administration in parallel sessions')

  // Actions in several Holds while the push job runs.
  await admin(`insert into qh_private.push_devices(device,token) select device,'t'||device from qh_private.devices`)
  const holds=[h,limited]
  for(const g of holds) for(let i=0;i<3;i++) {
    const id=randomUUID()
    await call(a,'game','new',{h:g,id,kind:'quest',visibility:'all',config:{repeat:true,unit:'day',every:1,schedule:'after'},payload:payload(id)})
  }
  const tally={}, late=[]
  for(let round=0;round<Number(process.env.QH_ROUNDS??15);round++) {
    const marks=await admin("select coalesce(jsonb_agg(jsonb_build_object('device',device,'marked',marked)),'[]') from qh_private.push_queue")
    late.push(await quest({penalty:true,penaltyStart:'now'},{recipient:ids[0],deadline:'2020-01-01'}))
    const jobs=holds.flatMap(g=>[1,2,3].map(()=>{
      const id=randomUUID()
      return as(a,'game','new',{h:g,id,kind:'quest',visibility:'all',config:{},payload:payload(id)})
    }))
    for(const r of await Promise.all([...jobs,...Array(2).fill(`select public.qh_dispatch(${text(marks)});`)].map(session)))
      tally[r.ok?'ok':r.state]=(tally[r.ok?'ok':r.state]??0)+1
  }
  console.log('Push job against actions: '+JSON.stringify(tally))
  await admin('select public.qh_dispatch()')
  const settledOnce=await admin(`select count(*)=count(distinct parent) and count(*)=${late.length} from qh_private.entries where kind='penalty' and parent in (${late.map(text).join()})`)
  assert.equal(settledOnce,'t')
  // Force the order that random timing rarely hits: the action holds the Hold, the job holds the queue row.
  const second=await admin(`select max(h::text) from qh_private.entries where kind='quest' and not renewed and config ? 'unit'`)
  await admin(`insert into qh_private.push_queue(device) select device from qh_private.push_devices on conflict do nothing`)
  const marks=await admin("select jsonb_agg(jsonb_build_object('device',device,'marked',marked)) from qh_private.push_queue")
  const id=randomUUID()
  const action=session(`begin; select 1 from qh_private.holds where id=${text(second)} for update; select pg_sleep(2);
    ${as(a,'game','new',{h:second,id,kind:'quest',visibility:'all',config:{},payload:payload(id)})} commit;`)
  await sleep(700)
  const [acted,sent]=await Promise.all([action,session(`select public.qh_dispatch(${text(marks)});`)])
  console.log(`Forced order: action ${acted.ok?'ok':acted.state}, push job ${sent.ok?'ok':sent.state}`)
  assert.ok(acted.ok && sent.ok && Object.keys(tally).join()==='ok','the push job and an action blocked each other')
  console.log('PASS push job never blocks an action')
} finally { spawnSync('docker',['rm','-f',box]) }
