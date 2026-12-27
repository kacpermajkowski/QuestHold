// Invoke from Supabase Cron with the private x-questhold-cron secret from Vault.
import { SignJWT, importPKCS8 } from "npm:jose@5.9.6"

function env(key: string) {
  const value = Deno.env.get(key)
  if (!value) throw new Error("Missing " + key)
  return value
}
type Device = {device: string; token: string; marked: string}
async function dispatch(ack: Partial<Device>[]): Promise<Device[]> {
  const key = env("SUPABASE_SERVICE_ROLE_KEY")
  const response = await fetch(env("SUPABASE_URL") + "/rest/v1/rpc/qh_dispatch", {
    method: "POST",
    headers: {apikey: key, Authorization: "Bearer "+key, "Content-Type":"application/json"},
    body: JSON.stringify({ack})
  })
  if (!response.ok) throw new Error("Dispatch failed")
  return await response.json()
}
Deno.serve(async request => {
  const secret=env("QUESTHOLD_CRON_SECRET")
  if (request.method!=="POST" || secret.length<32 || request.headers.get("x-questhold-cron")!==secret)
    return new Response(null,{status:403})
  const batch=await dispatch([])
  const service=env("SUPABASE_SERVICE_ROLE_KEY")
  const headers={apikey:service,Authorization:"Bearer "+service,"Content-Type":"application/json"}
  const expiry=await fetch(env("SUPABASE_URL")+"/rest/v1/rpc/qh_expired_objects",{method:"POST",headers,body:"{}"})
  if(!expiry.ok) throw new Error("Cannot list expired objects")
  const prefixes=await expiry.json()
  if(prefixes.length) {
    const cleanup=await fetch(env("SUPABASE_URL")+"/storage/v1/object/questhold-private",{
      method:"DELETE",headers,body:JSON.stringify({prefixes})
    })
    if(!cleanup.ok) throw new Error("Cannot remove expired objects")
    await cleanup.body?.cancel()
  }
  // Temporary, together with the function "report". A failure here must not delay push.
  try {
    const old=await fetch(env("SUPABASE_URL")+"/rest/v1/rpc/qh_report_cleanup",{method:"POST",headers,body:"{}"})
    const pictures=old.ok?await old.json():[]
    if(pictures.length) await (await fetch(env("SUPABASE_URL")+"/storage/v1/object/feedback",{
      method:"DELETE",headers,body:JSON.stringify({prefixes:pictures})
    })).body?.cancel()
  } catch { /* Tried again in a minute. */ }
  if (!batch.length) return Response.json({sent:0})
  const account=JSON.parse(env("FCM_SERVICE_ACCOUNT"))
  const endpoint="https://oauth2.googleapis.com/token"
  const assertion=await new SignJWT({scope:"https://www.googleapis.com/auth/firebase.messaging"})
    .setProtectedHeader({alg:"RS256"}).setIssuer(account.client_email).setAudience(endpoint)
    .setIssuedAt().setExpirationTime("10m").sign(await importPKCS8(account.private_key,"RS256"))
  const oauth=await fetch(endpoint,{method:"POST",body:new URLSearchParams({
    grant_type:"urn:ietf:params:oauth:grant-type:jwt-bearer",assertion
  })})
  if (!oauth.ok) return new Response(null,{status:502})
  const access=(await oauth.json()).access_token
  const ack: Partial<Device>[]=[]
  for(const {device,token,marked} of batch){
    const r=await fetch("https://fcm.googleapis.com/v1/projects/"+encodeURIComponent(account.project_id)+"/messages:send",{
      method:"POST",headers:{Authorization:"Bearer "+access,"Content-Type":"application/json"},
      body:JSON.stringify({message:{token,data:{event:"sync"},android:{collapse_key:"questhold",priority:"NORMAL"}}})
    })
    if(r.ok || r.status===404) ack.push({device,marked})
    await r.body?.cancel()
  }
  if(ack.length) await dispatch(ack)
  return Response.json({processed:ack.length,pending:batch.length-ack.length})
})
