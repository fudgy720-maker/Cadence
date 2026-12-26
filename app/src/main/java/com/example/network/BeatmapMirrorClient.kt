package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class MirrorDifficulty(
    val version: String,
    val keyCount: Int,
    val starRating: Double,
    val lengthSeconds: Int,
    val bpm: Double,
)

data class MirrorBeatmapSet(
    val id: Long,
    val title: String,
    val artist: String,
    val creator: String,
    val status: String,
    val bpm: Double,
    val coverUrl: String,
    val hasVideo: Boolean,
    val playCount: Long,
    val maniaDifficulties: List<MirrorDifficulty>,
    val mirrorName: String,
) {
    val keyCounts: List<Int>
        get() = maniaDifficulties.map { it.keyCount }.distinct().sorted()

    val minStars: Double
        get() = maniaDifficulties.minOfOrNull { it.starRating } ?: 0.0

    val maxStars: Double
        get() = maniaDifficulties.maxOfOrNull { it.starRating } ?: 0.0

    val primaryLengthSeconds: Int
        get() = maniaDifficulties.maxOfOrNull { it.lengthSeconds } ?: 0
}

enum class MirrorStatusFilter(val label: String, val nerinyanParam: String, val v2Param: String) {
    RANKED("Ranked", "ranked", "1"),
    LOVED("Loved", "loved", "4"),
    QUALIFIED("Qualified", "qualified", "3"),
    PENDING("Pending", "pending", "0"),
    GRAVEYARD("Graveyard", "graveyard", "-2"),
    ANY("All", "all", "all"),
}

sealed class MirrorSearchResult {
    data class Success(val sets: List<MirrorBeatmapSet>, val mirrorName: String) : MirrorSearchResult()
    data class Error(val message: String) : MirrorSearchResult()
}

/**
 * Multi-mirror client for searching and downloading osu!mania (.osz) beatmapsets
 * without requiring user login or API keys. Uses automatic failover across
 * Nerinyan, Catboy (Mino), and osu.direct mirrors with SFW filtering (`nsfw=false`)
 * and no-video downloads for compact, fast mobile installs.
 */
object BeatmapMirrorClient {

    private const val MAX_DOWNLOAD_BYTES = 60L * 1024L * 1024L // 60 MB safety cap
    private const val USER_AGENT = "Cadence-Android-VSRG/1.0"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun searchMania(
        query: String,
        status: MirrorStatusFilter = MirrorStatusFilter.RANKED,
        keyFilter: Int? = null,
        page: Int = 0,
    ): MirrorSearchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val encodedQuery = URLEncoder.encode(trimmed, "UTF-8")
        val offset = page * 24

        val endpoints = listOf(
            "Nerinyan" to buildNerinyanSearchUrl(encodedQuery, status, page),
            "Catboy" to buildCatboySearchUrl(encodedQuery, status, offset),
            "osu.direct" to buildOsuDirectSearchUrl(encodedQuery, status, offset),
        )

        var lastError = "Could not reach osu! beatmap mirrors. Check your internet connection."
        for ((mirrorName, url) in endpoints) {
            val result = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = "$mirrorName returned HTTP ${resp.code}."
                        return@use null
                    }
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@use null
                    parseSearchJson(body, mirrorName)
                }
            }.onFailure { e ->
                lastError = "Network error via $mirrorName: ${e.message ?: "unavailable"}"
            }.getOrNull()

            if (result != null) {
                val filtered = if (keyFilter != null) {
                    result.filter { set -> set.maniaDifficulties.any { it.keyCount == keyFilter } }
                } else {
                    result
                }
                if (filtered.isNotEmpty() || trimmed.isNotEmpty()) {
                    return@withContext MirrorSearchResult.Success(filtered, mirrorName)
                }
            }
        }
        MirrorSearchResult.Error(lastError)
    }

    suspend fun downloadOsz(
        beatmapSetId: Long,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val downloadUrls = listOf(
            "https://api.nerinyan.moe/d/$beatmapSetId?noVideo=true",
            "https://catboy.best/d/${beatmapSetId}n",
            "https://osu.direct/api/d/$beatmapSetId?noVideo=true",
            "https://api.nerinyan.moe/d/$beatmapSetId",
            "https://catboy.best/d/$beatmapSetId",
        )

        outputFile.parentFile?.mkdirs()
        for (url in downloadUrls) {
            val ok = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val body = resp.body ?: return@use false
                    val totalBytes = body.contentLength()
                    if (totalBytes > MAX_DOWNLOAD_BYTES) return@use false

                    body.byteStream().use { input ->
                        FileOutputStream(outputFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var lastEmit = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                downloaded += read
                                if (downloaded > MAX_DOWNLOAD_BYTES) return@use false
                                output.write(buf, 0, read)
                                val now = System.currentTimeMillis()
                                if (totalBytes > 0L && now - lastEmit > 80L) {
                                    onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f))
                                    lastEmit = now
                                }
                            }
                            output.flush()
                            // Verify valid zip header ('PK') and reasonable file size
                            downloaded > 1024L && isZipHeader(outputFile)
                        }
                    }
                }
            }.getOrDefault(false)

            if (ok) {
                onProgress(1f)
                return@withContext true
            } else {
                outputFile.delete()
            }
        }
        false
    }

    private fun buildNerinyanSearchUrl(encodedQuery: String, status: MirrorStatusFilter, page: Int): String {
        val params = buildList {
            add("m=3") // osu!mania
            add("nsfw=false")
            add("sort=plays_desc")
            add("ps=24")
            add("p=$page")
            add("s=${status.nerinyanParam}")
            if (encodedQuery.isNotBlank()) add("q=$encodedQuery")
        }
        return "https://api.nerinyan.moe/search?${params.joinToString("&")}"
    }

    private fun buildCatboySearchUrl(encodedQuery: String, status: MirrorStatusFilter, offset: Int): String {
        val params = buildList {
            add("mode=3")
            add("nsfw=false")
            add("amount=24")
            add("offset=$offset")
            add("status=${status.v2Param}")
            if (encodedQuery.isNotBlank()) add("query=$encodedQuery")
        }
        return "https://catboy.best/api/v2/search?${params.joinToString("&")}"
    }

    private fun buildOsuDirectSearchUrl(encodedQuery: String, status: MirrorStatusFilter, offset: Int): String {
        val params = buildList {
            add("mode=3")
            add("amount=24")
            add("offset=$offset")
            add("status=${status.v2Param}")
            if (encodedQuery.isNotBlank()) add("q=$encodedQuery")
        }
        return "https://api.osu.direct/v2/search?${params.joinToString("&")}"
    }

    /** Parses Bancho v2 / Nerinyan / Catboy / osu.direct beatmapset search JSON responses. */
    fun parseSearchJson(rawJson: String, mirrorName: String): List<MirrorBeatmapSet> {
        val trimmed = rawJson.trimStart()
        val array = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                root.optJSONArray("beatmapsets")
                    ?: root.optJSONArray("data")
                    ?: root.optJSONArray("results")
                    ?: return emptyList()
            }
            else -> return emptyList()
        }

        val sets = ArrayList<MirrorBeatmapSet>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (obj.optBoolean("nsfw", false)) continue

            val id = obj.optLong("id", obj.optLong("beatmapset_id", obj.optLong("SetID", -1L)))
            if (id <= 0L) continue

            val title = obj.optString("title", obj.optString("Title")).ifBlank { "Untitled" }
            val artist = obj.optString("artist", obj.optString("Artist")).ifBlank { "Unknown" }
            val creator = obj.optString("creator", obj.optString("Creator")).ifBlank { "Mapper" }
            val bpm = obj.optDouble("bpm", 0.0).takeIf { !it.isNaN() && it > 0.0 } ?: 120.0
            val status = obj.optString("status").ifBlank { statusFromInt(obj.optInt("ranked", obj.optInt("RankedStatus", 1))) }
            val hasVideo = obj.optBoolean("video", false)
            val playCount = obj.optLong("play_count", 0L)

            val coversObj = obj.optJSONObject("covers")
            val coverUrl = coversObj?.optString("card")?.takeIf { it.isNotBlank() }
                ?: coversObj?.optString("cover")?.takeIf { it.isNotBlank() }
                ?: "https://assets.ppy.sh/beatmaps/$id/covers/card.jpg"

            val rawDiffs = obj.optJSONArray("beatmaps")
                ?: obj.optJSONArray("ChildrenBeatmaps")
                ?: JSONArray()
            val maniaDiffs = ArrayList<MirrorDifficulty>()
            for (d in 0 until rawDiffs.length()) {
                val bm = rawDiffs.optJSONObject(d) ?: continue
                val modeStr = bm.optString("mode").lowercase()
                val modeInt = if (bm.has("mode_int")) bm.optInt("mode_int", -1) else bm.optInt("Mode", -1)
                val isMania = modeStr == "mania" || modeInt == 3
                if (!isMania) continue

                val cs = bm.optDouble("cs", bm.optDouble("CS", 4.0))
                val keyCount = cs.roundToInt().coerceIn(2, 8)
                val stars = bm.optDouble("difficulty_rating", bm.optDouble("DifficultyRating", 0.0))
                    .takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
                val lenSec = bm.optInt("total_length", bm.optInt("TotalLength", 0)).coerceAtLeast(0)
                val diffBpm = bm.optDouble("bpm", bpm).takeIf { !it.isNaN() && it > 0.0 } ?: bpm
                val version = bm.optString("version", bm.optString("DiffName")).ifBlank { "${keyCount}K" }

                maniaDiffs.add(
                    MirrorDifficulty(
                        version = version,
                        keyCount = keyCount,
                        starRating = stars,
                        lengthSeconds = lenSec,
                        bpm = diffBpm,
                    )
                )
            }

            if (maniaDiffs.isEmpty()) continue
            sets.add(
                MirrorBeatmapSet(
                    id = id,
                    title = title,
                    artist = artist,
                    creator = creator,
                    status = status,
                    bpm = bpm,
                    coverUrl = coverUrl,
                    hasVideo = hasVideo,
                    playCount = playCount,
                    maniaDifficulties = maniaDiffs.sortedWith(compareBy({ it.keyCount }, { it.starRating })),
                    mirrorName = mirrorName,
                )
            )
        }
        return sets
    }

    private fun statusFromInt(ranked: Int): String = when (ranked) {
        4 -> "loved"
        3 -> "qualified"
        2 -> "approved"
        1 -> "ranked"
        0 -> "pending"
        -1 -> "wip"
        else -> "graveyard"
    }

    private fun isZipHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return runCatching {
            file.inputStream().use { ins ->
                val b0 = ins.read()
                val b1 = ins.read()
                b0 == 0x50 && b1 == 0x4B // 'P', 'K'
            }
        }.getOrDefault(false)
    }
}
