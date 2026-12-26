package com.example.ui

import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.webkit.WebView
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.audio.AudioEngine
import com.example.engine.GameEngine
import com.example.engine.HudSnapshot
import com.example.model.AudioSourceType
import com.example.model.Beatmap
import com.example.model.GameResult
import com.example.model.GameSettings
import com.example.model.JudgmentType
import com.example.model.Note
import com.example.renderer.PlayfieldCanvas
import com.example.ui.components.SoftBadge
import com.example.ui.components.SpatialCard
import com.example.ui.components.SpatialPillButton
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CoralMiss
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MintGlow
import com.example.ui.theme.MonoScoreStyle
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.OsuPink
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateHigher
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.youtube.YouTubeController
import java.io.File
import java.util.Locale
import kotlin.math.abs

@Composable
fun GameplayScreen(
    beatmap: Beatmap,
    settings: GameSettings,
    audioEngine: AudioEngine,
    recordingMode: Boolean,
    snapDivisor: Int,
    onEngineReady: (GameEngine?, (() -> Double)?) -> Unit,
    onYouTubeDurationSynced: (Long) -> Beatmap?,
    onOffsetAdjust: (Int) -> Unit,
    onFinish: (GameResult) -> Unit,
    onFinishRecording: (List<Note>) -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit,
) {
    val view = LocalView.current
    val hasYouTubeVideo = !beatmap.youtubeVideoId.isNullOrBlank()
    val hasPairedLocalAudio = !beatmap.audioPath.isNullOrBlank() && File(beatmap.audioPath).exists()
    // YouTube drives the master clock only when there is NO paired local audio track
    val ytIsMasterClock = beatmap.audioSourceType == AudioSourceType.YOUTUBE && hasYouTubeVideo && !hasPairedLocalAudio
    val hasLocalVideo = !beatmap.videoPath.isNullOrBlank() && File(beatmap.videoPath).exists()

    val ytController = remember(beatmap.id) { YouTubeController() }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    var activeBeatmap by remember(beatmap.id) { mutableStateOf(beatmap) }
    var engine by remember(activeBeatmap.id, activeBeatmap.notes.size, settings.activeMods, settings.judgmentPreset, recordingMode, snapDivisor) {
        mutableStateOf(
            GameEngine(
                beatmap = activeBeatmap,
                settings = settings,
                recordingMode = recordingMode,
                snapDivisor = snapDivisor,
                onHitsound = { audioEngine.playHitsound(settings.hitsoundVolume) },
                onHaptic = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
            )
        )
    }

    var paused by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var ytErrorMsg by remember { mutableStateOf<String?>(null) }
    var syncedDurationBadge by remember { mutableStateOf<String?>(null) }
    var hud by remember { mutableStateOf(HudSnapshot()) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var latestOffsetMs by remember { mutableStateOf(settings.audioOffsetMs) }
    var currentSongMs by remember { mutableDoubleStateOf(0.0) }
    var finishedDispatched by remember { mutableStateOf(false) }
    var playbackArmed by remember(beatmap.id, recordingMode) { mutableStateOf(false) }

    LaunchedEffect(settings.audioOffsetMs) { latestOffsetMs = settings.audioOffsetMs }

    fun getMasterTimeMs(): Double = if (ytIsMasterClock) {
        ytController.getCurrentTimeMs(latestOffsetMs)
    } else {
        audioEngine.getCurrentTimeMs(latestOffsetMs)
    }

    DisposableEffect(engine) {
        onEngineReady(engine) { getMasterTimeMs() }
        onDispose {
            onEngineReady(null, null)
            engine.releaseAllInputs()
            audioEngine.stop()
            if (hasYouTubeVideo) ytController.release()
        }
    }

    LaunchedEffect(beatmap.id, recordingMode) {
        if (hasYouTubeVideo) {
            ytController.onStateChanged = { state ->
                if (ytIsMasterClock) {
                    buffering = state == YouTubeController.PlayerState.BUFFERING
                    if (state == YouTubeController.PlayerState.PLAYING) {
                        playbackArmed = true
                    }
                    if (state == YouTubeController.PlayerState.ENDED && playbackArmed && getMasterTimeMs() > 2500.0 && !finishedDispatched) {
                        finishedDispatched = true
                        if (recordingMode) onFinishRecording(engine.finalizeRecordedNotes())
                        else onFinish(engine.buildResult())
                    }
                }
            }
            ytController.onDurationLoaded = { realDurMs ->
                if (ytIsMasterClock && !recordingMode && realDurMs > 10_000L) {
                    val mins = realDurMs / 60_000L
                    val secs = (realDurMs / 1000L) % 60L
                    syncedDurationBadge = "Full song %d:%02d".format(mins, secs)
                    if (abs(realDurMs - activeBeatmap.durationMs) > 4000L) {
                        val rebuilt = onYouTubeDurationSynced(realDurMs)
                        if (rebuilt != null) {
                            activeBeatmap = rebuilt
                            engine = GameEngine(
                                beatmap = rebuilt,
                                settings = settings,
                                recordingMode = false,
                                snapDivisor = snapDivisor,
                                onHitsound = { audioEngine.playHitsound(settings.hitsoundVolume) },
                                onHaptic = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
                            )
                        }
                    }
                }
            }
            ytController.onError = { msg ->
                if (ytIsMasterClock) ytErrorMsg = msg
            }
        }
        if (!ytIsMasterClock) {
            audioEngine.playFrom(0.0, rate = settings.playbackRate)
            playbackArmed = true
        }
    }

    BackHandler {
        if (paused) {
            paused = false
            if (hasYouTubeVideo) ytController.play()
            if (!ytIsMasterClock) audioEngine.resume()
            videoViewRef?.start()
        } else {
            paused = true
            engine.releaseAllInputs()
            if (hasYouTubeVideo) ytController.pause()
            if (!ytIsMasterClock) audioEngine.pause()
            videoViewRef?.pause()
        }
    }

    LaunchedEffect(engine, paused, buffering, ytErrorMsg, playbackArmed) {
        while (!paused && !buffering && ytErrorMsg == null && !finishedDispatched) {
            withFrameNanos {
                if (!playbackArmed) {
                    currentSongMs = 0.0
                    frameTick++
                    return@withFrameNanos
                }
                val songMs = getMasterTimeMs()
                currentSongMs = songMs
                val visualMs = SystemClock.elapsedRealtimeNanos() / 1_000_000.0
                val snap = engine.update(songMs, visualMs)
                hud = snap
                frameTick++

                val canFinishNow = recordingMode || songMs >= 1500.0
                if (canFinishNow && (snap.finished || (snap.failed && !engine.isNoFail))) {
                    finishedDispatched = true
                    audioEngine.stop()
                    if (hasYouTubeVideo) ytController.pause()
                    videoViewRef?.pause()
                    if (recordingMode) onFinishRecording(engine.finalizeRecordedNotes())
                    else onFinish(engine.buildResult())
                }
            }
        }
    }

    val bgBlurMod = if (settings.backgroundBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(18.dp)
    } else Modifier

    Box(modifier = Modifier.fillMaxSize().background(ObsidianBase)) {
        // Layer 1: Full-bleed background media (YouTube muted when paired with local PCM audio!)
        when {
            hasYouTubeVideo -> AndroidView(
                factory = { ctx ->
                    WebView(ctx).also { wv ->
                        ytController.attachWebView(
                            webView = wv,
                            videoId = beatmap.youtubeVideoId.orEmpty(),
                            rate = settings.playbackRate,
                            muted = hasPairedLocalAudio,
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            hasLocalVideo -> AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(Uri.fromFile(File(beatmap.videoPath)))
                        setOnPreparedListener { mp -> mp.isLooping = false; mp.setVolume(0f, 0f); start() }
                        videoViewRef = this
                    }
                },
                modifier = Modifier.fillMaxSize().then(bgBlurMod),
            )
            else -> BeatmapArtwork(beatmap = beatmap, modifier = Modifier.fillMaxSize().then(bgBlurMod))
        }

        // Layer 2: Background Dim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBase.copy(alpha = settings.backgroundDim.coerceIn(0f, 1f)))
        )

        // Layer 3: Full-height unobstructed vertical mania playfield
        PlayfieldCanvas(
            engine = engine,
            settings = settings,
            songTimeMsProvider = { if (!playbackArmed || paused || buffering) currentSongMs else getMasterTimeMs() },
            frameTick = frameTick,
            modifier = Modifier.fillMaxSize(),
        )

        // Layer 4: Thin top song progress bar
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(3.dp)
                .background(Color(0x28FFFFFF))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(hud.progress.coerceIn(0f, 1f))
                    .background(OsuPink)
            )
        }

        // Layer 5: Landscape Flanking HUD — LEFT WING (HP, Combo, Acc, Offset)
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 14.dp, top = 16.dp, bottom = 16.dp)
                .fillMaxHeight()
                .width(124.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = beatmap.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 2f), 8f),
                    ),
                    color = TextPrimary,
                    maxLines = 1,
                )
                if (!recordingMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x45171B25))
                    ) {
                        val hpColor = when {
                            hud.health > 0.5f -> MintGlow
                            hud.health > 0.25f -> AmberGold
                            else -> CoralMiss
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(hud.health.coerceIn(0f, 1f))
                                .clip(RoundedCornerShape(50))
                                .background(hpColor)
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "avg %+.1fms", hud.rollingOffsetMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                } else {
                    SoftBadge(
                        text = "REC • ${hud.recordedCount} • 1/$snapDivisor",
                        containerColor = CoralMiss.copy(alpha = 0.28f),
                        contentColor = CoralMiss,
                    )
                }
            }

            if (!recordingMode) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = String.format(Locale.US, "%.2f%%", hud.accuracy),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 2f), 10f),
                        ),
                        color = MintGlow,
                    )
                    Text(
                        text = "${hud.combo}x",
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset(0f, 2f), 12f),
                        ),
                        color = TextPrimary,
                    )
                    Text("COMBO", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                }
            }

            if (syncedDurationBadge != null && !hasPairedLocalAudio) {
                SoftBadge(
                    text = syncedDurationBadge!!,
                    containerColor = MintGlow.copy(alpha = 0.20f),
                    contentColor = MintGlow,
                    mono = false,
                )
            }

            if (ytIsMasterClock && !paused) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SlateSurface.copy(alpha = 0.72f))
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { latestOffsetMs = (latestOffsetMs - 5).coerceIn(-300, 300); onOffsetAdjust(latestOffsetMs) }) {
                        Text("-5", style = MaterialTheme.typography.labelSmall, color = MintGlow)
                    }
                    Text("${latestOffsetMs}ms", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    IconButton(onClick = { latestOffsetMs = (latestOffsetMs + 5).coerceIn(-300, 300); onOffsetAdjust(latestOffsetMs) }) {
                        Text("+5", style = MaterialTheme.typography.labelSmall, color = MintGlow)
                    }
                }
            } else {
                SoftBadge(
                    text = "${beatmap.keyCount}K • ${settings.scrollSpeed}x",
                    containerColor = SlateSurface.copy(alpha = 0.56f),
                    contentColor = TextSecondary,
                )
            }
        }

        // Layer 6: Landscape Flanking HUD — RIGHT WING (Score, Live Judgment Stack, Pause)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(end = 14.dp, top = 14.dp, bottom = 16.dp)
                .fillMaxHeight()
                .width(124.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (recordingMode) {
                    SpatialPillButton(
                        text = "Save",
                        icon = Icons.Rounded.Check,
                        onClick = {
                            if (!finishedDispatched) {
                                finishedDispatched = true
                                audioEngine.stop()
                                if (hasYouTubeVideo) ytController.pause()
                                onFinishRecording(engine.finalizeRecordedNotes())
                            }
                        },
                        containerColor = MintGlow,
                        contentColor = ObsidianBase,
                        testTag = "save_recording_button",
                    )
                }
                IconButton(
                    onClick = {
                        paused = true
                        engine.releaseAllInputs()
                        if (hasYouTubeVideo) ytController.pause()
                        if (!ytIsMasterClock) audioEngine.pause()
                        videoViewRef?.pause()
                    },
                    modifier = Modifier.testTag("pause_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(SlateSurface.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Pause, contentDescription = "Pause", tint = TextPrimary)
                    }
                }
            }

            if (!recordingMode) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = String.format(Locale.US, "%07d", hud.score),
                        style = MonoScoreStyle.copy(
                            fontSize = 24.sp,
                            shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 2f), 10f),
                        ),
                        color = TextPrimary,
                    )
                    // Compact osu!-style live judgment breakdown column
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.End) {
                        LiveJudgeRow(JudgmentType.MAX, hud.counts.max)
                        LiveJudgeRow(JudgmentType.GREAT, hud.counts.great)
                        LiveJudgeRow(JudgmentType.GOOD, hud.counts.good)
                        LiveJudgeRow(JudgmentType.OK, hud.counts.ok)
                        LiveJudgeRow(JudgmentType.MEH, hud.counts.meh)
                        LiveJudgeRow(JudgmentType.MISS, hud.counts.miss)
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(1.dp))
            }

            if (settings.activeMods.isNotEmpty()) {
                SoftBadge(
                    text = settings.activeMods.joinToString(" ") { it.code },
                    containerColor = OsuPink.copy(alpha = 0.24f),
                    contentColor = OsuPink,
                )
            } else {
                Spacer(modifier = Modifier.height(1.dp))
            }
        }

        // Subtle center judgment pop (kept high so bottom receptor stays razor-sharp)
        if (!recordingMode) {
            val lastJ = hud.lastJudgment
            if (lastJ != null && (engine.getVisualNowMs() - lastJ.spawnedAtMs) < 380.0) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = if (settings.upscroll) 0.dp else 110.dp, top = if (settings.upscroll) 110.dp else 0.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = lastJ.judgment.label,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp,
                            shadow = Shadow(lastJ.judgment.color.copy(alpha = 0.6f), Offset(0f, 0f), 18f),
                        ),
                        color = lastJ.judgment.color,
                    )
                    if (lastJ.deltaMs != null && abs(lastJ.deltaMs) >= 1.0) {
                        Text(
                            text = String.format(Locale.US, "%s %+.0fms", if (lastJ.deltaMs < 0) "EARLY" else "LATE", lastJ.deltaMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }

        if (buffering && !paused && ytErrorMsg == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(SlateSurface.copy(alpha = 0.9f))
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = OsuPink, strokeWidth = 2.5.dp)
                    Text("Buffering stream…", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                }
            }
        }

        if (ytErrorMsg != null) {
            Box(
                modifier = Modifier.fillMaxSize().background(ObsidianBase.copy(alpha = 0.84f)),
                contentAlignment = Alignment.Center,
            ) {
                SpatialCard(
                    modifier = Modifier.width(440.dp),
                    containerColor = SlateSurface,
                    cornerRadius = 28.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text("Cannot Play Video", style = MaterialTheme.typography.headlineMedium, color = CoralMiss)
                        Text(ytErrorMsg.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        SpatialPillButton(
                            text = "Back to Select",
                            icon = Icons.Rounded.Close,
                            onClick = {
                                ytController.release()
                                onExit()
                            },
                            containerColor = OsuPink,
                            contentColor = Color.White,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // Frosted Wide Landscape Pause Overlay
        AnimatedVisibility(
            visible = paused,
            enter = fadeIn() + scaleIn(initialScale = 0.95f),
            exit = fadeOut() + scaleOut(targetScale = 0.95f),
        ) {
            Box(
                modifier = Modifier.fillMaxSize().background(ObsidianBase.copy(alpha = 0.74f)),
                contentAlignment = Alignment.Center,
            ) {
                SpatialCard(
                    modifier = Modifier.width(560.dp).shadow(24.dp, RoundedCornerShape(28.dp)),
                    containerColor = SlateSurface.copy(alpha = 0.96f),
                    cornerRadius = 28.dp,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(0.52f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Paused", style = MaterialTheme.typography.displayMedium, color = TextPrimary)
                            Text("${beatmap.title} • ${beatmap.version}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(SlateElevated)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("Audio Offset", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    IconButton(onClick = { latestOffsetMs = (latestOffsetMs - 20).coerceIn(-300, 300); onOffsetAdjust(latestOffsetMs) }) {
                                        Text("-20", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                    }
                                    IconButton(onClick = { latestOffsetMs = (latestOffsetMs - 5).coerceIn(-300, 300); onOffsetAdjust(latestOffsetMs) }) {
                                        Icon(Icons.Rounded.Remove, contentDescription = "-5ms", tint = MintGlow)
                                    }
                                    Text("${latestOffsetMs}ms", style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily), color = TextPrimary)
                                    IconButton(onClick = { latestOffsetMs = (latestOffsetMs + 5).coerceIn(-300, 300); onOffsetAdjust(latestOffsetMs) }) {
                                        Icon(Icons.Rounded.Add, contentDescription = "+5ms", tint = MintGlow)
                                    }
                                    IconButton(onClick = { latestOffsetMs = (latestOffsetMs + 20).coerceIn(-300, 300); onOffsetAdjust(latestOffsetMs) }) {
                                        Text("+20", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(0.48f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SpatialPillButton(
                                text = "Continue",
                                icon = Icons.Rounded.PlayArrow,
                                onClick = {
                                    paused = false
                                    if (hasYouTubeVideo) ytController.play()
                                    if (!ytIsMasterClock) audioEngine.resume()
                                    videoViewRef?.start()
                                },
                                containerColor = OsuPink,
                                contentColor = Color.White,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "resume_button",
                            )
                            SpatialPillButton(
                                text = "Retry",
                                icon = Icons.Rounded.Refresh,
                                onClick = {
                                    audioEngine.stop()
                                    if (hasYouTubeVideo) ytController.seekToMs(0.0)
                                    onRestart()
                                },
                                containerColor = SlateHigher,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "restart_button",
                            )
                            SpatialPillButton(
                                text = "Back to Select",
                                icon = Icons.Rounded.Close,
                                onClick = {
                                    audioEngine.stop()
                                    if (hasYouTubeVideo) ytController.pause()
                                    onExit()
                                },
                                containerColor = SlateHigher,
                                contentColor = CoralMiss,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "exit_button",
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveJudgeRow(type: JudgmentType, count: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = type.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = type.color.copy(alpha = 0.9f),
        )
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = TextPrimary,
        )
    }
}
