package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.util.Locale

data class FolderMediaItem(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isVideo: Boolean,
    val isChart: Boolean,
    val relativeFolder: String = "",
) {
    val extension: String
        get() = displayName.substringAfterLast('.', "").uppercase(Locale.ROOT)
}

/**
 * Zero-permission Storage Access Framework folder scanner.
 * Scans any user-selected local folder (e.g., Music, Downloads, custom chart folder)
 * using Android's DocumentsContract API without requesting broad storage permissions.
 */
object LocalFolderScanner {

    private val AUDIO_EXTS = setOf("mp3", "wav", "ogg", "m4a", "flac", "aac", "opus")
    private val VIDEO_EXTS = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp", "avi", "ts")
    private val CHART_EXTS = setOf("osz", "osu", "json")

    private const val MAX_ITEMS = 500
    private const val MAX_DEPTH = 3

    fun isSupportedAudio(name: String, mime: String?): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in AUDIO_EXTS || (mime?.lowercase(Locale.ROOT)?.startsWith("audio/") == true)
    }

    fun isSupportedVideo(name: String, mime: String?): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in VIDEO_EXTS || (mime?.lowercase(Locale.ROOT)?.startsWith("video/") == true)
    }

    fun isSupportedChart(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in CHART_EXTS
    }

    fun formatFolderLabel(treeUri: Uri?): String {
        if (treeUri == null) return "No folder linked"
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val cleaned = docId.substringAfter(':', docId).trim('/')
            cleaned.ifBlank { "Internal Storage" }
        }.getOrElse {
            treeUri.lastPathSegment?.substringAfter(':', "")?.ifBlank { "Linked Folder" } ?: "Linked Folder"
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        return when {
            bytes < 1024L -> "${bytes} B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }

    fun scanFolder(context: Context, treeUri: Uri): List<FolderMediaItem> {
        val results = ArrayList<FolderMediaItem>()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
        scanRecursive(context, treeUri, rootDocId, relativePath = "", depth = 0, out = results)
        return results.sortedWith(
            compareBy<FolderMediaItem> {
                when {
                    it.isChart -> 2
                    it.isVideo -> 1
                    else -> 0
                }
            }.thenBy { it.displayName.lowercase(Locale.ROOT) }
        )
    }

    private fun scanRecursive(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        relativePath: String,
        depth: Int,
        out: MutableList<FolderMediaItem>,
    ) {
        if (depth > MAX_DEPTH || out.size >= MAX_ITEMS) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )

        val subDirs = ArrayList<Pair<String, String>>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext() && out.size < MAX_ITEMS) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) ?: continue else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: continue else continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!name.startsWith(".") && depth < MAX_DEPTH) {
                            subDirs.add(docId to name)
                        }
                        continue
                    }

                    val chart = isSupportedChart(name)
                    val video = !chart && isSupportedVideo(name, mime)
                    val audio = !chart && !video && isSupportedAudio(name, mime)
                    if (!chart && !video && !audio) continue

                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    out.add(
                        FolderMediaItem(
                            uri = docUri,
                            displayName = name,
                            mimeType = mime,
                            sizeBytes = size,
                            isVideo = video,
                            isChart = chart,
                            relativeFolder = relativePath,
                        )
                    )
                }
            }
        }

        for ((subId, subName) in subDirs) {
            if (out.size >= MAX_ITEMS) break
            val nextRel = if (relativePath.isBlank()) subName else "$relativePath/$subName"
            scanRecursive(context, treeUri, subId, nextRel, depth + 1, out)
        }
    }
}
