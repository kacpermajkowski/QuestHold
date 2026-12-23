// The user's JWT is passed to the authorization RPC. Only the private object
// operation uses the service key. Object paths are derived from validated UUIDs.
const base = Deno.env.get("SUPABASE_URL")!
const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!
const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/
function encode(data: Uint8Array) {
  let s = ""
  for (let i=0;i<data.length;i+=16384) s+=String.fromCharCode(...data.subarray(i,i+16384))
  return btoa(s).replaceAll("+","-").replaceAll("/","_").replace(/=+$/,"")
}
Deno.serve(async req=>{
  const auth=req.headers.get("authorization")
  if(req.method!=="POST" || !auth?.startsWith("Bearer ")) return new Response(null,{status:401})
  try {
    const {op,args}=await req.json()
    const {h,id,cipher}=args
    if(!["requests","put","get","restore","missing"].includes(op) || !uuid.test(h) ||
       (op!=="requests" && !uuid.test(id))) return new Response(null,{status:400})
    const write=op==="put" || op==="restore"
    if(write && (typeof cipher!=="string" || cipher.length>11184848 || cipher.length<39 || !/^[A-Za-z0-9_-]+$/.test(cipher)))
      return new Response(null,{status:413})
    async function check(command:string){
      const response=await fetch(base+"/rest/v1/rpc/qh_media",{
        method:"POST",headers:{apikey:Deno.env.get("SUPABASE_ANON_KEY")!,Authorization:auth!,"Content-Type":"application/json",
          "x-questhold-version":req.headers.get("x-questhold-version")??""},
        body:JSON.stringify({op:command,args:{h,id}})
      })
      if(response.status===426) throw new Error("update")
      if(!response.ok) throw new Error("access")
      return await response.json()
    }
    const result=await check(op)
    if(!write && op!=="get") return Response.json(result)
    const headers={apikey:key,Authorization:"Bearer "+key}
    const path=base+"/storage/v1/object/questhold-private/"+h+"/"+id
    if(write) {
      const bytes=Uint8Array.from(atob(cipher.replaceAll("-","+").replaceAll("_","/")),x=>x.charCodeAt(0))
      const upload=await fetch(path,{method:"POST",headers:{...headers,"Content-Type":"application/octet-stream"},
        body:bytes})
      if(!upload.ok) return new Response(null,{status:502})
      return Response.json({})
    }
    const file=await fetch(path,{headers})
    if(file.ok) return Response.json({cipher:encode(new Uint8Array(await file.arrayBuffer()))})
    const error=await file.json().catch(()=>({}))
    if(file.status!==404 && String(error.statusCode)!=="404") return new Response(null,{status:502})
    await check("request")
    return Response.json(result)
  } catch(e) {
    return new Response(null,{status:(e as Error).message==="update"?426:403})
  }
})
