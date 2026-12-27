// Temporary: takes a report from "Help improve Ganek". The database checks the person and the limits with the user's own JWT.
// Only the picture is stored with the service key. The answer never contains anything about a report.
const base=Deno.env.get("SUPABASE_URL")!
const key=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!
const uuid=/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/
const refuse=(status:number,message="")=>Response.json({message},{status})
Deno.serve(async req=>{
  const auth=req.headers.get("authorization")
  if(req.method!=="POST" || !auth?.startsWith("Bearer ")) return refuse(401)
  if(Number(req.headers.get("content-length") ?? 0)>3000000) return refuse(413,"size")
  try {
    const {picture,...args}=await req.json()
    if(!uuid.test(args.id)) return refuse(400)
    let bytes:Uint8Array<ArrayBuffer>|undefined
    if(picture!==undefined) {
      // 1.5 MB in Base64
      if(typeof picture!=="string" || picture.length>2097152 || !/^[A-Za-z0-9_-]+$/.test(picture)) return refuse(413,"size")
      bytes=Uint8Array.from(atob(picture.replaceAll("-","+").replaceAll("_","/")),x=>x.charCodeAt(0))
      if(bytes[0]!==0xff || bytes[1]!==0xd8 || bytes[2]!==0xff) return refuse(400)
    }
    const call=(op:string,values:unknown)=>fetch(base+"/rest/v1/rpc/qh_report",{
      method:"POST",headers:{apikey:Deno.env.get("SUPABASE_ANON_KEY")!,Authorization:auth,"Content-Type":"application/json",
        "x-questhold-version":req.headers.get("x-questhold-version")??""},
      body:JSON.stringify({op,args:values})
    })
    // Passes on only the short code of a refusal. Other database errors can quote what was sent.
    const refused=async(answer:Response)=>{
      const message=(await answer.json().catch(()=>({}))).message
      return refuse(answer.status===401 || answer.status===426 || answer.status>=500?answer.status:400,
        ["report limit","reports full","size","denied"].includes(message)?message:"")
    }
    const allowed=await call("check",{id:args.id})
    if(!allowed.ok) return await refused(allowed)
    await allowed.body?.cancel()
    if(bytes) {
      const upload=await fetch(base+"/storage/v1/object/feedback/"+args.id+".jpg",{method:"POST",
        headers:{apikey:key,Authorization:"Bearer "+key,"Content-Type":"image/jpeg","x-upsert":"true"},body:bytes})
      if(!upload.ok) return refuse(502)
      await upload.body?.cancel()
    }
    // A picture left without its report is removed by "deliver" after an hour.
    const saved=await call("send",{...args,picture:!!bytes})
    if(!saved.ok) return await refused(saved)
    return Response.json({})
  } catch { return refuse(400) }
})
