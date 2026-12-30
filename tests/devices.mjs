// Hardware pairing and key storage require Android devices. This suite checks RPC access.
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
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort()) {
  await db.exec(readFileSync('supabase/migrations/'+name,'utf8'))
}
await db.exec('set role authenticated')
async function run(user,op,args={}) {
  await db.query("select set_config('qh.user',$1,false)",[user])
  return (await db.query('select public.qh_device($1,$2) as r',[op,JSON.stringify(args)])).rows[0].r
}
const first = await run(a,'register',{key:'a',label:'One'})
await run(c,'register',{key:'c',label:'Three'})
const start=()=>run(b,'start',{label:'Two',bundle:JSON.stringify({device:b,identity:'b'.repeat(100)})})
async function cancel(actor,ticket) {
  await db.query("select set_config('qh.user',$1,false)",[actor])
  await db.query("select public.qh_cancel_pairing('cancel',$1)",[JSON.stringify({ticket})])
}
const old=await start()
await cancel(a,old.ticket)
assert.equal((await run(a,'inspect',old)).label,'Two')
await cancel(b,old.ticket)
await assert.rejects(run(a,'inspect',old))
const expired=await start()
await db.exec('reset role')
await db.query("update qh_private.links set expires=now()-interval '1 second' where ticket=$1",[expired.ticket])
await db.exec('set role authenticated')
await assert.rejects(run(b,'poll',expired))
await assert.rejects(run(a,'grant',{...expired,envelope:'expired'}))
const {ticket}=await start()
await cancel(b,old.ticket)
await assert.rejects(run(b,'accept',{ticket}))
assert.equal((await run(a,'inspect',{ticket})).label,'Two')
await run(a,'grant',{ticket,envelope:'encrypted'})
await assert.rejects(run(c,'grant',{ticket,envelope:'new'}))
assert.equal((await run(b,'poll',{ticket})).sender,a)
const second = await run(b,'accept',{ticket})
await cancel(b,ticket)
assert.equal((await run(b,'accept',{ticket})).owner,first.owner)
assert.equal(second.owner,first.owner)
assert.equal(second.devices.length,2)
await assert.rejects(run(c,'inspect',{ticket}))
await assert.rejects(run(c,'revoke',{device:b}))
await assert.rejects(run(a,'revoke',{device:a}))
assert.equal((await run(a,'revoke',{device:b})).devices.length,1)
await assert.rejects(run(b,'list'))
await assert.rejects(run(b,'register',{key:'other',label:'Other'}))
await assert.rejects(db.query('select * from qh_private.devices'))
console.log('PASS registration, pairing, replay, ownership, revocation and direct access')
await db.close()
