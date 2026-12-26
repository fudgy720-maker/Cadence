package com.example.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import com.example.engine.GameEngine
import com.example.engine.NoteState
import com.example.model.GameSettings
import com.example.model.NoteShape
import com.example.model.ScratchPosition
import com.example.ui.theme.LaneBlue
import com.example.ui.theme.LaneGold
import com.example.ui.theme.LaneScratch
import com.example.ui.theme.LaneWhite
import com.example.ui.theme.MintGlow
import com.example.ui.theme.OsuPink
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure canonical VSRG lane color & width calculator supporting 2K–8K
 * and configurable 8K Scratch/Special lane placement (Left, Right, Standard).
 */
object LaneLayout {

    data class LaneGeometry(
        val startX: Float,
        val width: Float,
        val color: Color,
        val isScratch: Boolean,
    )

    fun compute(
        totalWidth: Float,
        keyCount: Int,
        scratchPosition: ScratchPosition,
        density: Float = 1f,
    ): List<LaneGeometry> {
        // Reserve room for the slim 124dp landscape HUD wings while maximizing playfield width for 2K–8K
        val wingReserved = if (totalWidth > 580f * density) {
            2f * (124f + 18f) * density
        } else {
            totalWidth * 0.24f
        }
        val availableWidth = (totalWidth - wingReserved).coerceAtLeast(220f * density)
        val idealWidthPerKey = (availableWidth / keyCount).coerceIn(36f * density, 84f * density)
        val maxPlayfield = (idealWidthPerKey * keyCount).coerceAtMost(availableWidth)
        val leftPad = (totalWidth - maxPlayfield) * 0.5f

        val scratchIdx = when {
            keyCount != 8 -> -1
            scratchPosition == ScratchPosition.LEFT -> 0
            scratchPosition == ScratchPosition.RIGHT -> 7
            else -> -1
        }
        val weights = FloatArray(keyCount) { i -> if (i == scratchIdx) 1.32f else 1.0f }
        val totalWeight = weights.sum()

        var cursor = leftPad
        return List(keyCount) { i ->
            val w = maxPlayfield * (weights[i] / totalWeight)
            val geom = LaneGeometry(
                startX = cursor,
                width = w,
                color = laneColor(i, keyCount, scratchIdx),
                isScratch = i == scratchIdx,
            )
            cursor += w
            geom
        }
    }

    fun laneColor(col: Int, keyCount: Int, scratchIdx: Int): Color {
        if (col == scratchIdx) return LaneScratch
        return when (keyCount) {
            2 -> if (col == 0) LaneBlue else LaneGold
            3 -> when (col) {
                1 -> LaneGold
                else -> LaneWhite
            }
            4 -> when (col) {
                1, 2 -> LaneBlue
                else -> LaneWhite
            }
            5 -> when (col) {
                2 -> LaneGold
                1, 3 -> LaneBlue
                else -> LaneWhite
            }
            6 -> when (col) {
                1, 4 -> LaneBlue
                2, 3 -> LaneGold
                else -> LaneWhite
            }
            7 -> when (col) {
                3 -> LaneGold
                1, 5 -> LaneBlue
                else -> LaneWhite
            }
            8 -> {
                if (scratchIdx == 0) {
                    when (col) {
                        4 -> LaneGold
                        2, 6 -> LaneBlue
                        else -> LaneWhite
                    }
                } else if (scratchIdx == 7) {
                    when (col) {
                        3 -> LaneGold
                        1, 5 -> LaneBlue
                        else -> LaneWhite
                    }
                } else {
                    when (col) {
                        3, 4 -> LaneGold
                        1, 6 -> LaneBlue
                        else -> LaneWhite
                    }
                }
            }
            else -> LaneWhite
        }
    }
}

/**
 * High-performance borderless Compose Canvas renderer with:
 * - Multi-touch independent lane tracking (zero input latency chord support)
 * - Frame-rate independent scroll math using ScrollPositionTable O(log N) lookup
 * - Selectable note shapes: Bars, Circles, Arrows
 * - Glowing Long Notes, Receptor Press Flares, Hit Bursts
 * - Lane Cover curtains & Fade-In / Hidden soft gradient masks
 * - Optional real-time Hit Error Bar inside the playfield
 */
@Composable
fun PlayfieldCanvas(
    engine: GameEngine,
    settings: GameSettings,
    songTimeMsProvider: () -> Double,
    frameTick: Long,
    modifier: Modifier = Modifier,
) {
    val currentEngine by rememberUpdatedState(engine)
    val currentSettings by rememberUpdatedState(settings)
    val currentTimeProvider by rememberUpdatedState(songTimeMsProvider)

    // Map active touch pointer IDs to lanes for true simultaneous multi-touch chords & LN holds
    val pointerLaneMap = remember { HashMap<PointerId, Int>() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(engine.keyCount, settings.scratchPosition) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val lanes = LaneLayout.compute(
                            totalWidth = size.width.toFloat(),
                            keyCount = currentEngine.keyCount,
                            scratchPosition = currentSettings.scratchPosition,
                            density = density,
                        )
                        val tMs = currentTimeProvider()

                        // Track which lanes still have at least one active pointer
                        for (change in event.changes) {
                            val id = change.id
                            if (change.pressed) {
                                val laneIdx = lanes.indexOfFirst {
                                    change.position.x >= it.startX && change.position.x <= it.startX + it.width
                                }.let { found ->
                                    if (found >= 0) found
                                    else if (change.position.x < (lanes.firstOrNull()?.startX ?: 0f)) 0
                                    else lanes.lastIndex
                                }
                                val prevLane = pointerLaneMap[id]
                                if (prevLane == null) {
                                    pointerLaneMap[id] = laneIdx
                                    if (!pointerLaneMap.entries.any { it.key != id && it.value == laneIdx }) {
                                        currentEngine.onLaneDown(laneIdx, tMs)
                                    }
                                } else if (prevLane != laneIdx) {
                                    // Smoothly slide finger between adjacent lanes
                                    pointerLaneMap[id] = laneIdx
                                    if (!pointerLaneMap.values.contains(prevLane)) {
                                        currentEngine.onLaneUp(prevLane, tMs)
                                    }
                                    if (!pointerLaneMap.entries.any { it.key != id && it.value == laneIdx }) {
                                        currentEngine.onLaneDown(laneIdx, tMs)
                                    }
                                }
                            } else {
                                val prevLane = pointerLaneMap.remove(id)
                                if (prevLane != null && !pointerLaneMap.values.contains(prevLane)) {
                                    currentEngine.onLaneUp(prevLane, tMs)
                                }
                            }
                            change.consume()
                        }
                    }
                }
            }
    ) {
        // Read frameTick so Compose invalidates draw cleanly at vsync cadence
        val ignoredTick = frameTick
        if (ignoredTick < 0L) return@Canvas

        val songTimeMs = currentTimeProvider()
        val visualNowMs = currentEngine.getVisualNowMs()
        val width = size.width
        val height = size.height
        val lanes = LaneLayout.compute(
            totalWidth = width,
            keyCount = currentEngine.keyCount,
            scratchPosition = currentSettings.scratchPosition,
            density = density,
        )
        if (lanes.isEmpty()) return@Canvas

        val fieldLeft = lanes.first().startX
        val fieldWidth = lanes.last().startX + lanes.last().width - fieldLeft

        // Scroll speed (10..40) mapped directly to dp/ms-inspired px/ms independent of BPM
        val densityScale = density / 2.75f
        val pxPerMs = (currentSettings.scrollSpeed * 0.062f * densityScale.coerceAtLeast(0.8f)) / currentEngine.rate
        val upscroll = currentSettings.upscroll
        val receptorY = if (upscroll) height * 0.165f else height * 0.835f

        val scrollTable = currentEngine.beatmap.scrollTable
        val constantSv = currentSettings.constantSv
        val currentScrollPos = scrollTable.positionAt(songTimeMs, constantSv)

        // 1. Soft translucent borderless playfield lane well
        val wellPad = 6f * density
        drawRoundRect(
            color = Color(0xCC0D1017),
            topLeft = Offset(fieldLeft - wellPad, 0f),
            size = Size(fieldWidth + wellPad * 2f, height),
            cornerRadius = CornerRadius(12f * density, 12f * density),
        )

        // 2. Subtle alternating tonal lanes + press glow (zero crisp borders!)
        for ((i, lane) in lanes.withIndex()) {
            val baseTone = if (lane.isScratch) {
                Color(0x18FB7185)
            } else if (i % 2 == 0) {
                Color(0x0AFFFFFF)
            } else {
                Color(0x04FFFFFF)
            }
            drawRect(
                color = baseTone,
                topLeft = Offset(lane.startX, 0f),
                size = Size(lane.width, height),
            )

            // Soft receptor press column flare
            if (currentEngine.lanePressed[i]) {
                val flareBrush = if (upscroll) {
                    Brush.verticalGradient(
                        colors = listOf(lane.color.copy(alpha = 0.28f), lane.color.copy(alpha = 0.0f)),
                        startY = receptorY,
                        endY = receptorY + height * 0.36f,
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(lane.color.copy(alpha = 0.0f), lane.color.copy(alpha = 0.28f)),
                        startY = receptorY - height * 0.36f,
                        endY = receptorY,
                    )
                }
                drawRect(
                    brush = flareBrush,
                    topLeft = Offset(lane.startX + 2f, if (upscroll) receptorY else receptorY - height * 0.36f),
                    size = Size((lane.width - 4f).coerceAtLeast(1f), height * 0.36f),
                )
            }
        }

        // 3. Soft glowing judgment line (receptor baseline)
        val lineHeight = (height * 0.008f).coerceIn(6f, 12f)
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    OsuPink.copy(alpha = 0.28f),
                    MintGlow.copy(alpha = 0.30f),
                    OsuPink.copy(alpha = 0.28f),
                ),
                startX = fieldLeft,
                endX = fieldLeft + fieldWidth,
            ),
            topLeft = Offset(fieldLeft + 6f, receptorY - lineHeight * 1.4f),
            size = Size((fieldWidth - 12f).coerceAtLeast(1f), lineHeight * 2.8f),
            cornerRadius = CornerRadius(99f, 99f),
        )
        drawRoundRect(
            color = Color(0x90E2E8F0),
            topLeft = Offset(fieldLeft + 10f, receptorY - lineHeight * 0.32f),
            size = Size((fieldWidth - 20f).coerceAtLeast(1f), lineHeight * 0.64f),
            cornerRadius = CornerRadius(99f, 99f),
        )

        // 4. Soft pill receptor pads (density-scaled for crisp visibility up to 8K)
        for ((i, lane) in lanes.withIndex()) {
            val pressed = currentEngine.lanePressed[i]
            val padH = (lane.width * 0.46f).coerceIn(22f * density, 40f * density)
            val padW = lane.width * 0.88f
            val padX = lane.startX + (lane.width - padW) * 0.5f
            val padY = receptorY - padH * 0.5f
            val padRadius = if (currentSettings.noteShape == NoteShape.CIRCLES) padH else 8f * density
            val col = if (pressed) lane.color else Color(0x36FFFFFF)
            drawRoundRect(
                color = col.copy(alpha = if (pressed) 0.88f else 0.26f),
                topLeft = Offset(padX, padY),
                size = Size(padW, padH),
                cornerRadius = CornerRadius(padRadius, padRadius),
            )
            if (pressed) {
                val glowPad = 3f * density
                drawRoundRect(
                    color = lane.color.copy(alpha = 0.28f),
                    topLeft = Offset(padX - glowPad, padY - glowPad),
                    size = Size(padW + glowPad * 2f, padH + glowPad * 2f),
                    cornerRadius = CornerRadius(padRadius + glowPad, padRadius + glowPad),
                )
            }
        }

        // 5. Render visible notes using scroll table position y(t)
        val noteH = (lanes.first().width * 0.44f).coerceIn(20f * density, 38f * density)
        val lookBehindPx = height * 0.25f
        val lookAheadPx = height * 1.15f
        val fadeHidden = currentSettings.fadeInHidden

        for (rn in currentEngine.runtimeNotes) {
            if (rn.state == NoteState.COMPLETED) continue
            val lane = lanes[rn.displayColumn]
            val headScrollPos = scrollTable.positionAt(rn.note.timeMs, constantSv)
            val tailScrollPos = if (rn.note.isLongNote) {
                scrollTable.positionAt(rn.note.endTimeMs, constantSv)
            } else {
                headScrollPos
            }

            val headOffsetPx = ((headScrollPos - currentScrollPos) * pxPerMs).toFloat()
            val tailOffsetPx = ((tailScrollPos - currentScrollPos) * pxPerMs).toFloat()

            // Cull notes strictly outside viewport
            if (headOffsetPx < -lookBehindPx && tailOffsetPx < -lookBehindPx) continue
            if (headOffsetPx > lookAheadPx && tailOffsetPx > lookAheadPx) continue

            val headY = if (upscroll) receptorY + headOffsetPx else receptorY - headOffsetPx
            val clampedHeadY = if (rn.state == NoteState.HOLDING) receptorY else headY
            val tailY = if (upscroll) receptorY + tailOffsetPx else receptorY - tailOffsetPx

            // Soft Fade-in / Hidden alpha envelope
            var alpha = if (rn.state == NoteState.MISSED) 0.28f else 1.0f
            if (fadeHidden) {
                val distNorm = (abs(headY - receptorY) / (height * 0.65f)).coerceIn(0f, 1f)
                alpha *= when {
                    distNorm < 0.24f -> (distNorm / 0.24f).coerceIn(0.05f, 1f)
                    distNorm > 0.72f -> ((1f - distNorm) / 0.28f).coerceIn(0.05f, 1f)
                    else -> 1f
                }
            }

            val noteColor = lane.color.copy(alpha = alpha)

            // Draw Long Note glowing body first
            if (rn.note.isLongNote) {
                val bodyW = lane.width * 0.54f
                val bodyX = lane.startX + (lane.width - bodyW) * 0.5f
                val topY = min(clampedHeadY, tailY)
                val bodyH = abs(tailY - clampedHeadY).coerceAtLeast(3f * density)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            noteColor.copy(alpha = alpha * (if (rn.state == NoteState.HOLDING) 0.72f else 0.45f)),
                            noteColor.copy(alpha = alpha * (if (rn.state == NoteState.HOLDING) 0.92f else 0.68f)),
                        ),
                        startY = topY,
                        endY = topY + bodyH,
                    ),
                    topLeft = Offset(bodyX, topY),
                    size = Size(bodyW, bodyH),
                    cornerRadius = CornerRadius(bodyW * 0.5f, bodyW * 0.5f),
                )
                // Soft tail cap
                val capExtra = 2f * density
                drawRoundRect(
                    color = noteColor.copy(alpha = alpha * 0.95f),
                    topLeft = Offset(bodyX - capExtra, tailY - noteH * 0.29f),
                    size = Size(bodyW + capExtra * 2f, noteH * 0.58f),
                    cornerRadius = CornerRadius(99f * density, 99f * density),
                )
            }

            // Draw Note head in chosen shape (Bars / Circles / Arrows)
            if (rn.state != NoteState.HOLDING || !rn.note.isLongNote) {
                drawNoteHead(
                    shape = currentSettings.noteShape,
                    lane = lane,
                    centerY = clampedHeadY,
                    noteH = noteH,
                    color = noteColor,
                    colIndex = rn.displayColumn,
                    keyCount = currentEngine.keyCount,
                )
            } else {
                // Active LN hold flare at receptor
                val glowR = lane.width * 0.45f
                drawCircle(
                    color = lane.color.copy(alpha = 0.42f),
                    radius = glowR,
                    center = Offset(lane.startX + lane.width * 0.5f, receptorY),
                )
            }
        }

        // 6. Hit burst shockwave rings
        for (burst in currentEngine.recentBursts) {
            val age = ((visualNowMs - burst.spawnedAtMs) / 280.0).toFloat().coerceIn(0f, 1f)
            val lane = lanes.getOrNull(burst.column) ?: continue
            val cx = lane.startX + lane.width * 0.5f
            val r = lane.width * (0.28f + age * 0.58f)
            drawCircle(
                color = burst.color.copy(alpha = (1f - age) * 0.48f),
                radius = r,
                center = Offset(cx, receptorY),
            )
            // Soft sparkle dots
            for (k in 0 until 4) {
                val angle = (k * PI / 2.0 + age * 1.4).toFloat()
                val px = cx + cos(angle) * r * 1.15f
                val py = receptorY + sin(angle) * r * 1.15f
                drawCircle(
                    color = burst.color.copy(alpha = (1f - age) * 0.72f),
                    radius = (3f * density * (1f - age)).coerceAtLeast(1f * density),
                    center = Offset(px, py),
                )
            }
        }

        // 7. Lane Cover curtain (percentage from top for downscroll, bottom for upscroll)
        val coverPct = currentSettings.laneCoverPercent.coerceIn(0f, 0.45f)
        if (coverPct > 0.01f) {
            val coverH = height * coverPct
            if (upscroll) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0x000B0D12), Color(0xF00B0D12), Color(0xFF0B0D12)),
                        startY = height - coverH - 40f,
                        endY = height - coverH + 24f,
                    ),
                    topLeft = Offset(fieldLeft - 10f, height - coverH - 40f),
                    size = Size(fieldWidth + 20f, coverH + 40f),
                )
            } else {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF0B0D12), Color(0xF00B0D12), Color(0x000B0D12)),
                        startY = coverH - 24f,
                        endY = coverH + 48f,
                    ),
                    topLeft = Offset(fieldLeft - 10f, 0f),
                    size = Size(fieldWidth + 20f, coverH + 48f),
                )
            }
        }

        // 8. Real-time Hit Error Bar (borderless floating ticks + rolling offset needle)
        if (currentSettings.showHitErrorBar) {
            val barW = (fieldWidth * 0.72f).coerceIn(110f * density, 240f * density)
            val barX = fieldLeft + (fieldWidth - barW) * 0.5f
            val barY = if (upscroll) receptorY + 46f * density else receptorY - 46f * density
            val barH = 5f * density
            val maxRangeMs = currentEngine.hitWindows.missMs.coerceAtLeast(100.0)

            // Subtle pill backing track
            drawRoundRect(
                color = Color(0x55171B25),
                topLeft = Offset(barX, barY - barH * 0.5f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(99f * density, 99f * density),
            )
            // Center 0ms marker
            val midX = barX + barW * 0.5f
            drawLine(
                color = Color(0xB0F1F5F9),
                start = Offset(midX, barY - 6f * density),
                end = Offset(midX, barY + 6f * density),
                strokeWidth = 1.6f * density,
                cap = StrokeCap.Round,
            )

            // Recent 24 color-coded timing ticks
            val recent = currentEngine.hitErrors.takeLast(24)
            for ((idx, entry) in recent.withIndex()) {
                val frac = ((entry.deltaMs / maxRangeMs).coerceIn(-1.0, 1.0)).toFloat()
                val tx = midX + frac * (barW * 0.48f)
                val ageAlpha = ((idx + 1).toFloat() / max(1, recent.size)).coerceIn(0.25f, 1f)
                drawLine(
                    color = entry.judgment.color.copy(alpha = ageAlpha * 0.9f),
                    start = Offset(tx, barY - 4.5f * density),
                    end = Offset(tx, barY + 4.5f * density),
                    strokeWidth = 2f * density,
                    cap = StrokeCap.Round,
                )
            }

            // Rolling average offset caret
            if (recent.isNotEmpty()) {
                val avg = recent.sumOf { it.deltaMs } / recent.size
                val avgFrac = ((avg / maxRangeMs).coerceIn(-1.0, 1.0)).toFloat()
                val ax = midX + avgFrac * (barW * 0.48f)
                val tri = Path().apply {
                    moveTo(ax, barY - 5f * density)
                    lineTo(ax - 3.5f * density, barY - 10f * density)
                    lineTo(ax + 3.5f * density, barY - 10f * density)
                    close()
                }
                drawPath(tri, color = MintGlow)
            }
        }
    }
}

private fun DrawScope.drawNoteHead(
    shape: NoteShape,
    lane: LaneLayout.LaneGeometry,
    centerY: Float,
    noteH: Float,
    color: Color,
    colIndex: Int,
    keyCount: Int,
) {
    val cx = lane.startX + lane.width * 0.5f
    when (shape) {
        NoteShape.BARS -> {
            val w = lane.width * 0.88f
            val h = noteH
            drawRoundRect(
                color = color,
                topLeft = Offset(cx - w * 0.5f, centerY - h * 0.5f),
                size = Size(w, h),
                cornerRadius = CornerRadius(h * 0.36f, h * 0.36f),
            )
            // Soft top specular highlight pill
            drawRoundRect(
                color = Color.White.copy(alpha = color.alpha * 0.38f),
                topLeft = Offset(cx - w * 0.34f, centerY - h * 0.34f),
                size = Size(w * 0.68f, h * 0.24f),
                cornerRadius = CornerRadius(99f, 99f),
            )
        }
        NoteShape.CIRCLES -> {
            val r = min(lane.width * 0.44f, noteH * 0.72f)
            drawCircle(
                color = color,
                radius = r,
                center = Offset(cx, centerY),
            )
            drawCircle(
                color = Color.White.copy(alpha = color.alpha * 0.38f),
                radius = r * 0.42f,
                center = Offset(cx - r * 0.14f, centerY - r * 0.16f),
            )
        }
        NoteShape.ARROWS -> {
            val r = min(lane.width * 0.44f, noteH * 0.78f)
            val dir = when (colIndex % 4) {
                0 -> 0f // left
                1 -> 90f // down
                2 -> -90f // up
                else -> 180f // right
            }
            val path = Path().apply {
                when {
                    keyCount == 1 || dir == 90f -> {
                        // Down
                        moveTo(cx, centerY + r)
                        lineTo(cx - r, centerY - r * 0.6f)
                        lineTo(cx + r, centerY - r * 0.6f)
                    }
                    dir == -90f -> {
                        // Up
                        moveTo(cx, centerY - r)
                        lineTo(cx - r, centerY + r * 0.6f)
                        lineTo(cx + r, centerY + r * 0.6f)
                    }
                    dir == 0f -> {
                        // Left
                        moveTo(cx - r, centerY)
                        lineTo(cx + r * 0.6f, centerY - r)
                        lineTo(cx + r * 0.6f, centerY + r)
                    }
                    else -> {
                        // Right
                        moveTo(cx + r, centerY)
                        lineTo(cx - r * 0.6f, centerY - r)
                        lineTo(cx - r * 0.6f, centerY + r)
                    }
                }
                close()
            }
            drawPath(path, color = color)
        }
    }
}
