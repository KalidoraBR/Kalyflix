package com.nuvio.tv.data.timingbank

import com.nuvio.tv.data.local.TimingBankSettingsDataStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/** O caminho inteiro contra um servidor local de mentira, com o redirecionamento do App da Web do Google. */
@OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)
class TimingBankRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val main = newSingleThreadContext("timing-bank-test")
    private val received = CopyOnWriteArrayList<String>()
    private val url = MutableStateFlow("")
    private val now = AtomicLong(1_000)
    @Volatile private var online = true

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target
                return when {
                    !online -> MockResponse.Builder().code(500).build()
                    target.startsWith("/answer") ->
                        MockResponse.Builder().code(200).body("""{"success":true}""").build()
                    "import_to_app" in target -> MockResponse.Builder().code(200).body(
                        """{"success":true,"series":[{"tmdbId":"7","imdbId":"tt7"}],
                           "fixedTimings":[{"tmdbId":"7","opening":"01:30"}],
                           "episodes":[{"tmdbId":"7","season":1,"number":2,"opening":{"start":"00:10","end":"01:40"}}]}"""
                    ).build()
                    else -> {
                        received += target
                        MockResponse.Builder().code(302).setHeader("Location", server.url("/answer").toString()).build()
                    }
                }
            }
        }
        server.start()
        url.value = server.url("/exec").toString()
    }

    @After
    fun tearDown() {
        server.close()
        main.close()
    }

    private fun repository(): TimingBankRepository {
        val settings = mockk<TimingBankSettingsDataStore>()
        every { settings.url } returns url
        return TimingBankRepository(folder.root, settings, OkHttpClient(), now::get, main, Dispatchers.IO)
    }

    private suspend fun TimingBankRepository.await(condition: (TimingBankUiState) -> Boolean) =
        withTimeout(10_000) { uiState.first(condition) }

    @Test
    fun `marks sends follows the redirect and reads the episode timings`() = runBlocking {
        val repository = repository()
        repository.await { it.hasLink }
        repository.open(TimingEpisode(EpisodeKey("tt7", 1, 2), "Teste"))
        val ready = repository.await { it.importState == BankImportState.READY }
        assertEquals(90, ready.fixedSeconds[TimingSegment.OPENING])
        assertEquals(10.0, ready.bankIntervals.single().startTime, 0.0)

        repository.mark(TimingSegment.OPENING, TimingEdge.START, 12.0)
        repository.await { it.marks.opening.end == 102 }
        withContext(main) { assertEquals(SendRequest.QUEUED, repository.send(1450.0)) }
        repository.await { it.state == TimingState.SENT }
        val sent = received.single()
        assertTrue(sent, "imdb=tt7" in sent && "&ai=12&af=102" in sent && "&dur=1450" in sent)
    }

    @Test
    fun `offline send survives closing the app`() = runBlocking {
        online = false
        val first = repository()
        first.await { it.hasLink }
        first.open(TimingEpisode(EpisodeKey("tt7", 1, 3), "Teste"))
        first.mark(TimingSegment.ENDING, TimingEdge.START, 1300.0)
        first.await { !it.marks.isEmpty }
        withContext(main) { first.send(1450.0) }
        first.await { it.queuedCount == 1 && !it.sending }
        withTimeout(10_000) {
            while (folder.root.resolve("saved.json").let { !it.exists() || "QUEUED" !in it.readText() }) {
                kotlinx.coroutines.delay(20)
            }
        }
        // O primeiro nao manda mais nada: o relogio dele parou antes de um minuto.
        online = true
        val second = repository()
        val restored = second.await { it.hasLink && it.queuedCount == 1 }
        assertEquals(1, restored.queuedCount)
        assertTrue(received.isEmpty())
        now.addAndGet(TimingBankQueue.STARTUP_DELAY_MS)
        second.refresh()
        second.await { it.queuedCount == 0 }
        assertTrue(received.first(), "&ei=1300" in received.first())
    }

    @Test
    fun `no link means nothing leaves the device`() = runBlocking {
        url.value = ""
        val repository = repository()
        repository.open(TimingEpisode(EpisodeKey("tt7", 1, 2), "Teste"))
        repository.mark(TimingSegment.OPENING, TimingEdge.START, 12.0)
        repository.await { !it.marks.isEmpty }
        withContext(main) { assertEquals(SendRequest.NO_LINK, repository.send(1450.0)) }
        assertEquals(0, server.requestCount)
    }
}
