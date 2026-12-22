package app.mediavault

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

@Composable
fun SecurityPanel(items:List<Item>) {
    val activity=LocalActivity.current as MainActivity
    val scope=rememberCoroutineScope()
    var working by remember { mutableStateOf<Job?>(null) }
    var report by remember { mutableStateOf("") }
    var rules by remember { mutableStateOf(Protection.rules) }
    fun start(label:String,action:suspend ()->String) {
        if(working!=null) return
        report=label
        working=scope.launch(start=CoroutineStart.LAZY) {
            try { report=action() }
            catch(e:CancellationException) {report="Cancelled";throw e}
            catch(_:Exception) { report="Could not finish. Check file access or your connection. Existing protection stays active." }
            finally {working=null}
        }
        working?.start()
    }
    val selected=activity.scanUri
    LaunchedEffect(selected) {
        if(selected!=null) {
            activity.scanUri=null
            start("Scanning selected file…") {
                val result=withContext(Dispatchers.IO) {
                    val index=Protection.ready(activity).hashes
                    requireNotNull(activity.contentResolver.openInputStream(selected)).use { stream ->
                        LocalScan.stream(stream,index) {ensureActive()}
                    }
                }
                if(result==null) "Selected file · No known match. This does not guarantee safety."
                else "Warning · $result. Avoid opening this file. The original has not been changed."
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Protection",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            val active=rules
            if(active!=null) {
                Text("Ad blocking and malware checks are on",color=MaterialTheme.colorScheme.primary)
                Text("%,d ad rules · %,d threat domains · %,d known file hashes".format(active.ads.count,active.threats.count,active.hashes.count))
                val time=activity.prefs.getLong("rulesTime",0)
                Text(if(active.version.startsWith("bundled")) "Bundled lists · 22 Dec 2026" else "Updated "+DateFormat.getDateTimeInstance().format(Date(time)),style=MaterialTheme.typography.bodySmall)
            }
            Text("New downloads are scanned automatically. Check a file from your phone or scan the encrypted library. Files stay on this device.")
            if(working!=null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(report.isNotEmpty()) Text(report,fontWeight=FontWeight.Medium)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Button({activity.chooseScanFile()},enabled=working==null,modifier=Modifier.weight(1f)) {Text("Scan file")}
                OutlinedButton({
                    start("Scanning vault…") {
                        val saved=items.filter { it.state=="Saved" }
                        var flagged=0
                        var failed=0
                        saved.forEachIndexed { i,item ->
                            report="Scanning vault · ${i+1} of ${saved.size}"
                            try {
                                if(Protection.inspectSaved(activity,item)!=null) flagged++
                            } catch(e:CancellationException) {throw e}
                            catch(_:Exception) {failed++}
                        }
                        "Checked ${saved.size-failed} · Quarantined $flagged · Unreadable $failed. Review flagged items in Library."
                    }
                },enabled=working==null && items.any {it.state=="Saved"},modifier=Modifier.weight(1f)) { Text("Scan vault") }
            }
            if(working==null) TextButton({
                start("Updating protection lists…") {
                    Protection.refresh(activity)
                    rules=Protection.rules
                    "Lists updated. Scan the vault to recheck older files."
                }
            }) {Text("Update protection lists")}
            else TextButton({working?.cancel()}) {Text("Cancel")}
            Text("Known hashes and selected file indicators only. No full-device monitoring or archive unpacking. Updates fetch community lists from GitHub by HaGeZi and Romain Marcoux.",style=MaterialTheme.typography.bodySmall)
        }
    }
}
