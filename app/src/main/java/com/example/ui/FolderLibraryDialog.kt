package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.FolderMediaItem
import com.example.data.LocalFolderScanner
import com.example.ui.components.FilterPill
import com.example.ui.components.SoftBadge
import com.example.ui.components.SpatialCard
import com.example.ui.components.SpatialPillButton
import com.example.ui.theme.AmberGold
import com.example.ui.theme.LavenderSoft
import com.example.ui.theme.MintGlow
import com.example.ui.theme.OsuPink
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateHigher
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

enum class FolderPickTarget {
    AUTO_CHART,
    ATTACH_TO_CHART,
    PAIR_YOUTUBE,
}

private enum class FolderFilter(val label: String) {
    ALL("All"),
    AUDIO("Audio"),
    VIDEO("Video"),
    CHARTS("Charts"),
}

@Composable
fun FolderLibraryDialog(
    folderLabel: String?,
    items: List<FolderMediaItem>,
    isScanning: Boolean,
    targetMode: FolderPickTarget,
    onPickFolder: () -> Unit,
    onRefresh: () -> Unit,
    onUnlink: () -> Unit,
    onSelectItem: (FolderMediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var filter by remember(targetMode) {
        mutableStateOf(if (targetMode == FolderPickTarget.AUTO_CHART) FolderFilter.ALL else FolderFilter.AUDIO)
    }

    val filtered = remember(items, search, filter, targetMode) {
        val q = search.trim().lowercase()
        items.filter { item ->
            if (targetMode != FolderPickTarget.AUTO_CHART && item.isChart) return@filter false
            val catOk = when (filter) {
                FolderFilter.ALL -> true
                FolderFilter.AUDIO -> !item.isVideo && !item.isChart
                FolderFilter.VIDEO -> item.isVideo
                FolderFilter.CHARTS -> item.isChart
            }
            val textOk = q.isEmpty() ||
                item.displayName.lowercase().contains(q) ||
                item.relativeFolder.lowercase().contains(q)
            catOk && textOk
        }
    }

    val subtitleText = when (targetMode) {
        FolderPickTarget.AUTO_CHART -> "Tap any song, video (auto-extracted), or chart inside your linked folder."
        FolderPickTarget.ATTACH_TO_CHART -> "Pick an audio or video file from your linked folder to pair with your chart."
        FolderPickTarget.PAIR_YOUTUBE -> "Pick an audio or video file from your linked folder for real beat-onset charting."
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        SpatialCard(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .widthIn(max = 860.dp)
                .fillMaxHeight(0.86f),
            containerColor = SlateSurface,
            cornerRadius = 28.dp,
            elevation = 22.dp,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MintGlow.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MintGlow, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Music Folder",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = TextPrimary,
                                )
                                if (folderLabel != null) {
                                    SoftBadge(
                                        text = "${filtered.size} files",
                                        containerColor = SlateHigher,
                                        contentColor = MintGlow,
                                    )
                                }
                            }
                            Text(
                                text = folderLabel ?: subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (folderLabel != null) MintGlow else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (folderLabel != null) {
                            IconButton(onClick = onRefresh) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh folder", tint = TextPrimary)
                            }
                            IconButton(onClick = onUnlink) {
                                Icon(Icons.Rounded.LinkOff, contentDescription = "Unlink folder", tint = TextSecondary)
                            }
                            SpatialPillButton(
                                text = "Change",
                                onClick = onPickFolder,
                                containerColor = SlateHigher,
                                contentColor = TextPrimary,
                                elevation = 0.dp,
                                testTag = "change_folder_button",
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                        }
                    }
                }

                if (folderLabel == null) {
                    // Unlinked State
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(SlateHigher),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MintGlow, modifier = Modifier.size(32.dp))
                        }
                        Text(
                            text = "Link any local music or downloads folder",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                        Text(
                            text = "Cadence browses audio (MP3, WAV, OGG, M4A, FLAC), videos (MP4, WebM, MKV), and charts (.osz, .osu, FNF .json) using Android's folder picker with zero extra storage permissions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            modifier = Modifier
                                .widthIn(max = 520.dp)
                                .padding(top = 6.dp, bottom = 18.dp),
                        )
                        SpatialPillButton(
                            text = "Choose Music Folder",
                            icon = Icons.Rounded.FolderOpen,
                            onClick = onPickFolder,
                            containerColor = OsuPink,
                            contentColor = Color.White,
                            testTag = "choose_music_folder_button",
                        )
                    }
                } else {
                    // Filter + Search Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val allowedFilters = if (targetMode == FolderPickTarget.AUTO_CHART) {
                                FolderFilter.entries
                            } else {
                                listOf(FolderFilter.ALL, FolderFilter.AUDIO, FolderFilter.VIDEO)
                            }
                            for (f in allowedFilters) {
                                val accent = when (f) {
                                    FolderFilter.AUDIO -> MintGlow
                                    FolderFilter.VIDEO -> LavenderSoft
                                    FolderFilter.CHARTS -> OsuPink
                                    FolderFilter.ALL -> AmberGold
                                }
                                FilterPill(
                                    label = f.label,
                                    selected = filter == f,
                                    onClick = { filter = f },
                                    accent = accent,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(50))
                                .background(SlateElevated)
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(18.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (search.isEmpty()) {
                                        Text("Filter files…", style = MaterialTheme.typography.bodyMedium, color = TextTertiary)
                                    }
                                    BasicTextField(
                                        value = search,
                                        onValueChange = { search = it },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                                        cursorBrush = SolidColor(MintGlow),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }

                    // File list
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        when {
                            isScanning -> {
                                Row(
                                    modifier = Modifier.align(Alignment.Center),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = MintGlow, strokeWidth = 2.5.dp)
                                    Text("Scanning folder…", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                }
                            }
                            filtered.isEmpty() -> {
                                Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text("No matching files found", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    Text(
                                        text = if (items.isEmpty()) "Add audio, video, or chart files to this folder and tap Refresh." else "Try clearing the filter or search query.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                }
                            }
                            else -> {
                                LazyColumn(
                                    contentPadding = PaddingValues(vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(filtered, key = { it.uri.toString() }) { item ->
                                        FolderItemRow(
                                            item = item,
                                            onClick = { onSelectItem(item) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderItemRow(
    item: FolderMediaItem,
    onClick: () -> Unit,
) {
    val accent = when {
        item.isChart -> OsuPink
        item.isVideo -> LavenderSoft
        else -> MintGlow
    }
    val icon = when {
        item.isChart -> Icons.Rounded.LibraryMusic
        item.isVideo -> Icons.Rounded.Movie
        else -> Icons.Rounded.AudioFile
    }
    val actionLabel = when {
        item.isChart -> "Import"
        item.isVideo -> "Extract"
        else -> "Use"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(SlateElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val metaParts = buildList {
                if (item.extension.isNotBlank()) add(item.extension)
                val sz = LocalFolderScanner.formatFileSize(item.sizeBytes)
                if (sz.isNotBlank()) add(sz)
                if (item.relativeFolder.isNotBlank()) add(item.relativeFolder)
            }
            Text(
                text = metaParts.joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SoftBadge(
            text = actionLabel,
            containerColor = accent.copy(alpha = 0.16f),
            contentColor = accent,
        )
    }
}
