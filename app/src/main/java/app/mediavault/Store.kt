package app.mediavault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@Entity
data class Item(
    @PrimaryKey val id:String,
    val source:ByteArray,
    val title:ByteArray,
    val format:String,
    val created:Long = System.currentTimeMillis(),
    val state:String = "Queued",
    val percent:Int = 0,
    val size:Long = 0
) {
    fun name() = Policy.safeTitle(String(Crypto.open(key,title,"title$id")))
    fun link() = String(Crypto.open(key,source,"url$id"))
    fun file(c:Context) = File(c.filesDir,"$id.vault")
    fun stage(c:Context) = File(c.noBackupFilesDir,id)
    val ext get() = if (format.endsWith("p")) "mp4" else format.lowercase()
}

@Dao
interface Items {
    @Query("SELECT * FROM Item ORDER BY created DESC") fun all():Flow<List<Item>>
    @Query("SELECT * FROM Item") suspend fun snapshot():List<Item>
    @Query("SELECT * FROM Item WHERE id=:id") suspend fun get(id:String):Item?
    @Insert suspend fun insert(item:Item)
    @Query("UPDATE Item SET state=:state, percent=:percent, size=:size WHERE id=:id")
    suspend fun status(id:String,state:String,percent:Int=0,size:Long=0)
    @Query("UPDATE Item SET state=:state, percent=:percent WHERE id=:id AND state NOT IN ('Cancelled','Paused','Saved')")
    suspend fun progress(id:String,state:String,percent:Int)
    @Query("UPDATE Item SET state='Paused' WHERE id=:id AND state IN ('Checking','Downloading','Queued','Retrying')")
    suspend fun pause(id:String):Int
    @Query("UPDATE Item SET title=:title WHERE id=:id")
    suspend fun rename(id:String,title:ByteArray)
    @Query("UPDATE Item SET state='Queued', percent=0 WHERE id=:id AND state=:old")
    suspend fun requeue(id:String,old:String):Int
    @Delete suspend fun remove(item:Item)
}

@Database(entities=[Item::class],version=1,exportSchema=false)
abstract class VaultDB:RoomDatabase() {
    abstract fun items():Items
    companion object {
        private var db:VaultDB?=null
        @Synchronized fun items(c:Context) = (db ?: Room.databaseBuilder(c.applicationContext,
            VaultDB::class.java,"vault.db").build().also { db=it }).items()
    }
}

val key:SecretKey by lazy {
    val alias="vault-v1"
    val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    store.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance(KEY_ALGORITHM_AES,"AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(alias,PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE).build())
        generateKey()
    }
}
