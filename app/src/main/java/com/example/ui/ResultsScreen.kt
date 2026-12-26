package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.GameResult
import com.example.model.HitErrorEntry
import com.example.model.JudgmentType
import com.example.ui.components.SoftBadge
import com.example.ui.components.SpatialCard
import com.example.ui.components.SpatialPillButton
import com.example.ui.theme.JetBrainsMonoFontFamily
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

@Composable
fun ResultsScreen(
    result: GameResult,
    onRetry: () -> Unit,
    onBackToSongs: () -> Unit,
) {
    BackHandler { onBackToSongs() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        ObsidianBase,
                        result.grade.color.copy(alpha = 0.08f),
                        ObsidianBase,
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        // Horizontal osu!-style two-column results stage
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // LEFT WING: Grade Orb + Score + Acc + Judgment Breakdown
            SpatialCard(
                modifier = Modifier.weight(0.50f).fillMaxHeight(),
                containerColor = SlateSurface.copy(alpha = 0.94f),
                cornerRadius = 28.dp,
                elevation = 16.dp,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(22.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (result.failed) "TRACK FAILED" else "SESSION COMPLETE",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = result.grade.color,
                        )
                        Text(
                            text = result.beatmapTitle,
                            style = MaterialTheme.typography.headlineLarge,
                            color = TextPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = "${result.beatmapArtist} • ${result.version}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            maxLines = 1,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(
                                            result.grade.color.copy(alpha = 0.34f),
                                            result.grade.color.copy(alpha = 0.08f),
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = result.grade.label,
                                style = MaterialTheme.typography.displayLarge.copy(fontSize = 46.sp, fontWeight = FontWeight.Bold),
                                color = result.grade.color,
                            )
                        }

                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (result.isNewBest) {
                                SoftBadge("NEW BEST", containerColor = OsuPink, contentColor = Color.White)
                            }
                            Text(
                                text = String.format(Locale.US, "%,d", result.score),
                                style = MaterialTheme.typography.displayMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = TextPrimary,
                            )
                            Text(
                                text = String.format(Locale.US, "%.2f%%  •  %dx combo  •  avg %+.1fms", result.accuracy, result.maxCombo, result.averageOffsetMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MintGlow,
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            JudgmentPill(JudgmentType.MAX, result.counts.max, Modifier.weight(1f))
                            JudgmentPill(JudgmentType.GREAT, result.counts.great, Modifier.weight(1f))
                            JudgmentPill(JudgmentType.GOOD, result.counts.good, Modifier.weight(1f))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            JudgmentPill(JudgmentType.OK, result.counts.ok, Modifier.weight(1f))
                            JudgmentPill(JudgmentType.MEH, result.counts.meh, Modifier.weight(1f))
                            JudgmentPill(JudgmentType.MISS, result.counts.miss, Modifier.weight(1f))
                        }
                    }
                }
            }

            // RIGHT WING: Hit Error Scatter Graph + Actions
            Column(
                modifier = Modifier.weight(0.50f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SpatialCard(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    containerColor = SlateSurface.copy(alpha = 0.90f),
                    cornerRadius = 28.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Hit Error Distribution", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                            Text("Early  •  Late", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                        }
                        HitErrorScatterGraph(
                            errors = result.hitErrors,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                        if (result.mods.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                result.mods.forEach { mod ->
                                    SoftBadge(mod.label, containerColor = SlateElevated, contentColor = OsuPink, mono = false)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SpatialPillButton(
                        text = "Song Select",
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        onClick = onBackToSongs,
                        containerColor = SlateHigher,
                        contentColor = TextPrimary,
                        modifier = Modifier.weight(1f),
                        testTag = "back_to_songs_button",
                    )
                    SpatialPillButton(
                        text = "Play Again",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRetry,
                        containerColor = OsuPink,
                        contentColor = Color.White,
                        modifier = Modifier.weight(1f),
                        testTag = "retry_button",
                    )
                }
            }
        }
    }
}

@Composable
private fun JudgmentPill(type: JudgmentType, count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(type.color.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(type.label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = type.color)
        Text("$count", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = TextPrimary)
    }
}

@Composable
private fun HitErrorScatterGraph(errors: List<HitErrorEntry>, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(SlateElevated.copy(alpha = 0.72f))
    ) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f

        drawRoundRect(
            color = Color(0x34E2E8F0),
            topLeft = Offset(18f, midY - 1.5f),
            size = Size((w - 36f).coerceAtLeast(1f), 3f),
            cornerRadius = CornerRadius(99f, 99f),
        )

        if (errors.isEmpty()) return@Canvas

        val minT = errors.minOf { it.noteTimeMs }
        val maxT = errors.maxOf { it.noteTimeMs }.coerceAtLeast(minT + 1.0)
        val spanT = maxT - minT
        val maxAbsDelta = 180.0

        for (e in errors) {
            val x = 24f + (((e.noteTimeMs - minT) / spanT).toFloat() * (w - 48f))
            val normY = (e.deltaMs / maxAbsDelta).coerceIn(-1.0, 1.0).toFloat()
            val y = midY + normY * (h * 0.42f)
            drawCircle(color = e.judgment.color.copy(alpha = 0.28f), radius = 10f, center = Offset(x, y))
            drawCircle(color = e.judgment.color.copy(alpha = 0.92f), radius = 4.5f, center = Offset(x, y))
        }
    }
}
