package com.nuvio.tv.core.tmdb

import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.TmdbApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TmdbService"
private val TMDB_API_KEY = BuildConfig.TMDB_API_KEY

/**
 * Service to handle TMDB ID conversions and lookups.
 * Provides caching to avoid redundant API calls.
 */
@Singleton
class TmdbService @Inject constructor(
    private val tmdbApi: TmdbApi
) {
    // Cache: IMDB ID -> TMDB ID (keyed by "$imdbId:$mediaType")
    private val imdbToTmdbCache = ConcurrentHashMap<String, Int>()
    
    // Cache: TMDB ID -> IMDB ID (keyed by "$tmdbId:$mediaType")
    private val tmdbToImdbCache = ConcurrentHashMap<String, String>()

    private val imdbToTmdbInFlight = ConcurrentHashMap<String, CompletableDeferred<Int?>>()
    private val tmdbToImdbInFlight = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    
    // Mutex for thread-safe cache operations
    private val cacheMutex = Mutex()
    
    /**
     * Convert an IMDB ID to a TMDB ID.
     * 
     * @param imdbId The IMDB ID (e.g., "tt0133093")
     * @param mediaType The media type ("movie" or "series"/"tv")
     * @return The TMDB ID, or null if not found
     */
    suspend fun imdbToTmdb(imdbId: String, mediaType: String): Int? = withContext(Dispatchers.IO) {
        // Validate IMDB ID format
        if (!imdbId.startsWith("tt")) {
            Log.w(TAG, "Invalid IMDB ID format: $imdbId")
            return@withContext null
        }
        
        val normalizedType = normalizeMediaType(mediaType)
        val cacheKey = "$imdbId:$normalizedType"

        // Check cache first
        imdbToTmdbCache[cacheKey]?.let { cached ->
            Log.d(TAG, "Cache hit: IMDB $imdbId ($normalizedType) -> TMDB $cached")
            return@withContext cached
        }
        
        val requestKey = cacheKey
        val requestDeferred = CompletableDeferred<Int?>()
        imdbToTmdbInFlight.putIfAbsent(requestKey, requestDeferred)?.let { existing ->
            return@withContext existing.await()
        }

        try {
            Log.d(TAG, "Looking up TMDB ID for IMDB: $imdbId (type: $mediaType)")
            
            val response = tmdbApi.findByExternalId(
                externalId = imdbId,
                apiKey = TMDB_API_KEY,
                externalSource = "imdb_id"
            )
            
            if (!response.isSuccessful) {
                Log.e(TAG, "TMDB API error: ${response.code()} - ${response.message()}")
                requestDeferred.complete(null)
                return@withContext null
            }
            
            val body = response.body()
            if (body == null) {
                requestDeferred.complete(null)
                return@withContext null
            }
            
            // Determine which results to use based on media type
            val result = when (normalizedType) {
                "movie" -> body.movieResults?.firstOrNull()
                "tv", "series" -> body.tvResults?.firstOrNull()
                else -> body.movieResults?.firstOrNull() ?: body.tvResults?.firstOrNull()
            }
            
            result?.let { found ->
                Log.d(TAG, "Found TMDB ID: ${found.id} for IMDB: $imdbId")
                
                // Cache both directions
                cacheMutex.withLock {
                    imdbToTmdbCache[cacheKey] = found.id
                    tmdbToImdbCache["${found.id}:$normalizedType"] = imdbId
                }

                requestDeferred.complete(found.id)
                 
                return@withContext found.id
            }
            
            Log.w(TAG, "No TMDB result found for IMDB: $imdbId")
            requestDeferred.complete(null)
            null
            
        } catch (e: CancellationException) {
            requestDeferred.cancel(e)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error looking up TMDB ID for $imdbId: ${e.message}", e)
            requestDeferred.complete(null)
            null
        } finally {
            imdbToTmdbInFlight.remove(requestKey, requestDeferred)
        }
    }
    
    /**
     * Convert a TMDB ID to an IMDB ID.
     * 
     * @param tmdbId The TMDB ID
     * @param mediaType The media type ("movie" or "series"/"tv")
     * @return The IMDB ID, or null if not found
     */
    suspend fun tmdbToImdb(tmdbId: Int, mediaType: String): String? = withContext(Dispatchers.IO) {
        val normalizedType = normalizeMediaType(mediaType)
        val cacheKey = "$tmdbId:$normalizedType"

        // Check cache first
        tmdbToImdbCache[cacheKey]?.let { cached ->
            Log.d(TAG, "Cache hit: TMDB $tmdbId ($normalizedType) -> IMDB $cached")
            return@withContext cached
        }
        
        val requestKey = cacheKey
        val requestDeferred = CompletableDeferred<String?>()
        tmdbToImdbInFlight.putIfAbsent(requestKey, requestDeferred)?.let { existing ->
            return@withContext existing.await()
        }

        try {
            Log.d(TAG, "Looking up IMDB ID for TMDB: $tmdbId (type: $mediaType)")
            
            val response = when (normalizedType) {
                "movie" -> tmdbApi.getMovieExternalIds(tmdbId, TMDB_API_KEY)
                "tv", "series" -> tmdbApi.getTvExternalIds(tmdbId, TMDB_API_KEY)
                else -> tmdbApi.getMovieExternalIds(tmdbId, TMDB_API_KEY)
            }
            
            if (!response.isSuccessful) {
                Log.e(TAG, "TMDB API error: ${response.code()} - ${response.message()}")
                requestDeferred.complete(null)
                return@withContext null
            }
            
            val body = response.body()
            if (body == null) {
                requestDeferred.complete(null)
                return@withContext null
            }
            
            body.imdbId?.let { imdbId ->
                Log.d(TAG, "Found IMDB ID: $imdbId for TMDB: $tmdbId")
                
                // Cache both directions
                cacheMutex.withLock {
                    tmdbToImdbCache[cacheKey] = imdbId
                    imdbToTmdbCache["$imdbId:$normalizedType"] = tmdbId
                }

                requestDeferred.complete(imdbId)
                 
                return@withContext imdbId
            }
            
            Log.w(TAG, "No IMDB ID found for TMDB: $tmdbId")
            requestDeferred.complete(null)
            null
            
        } catch (e: CancellationException) {
            requestDeferred.cancel(e)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error looking up IMDB ID for $tmdbId: ${e.message}", e)
            requestDeferred.complete(null)
            null
        } finally {
            tmdbToImdbInFlight.remove(requestKey, requestDeferred)
        }
    }
    
    /**
     * Get a TMDB ID from a video ID string.
     * Handles both IMDB IDs (tt...) and TMDB IDs.
     * 
     * @param videoId The video ID (can be IMDB or TMDB format)
     * @param mediaType The media type
     * @param fallbackImdbId Optional IMDB ID from meta response
     * @return The TMDB ID as a string, or null if conversion failed
     */
    suspend fun ensureTmdbId(videoId: String, mediaType: String, fallbackImdbId: String? = null): String? {
        // Check if it's already a TMDB ID (numeric or prefixed)
        val cleanId = videoId
            .removePrefix("tmdb:")
            .removePrefix("movie:")
            .removePrefix("series:")

        // Stremio-style series ids can look like: tt1234567:season:episode
        // Plugins/TMDB lookup need the base external id only.
        val idPart = cleanId
            .substringBefore(':')
            .substringBefore('/')
            .trim()
        
        // If it's an IMDB ID, convert it
        if (idPart.startsWith("tt")) {
            val tmdbId = imdbToTmdb(idPart, normalizeMediaType(mediaType))
            return tmdbId?.toString()
        }
        
        // If it looks like a numeric ID, assume it's already a TMDB ID
        if (idPart.all { it.isDigit() }) {
            return idPart
        }

        // Fallback: use the IMDB ID supplied by the addon's meta response
        val normalizedFallback = fallbackImdbId
            ?.trim()
            ?.substringBefore(':')
            ?.takeIf { it.startsWith("tt", ignoreCase = true) }
        if (normalizedFallback != null) {
            val tmdbId = imdbToTmdb(normalizedFallback, normalizeMediaType(mediaType))
            if (tmdbId != null) return tmdbId.toString()
        }
        
        // Unknown format
        Log.w(TAG, "Unknown video ID format: $videoId")
        return null
    }
    
    /**
     * Kalyflix (18/12, "Trocar arte"): posteres, logos e banners do TMDB do titulo, em todos os
     * idiomas: o do app primeiro, depois ingles, sem texto e os outros.
     */
    suspend fun kfxArtChoices(
        videoId: String,
        mediaType: String,
        fallbackImdbId: String?,
        language: String
    ): KfxArtChoices = withContext(Dispatchers.IO) {
        val tmdbId = ensureTmdbId(videoId, mediaType, fallbackImdbId)?.toIntOrNull()
            ?: return@withContext KfxArtChoices()
        val lang = language.substringBefore("-").lowercase().ifBlank { "en" }
        val region = language.replace('_', '-').substringAfter("-", "").uppercase()
        val body = runCatching {
            if (normalizeMediaType(mediaType) == "tv") tmdbApi.getTvImages(tmdbId, TMDB_API_KEY, null)
            else tmdbApi.getMovieImages(tmdbId, TMDB_API_KEY, null)
        }.getOrNull()?.body()
        fun rank(img: com.nuvio.tv.data.remote.api.TmdbImage): Int = when (img.iso6391?.lowercase()) {
            // "pt" traz Brasil e Portugal juntos: o do pais escolhido primeiro, o do outro pais depois.
            lang -> if (region.isEmpty() || img.iso31661.isNullOrBlank() || img.iso31661.equals(region, true)) 0 else 3
            "en" -> 1
            null, "", "xx" -> 2
            else -> 4
        }
        fun tag(img: com.nuvio.tv.data.remote.api.TmdbImage): String = when (val iso = img.iso6391?.lowercase().orEmpty()) {
            "", "xx" -> ""
            // So o portugues muda de nome de um pais para o outro a ponto de separar.
            "pt" -> if (img.iso31661.isNullOrBlank()) "pt" else "pt-" + img.iso31661.uppercase()
            else -> iso
        }
        fun options(list: List<com.nuvio.tv.data.remote.api.TmdbImage>?, size: String, textlessFirst: Boolean = false) =
            list.orEmpty()
                .filter { !it.filePath.isNullOrBlank() && !it.filePath.endsWith(".svg", ignoreCase = true) }
                .sortedWith(compareBy({ if (textlessFirst && tag(it).isEmpty()) -1 else rank(it) }, { if (rank(it) == 4) tag(it) else "" }))
                .map { KfxArtOption("https://image.tmdb.org/t/p/$size${it.filePath}", tag(it)) }
                .distinctBy { it.url }
        KfxArtChoices(
            posters = options(body?.posters, "w500"),
            logos = options(body?.logos, "w500"),
            // Banner de fundo: primeiro os sem texto, porque o logo ja aparece por cima.
            backdrops = options(body?.backdrops, "w1280", textlessFirst = true)
        )
    }

    /** Normalize media type to consistent format */
    private fun normalizeMediaType(mediaType: String): String {
        return when (mediaType.lowercase()) {
            "series", "tv", "show", "tvshow" -> "tv"
            "movie", "film" -> "movie"
            else -> mediaType.lowercase()
        }
    }
    
    /**
     * Clear all caches
     */
    fun clearCache() {
        imdbToTmdbCache.clear()
        tmdbToImdbCache.clear()
        imdbToTmdbInFlight.clear()
        tmdbToImdbInFlight.clear()
        Log.d(TAG, "Cache cleared")
    }
    
    /**
     * Pre-populate cache with known mappings
     */
    fun preCacheMapping(imdbId: String, tmdbId: Int, mediaType: String = "movie") {
        val normalizedType = normalizeMediaType(mediaType)
        imdbToTmdbCache["$imdbId:$normalizedType"] = tmdbId
        tmdbToImdbCache["$tmdbId:$normalizedType"] = imdbId
    }

    /** Returns the cached TMDB ID for an IMDB ID without making any network call. */
    fun cachedTmdbId(imdbId: String): Int? =
        imdbToTmdbCache["$imdbId:movie"] ?: imdbToTmdbCache["$imdbId:tv"]

    fun apiKey(): String = TMDB_API_KEY

    /**
     * Fetches backdrop and poster URLs from TMDB for the given IMDB ID.
     * Returns null if the IMDB ID doesn't start with "tt" or if TMDB has no data.
     * Results are NOT cached here — callers should persist what they need.
     */
    suspend fun fetchImdbImages(imdbId: String, mediaType: String): TmdbImages? =
        withContext(Dispatchers.IO) {
            if (!imdbId.startsWith("tt")) return@withContext null
            val tmdbId = imdbToTmdb(imdbId, mediaType) ?: return@withContext null
            runCatching {
                val isMovie = normalizeMediaType(mediaType) == "movie"
                val response = if (isMovie)
                    tmdbApi.getMovieDetails(tmdbId, TMDB_API_KEY)
                else
                    tmdbApi.getTvDetails(tmdbId, TMDB_API_KEY)
                val body = response.body() ?: return@runCatching null
                TmdbImages(
                    backdropUrl = body.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" },
                    posterUrl = body.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                    runtimeMinutes = body.runtime
                )
            }.getOrNull()
        }
}

data class TmdbImages(val backdropUrl: String?, val posterUrl: String?, val runtimeMinutes: Int? = null)

/** Uma imagem do TMDB e o idioma do que esta escrito nela; vazio quando nao tem texto. */
data class KfxArtOption(val url: String, val language: String)

/** Kalyflix (18/12): opcoes de arte do TMDB para um titulo. */
data class KfxArtChoices(
    val posters: List<KfxArtOption> = emptyList(),
    val logos: List<KfxArtOption> = emptyList(),
    val backdrops: List<KfxArtOption> = emptyList()
)
