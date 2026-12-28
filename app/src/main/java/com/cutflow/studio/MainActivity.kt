package com.cutflow.studio

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.cutflow.studio.data.ProjectRepository
import com.cutflow.studio.media.MediaUtils
import com.cutflow.studio.model.*
import com.cutflow.studio.ui.screens.AiStudioScreen
import com.cutflow.studio.ui.screens.EditorScreen
import com.cutflow.studio.ui.screens.ExportScreen
import com.cutflow.studio.ui.screens.HomeScreen
import com.cutflow.studio.ui.theme.CutFlowTheme

private sealed class AppRoute {
    data object Home : AppRoute()
    data object Editor : AppRoute()
    data class AiStudio(val tab: Int = 0) : AppRoute()
    data object Export : AppRoute()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CutFlowTheme {
                CutFlowApp()
            }
        }
    }
}

@Composable
private fun CutFlowApp() {
    val context = LocalContext.current
    val repo = remember(context) { ProjectRepository(context) }

    var route by remember { mutableStateOf<AppRoute>(AppRoute.Home) }
    var projects by remember { mutableStateOf(repo.loadProjects()) }
    var settings by remember { mutableStateOf(repo.loadSettings()) }
    var activeProject by remember { mutableStateOf(ProjectData()) }
    var appendMode by remember { mutableStateOf(false) }

    val multiMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 15)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val newClips = uris.mapIndexed { idx, uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val isImg = MediaUtils.isImageUri(context, uri)
                val dur = MediaUtils.getMediaDurationMs(context, uri, isImg)
                val label = MediaUtils.getDisplayName(context, uri, "Clip ${idx + 1}").substringBeforeLast('.')
                VideoClip(
                    uriString = uri.toString(),
                    label = label,
                    isImage = isImg,
                    sourceDurationMs = dur,
                    trimStartMs = 0L,
                    trimEndMs = dur
                )
            }

            if (appendMode) {
                val updated = activeProject.copy(clips = activeProject.clips + newClips)
                activeProject = updated
                repo.saveProject(updated)
                projects = repo.loadProjects()
            } else {
                val created = ProjectData(
                    name = "Edit ${projects.size + 1}",
                    clips = newClips
                )
                activeProject = created
                repo.saveProject(created)
                projects = repo.loadProjects()
                route = AppRoute.Editor
            }
        }
    }

    fun updateActiveProject(updated: ProjectData) {
        activeProject = updated
        repo.saveProject(updated)
        projects = repo.loadProjects()
    }

    when (val r = route) {
        AppRoute.Home -> HomeScreen(
            projects = projects,
            settings = settings,
            onNewProjectPickMedia = {
                appendMode = false
                multiMediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            onStartDemoProject = {
                val demoClips = (0..2).map { i ->
                    val file = MediaUtils.createDemoSlide(context, i)
                    VideoClip(
                        uriString = Uri.fromFile(file).toString(),
                        label = "Scene 0${i + 1}",
                        isImage = true,
                        sourceDurationMs = 3500L,
                        trimStartMs = 0L,
                        trimEndMs = 3500L,
                        transitionAfter = when (i) {
                            0 -> TransitionType.ZOOM_IN
                            1 -> TransitionType.SLIDE_LEFT
                            else -> TransitionType.NONE
                        },
                        filter = if (i == 1) FilterPreset.BOLLYWOOD else FilterPreset.NORMAL,
                        effect = if (i == 2) EffectPreset.ZOOM_PULSE else EffectPreset.NONE
                    )
                }
                val demo = ProjectData(
                    name = "Demo Reel",
                    clips = demoClips,
                    textOverlays = listOf(
                        TextOverlay(text = "CutFlow Studio India", startMs = 0L, endMs = 3500L, colorHex = "#00E5CC")
                    )
                )
                updateActiveProject(demo)
                route = AppRoute.Editor
            },
            onOpenProject = { p ->
                activeProject = p
                route = AppRoute.Editor
            },
            onDeleteProject = { id ->
                repo.deleteProject(id)
                projects = repo.loadProjects()
            },
            onOpenAiTool = { tab ->
                route = AppRoute.AiStudio(tab)
            },
            onSaveSettings = { s ->
                repo.saveSettings(s)
                settings = s
            }
        )

        AppRoute.Editor -> EditorScreen(
            project = activeProject,
            settings = settings,
            onUpdateProject = ::updateActiveProject,
            onAddMoreMedia = {
                appendMode = true
                multiMediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            onOpenAiStudio = { tab -> route = AppRoute.AiStudio(tab) },
            onOpenExport = { route = AppRoute.Export },
            onBack = { route = AppRoute.Home }
        )

        is AppRoute.AiStudio -> AiStudioScreen(
            initialTab = r.tab,
            settings = settings,
            onClose = {
                route = if (activeProject.clips.isNotEmpty()) AppRoute.Editor else AppRoute.Home
            },
            onAddVideoClip = { res, label, durSec ->
                val clip = VideoClip(
                    uriString = res.uriString,
                    label = label,
                    isImage = false,
                    sourceDurationMs = durSec * 1000L,
                    trimStartMs = 0L,
                    trimEndMs = durSec * 1000L
                )
                updateActiveProject(activeProject.copy(clips = activeProject.clips + clip))
                route = AppRoute.Editor
            },
            onAddImageAsClip = { res, label ->
                val clip = VideoClip(
                    uriString = res.uriString,
                    label = label,
                    isImage = true,
                    sourceDurationMs = 4000L,
                    trimStartMs = 0L,
                    trimEndMs = 4000L
                )
                updateActiveProject(activeProject.copy(clips = activeProject.clips + clip))
                route = AppRoute.Editor
            },
            onAddImageAsSticker = { res, label ->
                val sticker = StickerOverlay(
                    imageUri = res.uriString,
                    label = label,
                    startMs = 0L,
                    endMs = activeProject.totalDurationMs.coerceAtLeast(4000L)
                )
                updateActiveProject(activeProject.copy(stickerOverlays = activeProject.stickerOverlays + sticker))
                route = AppRoute.Editor
            },
            onAddTextOverlay = { txt ->
                val overlay = TextOverlay(
                    text = txt,
                    startMs = 0L,
                    endMs = 4000L,
                    colorHex = "#00E5CC"
                )
                updateActiveProject(activeProject.copy(textOverlays = activeProject.textOverlays + overlay))
                route = AppRoute.Editor
            }
        )

        AppRoute.Export -> ExportScreen(
            project = activeProject,
            onChangeResolution = { res -> updateActiveProject(activeProject.copy(exportResolution = res)) },
            onBack = { route = AppRoute.Editor }
        )
    }
}
