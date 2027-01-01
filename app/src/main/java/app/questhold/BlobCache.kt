package app.questhold

import java.io.File
import java.util.UUID

// Encrypted attachment copies, one folder per Hold. The server decides which parents are still
// visible, so no parent index is kept here. A device has one account and revocation clears it.
internal class BlobCache(private val root:File,private val capacity:Long=200L*1024*1024,
                         private val now:()->Long=System::currentTimeMillis) {
    private val base=root.resolve("blobs")
    // Until a file has been checked, it could be the only copy of an upload.
    private val replaceable=mutableMapOf<String,Set<String>>()

    private fun name(id:String)=UUID.fromString(id).toString()
    private fun folder(h:String)=base.resolve(name(h))
    private fun files(h:String)=folder(h).listFiles { file -> file.isFile && !file.name.endsWith(".part") }.orEmpty().toList()

    fun read(h:String,id:String):ByteArray? {
        val file=folder(h).resolve(name(id))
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
        val visible=mutableSetOf<String>()
        val recover=mutableSetOf<String>()
        for(batch in owned.chunked(500)) {
            val (readable,uploaded)=check(batch)
            visible+=readable
            recover+=uploaded
        }
        owned.filter { it !in visible && it !in recover }.forEach { folder(h).resolve(it).delete() }
        replaceable[name(h)]=owned.filterTo(mutableSetOf()) { it in visible && it !in recover }
        trim()
    }
    private fun trim() {
        val copies=replaceable.flatMap { (h,checked) -> files(h).filter { it.name in checked } }
        var size=copies.sumOf { it.length() }
        for(file in copies.sortedBy { it.lastModified() }) {
            if(size<=capacity) return
            val length=file.length()
            if(file.delete()) size-=length
        }
    }
    fun retain(holds:Set<String>) {
        replaceable.keys.retainAll(holds)
        base.listFiles().orEmpty().filter { it.name !in holds }.forEach { it.deleteRecursively() }
    }
    fun clear()=retain(emptySet())
}
