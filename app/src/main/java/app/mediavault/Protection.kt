package app.mediavault

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.UUID

object Protection {
    private val mutex=Mutex()
    @Volatile var rules:Rules?=null
        private set
    private val names=listOf("ads","threats","hashes")
    private const val BASE="https://raw.githubusercontent.com/"
    private const val HOSTS=BASE+"hagezi/dns-blocklists/main/adblock/"
    private const val HASHES=BASE+"romainmarcoux/malicious-hash/main/full-hash-sha256-"
    private val sources=listOf(listOf(HOSTS+"light.txt"),listOf(HOSTS+"tif.mini.txt"),
        listOf(HASHES+"aa.txt",HASHES+"ab.txt"))
    private fun file(c:Context,id:String)=File(c.noBackupFilesDir,"protection-$id")
    private fun load(c:Context,dir:File?):Rules {
        val indexes=names.map { name ->
            val path="$name.txt"
            val input=if(dir==null) c.assets.open("protection/$path") else File(dir,path).inputStream()
            val index=SignatureIndex(input.use { it.readBytes() })
            require(index.count in 10000..500000)
            index
        }
        return Rules(indexes[0],indexes[1],indexes[2],dir?.name ?: "bundled-1.5")
    }
    suspend fun ready(c:Context):Rules {
        rules?.let { return it }
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                rules ?: run {
                    val id=c.prefs.getString("rulesId",null)
                    val selected=id?.let { runCatching { load(c,file(c,it)) }.getOrNull() }
                    (selected ?: load(c,null)).also { rules=it }
                }
            }
        }
    }

    // Refresh only from the four built-in HTTPS endpoints. Never execute downloaded data.
    suspend fun refresh(c:Context)=withContext(Dispatchers.IO) {
        mutex.withLock {
            val old=c.prefs.getString("rulesId",null)
            val id=UUID.randomUUID().toString()
            val dir=file(c,id)
            check(dir.mkdir())
            try {
                val client=Engine.client.newBuilder().callTimeout(90,TimeUnit.SECONDS).build()
                val hash=Regex("[0-9a-f]{64}")
                val domain=Regex("[a-z0-9-]+(?:[.][a-z0-9-]+)+")
                for((i,name) in names.withIndex()) {
                    val lines=sortedSetOf<String>()
                    for(url in sources[i]) {
                        val response=client.newCall(Request.Builder().url(url).build()).execute()
                        response.use {
                            check(it.code==200)
                            val source=it.body!!.source()
                            var length=0L
                            var added=0
                            while(!source.exhausted()) {
                                ensureActive()
                                val s=source.readUtf8LineStrict(2048L).trim()
                                length+=s.length+1
                                require(length<18_000_000 && lines.size<300000)
                                if(s.isEmpty() || s.startsWith("!") || s=="[Adblock Plus]") continue
                                val value=if(i==2) s.lowercase() else {
                                    require(s.startsWith("||") && s.endsWith("^"))
                                    s.substring(2,s.length-1)
                                }
                                require(if(i==2) hash.matches(value) else value.length<=253 && domain.matches(value))
                                lines.add(value)
                                added++
                            }
                            require(added>0)
                        }
                    }
                    require(lines.size>=50000)
                    File(dir,"$name.txt").bufferedWriter().use { writer ->
                        lines.forEach { writer.write(it);writer.write("\n") }
                    }
                }
                val next=load(c,dir)
                ensureActive()
                check(c.prefs.edit().putString("rulesId",id).putLong("rulesTime",System.currentTimeMillis()).commit())
                rules=next
            } catch(e:Exception) { dir.deleteRecursively();throw e }
            if(old!=null) file(c,old).deleteRecursively()
        }
    }

    suspend fun checkFile(c:Context,f:File) {
        val index=ready(c).hashes
        val job=currentCoroutineContext()
        val finding=f.inputStream().use { LocalScan.stream(it,index) {job.ensureActive()} }
        if(finding!=null) throw Risk(finding)
    }

    suspend fun inspectSaved(c:Context,item:Item):String?=withContext(Dispatchers.IO) {
        val scan=LocalScan(ready(c).hashes)
        Crypto.Reader(key,item.id,item.size,item.file(c)).use { reader ->
            val buf=ByteArray(Crypto.BLOCK)
            try {
                var pos=0L
                while(pos<item.size) {
                    ensureActive()
                    val n=reader.read(pos,buf,0,buf.size)
                    check(n>0)
                    scan.add(buf,n)
                    pos+=n
                }
            } finally { buf.fill(0) }
        }
        val result=scan.finding()
        if(result!=null) VaultDB.items(c).status(item.id,"Quarantined · $result",100,item.size)
        result
    }
}
