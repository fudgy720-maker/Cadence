package com.example.ui

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.GameMod
import com.example.model.GameSettings
import com.example.model.JudgmentPreset
import com.example.model.NoteShape
import com.example.model.ScratchPosition
import com.example.ui.components.FilterPill
import com.example.ui.components.SpatialPillButton
import com.example.ui.theme.AmberGold
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MintGlow
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.OsuPink
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SlateHigher
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: GameSettings,
    onUpdate: (GameSettings) -> Unit,
    onPlayMetronomeTick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var calibrating by remember { mutableStateOf(false) }
    var beatPulse by remember { mutableStateOf(false) }
    var lastBeatMs by remember { mutableStateOf(0L) }
    val tapDeltas = remember { mutableStateListOf<Double>() }
    var keybindMode by remember { mutableIntStateOf(4) }
    var capturingSlot by remember { mutableIntStateOf(-1) }

    LaunchedEffect(calibrating) {
        if (!calibrating) return@LaunchedEffect
        tapDeltas.clear()
        while (calibrating) {
            lastBeatMs = SystemClock.elapsedRealtime()
            beatPulse = true
            onPlayMetronomeTick()
            delay(120)
            beatPulse = false
            delay(380)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SlateSurface,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 18.dp)
                .onKeyEvent { ev ->
                    if (capturingSlot >= 0 && ev.type == KeyEventType.KeyDown) {
                        val code = ev.nativeKeyEvent.keyCode
                        val currentList = settings.keybinds[keybindMode]?.toMutableList()
                            ?: GameSettings.defaultKeybinds()[keybindMode]!!.toMutableList()
                        if (capturingSlot in currentList.indices) {
                            currentList[capturingSlot] = code
                            onUpdate(settings.copy(keybinds = settings.keybinds + (keybindMode to currentList)))
                        }
                        capturingSlot = -1
                        true
                    } else false
                },
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Options & Mods", style = MaterialTheme.typography.headlineLarge, color = TextPrimary)
                    Text("Calibrate timing, playfield layout, skinning, and modifiers", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_settings_button")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close settings", tint = TextSecondary)
                }
            }

            // Gameplay Mods strip spanning full width
            SettingsGroup("Gameplay Mods") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (mod in GameMod.entries) {
                        val active = mod in settings.activeMods
                        FilterPill(
                            label = mod.label,
                            selected = active,
                            onClick = {
                                val next = settings.activeMods.toMutableSet()
                                if (active) next.remove(mod) else {
                                    if (mod == GameMod.DOUBLE_TIME) next.remove(GameMod.HALF_TIME)
                                    if (mod == GameMod.HALF_TIME) next.remove(GameMod.DOUBLE_TIME)
                                    next.add(mod)
                                }
                                onUpdate(settings.copy(activeMods = next))
                            },
                            accent = OsuPink,
                            testTag = "mod_${mod.code.lowercase()}",
                        )
                    }
                }
            }

            // Landscape 2-column grouped settings grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // LEFT COLUMN: Playfield & Skin + Visuals
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SettingsGroup("Playfield & Skin") {
                        LabeledSlider("Scroll Speed", "${settings.scrollSpeed}", settings.scrollSpeed.toFloat(), 10f..40f) {
                            onUpdate(settings.copy(scrollSpeed = it.roundToInt()))
                        }
                        LabeledSlider("Lane Cover", "${(settings.laneCoverPercent * 100).roundToInt()}%", settings.laneCoverPercent, 0f..0.45f) {
                            onUpdate(settings.copy(laneCoverPercent = it))
                        }
                        Text("Note Shape", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (shape in NoteShape.entries) {
                                FilterPill(shape.label, settings.noteShape == shape, { onUpdate(settings.copy(noteShape = shape)) }, accent = OsuPink)
                            }
                        }
                        Text("8K Scratch Lane", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (pos in ScratchPosition.entries) {
                                FilterPill(pos.label, settings.scratchPosition == pos, { onUpdate(settings.copy(scratchPosition = pos)) }, accent = OsuPink)
                            }
                        }
                        ToggleRow("Upscroll Mode", "Scroll bottom to top", settings.upscroll) { onUpdate(settings.copy(upscroll = it)) }
                        ToggleRow("Constant SV", "Override map speed changes", settings.constantSv) { onUpdate(settings.copy(constantSv = it)) }
                        ToggleRow("Fade-In / Hidden", "Mask notes near receptor", settings.fadeInHidden) { onUpdate(settings.copy(fadeInHidden = it)) }
                        ToggleRow("Hit Error Bar", "Show early/late timing bar", settings.showHitErrorBar) { onUpdate(settings.copy(showHitErrorBar = it)) }
                    }

                    SettingsGroup("Background Readability") {
                        LabeledSlider("Background Dim", "${(settings.backgroundDim * 100).roundToInt()}%", settings.backgroundDim, 0f..1f) {
                            onUpdate(settings.copy(backgroundDim = it))
                        }
                        ToggleRow("Background Blur", "Soft spatial depth blur", settings.backgroundBlur) { onUpdate(settings.copy(backgroundBlur = it)) }
                    }
                }

                // RIGHT COLUMN: Timing, Audio, Haptics & Keybinds
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SettingsGroup("Timing & Audio Offset") {
                        LabeledSlider("Global Offset", "${settings.audioOffsetMs} ms", settings.audioOffsetMs.toFloat(), -200f..200f) {
                            onUpdate(settings.copy(audioOffsetMs = it.roundToInt()))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SpatialPillButton(
                                text = if (calibrating) "Stop" else "Calibrate",
                                icon = Icons.Rounded.TouchApp,
                                onClick = { calibrating = !calibrating },
                                containerColor = if (calibrating) AmberGold else SlateHigher,
                                contentColor = if (calibrating) ObsidianBase else TextPrimary,
                            )
                            if (calibrating) {
                                SpatialPillButton(
                                    text = if (beatPulse) "TAP ●" else "Tap Beat",
                                    onClick = {
                                        if (lastBeatMs > 0L) {
                                            var delta = (SystemClock.elapsedRealtime() - lastBeatMs).toDouble()
                                            if (delta > 250.0) delta -= 500.0
                                            tapDeltas.add(delta)
                                            onUpdate(settings.copy(audioOffsetMs = tapDeltas.takeLast(8).average().roundToInt().coerceIn(-200, 200)))
                                        }
                                    },
                                    containerColor = if (beatPulse) OsuPink else SlateHigher,
                                    contentColor = Color.White,
                                    modifier = Modifier.weight(1f),
                                )
                            } else if (tapDeltas.isNotEmpty()) {
                                Text("Avg: ${tapDeltas.average().roundToInt()} ms", style = MaterialTheme.typography.labelSmall, color = MintGlow)
                            }
                        }

                        Text("Judgment Preset", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (preset in JudgmentPreset.entries) {
                                FilterPill(preset.label, settings.judgmentPreset == preset, { onUpdate(settings.copy(judgmentPreset = preset)) })
                            }
                        }

                        ToggleRow("Hitsounds", "Low-latency tap clicks", settings.hitsoundsEnabled) { onUpdate(settings.copy(hitsoundsEnabled = it)) }
                        if (settings.hitsoundsEnabled) {
                            LabeledSlider("Hitsound Volume", "${(settings.hitsoundVolume * 100).roundToInt()}%", settings.hitsoundVolume, 0.05f..1f) {
                                onUpdate(settings.copy(hitsoundVolume = it))
                            }
                        }
                        ToggleRow("Haptic Feedback", "Subtle tick on hits", settings.hapticsEnabled) { onUpdate(settings.copy(hapticsEnabled = it)) }
                    }

                    SettingsGroup("Hardware Keyboard (Optional)") {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (k in 2..8) {
                                FilterPill("${k}K", keybindMode == k, { keybindMode = k; capturingSlot = -1 })
                            }
                        }
                        val binds = settings.keybinds[keybindMode] ?: GameSettings.defaultKeybinds()[keybindMode].orEmpty()
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            binds.forEachIndexed { idx, keyCode ->
                                val isCap = capturingSlot == idx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (isCap) OsuPink else SlateHigher)
                                        .clickable { capturingSlot = idx }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                ) {
                                    Text(
                                        text = if (isCap) "Press…" else keyLabel(keyCode),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold),
                                        color = if (isCap) Color.White else TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(SlateElevated)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = OsuPink)
        content()
    }
}

@Composable
private fun LabeledSlider(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(valueLabel, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MintGlow)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = OsuPink, activeTrackColor = OsuPink, inactiveTrackColor = SlateHigher),
        )
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = OsuPink,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = SlateHigher,
            ),
        )
    }
}

private fun keyLabel(code: Int): String = when (code) {
    KeyEvent.KEYCODE_SPACE -> "SPACE"
    KeyEvent.KEYCODE_SEMICOLON -> ";"
    else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
}
