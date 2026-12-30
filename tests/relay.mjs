// Hosted authentication and storage are omitted to keep the test server local and disposable.
// Loopback-only test harness. Only application RPCs are exposed.
import {PGlite} from '@electric-sql/pglite'
import {createServer} from 'node:http'
import {randomBytes} from 'node:crypto'
import {readFileSync,readdirSync} from 'node:fs'
const temporary=process.argv.includes('--temporary')
const db = temporary ? new PGlite() : new PGlite('.tools/relay-data')
await db.exec(`create schema if not exists auth;
do $$ begin if not exists(select from pg_roles where rolname='service_role') then create role service_role; end if; end $$;
create table if not exists auth.users(id uuid primary key default gen_random_uuid(),token text unique);
create table if not exists auth.applied(name text primary key);
create or replace function auth.uid() returns uuid language sql as $$ select current_setting('qh.user')::uuid $$;
do $$ begin if not exists(select from pg_roles where rolname='anon') then
create role anon; create role authenticated; end if; end $$;`)
for(const name of readdirSync('supabase/migrations').filter(x=>x.endsWith('.sql')).sort()){
  if((await db.query('select 1 from auth.applied where name=$1',[name])).rows.length) continue
  await db.transaction(async tx=>{
    await tx.exec(readFileSync('supabase/migrations/'+name,'utf8'))
    await tx.query('insert into auth.applied values ($1)',[name])
  })
}
const server=createServer(async(req,res)=>{
  res.setHeader('content-type','application/json')
  try {
    if(req.method!=='POST') throw Error('POST only')
    let raw=''
    req.setEncoding('utf8')
    for await(const bytes of req){raw+=bytes;if(raw.length>16000000)throw Error('size')}
    const body=JSON.parse(raw)
    const signup=req.url==='/auth/v1/signup'
    const refresh=req.url==='/auth/v1/token?grant_type=refresh_token'
    const token=signup?randomBytes(32).toString('hex'):refresh?body.refresh_token:req.headers.authorization?.slice(7)
    if(!token) throw Error('auth')
    const user=(await db.query(signup?'insert into auth.users(token) values($1) returning id':'select id from auth.users where token=$1',[token])).rows[0]
    if(!user) throw Object.assign(Error('unknown'),{status:signup||refresh?400:401})
    if(signup||refresh) return res.end(JSON.stringify({user,expires_in:3600,access_token:token,refresh_token:token}))
    const rpc={'/rest/v1/rpc/qh_cancel_pairing':'qh_cancel_pairing','/rest/v1/rpc/qh_device':'qh_device','/rest/v1/rpc/qh_hold':'qh_hold','/rest/v1/rpc/qh_chat':'qh_chat','/rest/v1/rpc/qh_history':'qh_history','/rest/v1/rpc/qh_game':'qh_game','/rest/v1/rpc/qh_events':'qh_events','/rest/v1/rpc/qh_blob':'qh_blob','/rest/v1/rpc/qh_files':'qh_files','/rest/v1/rpc/qh_sync':'qh_sync','/rest/v1/rpc/qh_profile':'qh_profile','/rest/v1/rpc/qh_board':'qh_board','/rest/v1/rpc/qh_notify':'qh_notify','/rest/v1/rpc/qh_faces':'qh_faces','/rest/v1/rpc/qh_report':'qh_report'}[req.url]
    if(!rpc) throw Error('unknown RPC')
    const data=await db.transaction(async tx=>{
      await tx.query("select set_config('qh.user',$1,true)",[user.id])
      await tx.query("select set_config('request.headers',$1,true)",[JSON.stringify(req.headers)])
      await tx.exec('set local role authenticated')
      await tx.query('select public.qh_check_app()')
      return (await tx.query('select public.'+rpc+'($1,$2) as r',[body.op,JSON.stringify(body.args)])).rows[0].r
    })
    res.end(JSON.stringify(data))
  } catch(e) {res.statusCode=e.status??(e.code==='PT426'?426:400);res.end(JSON.stringify({message:e.message}))}
})
server.listen(temporary?0:17841,'127.0.0.1',()=>{
    console.log(temporary ? server.address().port : 'Ganek local relay ready')
})
