package com.example

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioEngine
import com.example.audio.VideoAudioExtractor
import com.example.autochart.AutoCharter
import com.example.data.AppDatabase
import com.example.data.LocalScoreRepository
import com.example.data.SettingsRepository
import com.example.model.AudioSourceType
import com.example.model.AutoChartDifficulty
import com.example.model.Beatmap
import com.example.model.GameResult
import com.example.model.GameSettings
import com.example.model.HighScoreRecord
import com.example.model.Note
import com.example.model.NoteShape
import com.example.model.Screen
import com.example.parser.FnfParser
import com.example.parser.OsuParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PendingAudioImport(
    val filePath: String,
    val displayName: String,
)

data class PendingChartAudio(
    val beatmap: Beatmap,
    val formatLabel: String,
)

data class AppUiState(
    val screen: Screen = Screen.SongSelect,
    val allBeatmaps: List<Beatmap> = emptyList(),
    val filteredBeatmaps: List<Beatmap> = emptyList(),
    val selectedBeatmap: Beatmap? = null,
    val activeBeatmap: Beatmap? = null,
    val searchQuery: String = "",
    val keyModeFilter: Int? = null,
    val highScores: Map<String, HighScoreRecord> = emptyMap(),
    val settings: GameSettings = GameSettings(),
    val isPreviewPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val loadingMessage: String = "",
    val statusBanner: String? = null,
    val showSettings: Boolean = false,
    val showYouTubeModal: Boolean = false,
    val showEditorModal: Boolean = false,
    val pendingAudioImport: PendingAudioImport? = null,
    val pairedYouTubeAudio: PendingAudioImport? = null,
    val pendingChartAudio: PendingChartAudio? = null,
    val gameplayInstanceId: Int = 0,
)

class GameViewModel(application: Application) : AndroidViewModel(application) {

    val audioEngine = AudioEngine()

    private val db = AppDatabase.getInstance(application)
    private val scoreRepo = LocalScoreRepository(db.highScoreDao(), db.savedChartDao())
    private val settingsRepo = SettingsRepository(application)

    private val _screen = MutableStateFlow<Screen>(Screen.SongSelect)
    private val _searchQuery = MutableStateFlow("")
    private val _keyModeFilter = MutableStateFlow<Int?>(null)
    private val _selectedId = MutableStateFlow<String?>(null)
    private val _activeBeatmap = MutableStateFlow<Beatmap?>(null)
    private val _isPreviewPlaying = MutableStateFlow(false)
    private val _isLoading = MutableStateFlow(false)
    private val _loadingMessage = MutableStateFlow("")
    private val _statusBanner = MutableStateFlow<String?>(null)
    private val _showSettings = MutableStateFlow(false)
    private val _showYouTubeModal = MutableStateFlow(false)
    private val _showEditorModal = MutableStateFlow(false)
    private val _pendingAudioImport = MutableStateFlow<PendingAudioImport?>(null)
    private val _pairedYouTubeAudio = MutableStateFlow<PendingAudioImport?>(null)
    private val _pendingChartAudio = MutableStateFlow<PendingChartAudio?>(null)
    private val _gameplayInstanceId = MutableStateFlow(0)

    val settingsFlow: StateFlow<GameSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, GameSettings())

    private val allMapsFlow = scoreRepo.customCharts

    val uiState: StateFlow<AppUiState> = combine(
        listOf(
            _screen,
            allMapsFlow,
            _selectedId,
            _activeBeatmap,
            _searchQuery,
            _keyModeFilter,
            scoreRepo.highScores,
            settingsFlow,
            _isPreviewPlaying,
            _isLoading,
            _loadingMessage,
            _statusBanner,
            _showSettings,
            _showYouTubeModal,
            _showEditorModal,
            _pendingAudioImport,
            _pairedYouTubeAudio,
            _gameplayInstanceId,
            _pendingChartAudio,
        )
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val screen = arr[0] as Screen
        @Suppress("UNCHECKED_CAST")
        val allMaps = arr[1] as List<Beatmap>
        val selectedId = arr[2] as String?
        val activeMap = arr[3] as Beatmap?
        val search = arr[4] as String
        val keyFilter = arr[5] as Int?
        @Suppress("UNCHECKED_CAST")
        val scores = arr[6] as Map<String, HighScoreRecord>
        val settings = arr[7] as GameSettings
        val preview = arr[8] as Boolean
        val loading = arr[9] as Boolean
        val loadingMsg = arr[10] as String
        val banner = arr[11] as String?
        val showSettings = arr[12] as Boolean
        val showYt = arr[13] as Boolean
        val showEditor = arr[14] as Boolean
        val pendingAudio = arr[15] as PendingAudioImport?
        val pairedYtAudio = arr[16] as PendingAudioImport?
        val gameInstance = arr[17] as Int
        val pendingChartAudio = arr[18] as PendingChartAudio?

        val q = search.trim().lowercase()
        val filtered = allMaps.filter { m ->
            val keyOk = keyFilter == null || m.keyCount == keyFilter
            val textOk = q.isEmpty() ||
                m.title.lowercase().contains(q) ||
                m.artist.lowercase().contains(q) ||
                m.version.lowercase().contains(q) ||
                m.creator.lowercase().contains(q)
            keyOk && textOk
        }
        val selected = allMaps.firstOrNull { it.id == selectedId } ?: filtered.firstOrNull() ?: allMaps.firstOrNull()

        AppUiState(
            screen = screen,
            allBeatmaps = allMaps,
            filteredBeatmaps = filtered,
            selectedBeatmap = selected,
            activeBeatmap = activeMap,
            searchQuery = search,
            keyModeFilter = keyFilter,
            highScores = scores,
            settings = settings,
            isPreviewPlaying = preview,
            isLoading = loading,
            loadingMessage = loadingMsg,
            statusBanner = banner,
            showSettings = showSettings,
            showYouTubeModal = showYt,
            showEditorModal = showEditor,
            pendingAudioImport = pendingAudio,
            pairedYouTubeAudio = pairedYtAudio,
            pendingChartAudio = pendingChartAudio,
            gameplayInstanceId = gameInstance,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppUiState())

    fun onSearchChange(q: String) { _searchQuery.value = q }
    fun onKeyFilterChange(k: Int?) { _keyModeFilter.value = k }
    fun clearBanner() { _statusBanner.value = null }

    fun setShowSettings(show: Boolean) { _showSettings.value = show }
    fun setShowYouTubeModal(show: Boolean) {
        _showYouTubeModal.value = show
        if (!show) _pairedYouTubeAudio.value = null
    }
    fun setShowEditorModal(show: Boolean) { _showEditorModal.value = show }
    fun dismissPendingAudio() { _pendingAudioImport.value = null }
    fun clearPairedYouTubeAudio() { _pairedYouTubeAudio.value = null }
    fun dismissPendingChartAudio() { _pendingChartAudio.value = null }

    fun switchToArrowNotes() {
        updateSettings(settingsFlow.value.copy(noteShape = NoteShape.ARROWS))
        _statusBanner.value = "Switched to Arrow notes (FNF style)."
    }

    fun updateSettings(newSettings: GameSettings) {
        viewModelScope.launch { settingsRepo.updateSettings(newSettings) }
    }

    fun updateAudioOffset(offsetMs: Int) {
        updateSettings(settingsFlow.value.copy(audioOffsetMs = offsetMs.coerceIn(-300, 300)))
    }

    fun playMetronomeTick() {
        audioEngine.playHitsound(settingsFlow.value.hitsoundVolume)
    }

    fun selectBeatmap(beatmap: Beatmap) {
        _selectedId.value = beatmap.id
        startPreview(beatmap)
    }

    private fun startPreview(beatmap: Beatmap) {
        if (_screen.value !is Screen.SongSelect) return
        if (beatmap.audioSourceType == AudioSourceType.YOUTUBE) {
            audioEngine.stop()
            _isPreviewPlaying.value = false
            return
        }
        viewModelScope.launch {
            val loaded = ensureAudioLoaded(beatmap)
            if (loaded && _screen.value is Screen.SongSelect && _selectedId.value == beatmap.id) {
                audioEngine.playFrom(
                    songMs = beatmap.previewTimeMs.toDouble().coerceAtMost((audioEngine.durationMs - 5000L).coerceAtLeast(0L).toDouble()),
                    rate = 1.0f,
                    previewLoop = true,
                    previewLengthMs = 15000.0,
                )
                _isPreviewPlaying.value = true
            }
        }
    }

    fun stopPreview() {
        audioEngine.stop()
        _isPreviewPlaying.value = false
    }

    fun playBeatmap(beatmap: Beatmap, recordingMode: Boolean = false, snapDivisor: Int = 4) {
        stopPreview()
        viewModelScope.launch {
            if (beatmap.audioSourceType != AudioSourceType.YOUTUBE) {
                _isLoading.value = true
                _loadingMessage.value = "Preparing audio engine…"
                val ok = ensureAudioLoaded(beatmap)
                _isLoading.value = false
                if (!ok) {
                    _statusBanner.value = "Audio file could not be decoded for this chart."
                    return@launch
                }
            }
            _activeBeatmap.value = beatmap
            _gameplayInstanceId.value++
            _showEditorModal.value = false
            _showYouTubeModal.value = false
            _screen.value = Screen.Gameplay(recordingMode = recordingMode, snapDivisor = snapDivisor)
        }
    }

    fun remapAndPlay(base: Beatmap, targetKeyCount: Int) {
        val remapped = AutoCharter.remapChartToKeyCount(base, targetKeyCount)
        playBeatmap(remapped)
    }

    fun restartGameplay() {
        val active = _activeBeatmap.value ?: return
        playBeatmap(active)
    }

    fun finishGameplay(result: GameResult) {
        stopPreview()
        viewModelScope.launch {
            val isNewBest = if (!result.failed && result.score > 0 && com.example.model.GameMod.AUTOPLAY !in result.mods) {
                scoreRepo.saveHighScoreIfBetter(
                    HighScoreRecord(
                        beatmapId = result.beatmapId,
                        score = result.score,
                        accuracy = result.accuracy,
                        maxCombo = result.maxCombo,
                        grade = result.grade.name,
                        modsCsv = result.mods.joinToString(",") { it.code },
                        timestamp = result.timestamp,
                    )
                )
            } else false
            _screen.value = Screen.Results(result.copy(isNewBest = isNewBest))
        }
    }

    fun finishRecording(recordedNotes: List<Note>) {
        val base = _activeBeatmap.value ?: return
        if (recordedNotes.isEmpty()) {
            _statusBanner.value = "No notes were recorded."
            _screen.value = Screen.SongSelect
            return
        }
        viewModelScope.launch {
            val saved = base.copy(
                id = "rec_${base.title.hashCode().toUInt()}_${System.currentTimeMillis()}",
                creator = "You",
                version = "${base.keyCount}K Recorded",
                notes = recordedNotes,
                isCustomChart = true,
            )
            scoreRepo.saveCustomChart(saved)
            _selectedId.value = saved.id
            _statusBanner.value = "Saved ${recordedNotes.size} recorded notes!"
            _screen.value = Screen.SongSelect
        }
    }

    fun backToSongSelect() {
        stopPreview()
        _screen.value = Screen.SongSelect
    }

    fun startRecordingOnSelected(keyCount: Int, snapDivisor: Int) {
        val base = uiState.value.selectedBeatmap ?: return
        val blank = AutoCharter.remapChartToKeyCount(base, keyCount).copy(
            id = "rec_session_${base.id}",
            keyCount = keyCount,
            version = "${keyCount}K Recording",
            notes = emptyList(),
        )
        playBeatmap(blank, recordingMode = true, snapDivisor = snapDivisor)
    }

    fun deleteCustomChart(beatmap: Beatmap) {
        viewModelScope.launch {
            scoreRepo.deleteCustomChart(beatmap.id)
            _statusBanner.value = "Deleted \"${beatmap.title}\"."
        }
    }

    fun handleOszOrOsuImport(uri: Uri) {
        viewModelScope.launch {
            val displayName = queryDisplayName(uri) ?: "imported.osz"
            if (displayName.lowercase().endsWith(".json")) {
                importJsonChart(uri)
                return@launch
            }
            _isLoading.value = true
            _loadingMessage.value = "Parsing beatmap archive…"
            try {
                val app = getApplication<Application>()
                val isOsu = displayName.lowercase().endsWith(".osu")
                var standaloneMissingAudio: Beatmap? = null
                val importedCount = withContext(Dispatchers.IO) {
                    if (isOsu) {
                        val raw = app.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                            ?: return@withContext 0
                        val map = OsuParser.parseOsuText(rawText = raw, sourceLabel = displayName)
                            ?: return@withContext 0
                        scoreRepo.saveCustomChart(map)
                        _selectedId.value = map.id
                        if (map.audioPath.isNullOrBlank()) {
                            standaloneMissingAudio = map
                        }
                        1
                    } else {
                        val extractDir = File(app.filesDir, "osz_${System.currentTimeMillis()}")
                        val stream = app.contentResolver.openInputStream(uri) ?: return@withContext 0
                        val result = stream.use { OsuParser.parseOsz(it, extractDir) }
                        for (map in result.beatmaps) {
                            scoreRepo.saveCustomChart(map)
                        }
                        result.beatmaps.firstOrNull()?.let { _selectedId.value = it.id }
                        result.beatmaps.size
                    }
                }
                if (standaloneMissingAudio != null) {
                    _pendingChartAudio.value = PendingChartAudio(standaloneMissingAudio!!, ".osu")
                }
                _statusBanner.value = if (importedCount > 0) {
                    "Imported $importedCount chart${if (importedCount > 1) "s" else ""} from $displayName"
                } else {
                    "No playable mania/convertible notes found in $displayName."
                }
            } catch (_: Exception) {
                _statusBanner.value = "Could not import beatmap file."
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun handleAudioImport(uri: Uri) {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val resolved = copyOrExtractAudio(uri, prefix = "track")
                if (resolved == null) {
                    _statusBanner.value = "Could not extract audio from this file. Try MP3, WAV, OGG, M4A, MP4, or WebM."
                    return@launch
                }
                _pendingAudioImport.value = PendingAudioImport(resolved.filePath, resolved.displayName)
                if (resolved.wasExtractedFromVideo) {
                    _statusBanner.value = resolved.toastSummary
                }
            } catch (_: Exception) {
                _statusBanner.value = "Failed to import audio or video file."
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun runAutoChart(pending: PendingAudioImport, keyCount: Int, diff: AutoChartDifficulty) {
        _pendingAudioImport.value = null
        viewModelScope.launch {
            _isLoading.value = true
            _loadingMessage.value = "Analyzing audio spectrum & generating ${keyCount}K ${diff.label}…"
            try {
                val decoded = audioEngine.loadLocalAudio(pending.filePath)
                if (decoded == null || decoded.samples.isEmpty()) {
                    _statusBanner.value = "Unsupported audio format. Try MP3, WAV, OGG, or M4A."
                    return@launch
                }
                val title = pending.displayName.substringBeforeLast('.')
                val generated = withContext(Dispatchers.Default) {
                    AutoCharter.generateFromPcm(
                        samples = decoded.samples,
                        sampleRate = decoded.sampleRate,
                        title = title,
                        artist = "Local Audio",
                        audioPath = pending.filePath,
                        keyCount = keyCount,
                        difficulty = diff,
                    )
                }
                scoreRepo.saveCustomChart(generated)
                _selectedId.value = generated.id
                _statusBanner.value = "Generated ${generated.notes.size} notes (${generated.bpm.toInt()} BPM)"
                playBeatmap(generated)
            } catch (_: Exception) {
                _statusBanner.value = "Auto-chart generation failed."
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun handlePairedYouTubeAudioImport(uri: Uri) {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val resolved = copyOrExtractAudio(uri, prefix = "yt")
                if (resolved == null) {
                    _statusBanner.value = "Could not extract audio from this file. Try MP3, WAV, OGG, M4A, MP4, or WebM."
                    return@launch
                }
                _pairedYouTubeAudio.value = PendingAudioImport(resolved.filePath, resolved.displayName)
                if (resolved.wasExtractedFromVideo) {
                    _statusBanner.value = resolved.toastSummary
                }
            } catch (_: Exception) {
                _statusBanner.value = "Could not load paired audio or video file."
            } finally {
                _isLoading.value = false
            }
        }
    }

    /** Rebuilds & persists a full-length YouTube chart as soon as player.getDuration() reports exact length. */
    fun syncYouTubeDuration(realDurationMs: Long): Beatmap? {
        val current = _activeBeatmap.value ?: return null
        if (current.audioSourceType != AudioSourceType.YOUTUBE || !current.audioPath.isNullOrBlank()) return null
        val diff = AutoChartDifficulty.entries.firstOrNull { current.version.contains(it.label, ignoreCase = true) }
            ?: AutoChartDifficulty.NORMAL
        val startOffset = current.timingPoints.firstOrNull()?.timeMs ?: 1500.0
        val rebuilt = AutoCharter.generateProceduralChart(
            id = current.id,
            title = current.title,
            artist = current.artist,
            bpm = current.bpm,
            durationMs = realDurationMs,
            keyCount = current.keyCount,
            difficulty = diff,
            sourceType = AudioSourceType.YOUTUBE,
            youtubeVideoId = current.youtubeVideoId,
            startOffsetMs = startOffset,
        )
        _activeBeatmap.value = rebuilt
        viewModelScope.launch { scoreRepo.saveCustomChart(rebuilt) }
        return rebuilt
    }

    fun launchYouTubeLevel(
        videoId: String,
        title: String,
        artist: String,
        keyCount: Int,
        bpm: Double,
        startOffsetMs: Double,
        diff: AutoChartDifficulty,
    ) {
        val paired = _pairedYouTubeAudio.value
        _pairedYouTubeAudio.value = null
        viewModelScope.launch {
            if (paired != null) {
                _isLoading.value = true
                _loadingMessage.value = "Running real spectral Auto-Chart over YouTube BGA…"
                try {
                    val decoded = audioEngine.loadLocalAudio(paired.filePath)
                    if (decoded == null || decoded.samples.isEmpty()) {
                        _statusBanner.value = "Could not decode paired audio. Try MP3, WAV, OGG, or M4A."
                        return@launch
                    }
                    val generated = withContext(Dispatchers.Default) {
                        AutoCharter.generateFromPcm(
                            samples = decoded.samples,
                            sampleRate = decoded.sampleRate,
                            title = title,
                            artist = artist,
                            audioPath = paired.filePath,
                            keyCount = keyCount,
                            difficulty = diff,
                        ).copy(
                            id = "yt_pcm_${videoId}_${keyCount}k_${diff.name.lowercase()}",
                            youtubeVideoId = videoId,
                            audioSourceType = AudioSourceType.YOUTUBE,
                        )
                    }
                    scoreRepo.saveCustomChart(generated)
                    _selectedId.value = generated.id
                    _statusBanner.value = "Auto-charted ${generated.notes.size} hits with YouTube BGA!"
                    playBeatmap(generated)
                } finally {
                    _isLoading.value = false
                }
            } else {
                // Start with full-song musical chart (automatically hot-resized to exact video length on load!)
                val map = AutoCharter.generateProceduralChart(
                    id = "yt_${videoId}_${keyCount}k_${diff.name.lowercase()}",
                    title = title,
                    artist = artist,
                    bpm = bpm,
                    durationMs = 210_000L,
                    keyCount = keyCount,
                    difficulty = diff,
                    sourceType = AudioSourceType.YOUTUBE,
                    youtubeVideoId = videoId,
                    startOffsetMs = startOffsetMs,
                )
                scoreRepo.saveCustomChart(map)
                _selectedId.value = map.id
                playBeatmap(map)
            }
        }
    }

    fun attachAudioToPendingChart(uri: Uri) {
        val pending = _pendingChartAudio.value ?: return
        _pendingChartAudio.value = null
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val resolved = copyOrExtractAudio(uri, prefix = "chart")
                if (resolved == null) {
                    _statusBanner.value = "Could not extract audio from this file."
                    return@launch
                }
                val updated = pending.beatmap.copy(
                    audioPath = resolved.filePath,
                    audioSourceType = AudioSourceType.LOCAL_FILE,
                )
                scoreRepo.saveCustomChart(updated)
                _selectedId.value = updated.id
                _statusBanner.value = if (resolved.wasExtractedFromVideo) {
                    "${resolved.toastSummary} Attached to \"${updated.title}\"!"
                } else {
                    "Attached audio to \"${updated.title}\"!"
                }
            } catch (_: Exception) {
                _statusBanner.value = "Could not attach audio file."
            } finally {
                _isLoading.value = false
            }
        }
    }

    private data class ResolvedAudio(
        val filePath: String,
        val displayName: String,
        val wasExtractedFromVideo: Boolean,
        val toastSummary: String,
    )

    private suspend fun copyOrExtractAudio(uri: Uri, prefix: String): ResolvedAudio? {
        val app = getApplication<Application>()
        val mime = app.contentResolver.getType(uri)
        val name = queryDisplayName(uri) ?: if (mime?.startsWith("video/") == true) "video.mp4" else "audio.mp3"
        val isVideo = VideoAudioExtractor.isVideoSource(name, mime)
        _loadingMessage.value = if (isVideo) {
            "Extracting audio track from video…"
        } else {
            "Copying audio track…"
        }
        val dir = File(app.filesDir, "audio_imports").apply { mkdirs() }
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val tempOrDest = File(dir, "${prefix}_${System.currentTimeMillis()}_$safeName")

        return withContext(Dispatchers.IO) {
            val copied = app.contentResolver.openInputStream(uri)?.use { input ->
                tempOrDest.outputStream().use { output -> input.copyTo(output) }
                true
            } ?: false
            if (!copied || !tempOrDest.exists() || tempOrDest.length() == 0L) {
                tempOrDest.delete()
                return@withContext null
            }

            if (isVideo) {
                val extracted = VideoAudioExtractor.extractToAudioFile(
                    sourceVideoFile = tempOrDest,
                    outputDir = dir,
                    baseName = name,
                )
                // Always remove the large temporary video copy after extraction
                tempOrDest.delete()
                if (extracted == null) return@withContext null
                val formatLabel = if (extracted.method == VideoAudioExtractor.ExtractionMethod.FAST_REMUX_M4A) "M4A" else "WAV"
                val sec = (extracted.durationMs / 1000L).coerceAtLeast(0L)
                val durStr = "%d:%02d".format(sec / 60L, sec % 60L)
                ResolvedAudio(
                    filePath = extracted.outputFile.absolutePath,
                    displayName = name.substringBeforeLast('.') + "." + extracted.outputFile.extension,
                    wasExtractedFromVideo = true,
                    toastSummary = "Extracted $durStr ($formatLabel) from $name.",
                )
            } else {
                ResolvedAudio(
                    filePath = tempOrDest.absolutePath,
                    displayName = name,
                    wasExtractedFromVideo = false,
                    toastSummary = "Loaded $name",
                )
            }
        }
    }

    fun importJsonChart(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val displayName = queryDisplayName(uri) ?: "chart.json"
            val text = withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            } ?: return@launch

            if (FnfParser.looksLikeFnfJson(text)) {
                val fnfMap = withContext(Dispatchers.Default) {
                    FnfParser.parseFnfJson(rawText = text, sourceLabel = displayName)
                }
                if (fnfMap != null) {
                    scoreRepo.saveCustomChart(fnfMap)
                    _selectedId.value = fnfMap.id
                    _showEditorModal.value = false
                    _pendingChartAudio.value = PendingChartAudio(fnfMap, "FNF")
                    _statusBanner.value = "Imported FNF chart \"${fnfMap.title}\" (${fnfMap.notes.size} notes)."
                } else {
                    _statusBanner.value = "Could not parse FNF chart \"$displayName\"."
                }
                return@launch
            }

            val parsed = OsuParser.importChartJson(text)
            if (parsed != null) {
                scoreRepo.saveCustomChart(parsed)
                _selectedId.value = parsed.id
                _showEditorModal.value = false
                if (parsed.audioPath.isNullOrBlank() && parsed.audioSourceType != AudioSourceType.YOUTUBE) {
                    _pendingChartAudio.value = PendingChartAudio(parsed, "JSON")
                }
                _statusBanner.value = "Imported JSON chart \"${parsed.title}\"."
            } else {
                _statusBanner.value = "Invalid FNF or Cadence JSON chart format."
            }
        }
    }

    fun exportSelectedChartJson(uri: Uri) {
        val map = uiState.value.selectedBeatmap ?: return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val json = OsuParser.exportChartJson(map)
            withContext(Dispatchers.IO) {
                app.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
            }
            _statusBanner.value = "Exported \"${map.title}\" JSON chart."
        }
    }

    private suspend fun ensureAudioLoaded(beatmap: Beatmap): Boolean {
        return when {
            !beatmap.audioPath.isNullOrBlank() -> {
                audioEngine.loadLocalAudio(beatmap.audioPath) != null
            }
            beatmap.audioSourceType == AudioSourceType.YOUTUBE -> true
            beatmap.audioSourceType == AudioSourceType.SYNTH_DEMO -> {
                audioEngine.loadDemoTrack(beatmap.demoTrackIndex ?: 0)
                true
            }
            else -> false
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        val cr = getApplication<Application>().contentResolver
        return cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    override fun onCleared() {
        super.onCleared()
        audioEngine.release()
    }
}
