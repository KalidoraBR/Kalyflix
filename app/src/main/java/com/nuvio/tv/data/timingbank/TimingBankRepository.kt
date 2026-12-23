package com.nuvio.tv.data.timingbank

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.data.local.TimingBankSettingsDataStore
import com.nuvio.tv.data.repository.SkipInterval
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class BankImportState { IDLE, LOADING, READY, FAILED }

data class TimingBankUiState(
    val hasLink: Boolean = false,
    val episode: EpisodeKey? = null,
    val marks: TimingMarks = TimingMarks(),
    val state: TimingState = TimingState.EMPTY,
    val sending: Boolean = false,
    val canCopyPrevious: Boolean = false,
    val fixedSeconds: Map<TimingSegment, Int> = emptyMap(),
    /** Os tempos deste episodio que ja estao na planilha, para os botoes de pular. */
    val bankIntervals: List<SkipInterval> = emptyList(),
    val queuedCount: Int = 0,
    val importState: BankImportState = BankImportState.IDLE,
    val fixedSeriesCount: Int = 0,
    val bankEpisodeCount: Int = 0
)

/**
 * Marca a minutagem no player e manda ao Banco de Minutagens (o link e de quem usa, em Ajustes). O que
 * nao foi enviado fica no aparelho e sai sozinho depois. O link nunca vai para o log.
 */
@Singleton
class TimingBankRepository internal constructor(
    private val directory: File,
    private val settings: TimingBankSettingsDataStore,
    httpClient: OkHttpClient,
    private val clock: () -> Long,
    private val mainDispatcher: CoroutineDispatcher,
    private val ioDispatcher: CoroutineDispatcher
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        settings: TimingBankSettingsDataStore,
        httpClient: OkHttpClient
    ) : this(
        directory = File(context.filesDir, "timing_bank"),
        settings = settings,
        httpClient = httpClient,
        clock = SystemClock::elapsedRealtime,
        mainDispatcher = Dispatchers.Main.immediate,
        ioDispatcher = Dispatchers.IO
    )

    // O cache HTTP do app gravaria o link em disco, e a planilha tem de vir sempre nova.
    private val http = httpClient.newBuilder().cache(null).build()
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val diskDispatcher = ioDispatcher.limitedParallelism(1)
    private val json = Json { ignoreUnknownKeys = true }
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val startedAt = clock()

    private val storage = object : TimingBankStorage {
        override fun saveMarks(items: List<SavedTiming>) = write(SAVED_FILE, SavedTiming.serializer(), items)
        override fun saveSent(items: List<SentTiming>) = write(SENT_FILE, SentTiming.serializer(), items)
    }

    private val queue: Deferred<TimingBankQueue> = scope.async {
        val (saved, sent) = withContext(diskDispatcher) {
            read(SAVED_FILE, SavedTiming.serializer()) to read(SENT_FILE, SentTiming.serializer())
        }
        TimingBankQueue(storage, saved, sent, startedAt)
    }

    private var url = ""
    private var importState = BankImportState.IDLE
    private var importFailedAt = 0L

    private val _uiState = MutableStateFlow(TimingBankUiState())
    val uiState: StateFlow<TimingBankUiState> = _uiState.asStateFlow()

    private val _outcomes = MutableSharedFlow<SendOutcome>(extraBufferCapacity = 8)
    val outcomes: SharedFlow<SendOutcome> = _outcomes.asSharedFlow()

    init {
        scope.launch {
            settings.url.distinctUntilChanged().collect { value ->
                if (value != url && importState != BankImportState.LOADING) importState = BankImportState.IDLE
                url = value
                publish(queue.await())
                wake.trySend(Unit)
            }
        }
        scope.launch { runQueue(queue.await()) }
    }

    /** So para o app criar o repositorio na abertura: a fila de antes anda mesmo sem abrir o player. */
    fun start() = Unit

    fun open(episode: TimingEpisode) {
        change { open(episode, it) }
        importOnce()
    }

    fun mark(segment: TimingSegment, edge: TimingEdge, seconds: Double) = change { mark(segment, edge, seconds, it) }
    fun adjust(segment: TimingSegment, edge: TimingEdge, delta: Int) = change { adjust(segment, edge, delta, it) }
    fun setAbsent(segment: TimingSegment, absent: Boolean) = change { setAbsent(segment, absent, it) }
    fun clear() = change { clear(it) }
    fun copyPrevious() = change { copyPrevious(it) }

    suspend fun send(durationSeconds: Double): SendRequest {
        val queue = queue.await()
        if (url.isEmpty()) return SendRequest.NO_LINK
        return queue.requestSend(durationSeconds, clock()).also {
            publish(queue)
            wake.trySend(Unit)
        }
    }

    /** "Buscar novidades da planilha": a lista de antes vale ate a nova chegar inteira. */
    fun refresh() {
        change { retryNow() }
        if (importState != BankImportState.LOADING) importState = BankImportState.IDLE
        importOnce()
    }

    private inline fun change(crossinline block: TimingBankQueue.(Long) -> Unit) {
        scope.launch {
            val queue = queue.await()
            queue.block(clock())
            publish(queue)
            wake.trySend(Unit)
        }
    }

    private fun publish(queue: TimingBankQueue) {
        val episode = queue.episode
        _uiState.update {
            TimingBankUiState(
                hasLink = url.isNotEmpty(),
                episode = episode?.key,
                marks = queue.marks,
                state = queue.state,
                sending = queue.isSendingCurrent,
                canCopyPrevious = queue.copySource != null,
                fixedSeconds = TimingSegment.entries
                    .mapNotNull { segment -> queue.fixedSeconds(segment)?.let { segment to it } }.toMap(),
                bankIntervals = episode?.let(queue.bank::intervals).orEmpty(),
                queuedCount = queue.queuedCount,
                importState = importState,
                fixedSeriesCount = queue.bank.fixedSeriesCount,
                bankEpisodeCount = queue.bank.episodeCount
            )
        }
    }

    private suspend fun runQueue(queue: TimingBankQueue) {
        while (true) {
            queue.flush(clock())
            val base = url
            val item = if (base.isEmpty()) null else queue.beginNext(clock())
            if (item != null) {
                publish(queue)
                scope.launch {
                    val success = get(TimingBankProtocol.sendUrl(base, item), SEND_TIMEOUT_SECONDS)
                        ?.let { (code, body) -> TimingBankProtocol.isSuccess(code, body) } == true
                    val outcome = queue.finish(success, clock())
                    publish(queue)
                    outcome?.let { _outcomes.tryEmit(it) }
                    wake.trySend(Unit)
                }
            }
            publish(queue)
            // Sem link a fila espera parada; so a gravacao das marcas tem hora.
            val wakeAt = queue.nextWakeAt(canSend = base.isNotEmpty())
            if (wakeAt == null) {
                wake.receive()
            } else {
                withTimeoutOrNull((wakeAt - clock()).coerceAtLeast(MIN_WAIT_MS)) { wake.receive() }
            }
        }
    }

    private fun importOnce() {
        scope.launch {
            val queue = queue.await()
            val base = url
            val waiting = importState == BankImportState.FAILED && clock() - importFailedAt < IMPORT_RETRY_MS
            if (base.isEmpty() || waiting || importState == BankImportState.LOADING || importState == BankImportState.READY) {
                return@launch
            }
            importState = BankImportState.LOADING
            publish(queue)
            val timings = get(TimingBankProtocol.importUrl(base), IMPORT_TIMEOUT_SECONDS)
                ?.takeIf { (code, _) -> code in 200..299 }
                ?.let { (_, body) -> withContext(ioDispatcher) { TimingBankProtocol.parseTimings(body) } }
            when {
                // O link mudou no meio: esta planilha ja nao e a da pessoa.
                base != url -> importState = BankImportState.IDLE
                timings != null -> {
                    queue.updateBank(timings, clock())
                    importState = BankImportState.READY
                }
                else -> {
                    importState = BankImportState.FAILED
                    importFailedAt = clock()
                }
            }
            publish(queue)
        }
    }

    /**
     * GET, nao POST: o App da Web do Google responde com um redirecionamento, e so o GET segue ate o
     * JSON que diz se gravou. null = nao houve resposta.
     */
    private suspend fun get(address: String, timeoutSeconds: Long): Pair<Int, String>? = withContext(ioDispatcher) {
        runCatching {
            val client = http.newBuilder()
                .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .build()
            client.newCall(Request.Builder().url(address).build()).execute().use { it.code to it.body.string() }
        }.onFailure {
            // A mensagem do erro pode levar o endereco: so o tipo vai para o log.
            Log.w(TAG, "Banco de Minutagens sem resposta: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun <T> write(name: String, serializer: kotlinx.serialization.KSerializer<T>, items: List<T>) {
        scope.launch(diskDispatcher) {
            runCatching {
                directory.mkdirs()
                val target = File(directory, name)
                val temp = File(directory, "$name.tmp")
                temp.writeText(json.encodeToString(ListSerializer(serializer), items))
                if (!temp.renameTo(target)) {
                    target.writeText(temp.readText())
                }
            }.onFailure { Log.w(TAG, "Nao deu para guardar as marcas: ${it.javaClass.simpleName}") }
        }
    }

    private fun <T> read(name: String, serializer: kotlinx.serialization.KSerializer<T>): List<T> = runCatching {
        val file = File(directory, name)
        if (file.exists()) json.decodeFromString(ListSerializer(serializer), file.readText()) else emptyList()
    }.getOrDefault(emptyList())

    private companion object {
        const val TAG = "TimingBank"
        const val SAVED_FILE = "saved.json"
        const val SENT_FILE = "sent.json"
        const val SEND_TIMEOUT_SECONDS = 30L
        const val IMPORT_TIMEOUT_SECONDS = 60L
        const val IMPORT_RETRY_MS = 60_000L
        const val MIN_WAIT_MS = 50L
    }
}
