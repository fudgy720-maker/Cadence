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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.network.MirrorBeatmapSet
import com.example.network.MirrorStatusFilter
import com.example.ui.components.FilterPill
import com.example.ui.components.SoftBadge
import com.example.ui.components.SpatialCard
import com.example.ui.components.SpatialPillButton
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CoralMiss
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LavenderSoft
import com.example.ui.theme.MintGlow
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.OsuPink
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateHigher
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.util.Locale

data class DownloaderUiState(
    val visible: Boolean = false,
    val query: String = "",
    val statusFilter: MirrorStatusFilter = MirrorStatusFilter.RANKED,
    val keyFilter: Int? = null,
    val isSearching: Boolean = false,
    val mirrorName: String = "",
    val errorMessage: String? = null,
    val results: List<MirrorBeatmapSet> = emptyList(),
    val downloadingProgress: Map<Long, Float> = emptyMap(),
    val installedSetIds: Set<Long> = emptySet(),
)

@Composable
fun BeatmapDownloaderDialog(
    state: DownloaderUiState,
    onQueryChange: (String) -> Unit,
    onStatusFilterChange: (MirrorStatusFilter) -> Unit,
    onKeyFilterChange: (Int?) -> Unit,
    onSearch: () -> Unit,
    onDownload: (MirrorBeatmapSet) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        SpatialCard(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 960.dp)
                .fillMaxHeight(0.9f),
            containerColor = SlateSurface,
            cornerRadius = 28.dp,
            elevation = 24.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header with Search Pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(OsuPink.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = OsuPink, modifier = Modifier.size(22.dp))
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("osu!mania Catalog", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                            if (state.mirrorName.isNotBlank()) {
                                SoftBadge(
                                    text = state.mirrorName,
                                    containerColor = SlateHigher,
                                    contentColor = MintGlow,
                                )
                            }
                        }
                        Text("Search & install full .osz charts directly", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }

                    // Search Bar
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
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
                                if (state.query.isEmpty()) {
                                    Text("Search song, artist, or mapper…", style = MaterialTheme.typography.bodyMedium, color = TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                BasicTextField(
                                    value = state.query,
                                    onValueChange = onQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                                    cursorBrush = SolidColor(OsuPink),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("downloader_search_input"),
                                )
                            }
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { onQueryChange("") }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear search",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    SpatialPillButton(
                        text = "Search",
                        onClick = onSearch,
                        containerColor = OsuPink,
                        contentColor = Color.White,
                        elevation = 0.dp,
                        testTag = "downloader_search_button",
                    )

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                // Filters row: Status + Key mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (st in MirrorStatusFilter.entries) {
                        FilterPill(
                            label = st.label,
                            selected = state.statusFilter == st,
                            onClick = { onStatusFilterChange(st) },
                            accent = OsuPink,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilterPill(
                        label = "All K",
                        selected = state.keyFilter == null,
                        onClick = { onKeyFilterChange(null) },
                        accent = MintGlow,
                    )
                    for (k in listOf(4, 5, 6, 7)) {
                        FilterPill(
                            label = "${k}K",
                            selected = state.keyFilter == k,
                            onClick = { onKeyFilterChange(if (state.keyFilter == k) null else k) },
                            accent = MintGlow,
                        )
                    }
                }

                // Main Grid / Status stage
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    when {
                        state.isSearching -> {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), color = OsuPink, strokeWidth = 2.5.dp)
                                Text("Searching osu!mania beatmaps…", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                            }
                        }
                        state.errorMessage != null -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(state.errorMessage, style = MaterialTheme.typography.bodyMedium, color = CoralMiss)
                                SpatialPillButton(
                                    text = "Retry",
                                    onClick = onSearch,
                                    containerColor = SlateHigher,
                                    contentColor = MintGlow,
                                )
                            }
                        }
                        state.results.isEmpty() -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("No osu!mania beatmaps found", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                Text("Try another keyword or switch status to All.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                        else -> {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(state.results, key = { it.id }) { set ->
                                    BeatmapMirrorCard(
                                        set = set,
                                        progress = state.downloadingProgress[set.id],
                                        installed = set.id in state.installedSetIds,
                                        onDownload = { onDownload(set) },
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

@Composable
private fun BeatmapMirrorCard(
    set: MirrorBeatmapSet,
    progress: Float?,
    installed: Boolean,
    onDownload: () -> Unit,
) {
    val isDownloading = progress != null
    val statusColor = when (set.status.lowercase()) {
        "ranked" -> MintGlow
        "loved" -> OsuPink
        "qualified" -> AmberGold
        else -> LavenderSoft
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(SlateElevated)
            .clickable(enabled = !isDownloading && !installed) { onDownload() },
    ) {
        // Cover banner background
        AsyncImage(
            model = set.coverUrl,
            contentDescription = set.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            ObsidianBase.copy(alpha = 0.88f),
                            ObsidianBase.copy(alpha = 0.68f),
                            ObsidianBase.copy(alpha = 0.86f),
                        )
                    )
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = set.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${set.artist} • by ${set.creator}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                SoftBadge(
                    text = set.status.replaceFirstChar { it.uppercase() },
                    containerColor = statusColor.copy(alpha = 0.22f),
                    contentColor = statusColor,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val keysText = set.keyCounts.joinToString("/") { "${it}K" }
                    SoftBadge(
                        text = keysText,
                        containerColor = SlateHigher.copy(alpha = 0.9f),
                        contentColor = TextPrimary,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(SlateHigher.copy(alpha = 0.88f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = AmberGold, modifier = Modifier.size(11.dp))
                        Text(
                            text = if (set.minStars == set.maxStars) {
                                String.format(Locale.US, "%.1f", set.maxStars)
                            } else {
                                String.format(Locale.US, "%.1f–%.1f", set.minStars, set.maxStars)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp),
                            color = AmberGold,
                        )
                    }
                    if (set.primaryLengthSeconds > 0) {
                        Text(
                            text = "${set.primaryLengthSeconds / 60}:${"%02d".format(set.primaryLengthSeconds % 60)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp),
                            color = TextSecondary,
                        )
                    }
                }

                when {
                    installed -> {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MintGlow.copy(alpha = 0.22f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MintGlow, modifier = Modifier.size(14.dp))
                            Text("Installed", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = MintGlow)
                        }
                    }
                    isDownloading -> {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(OsuPink.copy(alpha = 0.22f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = "${(progress * 100f).toInt()}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
                                color = OsuPink,
                            )
                        }
                    }
                    else -> {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(OsuPink)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = "Download beatmap", tint = Color.White, modifier = Modifier.size(14.dp))
                            Text("Get", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                        }
                    }
                }
            }
        }

        if (isDownloading) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                color = OsuPink,
                trackColor = SlateHigher.copy(alpha = 0.6f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.BottomCenter),
            )
        }
    }
}
