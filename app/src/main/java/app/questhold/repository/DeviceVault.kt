package app.questhold

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

interface StateStore {
    fun read():JSONObject
    fun save(state:JSONObject)
    fun invalidateFiles(revoked:Boolean) {}
}
class Vault(context: Context, name:String="device"):StateStore {
    private val app=context.applicationContext
    override fun invalidateFiles(revoked:Boolean) {
        app.clearFilePreviews()
        if(revoked) {
            Reminders.retain(app,emptySet())
            app.blobs().clear()
        }
    }
    // Keep emulator-only sessions and pending local operations isolated from cloud accounts.
    private val scope = if(BuildConfig.SUPABASE_URL.isBlank()) name else
        name+"-"+fingerprint(BuildConfig.SUPABASE_URL.trimEnd('/')).take(16)
    private val file = AtomicFile(context.noBackupFilesDir.resolve("$scope.bin"))
    private val alias = "questhold.$scope.v1"
    private val key by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build())
            generateKey()
        }
    }
    override fun read(): JSONObject = if (!file.baseFile.exists()) JSONObject() else
        JSONObject(String(Box.open(key,file.readFully(),alias),Charsets.UTF_8))
    override fun save(state: JSONObject) {
        val data = Box.seal(key,state.toString().toByteArray(),alias)
        val out = file.startWrite()
        try {
            out.write(data)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
