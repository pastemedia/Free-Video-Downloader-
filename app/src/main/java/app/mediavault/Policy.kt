package app.mediavault

import java.net.Inet4Address
import java.net.InetAddress
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object Policy {
    fun url(input: String): String {
        require(input.length in 9..8192 && input.none { it <= ' ' || it == '\\' })
        require(input.startsWith("https://", true) && '@' !in input.substringAfter("://").substringBefore('/').substringBefore('?'))
        val u = requireNotNull(input.toHttpUrlOrNull())
        require(u.isHttps && u.port == 443 && u.username.isEmpty() && u.password.isEmpty())
        val host=u.host.lowercase()
        require('.' in host && host.length<=253 && host.split('.').all {
            it.length in 1..63 && it.first()!='-' && it.last()!='-' &&
                it.all { ch -> ch in 'a'..'z' || ch in '0'..'9' || ch=='-' }
        })
        require(host.substringAfterLast('.') !in setOf("local","localhost","internal","lan","home","arpa","onion","invalid"))
        // Require a DNS name. Block decimal, octal, hex and abbreviated address forms.
        require(host.substringAfterLast('.').any { it in 'a'..'z' } &&
            !host.substringAfterLast('.').startsWith("0x"))
        return u.newBuilder().fragment(null).build().toString()
    }

    fun publicIp(ip: InetAddress): Boolean {
        if (ip !is Inet4Address || ip.isSiteLocalAddress || ip.isLoopbackAddress ||
            ip.isLinkLocalAddress || ip.isMulticastAddress) return false
        val (a,b,c) = ip.address.map { it.toInt() and 255 }
        return a in 1..223 && !(a == 100 && b in 64..127) &&
            !(a == 192 && (b == 0 || b == 88 && c == 99)) &&
            !(a == 198 && (b in 18..19 || b == 51 && c == 100)) &&
            !(a == 203 && b == 0 && c == 113)
    }
    fun safeTitle(value:String)=value.filterNot {
        it.isISOControl() || it.category==CharCategory.FORMAT
    }.trim().take(160).ifBlank { "Media" }

    fun media(b: ByteArray): Boolean {
        val s = String(b, Charsets.ISO_8859_1)
        if(s.startsWith("MZ") || s.startsWith("PK") || s.startsWith("#!") ||
            s.startsWith("\u007fELF") || s.startsWith("dex\n")) return false
        return s.startsWith("ftyp",4) || s.startsWith("ID3") ||
            s.startsWith("OggS") || s.startsWith("fLaC") ||
            s.startsWith("RIFF") && s.startsWith("WAVE",8) ||
            s.startsWith("\u001aEß£") || b.size >= 2 && b[0].toInt() == -1 && (b[1].toInt() and 224) == 224
    }
}
