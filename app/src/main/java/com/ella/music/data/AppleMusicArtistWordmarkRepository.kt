package com.ella.music.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Apple Music artist wordmarks (editorialArtwork.musicContentColorLogoTrimmed), cached in
 * app-private storage. The public web-player bundle exposes a catalog token; lookups are
 * anonymous and fail closed to a text title when Apple changes or rate-limits that endpoint.
 */
internal object AppleMusicArtistWordmarkRepository {
    private const val CACHE_DIRECTORY = "artist_wordmarks"
    private const val APPLE_MUSIC_WEB_BASE = "https://music.apple.com"
    private const val APPLE_MUSIC_API_BASE = "https://amp-api.music.apple.com"
    private const val WORDMARK_ARTWORK_KEY = "musicContentColorLogoTrimmed"
    private const val MAX_IMAGE_BYTES = 12L * 1024L * 1024L
    private const val TRANSIENT_FAILURE_TTL_MS = 15L * 60L * 1000L
    private const val MISSING_WORDMARK_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val TOKEN_EXPIRY_SAFETY_MS = 5L * 60L * 1000L
    private const val TOKEN_FAILURE_RETRY_TTL_MS = 5L * 60L * 1000L
    private const val CATALOG_FAILURE_RETRY_TTL_MS = 2L * 60L * 1000L
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131 Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val artistLocks = ConcurrentHashMap<String, Mutex>()
    private val transientFailures = ConcurrentHashMap<String, Long>()
    private val mutableGeneration = MutableStateFlow(0L)
    val generation: StateFlow<Long> = mutableGeneration

    private val tokenMutex = Mutex()
    @Volatile private var webToken: String? = null
    @Volatile private var webTokenExpiresAtMs: Long = 0L
    @Volatile private var webTokenFailureAtMs: Long = 0L
    @Volatile private var catalogFailureAtMs: Long = 0L

    private val batchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var precacheJob: Job? = null
    private var precacheSignature: String? = null

    suspend fun findCached(context: Context, artistName: String): Uri? = withContext(Dispatchers.IO) {
        val key = appleMusicWordmarkLookupKey(artistName).takeIf(String::isNotBlank) ?: return@withContext null
        val file = imageFile(context.applicationContext, key)
        if (file.isFile && file.length() > 0L) Uri.fromFile(file) else null
    }

    suspend fun resolve(
        context: Context,
        artistName: String,
        allowNetwork: Boolean
    ): Uri? = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val displayName = LibraryNormalizer.cleanedArtistText(artistName).trim()
        val key = appleMusicWordmarkLookupKey(displayName)
        if (displayName.isBlank() || key.isBlank()) return@withContext null
        findCached(appContext, displayName)?.let { return@withContext it }
        if (!allowNetwork || hasFreshMissingMarker(appContext, key)) return@withContext null

        val lock = artistLocks.getOrPut(key) { Mutex() }
        lock.withLock {
            findCached(appContext, displayName)?.let { return@withLock it }
            if (hasFreshMissingMarker(appContext, key)) return@withLock null
            val now = System.currentTimeMillis()
            if (now - (transientFailures[key] ?: 0L) < TRANSIENT_FAILURE_TTL_MS) return@withLock null

            when (val lookup = lookupWordmark(displayName)) {
                is WordmarkLookup.Found -> {
                    if (downloadWordmark(appContext, key, lookup.artwork)) {
                        transientFailures.remove(key)
                        removeMissingMarker(appContext, key)
                        imageFile(appContext, key).takeIf { it.isFile && it.length() > 0L }?.let(Uri::fromFile)
                    } else {
                        transientFailures[key] = now
                        null
                    }
                }
                WordmarkLookup.Missing -> {
                    writeMissingMarker(appContext, key)
                    transientFailures.remove(key)
                    null
                }
                WordmarkLookup.Failure -> {
                    transientFailures[key] = now
                    null
                }
            }
        }
    }

    /** Starts or replaces the single background library pre-cache pass. */
    fun ensurePrecache(
        context: Context,
        artistNames: Collection<String>,
        allowNetwork: Boolean
    ) {
        val normalized = artistNames
            .map { LibraryNormalizer.cleanedArtistText(it).trim() }
            .filter(String::isNotBlank)
            .distinctBy(::appleMusicWordmarkLookupKey)
            .sortedBy { it.lowercase(Locale.ROOT) }
        if (!allowNetwork || normalized.isEmpty()) {
            cancelPrecache()
            return
        }
        val signature = normalized.joinToString("\u0001", transform = ::appleMusicWordmarkLookupKey)
        if (precacheJob?.isActive == true && precacheSignature == signature) return
        precacheJob?.cancel()
        precacheSignature = signature
        val appContext = context.applicationContext
        precacheJob = batchScope.launch {
            normalized.forEach { artist ->
                ensureActive()
                if (!hasUsableCacheOrFreshMissing(appContext, artist)) {
                    resolve(appContext, artist, allowNetwork = true)
                    // Stay deliberately below interactive traffic and avoid bursts against the
                    // catalog endpoint; cached artists are skipped without this delay.
                    delay(150L)
                }
            }
        }
    }

    fun cancelPrecache() {
        precacheJob?.cancel()
        precacheJob = null
        precacheSignature = null
    }

    suspend fun clearCache(context: Context) = withContext(Dispatchers.IO) {
        cancelPrecache()
        cacheDirectory(context.applicationContext).deleteRecursively()
        artistLocks.clear()
        transientFailures.clear()
        mutableGeneration.update { it + 1L }
    }

    private fun hasUsableCacheOrFreshMissing(context: Context, artistName: String): Boolean {
        val key = appleMusicWordmarkLookupKey(artistName)
        if (key.isBlank()) return true
        val image = imageFile(context, key)
        return (image.isFile && image.length() > 0L) || hasFreshMissingMarker(context, key)
    }

    private suspend fun lookupWordmark(artistName: String): WordmarkLookup {
        val now = System.currentTimeMillis()
        if (now - catalogFailureAtMs < CATALOG_FAILURE_RETRY_TTL_MS) return WordmarkLookup.Failure
        val token = appleMusicWebToken() ?: return WordmarkLookup.Failure
        var sawSuccessfulSearch = false
        var sawFailedSearch = false
        storefronts().forEach { storefront ->
            val response = searchArtists(token, storefront, artistName)
            if (response == null) {
                sawFailedSearch = true
                return@forEach
            }
            catalogFailureAtMs = 0L
            sawSuccessfulSearch = true
            val artwork = selectAppleMusicWordmarkArtist(response, artistName)
            if (artwork != null) return WordmarkLookup.Found(artwork)
        }
        if (!sawSuccessfulSearch && sawFailedSearch) catalogFailureAtMs = now
        return if (sawSuccessfulSearch) WordmarkLookup.Missing else WordmarkLookup.Failure
    }

    private fun searchArtists(token: String, storefront: String, artistName: String): JSONObject? {
        val url = "$APPLE_MUSIC_API_BASE/v1/catalog/$storefront/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", artistName)
            .addQueryParameter("types", "artists")
            .addQueryParameter("limit", "5")
            .addQueryParameter("fields[artists]", "name,url,artwork,editorialArtwork")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .header("Origin", APPLE_MUSIC_WEB_BASE)
            .header("Referer", "$APPLE_MUSIC_WEB_BASE/")
            .header("Cookie", "geo=${storefront.uppercase(Locale.ROOT)}")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                JSONObject(response.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    private fun storefronts(): List<String> {
        val localeStorefront = Locale.getDefault().country
            .lowercase(Locale.ROOT)
            .takeIf { it.length == 2 && it.all { char -> char.isLetter() } }
        return listOfNotNull(localeStorefront, "us").distinct()
    }

    private fun downloadWordmark(context: Context, key: String, artwork: AppleMusicArtworkTemplate): Boolean {
        val imageUrl = resolveAppleMusicArtworkUrl(
            template = artwork.url,
            width = artwork.width,
            height = artwork.height,
            format = "png"
        ) ?: return false
        if (!imageUrl.startsWith("https://", ignoreCase = true)) return false
        val directory = cacheDirectory(context)
        if (!directory.isDirectory && !directory.mkdirs()) return false
        ensureNoMedia(directory)
        val target = imageFile(context, key)
        val staged = runCatching { File.createTempFile(".apple-wordmark-", ".part", directory) }.getOrNull() ?: return false
        var bytes = 0L
        val success = runCatching {
            val request = Request.Builder()
                .url(imageUrl)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val body = response.body ?: return@use false
                body.byteStream().use { input ->
                    staged.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            bytes += read
                            if (bytes > MAX_IMAGE_BYTES) return@use false
                            output.write(buffer, 0, read)
                        }
                        output.fd.sync()
                    }
                }
            }
            isPngImage(staged)
        }.getOrDefault(false)
        if (!success) {
            staged.delete()
            return false
        }
        if (target.exists() && !target.delete()) {
            staged.delete()
            return false
        }
        val renamed = staged.renameTo(target)
        if (!renamed) staged.delete()
        if (renamed) mutableGeneration.update { it + 1L }
        return renamed
    }

    private suspend fun appleMusicWebToken(): String? {
        val now = System.currentTimeMillis()
        webToken?.takeIf { now < webTokenExpiresAtMs }?.let { return it }
        if (now - webTokenFailureAtMs < TOKEN_FAILURE_RETRY_TTL_MS) return null
        return tokenMutex.withLock {
            val currentTime = System.currentTimeMillis()
            webToken?.takeIf { currentTime < webTokenExpiresAtMs }?.let { return@withLock it }
            if (currentTime - webTokenFailureAtMs < TOKEN_FAILURE_RETRY_TTL_MS) return@withLock null
            val extracted = extractAppleMusicWebToken()
            if (extracted != null) {
                webToken = extracted
                webTokenExpiresAtMs = appleMusicTokenExpiryMs(extracted)
                webTokenFailureAtMs = 0L
            } else {
                webTokenFailureAtMs = currentTime
            }
            extracted
        }
    }

    private fun extractAppleMusicWebToken(): String? {
        val html = executeTextRequest(
            url = "$APPLE_MUSIC_WEB_BASE/us/new",
            accept = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            referer = null,
            storefront = "us"
        ) ?: return null
        val scriptPath = Regex("""<script[^>]+type="module"[^>]+src="([^"]*/assets/index[^"]+\.js)"""")
            .find(html)
            ?.groupValues
            ?.getOrNull(1)
            ?: return null
        val scriptUrl = if (scriptPath.startsWith("http", ignoreCase = true)) scriptPath else APPLE_MUSIC_WEB_BASE + scriptPath
        val script = executeTextRequest(
            url = scriptUrl,
            accept = "*/*",
            referer = "$APPLE_MUSIC_WEB_BASE/us/new",
            storefront = "us"
        ) ?: return null
        return Regex(""""(eyJ0eXAiOiJKV1Qi[^"]+)"""")
            .find(script)
            ?.groupValues
            ?.getOrNull(1)
    }

    private fun executeTextRequest(
        url: String,
        accept: String,
        referer: String?,
        storefront: String
    ): String? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("User-Agent", USER_AGENT)
            .header("Cookie", "geo=${storefront.uppercase(Locale.ROOT)}")
            .apply { referer?.let { header("Referer", it) } }
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.string()
            }
        }.getOrNull()
    }

    private fun appleMusicTokenExpiryMs(token: String): Long {
        val fallback = System.currentTimeMillis() + 6L * 60L * 60L * 1000L
        val payload = token.split('.').getOrNull(1) ?: return fallback
        return runCatching {
            val decoded = java.util.Base64.getUrlDecoder().decode(payload).toString(Charsets.UTF_8)
            val expiresAtSeconds = JSONObject(decoded).optLong("exp", 0L)
            if (expiresAtSeconds <= 0L) fallback else expiresAtSeconds * 1000L - TOKEN_EXPIRY_SAFETY_MS
        }.getOrDefault(fallback)
    }

    private fun cacheDirectory(context: Context): File {
        val base = context.externalCacheDir ?: context.cacheDir
        return File(base, CACHE_DIRECTORY)
    }

    private fun imageFile(context: Context, key: String): File =
        File(cacheDirectory(context), "${cacheStem(key)}.png")

    private fun missingFile(context: Context, key: String): File =
        File(cacheDirectory(context), "${cacheStem(key)}.missing")

    private fun hasFreshMissingMarker(context: Context, key: String): Boolean {
        val marker = missingFile(context, key)
        if (!marker.isFile) return false
        val writtenAt = runCatching { marker.readText().lineSequence().firstOrNull()?.trim()?.toLong() }
            .getOrNull()
            ?.takeIf { it > 0L }
            ?: marker.lastModified()
        if (System.currentTimeMillis() - writtenAt < MISSING_WORDMARK_TTL_MS) return true
        marker.delete()
        return false
    }

    private fun writeMissingMarker(context: Context, key: String) {
        val directory = cacheDirectory(context)
        if (!directory.isDirectory && !directory.mkdirs()) return
        ensureNoMedia(directory)
        runCatching { missingFile(context, key).writeText(System.currentTimeMillis().toString()) }
    }

    private fun removeMissingMarker(context: Context, key: String) {
        runCatching { missingFile(context, key).delete() }
    }

    private fun ensureNoMedia(directory: File) {
        runCatching {
            val marker = File(directory, ".nomedia")
            if (!marker.exists()) marker.createNewFile()
        }
    }

    private fun cacheStem(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(Locale.ROOT, byte) }.take(32)
    }

    private fun isPngImage(file: File): Boolean {
        val magic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        return runCatching {
            file.inputStream().use { input ->
                val actual = ByteArray(magic.size)
                input.read(actual) == magic.size && actual.contentEquals(magic)
            }
        }.getOrDefault(false)
    }

    private sealed interface WordmarkLookup {
        data class Found(val artwork: AppleMusicArtworkTemplate) : WordmarkLookup
        data object Missing : WordmarkLookup
        data object Failure : WordmarkLookup
    }
}

internal data class AppleMusicArtworkTemplate(
    val url: String,
    val width: Int,
    val height: Int
)

/** Strict key used both for cache identity and conservative exact artist matching. */
internal fun appleMusicWordmarkLookupKey(value: String): String =
    LibraryNormalizer.cleanedArtistText(value)
        .replace(Regex("""\s+"""), " ")
        .trim()
        .lowercase(Locale.ROOT)

private fun relaxedAppleMusicArtistKey(value: String): String =
    appleMusicWordmarkLookupKey(value).filter { it.isLetterOrDigit() }

/** Returns the first exact/conservatively matched artist's trimmed color logo, if present. */
internal fun selectAppleMusicWordmarkArtist(
    response: JSONObject,
    artistName: String
): AppleMusicArtworkTemplate? {
    val wanted = appleMusicWordmarkLookupKey(artistName)
    if (wanted.isBlank()) return null
    val artists = response.optJSONObject("results")
        ?.optJSONObject("artists")
        ?.optJSONArray("data")
        ?: return null
    val candidates = (0 until artists.length()).mapNotNull { index ->
        artists.optJSONObject(index)
    }
    fun matchesStrict(candidate: JSONObject): Boolean =
        appleMusicWordmarkLookupKey(candidate.optJSONObject("attributes")?.optString("name").orEmpty()) == wanted
    val strict = candidates.filter(::matchesStrict)
    val relaxedKey = relaxedAppleMusicArtistKey(artistName)
    val matches = strict.ifEmpty {
        if (relaxedKey.isBlank()) {
            emptyList()
        } else {
            candidates.filter { candidate ->
                relaxedAppleMusicArtistKey(candidate.optJSONObject("attributes")?.optString("name").orEmpty()) == relaxedKey
            }.take(1)
        }
    }
    return matches.firstNotNullOfOrNull { candidate ->
        val artwork = candidate.optJSONObject("attributes")
            ?.optJSONObject("editorialArtwork")
            ?.optJSONObject("musicContentColorLogoTrimmed")
            ?: return@firstNotNullOfOrNull null
        val url = artwork.optString("url").trim().takeIf { it.isNotEmpty() } ?: return@firstNotNullOfOrNull null
        val width = artwork.optInt("width", 0)
        val height = artwork.optInt("height", 0)
        if (width <= 0 || height <= 0) return@firstNotNullOfOrNull null
        AppleMusicArtworkTemplate(url, width, height)
    }
}

/** Expands Apple's artwork size/format template, preserving query strings and requesting PNG alpha. */
internal fun resolveAppleMusicArtworkUrl(
    template: String,
    width: Int,
    height: Int,
    format: String = "png",
    crop: String = "bb",
    useOriginalSize: Boolean = true
): String? {
    val address = template.trim()
    if (address.isEmpty() || width <= 0 || height <= 0) return null
    val suffixAt = address.indexOfAny(charArrayOf('?', '#')).takeIf { it >= 0 } ?: address.length
    var resolved = address.substring(0, suffixAt)
    val suffix = address.substring(suffixAt)
    val needsDimensions = resolved.contains("{w}", ignoreCase = true) || resolved.contains("{h}", ignoreCase = true)
    if (needsDimensions) {
        resolved = resolved.replace("{w}", width.toString(), ignoreCase = true)
            .replace("{h}", height.toString(), ignoreCase = true)
        if (useOriginalSize) {
            resolved = resolved.replace(Regex("""/\d+x\d+(?=[a-zA-Z-]*\.(?:jpg|jpeg|png|webp)$)""")) {
                "/${width}x${height}"
            }
        }
    }
    resolved = resolved.replace("{f}", format, ignoreCase = true)
        .replace("{c}", crop, ignoreCase = true)
    if (format.equals("png", ignoreCase = true)) {
        resolved = resolved.replace(Regex("""(/\d+x\d+[a-zA-Z-]*)\.(?:jpg|jpeg|webp)$""")) {
            "${it.groupValues[1]}.png"
        }
    }
    return resolved + suffix
}
