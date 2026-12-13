import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
async function post(path,body,token){
 const r=await fetch('http://127.0.0.1:17841/'+path,{method:'POST',headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:JSON.stringify(body)})
 const val=await r.json()
 if(!r.ok)throw Error(val.message)
 return val
}
async function client(nick){
 const {access_token}=await post('auth/v1/signup',{})
 const rpc=(name,op,args)=>post('rest/v1/rpc/qh_'+name,{op,args},access_token)
 const {owner}=await rpc('device','register',{label:nick,key:randomUUID()})
 return {owner,hold:(op,args={})=>rpc('hold',op,{...args,nick})}
}
const a=await client('Test A'), b=await client('Test B')
const {selected:h}=await a.hold('create',{title:'Relay test'})
try {
 const {code}=await a.hold('invite',{h,uses:1,review:true})
 assert.equal((await b.hold('join',{code})).pending,true)
 await a.hold('approve',{h,person:b.owner})
 assert.equal((await b.hold('list')).holds[0].members.length,2)
 console.log('PASS two authenticated clients over HTTP')
} finally {await a.hold('delete',{h})}
