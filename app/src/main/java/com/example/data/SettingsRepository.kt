package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.GameMod
import com.example.model.GameSettings
import com.example.model.JudgmentPreset
import com.example.model.NoteShape
import com.example.model.ScratchPosition
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.cadenceDataStore: DataStore<Preferences> by preferencesDataStore(name = "cadence_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val SCROLL_SPEED = intPreferencesKey("scroll_speed")
        val UPSCROLL = booleanPreferencesKey("upscroll")
        val AUDIO_OFFSET_MS = intPreferencesKey("audio_offset_ms")
        val BG_DIM = floatPreferencesKey("bg_dim")
        val BG_BLUR = booleanPreferencesKey("bg_blur")
        val LANE_COVER = floatPreferencesKey("lane_cover")
        val FADE_IN_HIDDEN = booleanPreferencesKey("fade_in_hidden")
        val NOTE_SHAPE = stringPreferencesKey("note_shape")
        val SCRATCH_POS = stringPreferencesKey("scratch_pos")
        val CONSTANT_SV = booleanPreferencesKey("constant_sv")
        val JUDGMENT_PRESET = stringPreferencesKey("judgment_preset")
        val HITSOUNDS = booleanPreferencesKey("hitsounds_enabled")
        val HITSOUND_VOL = floatPreferencesKey("hitsound_vol")
        val HAPTICS = booleanPreferencesKey("haptics_enabled")
        val SHOW_ERROR_BAR = booleanPreferencesKey("show_error_bar")
        val SHOW_LANE_LABELS = booleanPreferencesKey("show_lane_labels")
        val ACTIVE_MODS = stringPreferencesKey("active_mods")
        val KEYBINDS_JSON = stringPreferencesKey("keybinds_json")
        val LINKED_FOLDER_URI = stringPreferencesKey("linked_folder_uri")
    }

    val settingsFlow: Flow<GameSettings> = context.cadenceDataStore.data.map { p ->
        val mods = p[Keys.ACTIVE_MODS]
            ?.split(',')
            ?.filter { it.isNotBlank() }
            ?.mapNotNull { name -> runCatching { GameMod.valueOf(name) }.getOrNull() }
            ?.toSet()
            ?: emptySet()
        GameSettings(
            scrollSpeed = (p[Keys.SCROLL_SPEED] ?: 22).coerceIn(10, 40),
            upscroll = p[Keys.UPSCROLL] ?: false,
            audioOffsetMs = (p[Keys.AUDIO_OFFSET_MS] ?: 0).coerceIn(-300, 300),
            backgroundDim = (p[Keys.BG_DIM] ?: 0.75f).coerceIn(0f, 1f),
            backgroundBlur = p[Keys.BG_BLUR] ?: true,
            laneCoverPercent = (p[Keys.LANE_COVER] ?: 0f).coerceIn(0f, 0.45f),
            fadeInHidden = p[Keys.FADE_IN_HIDDEN] ?: false,
            noteShape = p[Keys.NOTE_SHAPE]?.let { runCatching { NoteShape.valueOf(it) }.getOrNull() } ?: NoteShape.BARS,
            scratchPosition = p[Keys.SCRATCH_POS]?.let { runCatching { ScratchPosition.valueOf(it) }.getOrNull() } ?: ScratchPosition.LEFT,
            constantSv = p[Keys.CONSTANT_SV] ?: false,
            judgmentPreset = p[Keys.JUDGMENT_PRESET]?.let { runCatching { JudgmentPreset.valueOf(it) }.getOrNull() } ?: JudgmentPreset.MAP_OD,
            hitsoundsEnabled = p[Keys.HITSOUNDS] ?: true,
            hitsoundVolume = (p[Keys.HITSOUND_VOL] ?: 0.65f).coerceIn(0f, 1f),
            hapticsEnabled = p[Keys.HAPTICS] ?: true,
            showHitErrorBar = p[Keys.SHOW_ERROR_BAR] ?: true,
            showLaneLabels = p[Keys.SHOW_LANE_LABELS] ?: true,
            activeMods = mods,
            keybinds = decodeKeybinds(p[Keys.KEYBINDS_JSON]),
            linkedFolderUri = p[Keys.LINKED_FOLDER_URI]?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun updateSettings(settings: GameSettings) {
        context.cadenceDataStore.edit { p ->
            p[Keys.SCROLL_SPEED] = settings.scrollSpeed.coerceIn(10, 40)
            p[Keys.UPSCROLL] = settings.upscroll
            p[Keys.AUDIO_OFFSET_MS] = settings.audioOffsetMs.coerceIn(-300, 300)
            p[Keys.BG_DIM] = settings.backgroundDim.coerceIn(0f, 1f)
            p[Keys.BG_BLUR] = settings.backgroundBlur
            p[Keys.LANE_COVER] = settings.laneCoverPercent.coerceIn(0f, 0.45f)
            p[Keys.FADE_IN_HIDDEN] = settings.fadeInHidden
            p[Keys.NOTE_SHAPE] = settings.noteShape.name
            p[Keys.SCRATCH_POS] = settings.scratchPosition.name
            p[Keys.CONSTANT_SV] = settings.constantSv
            p[Keys.JUDGMENT_PRESET] = settings.judgmentPreset.name
            p[Keys.HITSOUNDS] = settings.hitsoundsEnabled
            p[Keys.HITSOUND_VOL] = settings.hitsoundVolume.coerceIn(0f, 1f)
            p[Keys.HAPTICS] = settings.hapticsEnabled
            p[Keys.SHOW_ERROR_BAR] = settings.showHitErrorBar
            p[Keys.SHOW_LANE_LABELS] = settings.showLaneLabels
            p[Keys.ACTIVE_MODS] = settings.activeMods.joinToString(",") { it.name }
            p[Keys.KEYBINDS_JSON] = encodeKeybinds(settings.keybinds)
            p[Keys.LINKED_FOLDER_URI] = settings.linkedFolderUri.orEmpty()
        }
    }

    private fun encodeKeybinds(map: Map<Int, List<Int>>): String {
        val obj = JSONObject()
        for ((k, list) in map) {
            obj.put(k.toString(), JSONArray(list))
        }
        return obj.toString()
    }

    private fun decodeKeybinds(json: String?): Map<Int, List<Int>> {
        val defaults = GameSettings.defaultKeybinds().toMutableMap()
        if (json.isNullOrBlank()) return defaults
        runCatching {
            val obj = JSONObject(json)
            for (k in 2..8) {
                val arr = obj.optJSONArray(k.toString()) ?: continue
                val list = ArrayList<Int>(arr.length())
                for (i in 0 until arr.length()) list.add(arr.getInt(i))
                if (list.size == k) defaults[k] = list
            }
        }
        return defaults
    }
}
