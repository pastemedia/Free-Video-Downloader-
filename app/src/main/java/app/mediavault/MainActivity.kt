package app.mediavault

import android.app.NotificationManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import android.widget.Toast
import android.content.Intent
import android.os.*
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.core.content.edit
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

import java.util.UUID

class MainActivity:ComponentActivity() {
    var scanUri by mutableStateOf<android.net.Uri?>(null)
    private val scanPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri?.scheme=="content" && uri.authority!=packageName+".share") scanUri=uri
    }
    fun chooseScanFile() { scanPicker.launch(arrayOf("*/*")) }
    private var destinationItem:Item?=null
    private val destination=registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val item=destinationItem
        destinationItem=null
        val uri=result.data?.data
        if(item!=null && result.resultCode==RESULT_OK && uri!=null && uri.scheme=="content" &&
            uri.authority!=packageName+".share") {
            lifecycleScope.launch {
                val ok=withContext(Dispatchers.IO) {
                    try {
                        requireNotNull(contentResolver.openOutputStream(uri,"wt")).use { out ->
                            item.copyTo(this@MainActivity,out) { ensureActive() }
                        }
                        true
                    } catch(_:Exception) { false }
                }
                Toast.makeText(this@MainActivity,if(ok) "Copy saved" else "Export failed. Check for an incomplete copy.",Toast.LENGTH_LONG).show()
            }
        }
    }
    fun releaseCopy(item:Item,share:Boolean) {
        lifecycleScope.launch {
            try {
                val name=withContext(Dispatchers.IO) { item.filename() }
                if(share) ShareProvider.share(this@MainActivity,item,name)
                else {
                    destinationItem=item
                    destination.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type=item.mime
                        putExtra(Intent.EXTRA_TITLE,name)
                    })
                }
            } catch(_:Exception) { Toast.makeText(this@MainActivity,"Cannot open chooser",Toast.LENGTH_SHORT).show() }
        }
    }
    private var filtersReady by mutableStateOf(false)
    private var incoming by mutableStateOf("")
    private var error by mutableStateOf("")
    var showTransfers by mutableStateOf(false)
    var alertsEnabled by mutableStateOf(false)
    private fun refreshAlerts() {
        val manager=getSystemService(NotificationManager::class.java)
        alertsEnabled=manager.areNotificationsEnabled() &&
            manager.getNotificationChannel("jobs")?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    override fun onResume() {
        super.onResume()
        refreshAlerts()
    }
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshAlerts()
        if(!it) Toast.makeText(this,"Download continues. See Transfers for progress.",Toast.LENGTH_LONG).show()
    }
    fun requestAlerts(manual:Boolean=false) {
        if(Build.VERSION.SDK_INT>=33 && !prefs.getBoolean("alertsAsked",false) &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            prefs.edit { putBoolean("alertsAsked",true) }
            permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else if(manual) {
            val settings=android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
            try { startActivity(Intent(settings).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,packageName)) }
            catch(_:android.content.ActivityNotFoundException) {
                Toast.makeText(this,"Open Android Settings → Apps → MediaVault → Notifications",Toast.LENGTH_LONG).show()
            }
        }
    }
    override fun dispatchTouchEvent(event:android.view.MotionEvent):Boolean {
        val obscured=android.view.MotionEvent.FLAG_WINDOW_IS_OBSCURED or
            android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED
        if(event.flags and obscured != 0) return true
        return super.dispatchTouchEvent(event)
    }
    private fun receive(i:Intent) {
        if(i.action=="app.mediavault.TRANSFERS") showTransfers=true
        if(i.action==Intent.ACTION_SEND && i.type=="text/plain") {
            val text=runCatching { i.getStringExtra(Intent.EXTRA_TEXT)?.take(8192) }.getOrNull().orEmpty()
            incoming=Regex("https://[^\\s]+",RegexOption.IGNORE_CASE).find(text)?.value ?: text
        }
    }
    override fun onNewIntent(intent:Intent) { super.onNewIntent(intent); receive(intent) }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(Build.VERSION.SDK_INT>=31) window.setHideOverlayWindows(true)
        window.decorView.importantForAutofill=android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if(Build.VERSION.SDK_INT>=30) window.decorView.importantForContentCapture=android.view.View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        lifecycleScope.launch {
            try { Protection.ready(this@MainActivity);filtersReady=true }
            catch(_:Exception) {error="Cannot load protection lists. Restart the app."}
        }
        enableEdgeToEdge()
        receive(intent)
        setContent {
            val colors=if(isSystemInDarkTheme()) darkColorScheme(primary=Color(0xff72e8c7),background=Color(0xff101720),
                surface=Color(0xff101720),primaryContainer=Color(0xff164e47),secondaryContainer=Color(0xff19483e))
            else lightColorScheme(primary=Color(0xff006956),background=Color(0xfff5f8f8),
                surface=Color(0xfff5f8f8),primaryContainer=Color(0xffb1f6e0),secondaryContainer=Color(0xffb1f6e0))
            MaterialTheme(colorScheme=colors) {
                Surface(Modifier.fillMaxSize()) {
                    if(!filtersReady) Column(Modifier.safeDrawingPadding().padding(32.dp),
                        verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                        Image(painterResource(R.drawable.ic_vault),null,Modifier.size(84.dp))
                        Spacer(Modifier.height(22.dp))
                        Text("MediaVault",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
                        Text("Private video & audio",color=colors.onSurfaceVariant)
                        Spacer(Modifier.height(28.dp))
                        if(error.isEmpty()) CircularProgressIndicator()
                        Text(error.ifEmpty { "Loading protection…" },Modifier.padding(top=16.dp))
                    } else App(incoming,{incoming=""})
                }
            }
        }
    }
}

val tabs=listOf("Home","Transfers","Library","Settings","Browser")
val busy=setOf("Scanning","Checking","Downloading","Converting","Encrypting","Retrying","Queued")
fun size(bytes:Long)=if(bytes<=0) "Size unknown" else "%.1f MB".format(bytes/1048576.0)

@Composable
fun App(shared:String,consume:()->Unit) {
    val c=LocalActivity.current as MainActivity
    val db=remember { VaultDB.items(c) }
    val items by remember { db.all() }.collectAsState(initial=emptyList())
    var page by remember { mutableIntStateOf(0) }
    var url by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf<Item?>(null) }
    val scope=rememberCoroutineScope()
    val submitting=remember { java.util.concurrent.atomic.AtomicBoolean() }
    val notices=remember { SnackbarHostState() }
    fun note(msg:String) { scope.launch { notices.showSnackbar(msg) } }
    LaunchedEffect(c.showTransfers) { if(c.showTransfers) { playing=null;page=1;c.showTransfers=false } }
    LaunchedEffect(shared) { if(shared.isNotBlank()) { playing=null;page=0;url=shared;consume() } }
    LaunchedEffect(c.scanUri) { if(c.scanUri!=null) { playing=null;page=3 } }
    BackHandler(playing!=null || page!=0) { if(playing!=null) playing=null else page=0 }
    val icons=listOf(Icons.Default.Home,Icons.AutoMirrored.Filled.List,Icons.Default.PlayArrow,Icons.Default.Settings,Icons.Default.Search)
    fun queue(link:String,preview:Preview,format:String) {
        scope.launch {
            if(!submitting.compareAndSet(false,true)) return@launch
            try {
                val duplicate=withContext(Dispatchers.IO) {
                    items.any { it.format==format && (it.state in busy || it.state=="Saved" || it.state=="Paused") && it.link()==link }
                }
                if(duplicate) { note("Already saved or queued.");return@launch }
                val item=withContext(Dispatchers.IO) {
                    val id=UUID.randomUUID().toString()
                    Item(id,Crypto.seal(key,link.toByteArray(),"url$id"),
                        Crypto.seal(key,preview.title.toByteArray(),"title$id"),format)
                }
                withContext(NonCancellable) {
                    db.insert(item)
                    Speed.recent.remember(item.id,preview,format)
                    schedule(c,item,preview.direct)
                }
                page=1
                url=""
                c.requestAlerts()
            } catch(e:Exception) { note("Could not queue download.") }
            finally { submitting.set(false) }
        }
    }
    Scaffold(snackbarHost={ SnackbarHost(notices) },bottomBar={
        if(playing==null) NavigationBar {
            listOf(0,4,1,2,3).forEach { i ->
                val name=tabs[i]
                NavigationBarItem(page==i,{page=i},{ Icon(icons[i],null) },label={Text(name,maxLines=1,fontSize=11.sp)})
            }
        }
    }) { inset ->
        Column(Modifier.padding(inset).fillMaxSize().imePadding()) {
            playing?.let { Watch(it) { playing=null };return@Column }
            Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_vault),null,Modifier.size(34.dp))
                Text("  MediaVault",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=21.sp)
            }
            when(page) {
                0 -> Home(url,{url=it},{page=5},::queue)
                5 -> Batch(url,{page=0}) { count,skipped ->
                    page=1
                    url=""
                    note("$count queued · $skipped skipped")
                }
                4 -> Browser(url,::queue) { url=it;page=0 }
                1,2 -> {
                    var filter by remember(page) { mutableStateOf("All") }
                    var search by remember(page) { mutableStateOf("") }
                    val matches by produceState<Set<String>?>(null,search,items.map { it.id to it.title.contentHashCode() }) {
                        value=if(search.isBlank()) null else withContext(Dispatchers.IO) {
                            delay(150)
                            items.filter { runCatching { it.name().contains(search.trim(),true) }.getOrDefault(false) }.map { it.id }.toSet()
                        }
                    }
                    val categories=if(page==1) listOf("All","Active","Paused","Failed") else listOf("All","Videos","Audio","Documents","Quarantine")
                    val rows=items.filter { item ->
                        (matches?.contains(item.id)!=false) && (page==1 || item.state=="Saved" || item.state.startsWith("Quarantined")) && when(filter) {
                            "Active" -> item.state in busy
                            "Paused" -> item.state=="Paused"
                            "Failed" -> item.state !in busy && item.state !in setOf("Saved","Cancelled","Paused")
                            "Quarantine" -> item.state.startsWith("Quarantined")
                            "Videos" -> item.mime.startsWith("video/")
                            "Audio" -> item.mime.startsWith("audio/")
                            "Documents" -> item.ext in Formats.documents
                            else -> true
                        }
                    }
                    LazyColumn(contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        item { Heading(if(page==1) "Downloads" else "Private library") }
                        item { OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),label={Text("Search by title")},singleLine=true) }
                        item {
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                categories.forEach { name ->
                                    FilterChip(filter==name,{filter=name},{Text(name)})
                                }
                            }
                        }
                        if(page==1 && rows.isNotEmpty()) item {
                            val pausable=rows.filter { it.state in setOf("Checking","Downloading","Retrying","Queued") }
                            val paused=rows.filter { it.state=="Paused" }
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                if(pausable.isNotEmpty()) OutlinedButton({
                                    scope.launch { pausable.forEach { Transfer.pause(c,it) } }
                                }) { Text("Pause all ("+pausable.size+")") }
                                if(paused.isNotEmpty()) OutlinedButton({
                                    scope.launch { paused.forEach { requeue(c,it) } }
                                }) { Text("Resume all ("+paused.size+")") }
                            }
                        }
                        if(rows.isEmpty()) item { Text(if(filter!="All") "No matching files." else if(page==1) "Paste a link on Home or browse a site to start." else "Finished downloads will appear here.") }
                        items(rows,key={it.id}) { item ->
                            Entry(item,{playing=item},::note)
                        }
                    }
                }
                else -> Settings(items)
            }
        }
    }
}

@Composable fun Heading(text:String) {
    Text(text,style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
}

@Composable
fun Home(url:String,change:(String)->Unit,batch:()->Unit,save:(String,Preview,String)->Unit) {
    val c=LocalActivity.current as MainActivity
    val clipboard=LocalClipboardManager.current
    val scope=rememberCoroutineScope()
    var result by remember(url) { mutableStateOf<Preview?>(null) }
    var selected by remember(url) { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember(url) { mutableStateOf("") }
    LaunchedEffect(url) { job?.cancel();job=null }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xff102131),Color(0xff075c54))),
            RoundedCornerShape(26.dp)).padding(22.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("SAVE TO VAULT",color=Color(0xff84edca),fontWeight=FontWeight.Bold,fontSize=12.sp,letterSpacing=2.sp)
            Text("Save a link",fontWeight=FontWeight.Bold,fontSize=28.sp,color=Color.White)
            Text("Paste a video, audio or document link, or use the Browser tab to find media.",color=Color(0xffd8ece8))
        }
        OutlinedTextField(url,{change(it.take(8192))},Modifier.fillMaxWidth(),label={Text("HTTPS link")},
            shape=RoundedCornerShape(16.dp),maxLines=3,trailingIcon={
                if(url.isBlank()) TextButton({change(clipboard.getText()?.text?.trim().orEmpty().take(8192))}) { Text("Paste") }
                else IconButton({change("")}) { Icon(Icons.Default.Close,"Clear") }
            })
        if(result==null) Button(onClick={
            if(job!=null) { job?.cancel();job=null }
            else job=scope.launch {
                delay(1)
                try {
                    error=""
                    val found=Engine.inspect(c,Policy.url(url.trim()))
                    selected=if("720p" in found.choices) "720p" else found.choices.keys.first()
                    result=found
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) {
                    error=when(e) {
                        is Problem -> e.hint
                        is IllegalArgumentException -> "Enter a public HTTPS link without credentials."
                        else -> "Could not read this link. Check your connection and try again."
                    }
                } finally { if(isActive) job=null }
            }
        },enabled=url.isNotBlank(),modifier=Modifier.fillMaxWidth().height(52.dp)) {
            if(job!=null) CircularProgressIndicator(Modifier.size(20.dp),color=MaterialTheme.colorScheme.onPrimary,strokeWidth=2.dp)
            Text(if(job==null) "Analyze link" else "   Checking link · Cancel")
        }
        if(job==null) OutlinedButton(batch,Modifier.fillMaxWidth()) { Text("Batch, playlist or schedule") }
        if(job==null) BrowserButton(url) { error=it }
        if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
        result?.let { preview ->
            val image by produceState<android.graphics.Bitmap?>(null,preview) { value=Engine.thumbnail(preview.thumb) }
            image?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxWidth().heightIn(max=175.dp)) }
            Text(preview.title,fontWeight=FontWeight.Bold,fontSize=20.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
            val tracks=preview.choices.getValue(selected)
            Text(listOfNotNull(if(preview.seconds>0) android.text.format.DateUtils.formatElapsedTime(preview.seconds.toLong()) else null,
                if(tracks.all { it.size>0 }) "Approx. input "+size(tracks.sumOf { it.size }) else "Size unknown").joinToString("  ·  "))
            if(preview.original!=null) {
                Text("Original file · "+preview.original.uppercase(),fontWeight=FontWeight.Bold)
                if(preview.original in Formats.documents) Text("Only open trusted documents. PDFs and Office files may contain active content.")
            } else for(video in listOf(true,false)) {
                val options=preview.choices.keys.filter { it.endsWith("p")==video }
                if(options.isNotEmpty()) {
                    Text(if(video) "Video  ·  MP4" else "Audio only",fontWeight=FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        options.forEach { f -> FilterChip(selected==f,{selected=f},{Text(f.removeSuffix(" p"))}) }
                    }
                }
            }
            Button({save(Policy.url(url.trim()),preview,selected)},Modifier.fillMaxWidth().height(54.dp)) { Text("Download to vault") }
        }
        Text("Use links you have permission to download. Some sites restrict public posts or require sign-in.",
            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Entry(item:Item,play:()->Unit,note:(String)->Unit) {
    val c=LocalActivity.current as MainActivity
    val db=VaultDB.items(c)
    val scope=rememberCoroutineScope()
    var confirm by remember(item.state) { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    val title by produceState("Protected media",item.id,item.title.contentHashCode()) {
        value=withContext(Dispatchers.IO) { runCatching { item.name() }.getOrDefault("Cannot decrypt title") }
    }
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            val due=c.prefs.getLong("due"+item.id,0L)
            if(item.state=="Queued" && due>System.currentTimeMillis())
                Text("Scheduled · "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(due)))
            Text(title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
            Text(item.format.removeSuffix(" p")+"  ·  "+if(item.state=="Saved") size(item.size) else if(item.state=="Downloading" && item.percent>0) "Downloading ${item.percent}%" else item.state,
                style=MaterialTheme.typography.bodyMedium)
            if(item.state=="Downloading") {
                val rate by produceState(0L,item.id) {
                    while(isActive) { value=Transfer.rates[item.id] ?: 0L;delay(1000) }
                }
                if(rate>0) Text(if(rate>=1048576) "%.2f MiB/s".format(rate/1048576.0) else "%.0f KiB/s".format(rate/1024.0),
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
            }
            if(item.state=="Downloading" && item.percent>0) LinearProgressIndicator({item.percent/100f},Modifier.fillMaxWidth())
            else if(item.state in busy && item.state!="Queued") LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                if(item.state.startsWith("Quarantined") || item.state.startsWith("Blocked ·")) {
                    Text("Access blocked",color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(10.dp))
                } else if(scanning) Text("Scanning…",Modifier.padding(10.dp))
                else when(item.state) {
                    "Saved" -> {
                        if(item.ext !in Formats.documents) Button(play) { Text("Play") }
                        TextButton({
                            scanning=true
                            scope.launch {
                                try {
                                    val reason=Protection.inspectSaved(c,item)
                                    note(reason?.let { "Quarantined · $it" } ?: "No known match. Unknown threats are possible.")
                                } catch(e:CancellationException) { throw e }
                                catch(_:Exception) { note("Could not scan this item.") }
                                finally { scanning=false }
                            }
                        }) {Text("Scan")}
                        TextButton({confirm="Share"}) { Text("Share") }
                        TextButton({confirm="Save as"}) { Text("Save as / SD") }
                        if(item.ext in setOf("mp4","mp3","m4a")) TextButton({confirm="Export"}) { Text("Export") }
                    }
                    in busy -> {
                        if(item.state in setOf("Checking","Downloading","Retrying","Queued"))
                            TextButton({scope.launch { Transfer.pause(c,item) }}) {Text("Pause")}
                        TextButton({scope.launch {Transfer.cancel(c,item)}}) { Text("Cancel") }
                    }
                    else -> TextButton({
                        scope.launch {
                            requeue(c,item)
                        }
                    }) { Text(if(item.state=="Paused") "Resume" else "Retry") }
                }
                if(item.state !in busy && !scanning) TextButton({confirm="Delete"}) { Text("Delete") }
            }
        }
    }
    if(confirm.isNotEmpty()) {
        val action=confirm
        val exporting=action!="Delete"
        AlertDialog(onDismissRequest={confirm=""},title={Text(if(exporting) "Create an unencrypted copy?" else "Delete from vault?")},
            text={Text(if(exporting) "The copy leaves the vault. The destination can retain it. Only open documents from trusted sources."
                else "This removes the vault file and download record. Exported copies will remain.")},
            dismissButton={TextButton({confirm=""}) {Text("Keep private")}},
            confirmButton={TextButton({
                confirm=""
                fun perform() { scope.launch {
                    try {
                        if(exporting) { export(c,item);note("Exported to "+if(item.ext=="mp4") "Movies/MediaVault" else "Music/MediaVault") }
                        else withContext(Dispatchers.IO) {
                            check(!item.file(c).exists() || item.file(c).delete())
                            item.stage(c).deleteRecursively()
                            db.remove(item)
                        }
                    } catch(e:Exception) { note("Operation failed. Check storage and try again.") }
                } }
                if(exporting && action!="Export") c.releaseCopy(item,action=="Share") else perform()
            }) {Text(confirm)}})
    }
}

@Composable
fun Settings(items:List<Item>) {
    val bytes=items.sumOf { it.size }
    val c=LocalActivity.current as MainActivity
    var wifi by remember { mutableStateOf(c.prefs.getBoolean("wifi",false)) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Heading("Settings")
        Text("Background downloads",fontWeight=FontWeight.Bold)
        Text("Downloads continue when you switch apps or turn off the screen. Android may delay work to save battery.")
        Text(if(c.alertsEnabled) "Download notifications enabled" else "Notifications off · See progress in Transfers")
        OutlinedButton({c.requestAlerts(true)}) { Text(if(c.alertsEnabled) "Manage notifications" else "Enable notifications") }
        SpeedSettings()
        SecurityPanel(items)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Wi-Fi only",Modifier.weight(1f),fontWeight=FontWeight.Bold)
            Switch(wifi,{wifi=it;c.prefs.edit { putBoolean("wifi",wifi) }})
        }
        Text("Applies to newly queued downloads. Link checks and thumbnails use your current connection.")
        HorizontalDivider()
        Text("Vault storage",fontWeight=FontWeight.Bold)
        Text(if(bytes==0L) "Empty" else size(bytes))
        Text(size(c.filesDir.usableSpace)+" free on device")
        HorizontalDivider()
        Text("Browser protection",fontWeight=FontWeight.Bold)
        Text("The Browser tab uses Android WebView. Cookies, pop-ups, and some tracker domains are blocked. Bookmarks are encrypted. Closing the tab clears its history and cache.")
        Text(if(verifiedBrave(c.packageManager)) "Brave signature verified. Manage Shields and ad blocking in Brave." else "Verified Brave unavailable. Use the in-app browser or install Brave for optional external browsing.")
        HorizontalDivider()
        Text("Privacy",fontWeight=FontWeight.Bold)
        Text("Anyone using your unlocked phone can access and export saved files. Screenshots are disabled. Completed files use AES-256-GCM encryption. Temporary downloads stay in private app storage during processing.")
        Text("Uninstalling or clearing app data permanently removes the vault. Export files you want to keep first.")
        Text("MediaVault 1.8  ·  yt-dlp and FFmpeg",style=MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BrowserButton(input:String,report:(String)->Unit) {
    val activity=LocalActivity.current as MainActivity
    val scope=rememberCoroutineScope()
    val link=input.trim().ifEmpty { "https://search.brave.com/" }
    var confirm by remember(link) { mutableStateOf(false) }
    var checking by remember(link) { mutableStateOf(false) }
    OutlinedButton(onClick={
        when {
            runCatching { browserHost(link) }.isFailure -> report("Use a public HTTPS website address.")
            !verifiedBrave(activity.packageManager) -> report("Install official Brave Browser from Google Play to use this option.")
            else -> confirm=true
        }
    },enabled=!checking,modifier=Modifier.fillMaxWidth()) {
        Text(if(checking) "Checking website…" else if(input.isBlank()) "Browse with Brave" else "Open link in Brave")
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},
        title={Text("Open in Brave?")},
        text={Text(browserHost(link)+"\n\nBrave will receive the full link and may use its cookies and history. Shields follows your Brave settings. Use Share in Brave to send a link back.")},
        dismissButton={TextButton({confirm=false}) { Text("Cancel") }},
        confirmButton={TextButton({
            confirm=false
            checking=true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { Engine.client.dns.lookup(browserHost(link)) }
                    check(verifiedBrave(activity.packageManager))
                    val tab=braveTab(link)
                    activity.startActivity(tab)
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) { report("Website or verified browser unavailable.") }
                finally { checking=false }
            }
        }) {Text("Open Brave")}})
}
