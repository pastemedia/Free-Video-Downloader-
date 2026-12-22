package app.mediavault

import android.graphics.Bitmap
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import android.util.Base64

object BrowserPolicy {
    private val blocked=listOf("doubleclick.net","googlesyndication.com","google-analytics.com",
        "googletagmanager.com","adservice.google.com","adsystem.com","amazon-adsystem.com",
        "adnxs.com","scorecardresearch.com","taboola.com","outbrain.com","hotjar.com","criteo.com")
    fun allowed(url:String):Boolean=runCatching {
        val host=Policy.url(url).toHttpUrl().host
        val rules=Protection.rules
        blocked.none { host==it || host.endsWith("."+it) } &&
            rules?.ads?.blocks(host)!=true && rules?.threats?.blocks(host)!=true
    }.getOrDefault(false)

    fun address(text:String):String {
        val value=text.trim()
        val url=when {
            value.startsWith("https://",true) -> value
            value.contains("://") || value.substringBefore('/').contains(':') -> throw IllegalArgumentException()
            '.' in value && ' ' !in value -> "https://"+value
            else -> "https://search.brave.com/search".toHttpUrl().newBuilder().addQueryParameter("q",value).build().toString()
        }
        require(allowed(url))
        return Policy.url(url)
    }
}

private fun WebView.wipeSession() {
    stopLoading()
    onPause()
    clearHistory()
    clearCache(true)
    clearFormData()
    clearSslPreferences()
    CookieManager.getInstance().removeAllCookies(null)
    WebStorage.getInstance().deleteAllData()
    webChromeClient=null
    webViewClient=WebViewClient()
    removeAllViews()
    destroy()
}

@Suppress("SetJavaScriptEnabled")
@Composable
fun Browser(start:String,save:(String,Preview,String)->Unit,analyze:(String)->Unit) {
    val c=LocalActivity.current as MainActivity
    val scope=rememberCoroutineScope()
    val focus=LocalFocusManager.current
    var input by remember { mutableStateOf(start) }
    var page by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var blockedCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableIntStateOf(0) }
    var bookmarks by remember { mutableStateOf(emptyList<String>()) }
    var showMarks by remember { mutableStateOf(false) }
    var marksReady by remember { mutableStateOf(false) }
    val detected=remember { mutableStateListOf<String>() }
    var choice by remember { mutableStateOf("") }
    var hasBack by remember { mutableStateOf(false) }
    var closed by remember { mutableStateOf(false) }
    val marks=c.getSharedPreferences("sites",0)
    LaunchedEffect(Unit) {
        bookmarks=withContext(Dispatchers.IO) {
            marks.getStringSet("marks",emptySet()).orEmpty().mapNotNull {
                runCatching { Policy.url(String(Crypto.open(key,Base64.decode(it,Base64.NO_WRAP),"bookmark"))) }.getOrNull()
            }
        }
        marksReady=true
    }
    fun changeMarks(list:List<String>) {
        bookmarks=list
        scope.launch {
            val encoded=withContext(Dispatchers.IO) {
                list.map { Base64.encodeToString(Crypto.seal(key,it.toByteArray(),"bookmark"),Base64.NO_WRAP) }.toSet()
            }
            marks.edit { putStringSet("marks",encoded) }
        }
    }
    fun suggest(url:String,forced:Boolean=false) {
        if(closed || url.isBlank() || url.length>8192 || url in detected || detected.size>=12) return
        if(!BrowserPolicy.allowed(url)) return
        if(!forced && Formats.suffix(url) !in Formats.media) return
        detected.add(url)
        if(choice.isEmpty()) choice=url
    }
    val web=remember {
        WebView(c).apply browser@{
            settings.apply {
                javaScriptEnabled=true
                javaScriptCanOpenWindowsAutomatically=false
                setSupportMultipleWindows(true)
                allowFileAccess=false
                allowContentAccess=false
                domStorageEnabled=false
                cacheMode=WebSettings.LOAD_NO_CACHE
                mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                mediaPlaybackRequiresUserGesture=true
                safeBrowsingEnabled=true
                setGeolocationEnabled(false)
            }
            isSaveEnabled=false
            CookieManager.getInstance().apply {
                setAcceptCookie(false)
                setAcceptThirdPartyCookies(this@browser,false)
            }
            webChromeClient=object:WebChromeClient() {
                override fun onProgressChanged(view:WebView,p:Int) { loading=p }
                override fun onPermissionRequest(request:PermissionRequest) { request.deny() }
            }
            setDownloadListener { url,_,_,mime,_ ->
                if(url!=null && BrowserPolicy.allowed(url) &&
                    (Formats.suffix(url) in Formats.original || Formats.suffix(url) in Formats.media ||
                    mime.orEmpty().startsWith("video/") || mime.orEmpty().startsWith("audio/"))) {
                    suggest(url,true)
                } else error="Unsupported download. Use a direct public file link."
            }
            webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                    val block=!BrowserPolicy.allowed(request.url.toString())
                    if(block && request.isForMainFrame) error="Navigation blocked. Public HTTPS links only."
                    return block
                }
                override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? {
                    val url=request.url.toString()
                    val rejected=!BrowserPolicy.allowed(url)
                    if(rejected && url.startsWith("https://")) view.post { if(!closed) blockedCount++ }
                    if(rejected || !runCatching {
                        Engine.client.dns.lookup(request.url.host!!).isNotEmpty()
                    }.getOrDefault(false)) {
                        return WebResourceResponse("text/plain","utf-8",403,"Blocked",emptyMap(),ByteArrayInputStream(ByteArray(0)))
                    }
                    if(request.method=="GET" && Formats.suffix(url) in Formats.media)
                        view.post { suggest(url) }
                    return null
                }
                override fun onPageStarted(view:WebView,url:String,icon:Bitmap?) {
                    if(!BrowserPolicy.allowed(url)) { view.stopLoading();return }
                    page=url
                    input=url
                    detected.clear()
                    choice=""
                    error=""
                    suggest(url)
                }
                override fun doUpdateVisitedHistory(view:WebView,url:String,reload:Boolean) {
                    if(!closed && url!=page && BrowserPolicy.allowed(url)) {
                        page=url
                        input=url
                        choice=""
                        detected.clear()
                        suggest(url)
                    }
                    hasBack=view.canGoBack()
                }
                override fun onPageFinished(view:WebView,url:String) {
                    if(!closed && page==url) { loading=100;hasBack=view.canGoBack() }
                }
                override fun onReceivedError(view:WebView,request:WebResourceRequest,e:WebResourceError) {
                    if(request.isForMainFrame) error="Cannot open this site. Try a public HTTPS page."
                }
            }
        }
    }
    val host=androidx.activity.compose.LocalActivity.current as MainActivity
    DisposableEffect(web) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            when(event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> web.onPause()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> web.onResume()
                else -> Unit
            }
        }
        host.lifecycle.addObserver(observer)
        onDispose { host.lifecycle.removeObserver(observer);closed=true;web.wipeSession() }
    }
    fun go(text:String) {
        focus.clearFocus()
        val url=runCatching { BrowserPolicy.address(text) }.getOrNull()
        if(url==null) { error="Blocked destination or invalid HTTPS address.";return }
        error=""
        input=url
        web.loadUrl(url)
    }
    LaunchedEffect(page) {
        if(page.isEmpty()) return@LaunchedEffect
        val current=page
        while(isActive) {
            delay(2000)
            web.evaluateJavascript("""JSON.stringify(Array.from(document.querySelectorAll('video,audio,video source,audio source')).slice(0,12).map(e=>(e.currentSrc||e.src||'').slice(0,8193)))""") { raw ->
                if(!closed && page==current) runCatching {
                    val urls=JSONArray(JSONTokener(raw).nextValue().toString())
                    for(i in 0 until urls.length()) suggest(urls.optString(i),true)
                }
            }
        }
    }
    BackHandler(page.isNotEmpty() && hasBack) { web.goBack() }
    Column(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(input,{input=it.take(8192)},Modifier.weight(1f),singleLine=true,
                placeholder={Text("Search or enter site")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri,imeAction=ImeAction.Go),
                keyboardActions=KeyboardActions(onGo={go(input)}),trailingIcon={
                    if(input.isNotBlank()) IconButton({input=""}) {Icon(Icons.Default.Close,"Clear address")}
                })
            TextButton({go(input)},enabled=input.isNotBlank()) {Text("Go")}
            IconButton({showMarks=true},enabled=marksReady) { Icon(Icons.Default.Star,"Bookmarks") }
        }
        if(loading in 1..99) LinearProgressIndicator({loading/100f},Modifier.fillMaxWidth())
        if(page.isNotEmpty()) Text("$blockedCount blocked  ·  "+browserHost(page),style=MaterialTheme.typography.labelSmall,
            color=MaterialTheme.colorScheme.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error,maxLines=2)
        if(page.isBlank()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Heading("Private browser")
                Text("Browse public sites. Play a video to detect it, then tap Save. If no file appears, try the page link.")
                Text("Ad and threat filters are active. Cookies and pop-ups are blocked. Closing this tab clears its history and cache. Sites and network providers can still see your activity.")
                Text("Bookmarks",fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
                for(mark in bookmarks) TextButton({go(mark)}) {Text(mark,maxLines=1,overflow=TextOverflow.Ellipsis)}
            }
        }
        AndroidView(factory={web},modifier=if(page.isEmpty()) Modifier.height(1.dp).fillMaxWidth() else Modifier.weight(1f).fillMaxWidth())
        if(page.isNotEmpty() || detected.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                if(page.isNotEmpty()) FilterChip(choice.isBlank() || choice==page,{choice=page},{Text("Page")})
                detected.filter { it!=page }.forEachIndexed { index,link ->
                    FilterChip(choice==link,{choice=link},{Text("${index+1} · "+Formats.suffix(link).take(6).uppercase().ifEmpty { "Media" }+" · "+browserHost(link))})
                }
            }
            val target=choice.ifBlank { page }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                if(hasBack) TextButton({web.goBack()}) { Text("Back") }
                else IconButton({web.reload()}) { Icon(Icons.Default.Refresh,"Reload") }
                TextButton({analyze(target)},enabled=!checking) { Text("Formats") }
                Button(onClick={
                    checking=true
                    error=""
                    scope.launch {
                        try {
                            val url=Policy.url(target)
                            val found=Engine.inspect(c,url)
                            save(url,found,found.quickFormat())
                        } catch(e:CancellationException) { throw e }
                        catch(e:Exception) {error=(e as? Problem)?.hint ?: "No downloadable media. Try Formats or another link."}
                        finally {checking=false}
                    }
                },modifier=Modifier.weight(1f),enabled=!checking) { Text(if(checking) "Checking…" else "Save to vault") }
            }
        }
    }
    if(showMarks) AlertDialog(onDismissRequest={showMarks=false},title={Text("Bookmarks")},text={
        LazyColumn {
            if(page.isNotEmpty() && page !in bookmarks) item {
                TextButton({changeMarks(listOf(page)+bookmarks); showMarks=false}) {Text("★  Bookmark current page")}
            }
            if(bookmarks.isEmpty()) item {Text("No bookmarks saved yet.")}
            items(bookmarks) { url ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    TextButton({showMarks=false;go(url)},Modifier.weight(1f)) {Text(url,maxLines=2,overflow=TextOverflow.Ellipsis)}
                    IconButton({changeMarks(bookmarks-url)}) {Icon(Icons.Default.Delete,"Remove bookmark")}
                }
            }
        }
    },confirmButton={TextButton({showMarks=false}) {Text("Close")}})
}
