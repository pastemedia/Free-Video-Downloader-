package app.mediavault

import java.io.*
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object Crypto {
    const val BLOCK=256*1024
    private const val EXTRA=28
    fun seal(key:SecretKey,bytes:ByteArray,label:String):ByteArray {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        cipher.updateAAD(label.toByteArray())
        return cipher.iv + cipher.doFinal(bytes)
    }
    fun open(key:SecretKey,bytes:ByteArray,label:String):ByteArray {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        cipher.updateAAD(label.toByteArray())
        return cipher.doFinal(bytes,12,bytes.size-12)
    }
    fun write(key:SecretKey,id:String,src:File,dst:File,check:()->Unit) {
        val length=src.length()
        require(length>0)
        DataInputStream(src.inputStream()).use { input ->
            dst.outputStream().use { out ->
                var pos=0L
                val data=ByteArray(BLOCK)
                try {
                    while(pos<length) {
                        check()
                        val n=minOf(length-pos,BLOCK.toLong()).toInt()
                        input.readFully(data,0,n)
                        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                        cipher.init(Cipher.ENCRYPT_MODE,key)
                        cipher.updateAAD("$id/$length/$pos".toByteArray())
                        out.write(cipher.iv)
                        out.write(cipher.doFinal(data,0,n))
                        pos+=n
                    }
                } finally { data.fill(0) }
                out.fd.sync()
            }
        }
    }
    class Reader(private val key:SecretKey,private val id:String,private val length:Long,file:File):Closeable {
        private val input=RandomAccessFile(file,"r")
        private var index=-1L
        private var cache=ByteArray(0)
        fun read(pos:Long,b:ByteArray,offset:Int,n:Int):Int {
            if(n==0) return 0
            if(pos>=length) return -1
            val i=pos/BLOCK
            if(index!=i) {
                input.seek(i*(BLOCK+EXTRA))
                val start=i*BLOCK
                val data=ByteArray(minOf(length-start,BLOCK.toLong()).toInt()+EXTRA)
                input.readFully(data)
                val next=open(key,data,"$id/$length/$start")
                cache.fill(0)
                cache=next
                index=i
            }
            val j=(pos%BLOCK).toInt()
            val count=minOf(n,cache.size-j)
            cache.copyInto(b,offset,j,j+count)
            return count
        }
        override fun close() { cache.fill(0);input.close() }
    }
}
