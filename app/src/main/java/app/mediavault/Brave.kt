package app.mediavault

import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.Bundle
import okhttp3.HttpUrl.Companion.toHttpUrl

// Published at https://brave.com/.well-known/assetlinks.json
private const val BRAVE="com.brave.browser"
private const val CERT="9C2DB70513515FDBFBBC585B3EDF3D7123D4DC67C94FFD306361C1D79BBF18AC"

fun verifiedBrave(pm:PackageManager):Boolean = runCatching {
    val digest=CERT.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    pm.hasSigningCertificate(BRAVE,digest,PackageManager.CERT_INPUT_SHA256)
}.getOrDefault(false)

fun braveTab(url:String)=Intent(Intent.ACTION_VIEW,Policy.url(url).toUri()).apply {
    setPackage(BRAVE)
    addCategory(Intent.CATEGORY_BROWSABLE)
    putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION",null) })
    putExtra("android.support.customtabs.extra.TITLE_VISIBILITY",1)
    putExtra("android.support.customtabs.extra.ENABLE_URLBAR_HIDING",false)
}

fun browserHost(url:String)=Policy.url(url).toHttpUrl().host
