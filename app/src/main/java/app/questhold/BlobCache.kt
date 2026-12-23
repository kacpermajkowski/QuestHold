package app.questhold

import java.io.File
import java.util.UUID

// Encrypted attachment copies, one folder per Hold. The server decides which parents are still
// visible, so no parent index is kept here. A device has one account and revocation clears it.
internal class BlobCache(private val root:File,private val capacity:Long=200L*1024*1024,
                         private val now:()->Long=System::currentTimeMillis) {
    private val base=root.resolve("blobs")
    // Uploads that others may still request. Until a Hold is checked, all of its files are protected.
    private val recovery=mutableMapOf<String,Set<String>>()

    private fun name(id:String)=UUID.fromString(id).toString()
    private fun folder(h:String)=base.resolve(name(h))
    // Earlier versions kept every copy in one folder without its Hold.
    private fun legacy(id:String)=root.resolve("blob-"+name(id))
    private fun unclaimed()=root.listFiles { file -> file.isFile && file.name.startsWith("blob-") }.orEmpty()
        .map { it.name.removePrefix("blob-") }
    private fun files(h:String)=folder(h).listFiles { file -> file.isFile && !file.name.endsWith(".part") }.orEmpty().toList()

    private fun claim(h:String,id:String) {
        val target=folder(h).apply { mkdirs() }.resolve(name(id))
        if(!target.exists()) legacy(id).renameTo(target)
    }
    fun read(h:String,id:String):ByteArray? {
        val file=folder(h).resolve(name(id))
        if(!file.exists() && legacy(id).exists()) claim(h,id)
        if(!file.exists()) return null
        file.setLastModified(now())
        return file.readBytes()
    }
    fun write(h:String,id:String,data:ByteArray) {
        val target=folder(h).apply { mkdirs() }.resolve(name(id))
        val part=target.resolveSibling(target.name+".part")
        try {
            part.writeBytes(data)
            check(part.renameTo(target) || target.exists())
        } finally { part.delete() }
        target.setLastModified(now())
    }

    // Asks which copies this person may keep. Files added during the request are left alone.
    fun sweep(h:String,check:(List<String>)->Pair<Set<String>,Set<String>>) {
        val owned=files(h).map { it.name }
        val loose=unclaimed()
        val visible=mutableSetOf<String>()
        val recover=mutableSetOf<String>()
        for(batch in (owned+loose).distinct().chunked(500)) {
            val (readable,uploaded)=check(batch)
            visible+=readable
            recover+=uploaded
        }
        loose.filter { it in visible || it in recover }.forEach { claim(h,it) }
        owned.filter { it !in visible && it !in recover }.forEach { folder(h).resolve(it).delete() }
        recovery[name(h)]=recover
        trim()
    }
    private fun trim() {
        val copies=recovery.flatMap { (h,kept) -> files(h).filter { it.name !in kept } }
        var size=copies.sumOf { it.length() }
        for(file in copies.sortedBy { it.lastModified() }) {
            if(size<=capacity) return
            val length=file.length()
            if(file.delete()) size-=length
        }
    }
    // Call only after every current Hold has claimed its files.
    fun dropUnclaimed() { unclaimed().forEach { legacy(it).delete() } }
    fun retain(holds:Set<String>) {
        recovery.keys.retainAll(holds)
        base.listFiles().orEmpty().filter { it.name !in holds }.forEach { it.deleteRecursively() }
    }
    fun clear() {
        retain(emptySet())
        dropUnclaimed()
    }
}
