package com.nuvio.tv.data.livetv

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.Xml
import com.nuvio.tv.domain.model.EpgChannel
import com.nuvio.tv.domain.model.EpgProgram
import com.nuvio.tv.domain.model.EpgSchedule
import com.nuvio.tv.domain.model.LiveEpg
import com.nuvio.tv.domain.model.parseXmltvTime
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * KALYFLIX: baixa a programacao (XMLTV publico do epgshare01, o mesmo do Legacy) so quando a guia ou um
 * canal e aberto. O arquivo vale 12 horas em disco; na memoria ficam as proximas horas.
 */
@Singleton
class LiveEpgRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _epg = MutableStateFlow<LiveEpg?>(null)
    val epg: StateFlow<LiveEpg?> = _epg.asStateFlow()

    /** So a programacao publica, e a de cada lista da pessoa. */
    private var publicEpg: LiveEpg? = null
    private val own = HashMap<String, Map<String, EpgSchedule>>()
    private val ownCheckedAt = HashMap<String, Long>()
    private var job: Job? = null
    private var checkedAt = 0L

    @Synchronized
    fun ensureLoaded() {
        if (job?.isActive == true) return
        val wait = if (publicEpg == null) RETRY_MS else RELOAD_MS
        if (checkedAt != 0L && SystemClock.elapsedRealtime() - checkedAt < wait) return
        checkedAt = SystemClock.elapsedRealtime()
        job = scope.launch {
            val priority = Process.getThreadPriority(Process.myTid())
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            try {
                load()?.let { publish { publicEpg = it } }
            } finally {
                Process.setThreadPriority(priority)
            }
        }
    }

    @Synchronized
    private fun publish(change: () -> Unit) {
        change()
        val base = publicEpg ?: LiveEpg(emptyList())
        _epg.value = if (own.isEmpty()) base else base.withOwn(own.toMap())
    }

    /** A programacao que o provedor da lista oferece, so dos canais que estao nela. */
    @Synchronized
    fun ensureOwnLoaded(sourceKey: String, url: String, channelIds: Set<String>, client: OkHttpClient) {
        if (channelIds.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        if (ownCheckedAt[sourceKey]?.let { now - it < RELOAD_MS } == true) return
        ownCheckedAt[sourceKey] = now
        val wanted = channelIds.mapTo(HashSet()) { it.trim().lowercase() }
        scope.launch {
            val name = "list-" + sourceKey.substringAfter(':').filter { it.isLetterOrDigit() }
            try {
                val channels = file(name, url, client, MAX_OWN_FILE_BYTES)?.let { parse(it, wanted) }.orEmpty()
                if (channels.isNotEmpty()) publish { own[sourceKey] = channels.associate { it.id.trim().lowercase() to it.schedule } }
                Log.i(TAG, "Playlist schedule: ${channels.size} channels")
                if (channels.isEmpty()) synchronized(this@LiveEpgRepository) { ownCheckedAt[sourceKey] = SystemClock.elapsedRealtime() - RELOAD_MS + RETRY_MS }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Playlist schedule could not be read: ${error.javaClass.simpleName}")
                File(directory(), "$name.xml.gz").delete()
            }
        }
    }

    private fun load(): LiveEpg? {
        val started = SystemClock.elapsedRealtime()
        val channels = regions().flatMap { region ->
            try {
                file(region, "https://epgshare01.online/epgshare01/epg_ripper_$region.xml.gz", httpClient, MAX_FILE_BYTES)?.let { parse(it, null) }.orEmpty()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Schedule $region could not be read", error)
                File(directory(), "$region.xml.gz").delete()
                emptyList()
            }
        }
        if (channels.isEmpty()) return null
        return LiveEpg(channels).also {
            Log.i(TAG, "Schedule ready: ${it.channelCount} channels in ${SystemClock.elapsedRealtime() - started} ms")
        }
    }

    private fun regions(): List<String> {
        val locale = context.resources.configuration.locales[0]
        return when {
            locale.language == "pt" && locale.country == "PT" -> listOf("PT1")
            locale.language == "es" -> listOf("ES1", "MX1", "AR1")
            else -> listOf("BR1", "BR2")
        }
    }

    private fun directory() = File(context.cacheDir, "live_epg").apply { mkdirs() }

    /** O arquivo da regiao, baixado de novo quando envelhece; sem rede serve o antigo. */
    private fun file(region: String, url: String, client: OkHttpClient, maxBytes: Long): File? {
        val target = File(directory(), "$region.xml.gz")
        val age = System.currentTimeMillis() - target.lastModified()
        if (target.exists() && age in 0 until FRESH_MS) return target
        val partial = File(directory(), "$region.part")
        try {
            val request = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.Builder().noStore().build())
                .header("Accept-Encoding", "identity")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val source = response.body.source()
                partial.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) error("file too large")
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (!partial.renameTo(target)) error("rename failed")
        } catch (error: Exception) {
            partial.delete()
            Log.w(TAG, "Schedule $region was not downloaded: ${error.javaClass.simpleName}")
        }
        return target.takeIf { it.exists() }
    }

    private fun open(file: File): InputStream {
        val input = BufferedInputStream(file.inputStream(), 64 * 1024)
        input.mark(2)
        val gzip = input.read() == 0x1f && input.read() == 0x8b
        input.reset()
        return if (gzip) GZIPInputStream(input, 64 * 1024) else input
    }

    /** Com [wanted], so esses canais e menos horas: o arquivo de um provedor pode ter o mundo inteiro. */
    private fun parse(file: File, wanted: Set<String>?): List<EpgChannel> = open(file).use { input ->
        val now = System.currentTimeMillis()
        val from = now - KEEP_PAST_MS
        val until = now + if (wanted == null) KEEP_FUTURE_MS else KEEP_OWN_FUTURE_MS
        var kept = 0
        val names = LinkedHashMap<String, MutableList<String>>()
        val programs = HashMap<String, MutableList<EpgProgram>>()
        // Os titulos se repetem muito ao longo do dia.
        val titles = HashMap<String, String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        var channelId: String? = null
        var programId: String? = null
        var start = 0L
        var end = 0L
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> channelId = parser.getAttributeValue(null, "id")?.also { names.getOrPut(it) { ArrayList(2) } }
                    "display-name" -> channelId?.let { id ->
                        parser.nextText().trim().takeIf { it.isNotEmpty() }?.let { names.getValue(id) += it }
                    }
                    "programme" -> {
                        start = parser.getAttributeValue(null, "start")?.let(::parseXmltvTime) ?: 0L
                        end = parser.getAttributeValue(null, "stop")?.let(::parseXmltvTime) ?: 0L
                        programId = parser.getAttributeValue(null, "channel")?.takeIf {
                            end > from && start in 1 until until && kept < MAX_PROGRAMS && (wanted == null || it.trim().lowercase() in wanted)
                        }
                    }
                    "title" -> programId?.let { id ->
                        val title = parser.nextText().trim()
                        if (title.isNotEmpty()) {
                            kept++
                            programs.getOrPut(id) { ArrayList(48) } += EpgProgram(start, end, titles.getOrPut(title) { title })
                        }
                        programId = null
                    }
                }
            } else if (event == XmlPullParser.END_TAG && parser.name == "channel") {
                channelId = null
            }
            event = parser.next()
        }
        programs.map { (id, list) -> EpgChannel(id, names[id].orEmpty(), EpgSchedule.of(list)) }
    }

    private companion object {
        const val TAG = "LiveEpg"
        const val FRESH_MS = 12 * 3_600_000L
        const val RELOAD_MS = 6 * 3_600_000L
        const val RETRY_MS = 5 * 60_000L
        const val KEEP_PAST_MS = 60 * 60_000L
        const val KEEP_FUTURE_MS = 30 * 3_600_000L
        const val KEEP_OWN_FUTURE_MS = 14 * 3_600_000L
        const val MAX_PROGRAMS = 120_000
        const val MAX_OWN_FILE_BYTES = 80L * 1024 * 1024
        const val MAX_FILE_BYTES = 12L * 1024 * 1024
    }
}
