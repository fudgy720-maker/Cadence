package com.example

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.GameEngine
import com.example.model.NoteShape
import com.example.model.Screen
import com.example.ui.AttachAudioDialog
import com.example.ui.AutoChartDialog
import com.example.ui.BeatmapDownloaderDialog
import com.example.ui.EditorDialog
import com.example.ui.FolderLibraryDialog
import com.example.ui.FolderPickTarget
import com.example.ui.GameplayScreen
import com.example.ui.ResultsScreen
import com.example.ui.SettingsSheet
import com.example.ui.SongSelectScreen
import com.example.ui.YouTubeDialog
import com.example.ui.theme.MintGlow
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.SlateHigher
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: GameViewModel by viewModels()
    @Volatile private var activeEngine: GameEngine? = null
    @Volatile private var activeTimeMsProvider: (() -> Double)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                // Zero-permission Android Storage Access Framework document pickers
                val oszPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let { viewModel.handleOszOrOsuImport(it) } }

                val audioPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let { viewModel.handleAudioImport(it) } }

                val pairedYtAudioPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let { viewModel.handlePairedYouTubeAudioImport(it) } }

                val jsonImportPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let { viewModel.importJsonChart(it) } }

                val jsonExportPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/json")
                ) { uri -> uri?.let { viewModel.exportSelectedChartJson(it) } }

                val attachChartAudioPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let { viewModel.attachAudioToPendingChart(it) } }

                val folderTreePicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri -> uri?.let { viewModel.onFolderPicked(it) } }

                // Auto-dismiss transient toast pills smoothly
                LaunchedEffect(state.statusBanner) {
                    if (state.statusBanner != null) {
                        delay(3200)
                        viewModel.clearBanner()
                    }
                }

                Box(modifier = Modifier.fillMaxSize().background(ObsidianBase)) {
                    when (val screen = state.screen) {
                        is Screen.SongSelect -> {
                            SongSelectScreen(
                                beatmaps = state.filteredBeatmaps,
                                selectedBeatmap = state.selectedBeatmap,
                                searchQuery = state.searchQuery,
                                keyModeFilter = state.keyModeFilter,
                                highScores = state.highScores,
                                settings = state.settings,
                                isPreviewPlaying = state.isPreviewPlaying,
                                onSearchChange = viewModel::onSearchChange,
                                onKeyFilterChange = viewModel::onKeyFilterChange,
                                onSelectBeatmap = viewModel::selectBeatmap,
                                onPlayBeatmap = { viewModel.playBeatmap(it) },
                                onRemapAndPlay = { map, k -> viewModel.remapAndPlay(map, k) },
                                onDeleteCustomChart = viewModel::deleteCustomChart,
                                onImportOsz = { oszPicker.launch(arrayOf("*/*")) },
                                onImportAudio = { audioPicker.launch(arrayOf("audio/*", "video/*")) },
                                onOpenFolder = { viewModel.openFolderModal(FolderPickTarget.AUTO_CHART) },
                                onOpenDownloader = viewModel::openDownloaderModal,
                                onOpenYouTube = { viewModel.setShowYouTubeModal(true) },
                                onOpenEditor = { viewModel.setShowEditorModal(true) },
                                onOpenSettings = { viewModel.setShowSettings(true) },
                            )
                        }

                        is Screen.Gameplay -> {
                            val active = state.activeBeatmap
                            if (active != null) {
                                key(state.gameplayInstanceId) {
                                    GameplayScreen(
                                        beatmap = active,
                                        settings = state.settings,
                                        audioEngine = viewModel.audioEngine,
                                        recordingMode = screen.recordingMode,
                                        snapDivisor = screen.snapDivisor,
                                        onEngineReady = { eng, timeProvider ->
                                            activeEngine = eng
                                            activeTimeMsProvider = timeProvider
                                        },
                                        onYouTubeDurationSynced = viewModel::syncYouTubeDuration,
                                        onOffsetAdjust = viewModel::updateAudioOffset,
                                        onFinish = viewModel::finishGameplay,
                                        onFinishRecording = viewModel::finishRecording,
                                        onRestart = viewModel::restartGameplay,
                                        onExit = viewModel::backToSongSelect,
                                    )
                                }
                            }
                        }

                        is Screen.Results -> {
                            ResultsScreen(
                                result = screen.result,
                                onRetry = viewModel::restartGameplay,
                                onBackToSongs = viewModel::backToSongSelect,
                            )
                        }
                    }

                    // Borderless Settings bottom sheet
                    if (state.showSettings) {
                        SettingsSheet(
                            settings = state.settings,
                            onUpdate = viewModel::updateSettings,
                            onPlayMetronomeTick = viewModel::playMetronomeTick,
                            onDismiss = { viewModel.setShowSettings(false) },
                        )
                    }

                    // Auto-Chart difficulty configurator dialog
                    val pendingAudio = state.pendingAudioImport
                    if (pendingAudio != null) {
                        AutoChartDialog(
                            fileName = pendingAudio.displayName,
                            onConfirm = { k, diff -> viewModel.runAutoChart(pendingAudio, k, diff) },
                            onDismiss = viewModel::dismissPendingAudio,
                        )
                    }

                    // YouTube Sync Loader modal
                    if (state.showYouTubeModal) {
                        YouTubeDialog(
                            pairedAudioName = state.pairedYouTubeAudio?.displayName,
                            hasLinkedFolder = !state.settings.linkedFolderUri.isNullOrBlank(),
                            onPickPairedAudio = { pairedYtAudioPicker.launch(arrayOf("audio/*", "video/*")) },
                            onPickPairedFromFolder = { viewModel.openFolderModal(FolderPickTarget.PAIR_YOUTUBE) },
                            onClearPairedAudio = viewModel::clearPairedYouTubeAudio,
                            onConfirm = viewModel::launchYouTubeLevel,
                            onDismiss = { viewModel.setShowYouTubeModal(false) },
                        )
                    }

                    // Live Chart Editor modal
                    if (state.showEditorModal) {
                        EditorDialog(
                            selectedBeatmap = state.selectedBeatmap,
                            onStartRecording = viewModel::startRecordingOnSelected,
                            onExportJson = {
                                val title = state.selectedBeatmap?.title?.replace(Regex("[^A-Za-z0-9_-]"), "_") ?: "cadence_chart"
                                jsonExportPicker.launch("${title}.json")
                            },
                            onImportJson = { jsonImportPicker.launch(arrayOf("application/json", "*/*")) },
                            onDismiss = { viewModel.setShowEditorModal(false) },
                        )
                    }

                    // Audio pairing modal for standalone .osu, FNF, and JSON charts
                    val pendingChartAudio = state.pendingChartAudio
                    if (pendingChartAudio != null) {
                        AttachAudioDialog(
                            chartTitle = pendingChartAudio.beatmap.title,
                            chartFormatLabel = pendingChartAudio.formatLabel,
                            hasLinkedFolder = !state.settings.linkedFolderUri.isNullOrBlank(),
                            onAttachAudio = { attachChartAudioPicker.launch(arrayOf("audio/*", "video/*")) },
                            onPickFromFolder = { viewModel.openFolderModal(FolderPickTarget.ATTACH_TO_CHART) },
                            onSwitchToArrows = viewModel::switchToArrowNotes,
                            isArrowsActive = state.settings.noteShape == NoteShape.ARROWS,
                            onSkip = viewModel::dismissPendingChartAudio,
                        )
                    }

                    // Linked local Music Folder browser modal (zero storage permissions via SAF)
                    if (state.folderState.visible) {
                        FolderLibraryDialog(
                            folderLabel = state.folderState.folderLabel,
                            items = state.folderState.items,
                            isScanning = state.folderState.isScanning,
                            targetMode = state.folderState.targetMode,
                            onPickFolder = { folderTreePicker.launch(null) },
                            onRefresh = viewModel::refreshLinkedFolder,
                            onUnlink = viewModel::unlinkFolder,
                            onSelectItem = viewModel::onFolderItemSelected,
                            onDismiss = viewModel::dismissFolderModal,
                        )
                    }

                    // Online osu!mania beatmap mirror downloader modal
                    if (state.downloaderState.visible) {
                        BeatmapDownloaderDialog(
                            state = state.downloaderState,
                            onQueryChange = viewModel::onDownloaderQueryChange,
                            onStatusFilterChange = viewModel::onDownloaderStatusChange,
                            onKeyFilterChange = viewModel::onDownloaderKeyChange,
                            onSearch = viewModel::searchBeatmapMirrors,
                            onDownload = viewModel::downloadBeatmapSet,
                            onDismiss = viewModel::dismissDownloaderModal,
                        )
                    }

                    // Loading overlay pill
                    AnimatedVisibility(
                        visible = state.isLoading,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ObsidianBase.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(SlateSurface)
                                    .padding(horizontal = 24.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = MintGlow,
                                    strokeWidth = 2.5.dp,
                                )
                                Text(
                                    text = state.loadingMessage.ifBlank { "Loading…" },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary,
                                )
                            }
                        }
                    }

                    // Soft floating status toast pill
                    AnimatedVisibility(
                        visible = state.statusBanner != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 56.dp, start = 24.dp, end = 24.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SlateHigher.copy(alpha = 0.96f))
                                .clickable { viewModel.clearBanner() }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = state.statusBanner.orEmpty(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MintGlow,
                            )
                        }
                    }
                }
            }
        }
    }

    // Optional hardware keyboard support for Android tablets / foldables / DeX with repeatCount == 0 anti-mash
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val engine = activeEngine
        if (engine != null && event.repeatCount == 0) {
            val binds = viewModel.settingsFlow.value.keybinds[engine.keyCount]
            val col = binds?.indexOf(event.keyCode) ?: -1
            if (col >= 0) {
                val songMs = activeTimeMsProvider?.invoke()
                    ?: viewModel.audioEngine.getCurrentTimeMs(viewModel.settingsFlow.value.audioOffsetMs)
                if (event.action == KeyEvent.ACTION_DOWN) {
                    engine.onLaneDown(col, songMs)
                    return true
                } else if (event.action == KeyEvent.ACTION_UP) {
                    engine.onLaneUp(col, songMs)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        super.onPause()
        viewModel.stopPreview()
    }
}
