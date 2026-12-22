package app.mediavault

data class Candidate(val url:String,val title:String)
object QueuePlan {
    const val LIMIT=50
    fun parse(text:String):List<Candidate> {
        require(text.length<=256*1024)
        val links=text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }
            .map { Policy.url(it) }.distinct().take(LIMIT+1).toList()
        require(links.size in 1..LIMIT)
        return links.map { Candidate(it,Policy.safeTitle(it.substringAfter("://").substringBefore('?'))) }
    }
    fun format(choice:String,url:String):String {
        val ext=url.substringBefore('?').substringAfterLast('.').lowercase()
        return when {
            choice=="Original" && ext in Formats.original -> ext.uppercase()
            choice=="Original" && ext in setOf("aac","flac","ogg","wav","opus","m4a","mp3") ->
                if(ext=="mp3") "MP3" else "M4A"
            choice=="Original" -> "Best p"
            else -> choice
        }
    }
    fun choose(choices:Set<String>,requested:String):String? =
        if(requested=="Best p") choices.firstOrNull { it.endsWith("p") }
        else requested.takeIf { it in choices }
}
