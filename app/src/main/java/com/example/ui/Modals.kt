package com.example.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.model.AutoChartDifficulty
import com.example.model.Beatmap
import com.example.ui.components.FilterPill
import com.example.ui.components.SpatialCard
import com.example.ui.components.SpatialPillButton
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CoralMiss
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LavenderSoft
import com.example.ui.theme.MintGlow
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.OsuPink
import com.example.ui.theme.PeriwinkleAccent
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateHigher
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.youtube.YouTubeController
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun AutoChartDialog(
    fileName: String,
    onConfirm: (keyCount: Int, difficulty: AutoChartDifficulty) -> Unit,
    onDismiss: () -> Unit,
) {
    var keyCount by remember { mutableIntStateOf(4) }
    var diff by remember { mutableStateOf(AutoChartDifficulty.NORMAL) }

    Dialog(onDismissRequest = onDismiss) {
        SpatialCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = SlateSurface,
            cornerRadius = 28.dp,
            elevation = 20.dp,
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Auto-Chart Audio", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }
                Text(
                    text = "Spectral onset detector will analyze \"$fileName\" across the entire song and generate an ergonomic chart.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                Text("Key Mode", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (k in 2..8) {
                        FilterPill(label = "${k}K", selected = keyCount == k, onClick = { keyCount = k }, accent = OsuPink)
                    }
                }
                Text("Difficulty", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (d in AutoChartDifficulty.entries) {
                        FilterPill(
                            label = d.label,
                            selected = diff == d,
                            onClick = { diff = d },
                            accent = PeriwinkleAccent,
                        )
                    }
                }
                SpatialPillButton(
                    text = "Generate & Play",
                    icon = Icons.Rounded.AutoAwesome,
                    onClick = { onConfirm(keyCount, diff) },
                    containerColor = OsuPink,
                    contentColor = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "confirm_autochart_button",
                )
            }
        }
    }
}

/**
 * Wide landscape-optimized YouTube Sync dialog with:
 * - Auto-fetched video thumbnail, real title & author (via public oEmbed API)
 * - Exact full-song duration discovery automatically when playback starts
 * - Interactive TAP BPM helper & first-beat Start Offset (ms)
 * - Optional local MP3/WAV/OGG pairing for waveform-exact spectral Auto-Charting
 *   while the YouTube video plays muted behind the lanes as an HD BGA!
 */
@Composable
fun YouTubeDialog(
    pairedAudioName: String?,
    hasLinkedFolder: Boolean = false,
    onPickPairedAudio: () -> Unit,
    onPickPairedFromFolder: () -> Unit = {},
    onClearPairedAudio: () -> Unit,
    onConfirm: (
        videoId: String,
        title: String,
        artist: String,
        keyCount: Int,
        bpm: Double,
        startOffsetMs: Double,
        diff: AutoChartDifficulty,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var urlInput by remember { mutableStateOf("") }
    var titleInput by remember { mutableStateOf("") }
    var artistInput by remember { mutableStateOf("YouTube Sync") }
    var bpmText by remember { mutableStateOf("128") }
    var startOffsetText by remember { mutableStateOf("1500") }
    var keyCount by remember { mutableIntStateOf(4) }
    var diff by remember { mutableStateOf(AutoChartDifficulty.NORMAL) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var metadata by remember { mutableStateOf<YouTubeController.VideoMetadata?>(null) }
    var fetchingMeta by remember { mutableStateOf(false) }
    val tapTimes = remember { mutableStateListOf<Long>() }

    val validVideoId = remember(urlInput) { YouTubeController.extractVideoId(urlInput) }

    // Auto-fetch real video title & channel author as soon as a valid URL is entered
    LaunchedEffect(validVideoId) {
        if (validVideoId == null) {
            metadata = null
            return@LaunchedEffect
        }
        delay(280)
        fetchingMeta = true
        val fetched = YouTubeController.fetchMetadata(validVideoId)
        fetchingMeta = false
        if (fetched != null) {
            metadata = fetched
            if (titleInput.isBlank()) titleInput = fetched.title
            artistInput = fetched.author
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        SpatialCard(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 12.dp),
            containerColor = SlateSurface,
            cornerRadius = 28.dp,
            elevation = 22.dp,
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("YouTube Full-Song Sync", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                        Text(
                            text = if (pairedAudioName != null) {
                                "Paired with local audio for real spectral auto-charting"
                            } else {
                                "Auto-detects full video duration & title, or pair an MP3 for exact hit detection"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (pairedAudioName != null) MintGlow else TextSecondary,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                // Wide horizontal 2-column form
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    // LEFT COLUMN: URL + Live Preview + Optional Paired Audio
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SoftInputField(
                            value = urlInput,
                            onValueChange = { urlInput = it; errorMsg = null },
                            placeholder = "Paste YouTube URL or video ID",
                        )

                        // Live fetched preview card
                        if (validVideoId != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(SlateElevated)
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    model = metadata?.thumbnailUrl ?: YouTubeController.thumbnailUrl(validVideoId),
                                    contentDescription = "YouTube thumbnail",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .width(96.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(SlateHigher),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = metadata?.title ?: if (fetchingMeta) "Fetching video info…" else "Ready to play",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = metadata?.author ?: "Duration syncs automatically on start",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MintGlow,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        SoftInputField(
                            value = titleInput,
                            onValueChange = { titleInput = it },
                            placeholder = "Chart title (auto-filled from YouTube)",
                        )

                        // Optional Pair Local Audio pill (unlocks real waveform spectral auto-charting!)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (pairedAudioName != null) MintGlow.copy(alpha = 0.14f) else SlateElevated)
                                .clickable { onPickPairedAudio() }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (pairedAudioName != null) Icons.Rounded.CheckCircle else Icons.Rounded.AudioFile,
                                    contentDescription = null,
                                    tint = if (pairedAudioName != null) MintGlow else AmberGold,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column {
                                    Text(
                                        text = pairedAudioName ?: "Pair Audio or Extract Video",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (pairedAudioName != null) MintGlow else TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (pairedAudioName != null) {
                                            "Real spectral Auto-Chart • Video plays muted as BGA"
                                        } else {
                                            "MP3, WAV, OGG, or extract from MP4/WebM/MKV"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (pairedAudioName != null) {
                                IconButton(onClick = onClearPairedAudio) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove audio", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        if (hasLinkedFolder && pairedAudioName == null) {
                            SpatialPillButton(
                                text = "Browse Linked Folder",
                                onClick = onPickPairedFromFolder,
                                containerColor = SlateHigher,
                                contentColor = MintGlow,
                                elevation = 0.dp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    // RIGHT COLUMN: BPM + TAP BPM + Intro Offset + Key Mode + Difficulty
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (pairedAudioName == null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    SoftInputField(
                                        value = bpmText,
                                        onValueChange = { bpmText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                        placeholder = "BPM (128)",
                                    )
                                }
                                SpatialPillButton(
                                    text = "Tap BPM",
                                    icon = Icons.Rounded.TouchApp,
                                    onClick = {
                                        val now = SystemClock.elapsedRealtime()
                                        if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2200L) {
                                            tapTimes.clear()
                                        }
                                        tapTimes.add(now)
                                        if (tapTimes.size >= 3) {
                                            val intervals = (1 until tapTimes.size).map { tapTimes[it] - tapTimes[it - 1] }
                                            val avg = intervals.takeLast(6).average()
                                            if (avg > 150.0) {
                                                bpmText = (60000.0 / avg).roundToInt().coerceIn(60, 240).toString()
                                            }
                                        }
                                    },
                                    containerColor = SlateHigher,
                                    contentColor = MintGlow,
                                    elevation = 0.dp,
                                )
                            }

                            SoftInputField(
                                value = startOffsetText,
                                onValueChange = { startOffsetText = it.filter { ch -> ch.isDigit() } },
                                placeholder = "Intro offset ms (default 1500)",
                            )
                        }

                        Text("Key Mode", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (k in 2..8) {
                                FilterPill(label = "${k}K", selected = keyCount == k, onClick = { keyCount = k }, accent = OsuPink)
                            }
                        }

                        Text("Difficulty", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (d in AutoChartDifficulty.entries) {
                                FilterPill(
                                    label = d.label,
                                    selected = diff == d,
                                    onClick = { diff = d },
                                    accent = LavenderSoft,
                                )
                            }
                        }

                        if (errorMsg != null) {
                            Text(errorMsg!!, style = MaterialTheme.typography.labelMedium, color = CoralMiss)
                        }

                        SpatialPillButton(
                            text = if (pairedAudioName != null) "Auto-Chart & Play Full Song" else "Load & Play Full Song",
                            icon = if (pairedAudioName != null) Icons.Rounded.AutoAwesome else Icons.Rounded.OndemandVideo,
                            onClick = {
                                if (validVideoId == null) {
                                    errorMsg = "Enter a valid YouTube link (watch, youtu.be, embed, or shorts)."
                                } else {
                                    val bpm = bpmText.toDoubleOrNull()?.coerceIn(60.0, 240.0) ?: 128.0
                                    val offsetMs = startOffsetText.toDoubleOrNull()?.coerceIn(0.0, 30_000.0) ?: 1500.0
                                    val finalTitle = titleInput.ifBlank { metadata?.title ?: "YouTube Track" }
                                    onConfirm(validVideoId, finalTitle, artistInput, keyCount, bpm, offsetMs, diff)
                                }
                            },
                            containerColor = OsuPink,
                            contentColor = Color.White,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "confirm_youtube_button",
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EditorDialog(
    selectedBeatmap: Beatmap?,
    onStartRecording: (keyCount: Int, snapDivisor: Int) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onDismiss: () -> Unit,
) {
    var keyCount by remember { mutableIntStateOf(selectedBeatmap?.keyCount ?: 4) }
    var snap by remember { mutableIntStateOf(4) }

    Dialog(onDismissRequest = onDismiss) {
        SpatialCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = SlateSurface,
            cornerRadius = 28.dp,
            elevation = 20.dp,
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Live Chart Editor", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }
                Text(
                    text = if (selectedBeatmap != null) {
                        "Tap lanes live during \"${selectedBeatmap.title}\" to record Rice & Long Notes."
                    } else {
                        "Import a Friday Night Funkin' or Cadence .json chart, or load a song first to record live."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )

                Text("Key Mode", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (k in 2..8) {
                        FilterPill(label = "${k}K", selected = keyCount == k, onClick = { keyCount = k }, accent = OsuPink)
                    }
                }

                Text("Beat Snap Subdivision", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in listOf(0 to "Free", 1 to "1/1", 2 to "1/2", 4 to "1/4", 8 to "1/8")) {
                        FilterPill(
                            label = s.second,
                            selected = snap == s.first,
                            onClick = { snap = s.first },
                            accent = AmberGold,
                        )
                    }
                }

                if (selectedBeatmap != null) {
                    SpatialPillButton(
                        text = "Start Live Recording",
                        icon = Icons.Rounded.FiberManualRecord,
                        onClick = { onStartRecording(keyCount, snap) },
                        containerColor = CoralMiss,
                        contentColor = ObsidianBase,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "start_recording_button",
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SpatialPillButton(
                        text = "Import JSON",
                        icon = Icons.Rounded.FileUpload,
                        onClick = onImportJson,
                        containerColor = SlateHigher,
                        modifier = Modifier.weight(1f),
                    )
                    if (selectedBeatmap != null) {
                        SpatialPillButton(
                            text = "Export JSON",
                            icon = Icons.Rounded.FileDownload,
                            onClick = onExportJson,
                            containerColor = SlateHigher,
                            contentColor = MintGlow,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AttachAudioDialog(
    chartTitle: String,
    chartFormatLabel: String,
    hasLinkedFolder: Boolean = false,
    onAttachAudio: () -> Unit,
    onPickFromFolder: () -> Unit = {},
    onSwitchToArrows: () -> Unit,
    isArrowsActive: Boolean,
    onSkip: () -> Unit,
) {
    Dialog(onDismissRequest = onSkip) {
        SpatialCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = SlateSurface,
            cornerRadius = 28.dp,
            elevation = 20.dp,
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Attach Song Audio", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                    IconButton(onClick = onSkip) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }
                Text(
                    text = "Imported $chartFormatLabel chart \"$chartTitle\". Pick an audio file (MP3, OGG, WAV, M4A) or extract audio directly from a local video (MP4, WebM, MKV).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                if (!isArrowsActive) {
                    SpatialPillButton(
                        text = "Use Arrow Notes (FNF Style)",
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = onSwitchToArrows,
                        containerColor = SlateHigher,
                        contentColor = AmberGold,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SpatialPillButton(
                    text = "Pick Audio or Video",
                    icon = Icons.Rounded.AudioFile,
                    onClick = onAttachAudio,
                    containerColor = OsuPink,
                    contentColor = Color.White,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "attach_chart_audio_button",
                )
                if (hasLinkedFolder) {
                    SpatialPillButton(
                        text = "Pick From Linked Folder",
                        onClick = onPickFromFolder,
                        containerColor = SlateHigher,
                        contentColor = MintGlow,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SpatialPillButton(
                    text = "Save Without Audio",
                    onClick = onSkip,
                    containerColor = SlateElevated,
                    contentColor = TextSecondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SoftInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(SlateElevated)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary, fontFamily = JetBrainsMonoFontFamily),
            cursorBrush = SolidColor(OsuPink),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
