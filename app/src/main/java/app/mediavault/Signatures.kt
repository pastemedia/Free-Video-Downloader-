package app.mediavault

import java.io.InputStream
import java.security.MessageDigest

/** Sorted ASCII lines and byte offsets avoid retaining hundreds of thousands of Strings. */
class SignatureIndex(private val data:ByteArray) {
    val count=data.count { it==10.toByte() }
    private val starts=IntArray(count+1)
    init {
        require(data.isEmpty() || data.last()==10.toByte())
        var next=1
        for(i in data.indices) if(data[i]==10.toByte()) starts[next++]=i+1
    }
    operator fun contains(value:String):Boolean {
        var lo=0
        var hi=count
        while(lo<hi) {
            val mid=(lo+hi) ushr 1
            val start=starts[mid]
            val length=starts[mid+1]-start-1
            var cmp=length-value.length
            for(i in 0 until minOf(length,value.length)) {
                val delta=data[start+i].toInt()-value[i].code
                if(delta!=0) {cmp=delta;break}
            }
            when {
                cmp<0 -> lo=mid+1
                cmp>0 -> hi=mid
                else -> return true
            }
        }
        return false
    }
    fun blocks(host:String):Boolean {
        var label=host.lowercase().trimEnd('.')
        while('.' in label) {
            if(label in this) return true
            label=label.substringAfter('.')
        }
        return false
    }
}

data class Rules(val ads:SignatureIndex,val threats:SignatureIndex,val hashes:SignatureIndex,val version:String)

class Risk(val reason:String):Exception(reason)

class LocalScan(private val hashes:SignatureIndex) {
    private val digest=MessageDigest.getInstance("SHA-256")
    private var total=0L
    private val prefix=ByteArray(16)
    private var document:ByteArray?=null
    private var used=0
    fun add(data:ByteArray,n:Int) {
        require(n in 0..data.size)
        digest.update(data,0,n)
        val before=total
        if(before<16) data.copyInto(prefix,before.toInt(),0,minOf(n,16-before.toInt()))
        total+=n
        if(before<16 && total>=16) {
            val lead=String(prefix,Charsets.ISO_8859_1)
            if(lead.startsWith("%PDF-") || lead.startsWith("\u00d0\u00cf\u0011\u00e0")) {
                document=ByteArray(512*1024)
                prefix.copyInto(document!!,0,0,before.toInt())
                used=before.toInt()
            }
        }
        document?.let {
            val len=minOf(it.size-used,n)
            data.copyInto(it,used,0,len)
            used+=len
        }
    }

    fun finding():String? {
        val hex=digest.digest().joinToString("") { "%02x".format(it) }
        if(hex==TEST_HASH) return "Antivirus test file"
        if(hex in hashes) return "Known malware hash match"
        val head=String(prefix,Charsets.ISO_8859_1)
        if(head.startsWith("MZ") || head.startsWith("\u007fELF") || head.startsWith("dex\n") || head.startsWith("#!"))
            return "Executable or script detected"
        val doc=document ?: return null
        val sample=String(doc,0,used,Charsets.ISO_8859_1)
        doc.fill(0)
        if(head.startsWith("%PDF-")) {
            if(pdf.containsMatchIn(sample)) return "PDF contains an active or embedded object"
        } else if(office.any { sample.contains(it,ignoreCase=true) }) return "Office macro indicator"
        return null
    }

    companion object {
        const val TEST_HASH="275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f"
        private val pdf=Regex("/(?:JavaScript|JS|Launch|EmbeddedFile|RichMedia|SubmitForm)\\b",RegexOption.IGNORE_CASE)
        private val office=listOf("VBA","_VBA_PROJECT","Macros").map { String(it.toByteArray(Charsets.UTF_16LE),Charsets.ISO_8859_1) }
        fun stream(input:InputStream,index:SignatureIndex,check:()->Unit):String? {
            val scan=LocalScan(index)
            val buffer=ByteArray(131072)
            try {
                while(true) {
                    check()
                    val n=input.read(buffer)
                    if(n<0) break
                    scan.add(buffer,n)
                }
                return scan.finding()
            } finally { buffer.fill(0) }
        }
    }
}
