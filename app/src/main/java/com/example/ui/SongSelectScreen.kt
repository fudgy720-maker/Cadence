package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.EmbeddedCoverExtractor
import com.example.model.AudioSourceType
import com.example.model.Beatmap
import com.example.model.GameSettings
import com.example.model.Grade
import com.example.model.HighScoreRecord
import com.example.ui.components.FilterPill
import com.example.ui.components.SoftBadge
import com.example.ui.components.SpatialCard
import com.example.ui.components.SpatialPillButton
import com.example.ui.theme.AmberGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LavenderSoft
import com.example.ui.theme.MintGlow
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.OsuPink
import com.example.ui.theme.OsuPinkDeep
import com.example.ui.theme.PeriwinkleAccent
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateHigher
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.io.File
import java.util.Locale

@Composable
fun SongSelectScreen(
    beatmaps: List<Beatmap>,
    selectedBeatmap: Beatmap?,
    searchQuery: String,
    keyModeFilter: Int?, // null = All, 2..8
    highScores: Map<String, HighScoreRecord>,
    settings: GameSettings,
    isPreviewPlaying: Boolean,
    onSearchChange: (String) -> Unit,
    onKeyFilterChange: (Int?) -> Unit,
    onSelectBeatmap: (Beatmap) -> Unit,
    onPlayBeatmap: (Beatmap) -> Unit,
    onRemapAndPlay: (Beatmap, Int) -> Unit,
    onDeleteCustomChart: (Beatmap) -> Unit,
    onImportOsz: () -> Unit,
    onImportAudio: () -> Unit,
    onOpenFolder: () -> Unit,
    onOpenDownloader: () -> Unit,
    onOpenYouTube: () -> Unit,
    onOpenEditor: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val hasAnyMaps = beatmaps.isNotEmpty() || selectedBeatmap != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBase)
    ) {
        // Layer 1: Full-bleed background artwork (selected beatmap art or ambient spatial backdrop)
        if (selectedBeatmap != null) {
            BeatmapArtwork(
                beatmap = selectedBeatmap,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val bgPreview = if (LocalInspectionMode.current) painterResource(R.drawable.img_hero_ambient_1798296196521) else null
            AsyncImage(
                model = R.drawable.img_hero_ambient_1798296196521,
                contentDescription = null,
                placeholder = bgPreview,
                error = bgPreview,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Smooth osu!-style horizontal vignette wash
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            ObsidianBase.copy(alpha = 0.88f),
                            ObsidianBase.copy(alpha = 0.64f),
                            ObsidianBase.copy(alpha = 0.82f),
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ObsidianBase.copy(alpha = 0.68f),
                            Color.Transparent,
                            ObsidianBase.copy(alpha = 0.88f),
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            // ===== TOP SLEEK osu!-STYLE TOOLBAR =====
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Brand emblem + count badge
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SlateSurface.copy(alpha = 0.88f))
                        .padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(OsuPink, PeriwinkleAccent))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPreviewPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.LibraryMusic,
                            contentDescription = "Cadence",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "Cadence",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp),
                            color = TextPrimary,
                        )
                        Text(
                            text = "${beatmaps.size} chart${if (beatmaps.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (isPreviewPlaying) MintGlow else TextSecondary,
                        )
                    }
                }

                // Key-Mode Filter Pills (All, 2K..8K)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterPill(
                        label = "All",
                        selected = keyModeFilter == null,
                        onClick = { onKeyFilterChange(null) },
                        accent = OsuPink,
                        testTag = "filter_all",
                    )
                    for (k in 2..8) {
                        FilterPill(
                            label = "${k}K",
                            selected = keyModeFilter == k,
                            onClick = { onKeyFilterChange(if (keyModeFilter == k) null else k) },
                            accent = OsuPink,
                            testTag = "filter_${k}k",
                        )
                    }
                }

                // Search Pill
                Box(
                    modifier = Modifier
                        .width(210.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(50))
                        .background(SlateSurface.copy(alpha = 0.88f))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = TextTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search maps…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextTertiary,
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = onSearchChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                                cursorBrush = SolidColor(OsuPink),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_input"),
                            )
                        }
                    }
                }
            }

            // ===== MAIN HORIZONTAL STAGE =====
            if (!hasAnyMaps) {
                // Empty Library State (since default songs are removed!)
                EmptyLibraryStage(
                    onImportOsz = onImportOsz,
                    onImportAudio = onImportAudio,
                    onOpenDownloader = onOpenDownloader,
                    onOpenYouTube = onOpenYouTube,
                    onOpenEditor = onOpenEditor,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                )
            } else {
                // Iconic osu!lazer Horizontal Split: Left Info Wing + Right Cascading Carousel
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // LEFT WING — Selected Beatmap Info & Personal Best
                    Box(
                        modifier = Modifier
                            .weight(0.45f)
                            .fillMaxHeight(),
                    ) {
                        if (selectedBeatmap != null) {
                            OsuSelectedMapPanel(
                                beatmap = selectedBeatmap,
                                highScore = highScores[selectedBeatmap.id],
                                onRemapAndPlay = { k -> onRemapAndPlay(selectedBeatmap, k) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    // RIGHT WING — Cascading Diagonal osu! Song Carousel
                    LazyColumn(
                        modifier = Modifier
                            .weight(0.55f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 16.dp, end = 12.dp),
                    ) {
                        items(beatmaps, key = { it.id }) { map ->
                            OsuCarouselCard(
                                beatmap = map,
                                selected = selectedBeatmap?.id == map.id,
                                highScore = highScores[map.id],
                                onClick = {
                                    if (selectedBeatmap?.id == map.id) onPlayBeatmap(map)
                                    else onSelectBeatmap(map)
                                },
                                onDelete = if (map.isCustomChart) ({ onDeleteCustomChart(map) }) else null,
                            )
                        }
                        if (beatmaps.isEmpty()) {
                            item {
                                SpatialCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    containerColor = SlateSurface.copy(alpha = 0.85f),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text("No matching charts", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                                        Text("Try clearing your search or switching key mode.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ===== BOTTOM FLOATING osu!-STYLE FOOTER BAR =====
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, ObsidianBase.copy(alpha = 0.90f))
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpatialPillButton(
                        text = "Download",
                        icon = Icons.Rounded.CloudDownload,
                        onClick = onOpenDownloader,
                        containerColor = OsuPink,
                        contentColor = Color.White,
                        elevation = 6.dp,
                        testTag = "open_downloader_button",
                    )
                    SpatialPillButton(
                        text = ".osz / .osu",
                        icon = Icons.Rounded.FileUpload,
                        onClick = onImportOsz,
                        containerColor = SlateElevated.copy(alpha = 0.94f),
                        contentColor = OsuPink,
                        elevation = 4.dp,
                        testTag = "import_osz_button",
                    )
                    SpatialPillButton(
                        text = "Audio / Video",
                        icon = Icons.Rounded.AudioFile,
                        onClick = onImportAudio,
                        containerColor = SlateElevated.copy(alpha = 0.94f),
                        contentColor = MintGlow,
                        elevation = 4.dp,
                        testTag = "import_audio_button",
                    )
                    SpatialPillButton(
                        text = "Folder",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onOpenFolder,
                        containerColor = SlateElevated.copy(alpha = 0.94f),
                        contentColor = if (!settings.linkedFolderUri.isNullOrBlank()) MintGlow else TextPrimary,
                        elevation = 4.dp,
                        testTag = "open_folder_button",
                    )
                    SpatialPillButton(
                        text = "YouTube",
                        icon = Icons.Rounded.VideoLibrary,
                        onClick = onOpenYouTube,
                        containerColor = SlateElevated.copy(alpha = 0.94f),
                        contentColor = LavenderSoft,
                        elevation = 4.dp,
                        testTag = "youtube_button",
                    )
                    SpatialPillButton(
                        text = "Editor",
                        icon = Icons.Rounded.EditNote,
                        onClick = onOpenEditor,
                        containerColor = SlateElevated.copy(alpha = 0.94f),
                        contentColor = AmberGold,
                        elevation = 4.dp,
                        testTag = "editor_button",
                    )
                    SpatialPillButton(
                        text = if (settings.activeMods.isEmpty()) "Options & Mods" else "Mods (${settings.activeMods.joinToString(",") { it.code }})",
                        icon = Icons.Rounded.Tune,
                        onClick = onOpenSettings,
                        containerColor = if (settings.activeMods.isEmpty()) SlateElevated.copy(alpha = 0.94f) else PeriwinkleAccent.copy(alpha = 0.28f),
                        contentColor = if (settings.activeMods.isEmpty()) TextPrimary else MintGlow,
                        elevation = 4.dp,
                        testTag = "settings_button",
                    )
                }

                if (selectedBeatmap != null) {
                    Spacer(modifier = Modifier.width(12.dp))
                    // Iconic big glowing osu! PLAY pill anchored bottom-right
                    Box(
                        modifier = Modifier
                            .height(52.dp)
                            .shadow(18.dp, RoundedCornerShape(50), ambientColor = OsuPink.copy(alpha = 0.55f), spotColor = OsuPink.copy(alpha = 0.45f))
                            .clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(OsuPink, OsuPinkDeep)))
                            .clickable { onPlayBeatmap(selectedBeatmap) }
                            .padding(horizontal = 32.dp)
                            .testTag("play_selected_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                            Text(
                                text = "PLAY",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.6.sp,
                                ),
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OsuSelectedMapPanel(
    beatmap: Beatmap,
    highScore: HighScoreRecord?,
    onRemapAndPlay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Hero rounded card with map art, title, artist, stats
        SpatialCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = SlateSurface.copy(alpha = 0.88f),
            cornerRadius = 26.dp,
            elevation = 14.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp),
            ) {
                BeatmapArtwork(beatmap = beatmap, modifier = Modifier.fillMaxSize())
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    ObsidianBase.copy(alpha = 0.86f),
                                    ObsidianBase.copy(alpha = 0.42f),
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SoftBadge(
                            text = "${beatmap.keyCount}K",
                            containerColor = OsuPink,
                            contentColor = Color.White,
                        )
                        SoftBadge(
                            text = beatmap.version,
                            containerColor = SlateSurface.copy(alpha = 0.8f),
                            contentColor = TextPrimary,
                            mono = false,
                        )
                        if (beatmap.videoPath != null || beatmap.youtubeVideoId != null) {
                            SoftBadge(
                                text = if (beatmap.youtubeVideoId != null) "YT" else "BGA",
                                containerColor = LavenderSoft.copy(alpha = 0.30f),
                                contentColor = LavenderSoft,
                            )
                        }
                    }

                    Column {
                        Text(
                            text = beatmap.title,
                            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${beatmap.artist}  •  mapped by ${beatmap.creator}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Clean borderless stats strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SlateElevated.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StatChip("BPM", "${beatmap.bpm.toInt()}", MintGlow)
                StatChip("NPS", String.format(Locale.US, "%.1f", beatmap.nps), OsuPink)
                StatChip("OD", String.format(Locale.US, "%.1f", beatmap.overallDifficulty), AmberGold)
                StatChip("LEN", formatDuration(beatmap.durationMs), PeriwinkleAccent)
                StatChip("NOTES", "${beatmap.notes.size}", TextPrimary)
            }
        }

        // Practice key-mode converter strip (2K–8K)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(SlateSurface.copy(alpha = 0.80f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Convert:",
                style = MaterialTheme.typography.labelMedium,
                color = TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            for (k in 2..8) {
                val isNative = k == beatmap.keyCount
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isNative) OsuPink.copy(alpha = 0.25f) else SlateElevated.copy(alpha = 0.72f))
                        .clickable { onRemapAndPlay(k) }
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "${k}K",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isNative) OsuPink else TextSecondary,
                    )
                }
            }
        }

        // Personal Best Score Card (osu!mania local ranking panel)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(SlateSurface.copy(alpha = 0.84f))
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (highScore != null) {
                val g = runCatching { Grade.valueOf(highScore.grade) }.getOrDefault(Grade.C)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(g.color.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(g.label, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), color = g.color)
                    }
                    Column {
                        Text("PERSONAL BEST", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                        Text(
                            text = String.format(Locale.US, "%,d", highScore.score),
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = TextPrimary,
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = String.format(Locale.US, "%.2f%%", highScore.accuracy),
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MintGlow,
                    )
                    Text(
                        text = "${highScore.maxCombo}x combo",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
            } else {
                Text("No local score yet", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                SoftBadge(
                    text = "Tap PLAY to set a record",
                    containerColor = SlateElevated,
                    contentColor = TextTertiary,
                    mono = false,
                )
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextTertiary)
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
            color = accent,
        )
    }
}

/**
 * Iconic osu!lazer cascading horizontal song wedge card.
 * Selected cards pop smoothly left with rose-pink luminous wash & elevation.
 */
@Composable
private fun OsuCarouselCard(
    beatmap: Beatmap,
    selected: Boolean,
    highScore: HighScoreRecord?,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val startOffset by animateDpAsState(
        targetValue = if (selected) 0.dp else 28.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "carousel_offset",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.0f else 0.96f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow),
        label = "carousel_scale",
    )
    val bgBrush = if (selected) {
        Brush.horizontalGradient(
            colors = listOf(
                OsuPink.copy(alpha = 0.34f),
                SlateHigher.copy(alpha = 0.96f),
            )
        )
    } else {
        Brush.horizontalGradient(
            colors = listOf(
                SlateSurface.copy(alpha = 0.86f),
                SlateSurface.copy(alpha = 0.78f),
            )
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .offset(x = startOffset)
            .scale(scale)
            .height(78.dp)
            .shadow(
                elevation = if (selected) 16.dp else 4.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = if (selected) OsuPink.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.45f),
            )
            .clip(RoundedCornerShape(22.dp))
            .background(bgBrush)
            .clickable(onClick = onClick)
            .padding(end = 12.dp)
            .testTag("song_card_${beatmap.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left rounded artwork wedge
        BeatmapArtwork(
            beatmap = beatmap,
            modifier = Modifier
                .fillMaxHeight()
                .aspectRatio(1.18f)
                .clip(RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp)),
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = beatmap.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = if (selected) Color.White else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${beatmap.artist} • ${beatmap.version}",
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) TextPrimary.copy(alpha = 0.82f) else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SoftBadge(
                    text = "${beatmap.keyCount}K",
                    containerColor = if (selected) OsuPink else SlateElevated,
                    contentColor = if (selected) Color.White else MintGlow,
                )
                SoftBadge(
                    text = String.format(Locale.US, "%.1f NPS", beatmap.nps),
                    containerColor = SlateElevated.copy(alpha = 0.8f),
                    contentColor = TextSecondary,
                )
                if (beatmap.audioSourceType == AudioSourceType.YOUTUBE) {
                    Icon(Icons.Rounded.OndemandVideo, contentDescription = "YouTube", tint = LavenderSoft, modifier = Modifier.size(14.dp))
                }
            }
        }

        if (highScore != null) {
            val g = runCatching { Grade.valueOf(highScore.grade) }.getOrDefault(Grade.C)
            Text(
                text = g.label,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = g.color,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete chart",
                    tint = TextTertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Clean horizontal osu!-inspired empty state displayed on first launch since
 * default songs are removed. Guides users straight into importing charts/audio.
 */
@Composable
private fun EmptyLibraryStage(
    onImportOsz: () -> Unit,
    onImportAudio: () -> Unit,
    onOpenDownloader: () -> Unit,
    onOpenYouTube: () -> Unit,
    onOpenEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left welcome emblem
        Column(
            modifier = Modifier.weight(0.44f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(OsuPink, PeriwinkleAccent))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
            }
            Text(
                text = "Your library is ready",
                style = MaterialTheme.typography.displayMedium,
                color = TextPrimary,
            )
            Text(
                text = "Download ranked osu!mania charts directly, import .osz / .osu or Friday Night Funkin' .json files, auto-chart any song or video, or sync with YouTube.",
                style = MaterialTheme.typography.bodyLarge,
                color = TextSecondary,
            )
            SpatialPillButton(
                text = "Browse osu!mania Charts",
                icon = Icons.Rounded.CloudDownload,
                onClick = onOpenDownloader,
                containerColor = OsuPink,
                contentColor = Color.White,
                elevation = 8.dp,
                testTag = "empty_download_mania",
            )
        }

        // Right 2x2 tactile action cards
        Column(
            modifier = Modifier.weight(0.56f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ImportActionCard(
                    title = "Import .osz / .osu",
                    subtitle = "Native mania + auto-convert",
                    icon = Icons.Rounded.FileUpload,
                    accent = OsuPink,
                    onClick = onImportOsz,
                    modifier = Modifier.weight(1f),
                    testTag = "empty_import_osz",
                )
                ImportActionCard(
                    title = "Audio / Extract Video",
                    subtitle = "MP3, WAV, OGG, MP4, WebM",
                    icon = Icons.Rounded.AudioFile,
                    accent = MintGlow,
                    onClick = onImportAudio,
                    modifier = Modifier.weight(1f),
                    testTag = "empty_import_audio",
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ImportActionCard(
                    title = "YouTube Sync",
                    subtitle = "Play any link with live offset",
                    icon = Icons.Rounded.VideoLibrary,
                    accent = LavenderSoft,
                    onClick = onOpenYouTube,
                    modifier = Modifier.weight(1f),
                    testTag = "empty_youtube",
                )
                ImportActionCard(
                    title = "FNF / JSON Chart",
                    subtitle = "Load FNF or Cadence .json",
                    icon = Icons.Rounded.EditNote,
                    accent = AmberGold,
                    onClick = onOpenEditor,
                    modifier = Modifier.weight(1f),
                    testTag = "empty_editor",
                )
            }
        }
    }
}

@Composable
private fun ImportActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String,
) {
    Column(
        modifier = modifier
            .shadow(10.dp, RoundedCornerShape(24.dp), ambientColor = Color.Black.copy(alpha = 0.45f))
            .clip(RoundedCornerShape(24.dp))
            .background(SlateSurface.copy(alpha = 0.90f))
            .clickable(onClick = onClick)
            .padding(16.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary, maxLines = 1)
        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatDuration(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(sec / 60L, sec % 60L)
}

@Composable
fun BeatmapArtwork(
    beatmap: Beatmap,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bgFile = remember(beatmap.backgroundImagePath) {
        beatmap.backgroundImagePath?.let { File(it) }?.takeIf { it.exists() }
    }
    var embeddedCoverFile by remember(beatmap.audioPath, bgFile) { mutableStateOf<File?>(null) }

    LaunchedEffect(beatmap.audioPath, bgFile) {
        val path = beatmap.audioPath
        if (bgFile == null && !path.isNullOrBlank()) {
            embeddedCoverFile = EmbeddedCoverExtractor.getOrExtractCached(context, path)
        } else {
            embeddedCoverFile = null
        }
    }

    val ytThumb = beatmap.youtubeVideoId?.takeIf { it.isNotBlank() }?.let {
        com.example.youtube.YouTubeController.thumbnailUrl(it)
    }
    val resModel: Any = when {
        bgFile != null -> bgFile
        embeddedCoverFile != null -> embeddedCoverFile!!
        ytThumb != null -> ytThumb
        beatmap.coverResId != null -> beatmap.coverResId
        else -> R.drawable.img_hero_ambient_1798296196521
    }
    val previewPainter = if (LocalInspectionMode.current && beatmap.coverResId != null) {
        painterResource(beatmap.coverResId)
    } else null

    AsyncImage(
        model = resModel,
        contentDescription = "${beatmap.title} cover art",
        placeholder = previewPainter,
        error = previewPainter,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(SlateElevated),
    )
}
