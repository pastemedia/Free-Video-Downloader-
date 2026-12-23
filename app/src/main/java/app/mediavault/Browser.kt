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

internal object BrowserStart {
    val shortcuts=listOf(
        "YouTube" to "https://www.youtube.com/",
        "Instagram" to "https://www.instagram.com/",
        "Facebook" to "https://www.facebook.com/",
        "Brave Search" to "https://search.brave.com/"
    )
    fun destination(text:String):String? {
        if(text.isBlank()) return null
        return runCatching { BrowserPolicy.address(text) }.getOrNull()
    }
}

private suspend fun readBookmarks(c:MainActivity)=withContext(Dispatchers.IO) {
    c.getSharedPreferences("sites",0).getStringSet("marks",emptySet()).orEmpty().mapNotNull {
        runCatching { Policy.url(String(Crypto.open(key,Base64.decode(it,Base64.NO_WRAP),"bookmark"))) }.getOrNull()
    }
}

@Composable
fun Browser(start:String,save:(String,Preview,String)->Unit,analyze:(String)->Unit) {
    val c=LocalActivity.current as MainActivity
    val focus=LocalFocusManager.current
    var input by remember { mutableStateOf(start) }
    var destination by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    val link=destination
    if(link!=null) {
        BrowserSession(link,save,analyze) { last,reason ->
            input=last
            message=reason
            destination=null
        }
        return
    }
    // No WebView, network request or automatic navigation on the landing screen.
    val bookmarks by produceState(emptyList<String>()) { value=readBookmarks(c) }
    fun open(text:String) {
        val url=BrowserStart.destination(text)
        if(url==null) {
            message="Enter a search or a public HTTPS address that passes the safety filters."
            return
        }
        focus.clearFocus()
        input=url
        message=""
        destination=url
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=18.dp,vertical=12.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Heading("Private browser")
            Text("Search with Brave or open a website.",color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            OutlinedTextField(input,{input=it.take(8192)},Modifier.fillMaxWidth(),singleLine=true,
                placeholder={Text("Search or enter site")},keyboardOptions=KeyboardOptions(imeAction=ImeAction.Go),
                keyboardActions=KeyboardActions(onGo={open(input)}),trailingIcon={
                    if(input.isNotEmpty()) IconButton({input="";message=""}) {Icon(Icons.Default.Close,"Clear address")}
                })
        }
        if(message.isNotEmpty()) item { Text(message,color=MaterialTheme.colorScheme.error) }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button({open(input)},Modifier.weight(1f),enabled=input.isNotBlank()) {
                    Text(if(message.isEmpty()) "Go" else "Retry")
                }
                if(input.startsWith("https://",true) && BrowserStart.destination(input)!=null)
                    OutlinedButton({analyze(input)},Modifier.weight(1f)) {Text("Use in Home")}
            }
        }
        item { Text("Quick links",style=MaterialTheme.typography.titleMedium) }
        items(BrowserStart.shortcuts.chunked(2)) { pair ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                pair.forEach { (name,url) ->
                    FilledTonalButton({open(url)},Modifier.weight(1f).heightIn(min=52.dp)) {Text(name)}
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text("Ad and threat filters on",style=MaterialTheme.typography.titleSmall)
                    Text("Play a video to detect media. Closing the tab clears its cache and history. Sites and networks can still see your activity.",
                        style=MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {Text("Bookmarks",style=MaterialTheme.typography.titleMedium)}
        if(bookmarks.isEmpty()) item {Text("Tap the star on an open page to bookmark it.")}
        items(bookmarks) { mark -> TextButton({open(mark)}) {Text(mark,maxLines=1,overflow=TextOverflow.Ellipsis)} }
    }
}

@Suppress("SetJavaScriptEnabled")
@Composable
private fun BrowserSession(start:String,save:(String,Preview,String)->Unit,analyze:(String)->Unit,home:(String,String)->Unit) {
    val c=LocalActivity.current as MainActivity
    val scope=rememberCoroutineScope()
    val focus=LocalFocusManager.current
    var input by remember { mutableStateOf(start) }
    var page by remember { mutableStateOf(start) }
    var crashed by remember { mutableStateOf(false) }
    var pending by remember { mutableIntStateOf(1) }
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
        bookmarks=readBookmarks(c)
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
        runCatching { WebView(c).apply browser@{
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
                        if(request.isForMainFrame) view.post {
                            if(!closed && page==url) {
                                pending=0
                                error=if(rejected) "Page blocked by browser protection." else "Cannot reach a public address for this site. Check your connection."
                            }
                        }
                        return WebResourceResponse("text/plain","utf-8",403,"Blocked",emptyMap(),ByteArrayInputStream(ByteArray(0)))
                    }
                    if(request.method=="GET" && Formats.suffix(url) in Formats.media)
                        view.post { suggest(url) }
                    return null
                }
                override fun onPageStarted(view:WebView,url:String,icon:Bitmap?) {
                    if(!BrowserPolicy.allowed(url)) {
                        view.stopLoading()
                        pending=0
                        error="Page blocked by browser protection."
                        return
                    }
                    pending++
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
                    if(!closed && page==url) { loading=100;pending=0;hasBack=view.canGoBack() }
                }
                override fun onReceivedError(view:WebView,request:WebResourceRequest,e:WebResourceError) {
                    if(request.isForMainFrame) {
                        pending=0
                        error="Cannot open this page. Check your connection or try another site."
                    }
                }
                override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse) {
                    if(request.isForMainFrame) {
                        pending=0
                        error="Page unavailable (HTTP ${response.statusCode}). Try another address."
                    }
                }
                override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean {
                    crashed=true
                    return true
                }
            }
        } }.getOrNull()
    }
    if(web==null || crashed) {
        LaunchedEffect(Unit) {
            home(page,"Browser unavailable. Update Android System WebView and Chrome in Google Play, then retry.")
        }
        return
    }
    LaunchedEffect(web) {
        withFrameNanos { }
        web.loadUrl(start)
    }
    LaunchedEffect(pending) {
        if(pending>0) {
            delay(25000)
            if(!closed && !crashed && pending>0) {
                pending=0
                web.stopLoading()
                error="Page timed out. Check your connection and retry."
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
        onDispose {
            host.lifecycle.removeObserver(observer)
            closed=true
            if(crashed) web.destroy() else web.wipeSession()
        }
    }
    fun go(text:String) {
        focus.clearFocus()
        val url=runCatching { BrowserPolicy.address(text) }.getOrNull()
        if(url==null) { error="Blocked destination or invalid HTTPS address.";return }
        error=""
        input=url
        page=url
        pending++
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
    BackHandler { if(hasBack) web.goBack() else home("","") }
    Column(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton({home("","")}) { Icon(Icons.Default.Home,"Browser start") }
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
        if(error.isNotEmpty()) Row {
            TextButton({go(page)}) {Text("Retry")}
            TextButton({home("","")}) {Text("Browser start")}
        }
        AndroidView(factory={web},modifier=Modifier.weight(1f).fillMaxWidth())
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
