package app.mediavault

import java.io.IOException
import java.security.MessageDigest

object TransferPolicy {
    const val LIMIT=Long.MAX_VALUE/256
    const val RESERVE=64_000_000L
    private val range=Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)")
    private val strongTag=Regex("\"[!#-~]*\"")

    fun validTag(value:String)=value.length<=1024 && strongTag.matches(value)

    // ETags are scoped to a resource. Keep signed URLs out of the resume marker.
    fun resource(url:String)=MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    fun expectedSize(status:Int,offset:Long,tag:String,responseTag:String?,
                     contentRange:String?,length:Long):Long {
        if(status==200) return length
        if(status!=206 || offset<=0 || !validTag(tag) || tag!=responseTag)
            throw IOException("Unexpected partial response")
        val fields=range.matchEntire(contentRange.orEmpty())?.groupValues
            ?: throw IOException("Invalid range")
        val total=fields[3].toLongOrNull() ?: throw IOException("Invalid total")
        if(total<=offset || fields[1].toLongOrNull()!=offset ||
            fields[2].toLongOrNull()!=total-1 || (length>=0 && length!=total-offset))
            throw IOException("Incomplete range")
        return total
    }
}
