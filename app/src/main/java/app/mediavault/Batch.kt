package app.mediavault

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Calendar

@Composable
fun Batch(initial:String,close:()->Unit,done:(Int,Int)->Unit) {
    val c=LocalActivity.current as MainActivity
    var text by remember { mutableStateOf(initial) }
    var rows by remember { mutableStateOf(emptyList<Candidate>()) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var format by remember { mutableStateOf("Original") }
    var at by remember { mutableLongStateOf(0) }
    var message by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun load(list:List<Candidate>) {
        rows=list
        selected=list.map { it.url }.toSet()
        message=if(list.isEmpty()) "No public entries found." else ""
    }
    fun action(block:suspend ()->Unit) {
        if(working) return
        working=true
        message=""
        scope.launch {
            try { block() }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { message="Check the public HTTPS links or playlist and try again." }
            finally { working=false }
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri?.scheme=="content" && uri.authority!=c.packageName+".share") action {
            text=withContext(Dispatchers.IO) {
                requireNotNull(c.contentResolver.openInputStream(uri)).use { input ->
                    val data=ByteArray(262145)
                    var n=0
                    while(n<data.size) {
                        val k=input.read(data,n,data.size-n)
                        if(k<0) break
                        n+=k
                    }
                    require(n<data.size)
                    String(data,0,n,Charsets.UTF_8).removePrefix("\uFEFF")
                }
            }
            load(QueuePlan.parse(text))
        }
    }
    BackHandler { if(rows.isEmpty()) close() else rows=emptyList() }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            TextButton({if(rows.isEmpty()) close() else rows=emptyList()},enabled=!working) {Text("‹ Back")}
            Heading("Batch downloads")
            if(working) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(message.isNotEmpty()) Text(message,color=MaterialTheme.colorScheme.error)
        }
        if(rows.isEmpty()) item {
            Text("Paste up to 50 HTTPS links, one per line, or load the first 50 entries of a public playlist.")
            OutlinedTextField(text,{if(it.length<=262144) text=it},Modifier.fillMaxWidth(),minLines=4,maxLines=8,label={Text("Links or playlist")},enabled=!working)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Button({action { load(QueuePlan.parse(text)) }},enabled=!working) { Text("Review links") }
                OutlinedButton({action { load(Engine.playlist(c,text.trim())) }},enabled=!working) {Text("Load playlist")}
            }
            TextButton({picker.launch(arrayOf("text/plain"))},enabled=!working){Text("Import .txt file")}
        } else {
            item {
                Text("Choose output",style=MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf("Original","720p","1080p","M4A","MP3").forEach { f ->
                        FilterChip(format==f,{format=f},{Text(if(f=="Original") "Auto" else f)},enabled=!working)
                    }
                }
                Text("Auto picks the highest listed MP4 up to 2160p or a supported direct file. Exact resolutions can fail if unavailable.",style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    OutlinedButton({
                        val day=Calendar.getInstance()
                        android.app.DatePickerDialog(c,{_,year,month,date ->
                            android.app.TimePickerDialog(c,{_,h,m ->
                                day.set(year,month,date,h,m,0)
                                day.set(Calendar.MILLISECOND,0)
                                at=day.timeInMillis
                            },day.get(Calendar.HOUR_OF_DAY),day.get(Calendar.MINUTE),android.text.format.DateFormat.is24HourFormat(c)).show()
                        },day.get(Calendar.YEAR),day.get(Calendar.MONTH),day.get(Calendar.DAY_OF_MONTH)).apply {
                            datePicker.minDate=System.currentTimeMillis()
                        }.show()
                    },enabled=!working) { Text(if(at==0L) "Schedule" else DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(java.util.Date(at))) }
                    if(at!=0L) TextButton({at=0},enabled=!working){Text("Now")}
                }
                Button({action {
                    require(at==0L || at>System.currentTimeMillis())
                    val pending=rows.filter { it.url in selected }
                    val inserted=withContext(Dispatchers.IO+NonCancellable) {
                        val db=VaultDB.items(c)
                        val existing=db.snapshot().filter { it.state in busy || it.state in setOf("Saved","Paused") }
                            .mapNotNull { runCatching { it.link() to it.format }.getOrNull() }.toSet()
                        var n=0
                        for(row in pending) {
                            val choice=QueuePlan.format(format,row.url)
                            if((row.url to choice) in existing) continue
                            val id=java.util.UUID.randomUUID().toString()
                            val item=Item(id,Crypto.seal(key,row.url.toByteArray(),"url$id"),
                                Crypto.seal(key,row.title.toByteArray(),"title$id"),choice)
                            db.insert(item)
                            if(at>0) c.prefs.edit().putLong("due$id",at).apply()
                            try { schedule(c,item,delayMs=at-System.currentTimeMillis());n++ }
                            catch(_:Exception) { db.status(id,"Scheduling failed") }
                        }
                        n
                    }
                    if(inserted>0) c.requestAlerts()
                    done(inserted,pending.size-inserted)
                }},Modifier.fillMaxWidth(),enabled=!working && selected.isNotEmpty() && (at==0L || at>System.currentTimeMillis())) {
                    Text((if(at==0L) "Queue " else "Schedule ")+selected.size)
                }
                if(at!=0L && at<=System.currentTimeMillis()) Text("Choose a future time.",color=MaterialTheme.colorScheme.error)
                TextButton({selected=if(selected.size==rows.size) emptySet() else rows.map { it.url }.toSet()},enabled=!working) {
                    Text(if(selected.size==rows.size) "Clear selection" else "Select all")
                }
            }
            items(rows,key={it.url}) { row ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(row.url in selected,{selected=if(it) selected+row.url else selected-row.url},enabled=!working)
                    Column {
                        Text(row.title,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(row.url.substringAfter("://").substringBefore('/').substringBefore('?'),style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun SpeedSettings() {
    val c=LocalActivity.current as MainActivity
    var fast by remember { mutableStateOf(c.prefs.getBoolean("accelerate",true)) }
    var auto by remember { mutableStateOf(c.prefs.getBoolean("autoExtractor",false)) }
    var status by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun update(reset:Boolean) {
        working=true
        scope.launch {
            try {
                status=if(reset) {
                    ExtractorUpdates.reset(c)
                    auto=false
                    "Bundled version restored"
                } else ExtractorUpdates.update(c)
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { status="Update failed. Previous extractor retained." }
            finally {working=false}
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Parallel downloads",Modifier.weight(1f))
        Switch(fast,{fast=it;c.prefs.edit().putBoolean("accelerate",it).apply()})
    }
    Text("Use up to three connections per eligible large media file. Two queued jobs can run together.",style=MaterialTheme.typography.bodySmall)
    Text("yt-dlp "+c.prefs.getString("stableVersion",ExtractorUpdates.BUNDLED),style=MaterialTheme.typography.titleMedium)
    Text("Updates install executable extractor code from the official GitHub release and check its SHA-256 digest. Enable daily checks on unmetered networks only if you trust this source.",style=MaterialTheme.typography.bodySmall)
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Automatic extractor updates",Modifier.weight(1f))
        Switch(auto,{auto=it;ExtractorUpdates.auto(c,it)},enabled=!working)
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        OutlinedButton({update(false)},enabled=!working) {Text("Update now")}
        TextButton({update(true)},enabled=!working) {Text("Restore bundled")}
    }
    if(working) LinearProgressIndicator()
    if(status.isNotBlank()) Text(status)
}
