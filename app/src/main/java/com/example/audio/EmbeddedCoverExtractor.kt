package com.example.audio

import android.content.Context
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Extracts and caches embedded album/cover art (ID3v2 APIC, MP4 covr, FLAC PICTURE, etc.)
 * from local audio files using Android's built-in MediaMetadataRetriever.
 */
object EmbeddedCoverExtractor {

    private const val NO_COVER_SENTINEL = ""
    private val memoryCache = ConcurrentHashMap<String, String>()

    /**
     * Extracts embedded art from [audioPath] into [outputDir] and returns the image file path,
     * or null if the audio file has no embedded cover or cannot be read.
     */
    suspend fun extractToFile(
        audioPath: String,
        outputDir: File,
    ): String? = withContext(Dispatchers.IO) {
        val audioFile = File(audioPath)
        if (!audioFile.exists() || audioFile.length() == 0L) return@withContext null

        val cacheKey = "${audioFile.absolutePath}:${audioFile.length()}:${audioFile.lastModified()}"
        memoryCache[cacheKey]?.let { cached ->
            if (cached == NO_COVER_SENTINEL) return@withContext null
            if (File(cached).exists()) return@withContext cached
        }

        val retriever = MediaMetadataRetriever()
        val artBytes = try {
            retriever.setDataSource(audioFile.absolutePath)
            retriever.embeddedPicture
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }

        if (artBytes == null || artBytes.isEmpty()) {
            memoryCache[cacheKey] = NO_COVER_SENTINEL
            return@withContext null
        }

        val ext = detectImageExtension(artBytes)
        val fileName = "cover_${cacheKey.hashCode().toUInt().toString(16)}.$ext"
        outputDir.mkdirs()
        val outFile = File(outputDir, fileName)
        return@withContext try {
            if (!outFile.exists() || outFile.length() != artBytes.size.toLong()) {
                outFile.writeBytes(artBytes)
            }
            val path = outFile.absolutePath
            memoryCache[cacheKey] = path
            path
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Convenience wrapper for UI fallback lookups, storing extracted covers in app cacheDir.
     */
    suspend fun getOrExtractCached(
        context: Context,
        audioPath: String,
    ): File? {
        val dir = File(context.cacheDir, "embedded_covers")
        val path = extractToFile(audioPath, dir) ?: return null
        return File(path).takeIf { it.exists() }
    }

    internal fun detectImageExtension(bytes: ByteArray): String {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) {
            return "png"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }
        return "jpg"
    }
}
