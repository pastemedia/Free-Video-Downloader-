package app.mediavault

import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.CodingErrorAction

object Formats {
    val documents=setOf("pdf","txt","doc","xls")
    val original=documents+setOf("m4v","mov","avi","wmv","webm","mkv")
    val media=setOf("mp3","mp4","m4a","aac","flac","wav","ogg","opus")+(original-documents)
    val types=mapOf("mp4" to "video/mp4","m4v" to "video/x-m4v","mov" to "video/quicktime",
        "wmv" to "video/x-ms-wmv","avi" to "video/x-msvideo","mkv" to "video/x-matroska",
        "webm" to "video/webm","mp3" to "audio/mpeg","m4a" to "audio/mp4",
        "pdf" to "application/pdf","txt" to "text/plain","doc" to "application/msword",
        "xls" to "application/vnd.ms-excel")
    fun suffix(url:String)=url.toHttpUrl().pathSegments.last().substringAfterLast('.',"").lowercase()
    fun rawFormat(format:String)=format.lowercase() in original
    fun match(ext:String,b:ByteArray):Boolean {
        val s=String(b,Charsets.ISO_8859_1)
        fun magic(hex:String)=hex.chunked(2).map { it.toInt(16).toByte() }.let { b.size>=it.size && it.indices.all { i->b[i]==it[i] } }
        if(s.startsWith("MZ") || s.startsWith("PK") || s.startsWith("#!") ||
            s.startsWith("\u007fELF") || s.startsWith("dex\n")) return false
        return when(ext) {
            "pdf" -> s.startsWith("%PDF-")
            "txt" -> b.isNotEmpty() && b.none { it==0.toByte() } && !s.trimStart().startsWith("<")
            "doc","xls" -> magic("d0cf11e0a1b11ae1")
            "mov","m4v" -> listOf("ftyp","moov","mdat","wide","free").any { s.startsWith(it,4) }
            "avi" -> s.startsWith("RIFF") && s.startsWith("AVI ",8)
            "wmv" -> magic("3026b2758e66cf11a6d900aa0062ce6c")
            "webm","mkv" -> magic("1a45dfa3")
            else -> false
        }
    }
    fun validate(ext:String,file:File) {
        if(ext=="txt") {
            val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            InputStreamReader(file.inputStream(),decoder).use { reader ->
                val b=CharArray(8192)
                while(true) {
                    val n=reader.read(b)
                    if(n<0) break
                    if((0 until n).any { b[it]=='\u0000' }) throw Problem("Invalid text file.")
                }
            }
        }
        if(ext=="doc" || ext=="xls") {
            val marker=if(ext=="doc") "WordDocument" else "Workbook"
            val needle=marker.toByteArray(Charsets.UTF_16LE)
            val found=file.inputStream().buffered().use { input ->
                val bytes=ByteArray(1024*1024)
                var used=0
                while(used<bytes.size) {
                    val n=input.read(bytes,used,bytes.size-used)
                    if(n<0) break
                    used+=n
                }
                (0..used-needle.size step 2).any { i ->
                    bytes[i]==needle[0] && needle.indices.all { j->bytes[i+j]==needle[j] }
                }
            }
            if(!found) throw Problem("Unrecognized Office document.")
        }
    }
}

fun Preview.quickFormat():String = choices.keys.firstOrNull { it.endsWith("p") }
    ?: choices.keys.first()
