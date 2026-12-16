package com.nuvio.tv.ui.screens.player.aitranslate

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Kalyflix (vindo do Legacy Kalidora): TRADUCAO DE LEGENDA POR IA (Gemini ou Groq,
 * com a chave da pessoa).
 *
 * A legenda continua a mesma (embutida ou de addon): na hora de mostrar, cada
 * fala e trocada pela traducao em portugues do Brasil, se ela ja chegou. Um fio
 * traduz em lotes, sempre um pouco a frente do video quando a legenda inteira
 * e conhecida (legenda de addon). O que ainda nao foi traduzido aparece no
 * original e e trocado assim que a traducao chega. Nada disso segura o video.
 *
 * A traducao fica guardada no aparelho: a mesma fala nunca vai duas vezes para
 * a rede. A chave fica so no aparelho (SharedPreferences privadas).
 *
 * Ideia e fluxo inspirados no ARVIO (Apache-2.0) e no Nuvio Arc (GPL-3.0); nenhum
 * codigo deles foi copiado.
 */
object SubtitleAiTranslator {
    enum class Provider(val label: String) { GROQ("Groq"), GEMINI("Gemini") }

    private const val TAG = "SubtitleAi"
    private const val PREFS = "kalyflix_ai_subtitles"
    private const val CACHE_FILE = "ai_subtitle_translations.tsv"
    private const val CACHE_MAX = 4000
    private const val BATCH = 20
    private val GEMINI_MODELS = listOf("gemini-flash-latest", "gemini-2.5-flash", "gemini-2.0-flash")
    private val GROQ_MODELS = listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant")

    var enabled by mutableStateOf(false)
        private set
    var provider by mutableStateOf(Provider.GROQ)
        private set
    var status by mutableStateOf("")
        private set

    private var prefs: SharedPreferences? = null
    private var cacheDir: File? = null
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > CACHE_MAX
    }
    private val pendingNow = LinkedHashSet<String>()
    private val pendingAhead = LinkedHashSet<String>()
    private val previous = ArrayDeque<String>()
    private var context = ""
    private var geminiModel = 0
    private var groqModel = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<WeakReference<() -> Unit>>()
    /** Muda a cada leva de traducoes novas (para quem compara assinaturas). */
    @Volatile var revision = 0
        private set
    @Volatile private var started = false

    fun init(appContext: Context) {
        if (started) return
        started = true
        prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        cacheDir = appContext.filesDir
        provider = runCatching { Provider.valueOf(prefs?.getString("provider", null) ?: "GROQ") }.getOrDefault(Provider.GROQ)
        scope.launch { loadCache(); workLoop() }
    }

    // --- chaves -------------------------------------------------------------------
    fun key(p: Provider = provider): String = prefs?.getString("key_${p.name}", "")?.trim().orEmpty()
    fun hasKey(p: Provider = provider): Boolean = key(p).isNotBlank()
    fun setKey(p: Provider, value: String) {
        prefs?.edit()?.putString("key_${p.name}", value.trim())?.apply()
        if (p == provider && enabled && value.isBlank()) setEnabled(false)
    }
    fun maskedKey(p: Provider = provider): String {
        val k = key(p)
        return when {
            k.isBlank() -> ""
            k.length <= 4 -> "••••"
            else -> "••••" + k.takeLast(4)
        }
    }

    fun cycleProvider() {
        provider = if (provider == Provider.GROQ) Provider.GEMINI else Provider.GROQ
        prefs?.edit()?.putString("provider", provider.name)?.apply()
        if (enabled && !hasKey()) setEnabled(false)
        status = ""
    }

    /** Liga/desliga NESTA sessao do player. Sem chave nao liga (devolve false). */
    fun setEnabled(on: Boolean): Boolean {
        if (on && !hasKey()) { status = "Falta a chave do ${provider.label}"; return false }
        enabled = on
        status = if (on) "Traduzindo…" else ""
        if (on) wake.trySend(Unit)
        notifyChanged()
        return true
    }

    /** Titulo, episodio e sinopse, para o modelo manter nomes e tom. */
    fun setWorkContext(text: String) {
        synchronized(this) {
            if (context != text) { context = text; previous.clear() }
        }
    }

    // --- uso pelo player ---------------------------------------------------------
    /** Traducao pronta da fala, ou null (e ela entra na fila com prioridade). */
    fun translated(text: String): String? {
        if (!enabled) return null
        val clean = text.trim()
        if (clean.isEmpty() || !clean.any { it.isLetter() }) return null
        synchronized(this) {
            cache[clean]?.let { return it }
            if (pendingNow.add(clean)) pendingAhead.remove(clean)
        }
        wake.trySend(Unit)
        return null
    }

    /** Falas que vem a seguir (legenda de addon): traduz antes de aparecerem. */
    fun prefetch(texts: List<String>) {
        if (!enabled) return
        var added = false
        synchronized(this) {
            for (t in texts) {
                val c = t.trim()
                if (c.isEmpty() || !c.any { it.isLetter() } || cache.containsKey(c) || c in pendingNow) continue
                if (pendingAhead.add(c)) added = true
            }
        }
        if (added) wake.trySend(Unit)
    }

    /** Chamado na thread principal sempre que chegam traducoes novas. */
    fun addListener(l: () -> Unit) { listeners.add(WeakReference(l)) }
    private fun notifyChanged() {
        revision++
        main.post {
            listeners.removeAll { it.get() == null }
            listeners.forEach { ref -> ref.get()?.let { runCatching { it() } } }
        }
    }

    // --- o fio ---------------------------------------------------------------------
    private suspend fun workLoop() {
        while (true) {
            wake.receive()
            while (enabled) {
                val batch = synchronized(this) {
                    val src = if (pendingNow.isNotEmpty()) pendingNow else pendingAhead
                    val out = src.take(BATCH)
                    src.removeAll(out.toSet())
                    out
                }
                if (batch.isEmpty()) break
                val r = translateBatch(batch)
                when (r) {
                    Result.OK -> { status = "Tradução ativa (${provider.label})"; notifyChanged() }
                    Result.KEY_REJECTED -> {
                        status = "Chave do ${provider.label} recusada"
                        enabled = false
                        notifyChanged()
                    }
                    Result.RETRY_LATER -> {
                        synchronized(this) { pendingAhead.addAll(batch) }
                        status = "Sem resposta da IA, tentando de novo…"
                        notifyChanged()
                        delay(8000)
                    }
                    else -> Unit
                }
                if (r == Result.KEY_REJECTED) break
            }
        }
    }

    private enum class Result { OK, BAD_ANSWER, RETRY_LATER, KEY_REJECTED }

    private fun translateBatch(batch: List<String>): Result {
        val out = request(batch) ?: return Result.RETRY_LATER
        if (out === KEY_REJECTED_MARK) return Result.KEY_REJECTED
        if (out.size != batch.size) {
            // Outra quantidade: lote menor. Com uma fala so, fica o original.
            if (batch.size == 1) { store(batch[0], batch[0]); return Result.OK }
            val half = batch.size / 2
            val a = translateBatch(batch.subList(0, half))
            if (a == Result.KEY_REJECTED || a == Result.RETRY_LATER) return a
            return translateBatch(batch.subList(half, batch.size))
        }
        batch.forEachIndexed { i, s -> store(s, out[i].ifBlank { s }) }
        synchronized(this) {
            batch.takeLast(4).forEach { previous.addLast(it); while (previous.size > 4) previous.removeFirst() }
        }
        saveCacheSoon()
        return Result.OK
    }

    private val KEY_REJECTED_MARK = listOf("\u0000key")

    private fun request(batch: List<String>): List<String>? {
        val p = provider
        val k = key(p).ifBlank { return KEY_REJECTED_MARK }
        val prompt = buildPrompt(batch)
        return try {
            val conn: HttpURLConnection
            val body: String
            if (p == Provider.GROQ) {
                conn = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
                conn.setRequestProperty("Authorization", "Bearer $k")
                body = JSONObject()
                    .put("model", GROQ_MODELS[groqModel])
                    .put("temperature", 0.3)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
                    .toString()
            } else {
                conn = URL("https://generativelanguage.googleapis.com/v1beta/models/${GEMINI_MODELS[geminiModel]}:generateContent")
                    .openConnection() as HttpURLConnection
                conn.setRequestProperty("x-goog-api-key", k)
                body = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                    .put("generationConfig", JSONObject().put("temperature", 0.3))
                    .toString()
            }
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            if (code == 401 || code == 403) return KEY_REJECTED_MARK
            if (code == 404) {
                // Modelo indisponivel: troca para o proximo da lista.
                if (p == Provider.GROQ && groqModel + 1 < GROQ_MODELS.size) groqModel++
                else if (p == Provider.GEMINI && geminiModel + 1 < GEMINI_MODELS.size) geminiModel++
                return null
            }
            if (code !in 200..299) { Log.w(TAG, "HTTP $code"); return null }
            val resp = conn.inputStream.bufferedReader().use { it.readText() }
            val text = if (p == Provider.GROQ) {
                JSONObject(resp).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            } else {
                JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            }
            parseArray(text) ?: emptyList()
        } catch (t: Throwable) {
            Log.w(TAG, "request failed: ${t.javaClass.simpleName}")
            null
        }
    }

    private fun parseArray(text: String): List<String>? {
        val a = text.indexOf('[')
        val b = text.lastIndexOf(']')
        if (a < 0 || b <= a) return null
        return runCatching {
            val arr = JSONArray(text.substring(a, b + 1))
            List(arr.length()) { arr.optString(it, "") }
        }.getOrNull()
    }

    // O PEDIDO AO MODELO: traducao de legenda de verdade, com o contexto da obra
    // e as falas anteriores, nao literal.
    private fun buildPrompt(batch: List<String>): String {
        val (ctx, prev) = synchronized(this) { context to previous.toList() }
        val sb = StringBuilder()
        sb.append("Você é um tradutor profissional de legendas para o português do Brasil, com o padrão de qualidade das legendas de streaming no Brasil.\n\n")
        if (ctx.isNotBlank()) sb.append("Contexto da obra:\n").append(ctx).append("\n\n")
        if (prev.isNotEmpty()) {
            sb.append("Falas anteriores (só contexto, NÃO traduza):\n")
            prev.forEach { sb.append("- ").append(it.replace('\n', ' ')).append('\n') }
            sb.append('\n')
        }
        sb.append(
            "Regras:\n" +
                "1. Traduza o SENTIDO, não palavra por palavra. O texto tem de soar como português brasileiro natural e falado. Adapte gírias, expressões idiomáticas, piadas e trocadilhos para equivalentes que funcionem no Brasil.\n" +
                "2. Use o que você sabe desta obra: nomes de personagens, lugares, organizações, apelidos e termos próprios como ficaram conhecidos no Brasil (legendas e dublagem oficiais), quando existirem. Nomes de pessoas não se traduzem.\n" +
                "3. Mantenha o tom e o jeito de falar de cada personagem (formal, informal, técnico, irônico). Palavrões na mesma intensidade, sem suavizar nem exagerar.\n" +
                "4. Cuide da concordância de gênero e número e do tratamento (você, o senhor, a senhora) de acordo com quem fala e com quem.\n" +
                "5. Legenda é curta: frases enxutas, fáceis de ler, no máximo cerca de 42 caracteres por linha. Mantenha as quebras de linha (\\n) onde existirem.\n" +
                "6. Traduza também sons e indicações entre colchetes ou parênteses, como [risos] ou (suspira). Mantenha símbolos como ♪.\n" +
                "7. Cada item do array é uma fala separada: não junte, não divida e não pule falas. Mesma ordem e mesma quantidade.\n\n"
        )
        sb.append("Responda SOMENTE com um array JSON de ${batch.size} strings, sem explicações.\n\n")
        sb.append("Falas para traduzir (array JSON):\n").append(JSONArray(batch).toString())
        return sb.toString()
    }

    // --- guardado no aparelho ----------------------------------------------------
    private fun store(src: String, dst: String) { synchronized(this) { cache[src] = dst } }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); else -> sb.append(s[i + 1]) }
                i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    private fun loadCache() {
        val f = File(cacheDir ?: return, CACHE_FILE)
        if (!f.exists()) return
        runCatching {
            f.forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) {
                    val a = unesc(line.substring(0, tab)); val b = unesc(line.substring(tab + 1))
                    synchronized(this) { cache[a] = b }
                }
            }
        }
    }

    @Volatile private var savePending = false
    private fun saveCacheSoon() {
        if (savePending) return
        savePending = true
        scope.launch {
            delay(5000)
            savePending = false
            val dir = cacheDir ?: return@launch
            val snapshot = synchronized(this@SubtitleAiTranslator) { cache.entries.map { it.key to it.value } }
            runCatching {
                val tmp = File(dir, "$CACHE_FILE.tmp")
                tmp.bufferedWriter().use { w -> snapshot.forEach { (a, b) -> w.write(esc(a)); w.write("\t"); w.write(esc(b)); w.write("\n") } }
                tmp.renameTo(File(dir, CACHE_FILE))
            }
        }
    }
}
