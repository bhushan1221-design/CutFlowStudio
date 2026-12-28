package com.cutflow.studio.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.cutflow.studio.ai.GeminiApiClient
import com.cutflow.studio.media.MediaUtils
import com.cutflow.studio.model.*
import com.cutflow.studio.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class EditorTool(val label: String, val icon: ImageVector) {
    EDIT("Edit", Icons.Rounded.ContentCut),
    AUDIO("Audio", Icons.Outlined.MusicNote),
    TEXT("Text", Icons.Outlined.TextFields),
    TRANSITIONS("Transition", Icons.AutoMirrored.Rounded.CompareArrows),
    EFFECTS("Effects", Icons.Outlined.AutoFixHigh),
    FILTERS("Filters", Icons.Outlined.FilterVintage),
    CUTOUT("Cutout", Icons.Outlined.PersonRemove),
    RATIO("Ratio", Icons.Outlined.AspectRatio),
    AI("AI Studio", Icons.Rounded.AutoAwesome)
}

@Composable
fun EditorScreen(
    project: ProjectData,
    settings: AiSettings,
    onUpdateProject: (ProjectData) -> Unit,
    onAddMoreMedia: () -> Unit,
    onOpenAiStudio: (Int) -> Unit,
    onOpenExport: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val apiClient = remember(context) { GeminiApiClient(context) }

    var selectedClipId by remember(project.clips.size) { mutableStateOf(project.clips.firstOrNull()?.id) }
    var activeTool by remember { mutableStateOf<EditorTool?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var isMuted by remember { mutableStateOf(false) }
    var showResMenu by remember { mutableStateOf(false) }
    var showAddTextDialog by remember { mutableStateOf(false) }

    // Undo / Redo stacks
    val undoStack = remember { mutableStateListOf<ProjectData>() }
    val redoStack = remember { mutableStateListOf<ProjectData>() }

    fun mutateProject(updated: ProjectData) {
        undoStack.add(project)
        if (undoStack.size > 20) undoStack.removeAt(0)
        redoStack.clear()
        onUpdateProject(updated)
    }

    fun mutateSelectedClip(transform: (VideoClip) -> VideoClip) {
        val targetId = selectedClipId ?: project.clips.firstOrNull()?.id ?: return
        mutateProject(project.copy(clips = project.clips.map { if (it.id == targetId) transform(it) else it }))
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val name = MediaUtils.getDisplayName(context, uri, "Music")
            val dur = MediaUtils.getMediaDurationMs(context, uri, false)
            mutateProject(
                project.copy(
                    audioTracks = project.audioTracks + AudioTrack(
                        uriString = uri.toString(),
                        name = name,
                        durationMs = dur
                    )
                )
            )
        }
    }

    var cutoutLoading by remember { mutableStateOf(false) }
    var cutoutStatus by remember { mutableStateOf<String?>(null) }

    // Active clip from playhead
    val activeInfo = remember(project.clips, playheadMs) {
        var cursor = 0L
        var found: VideoClip? = project.clips.firstOrNull()
        var local = 0L
        for (c in project.clips) {
            val d = c.effectiveDurationMs
            if (playheadMs >= cursor && playheadMs < cursor + d) {
                found = c
                local = playheadMs - cursor
                break
            }
            cursor += d
        }
        found to local
    }
    val activeClip = activeInfo.first
    val activeLocalMs = activeInfo.second
    val selectedClip = project.clips.find { it.id == selectedClipId } ?: activeClip

    // Timeline scroll state synced to fixed center playhead
    val dpPerSec = 58.dp
    val pxPerSec = with(density) { dpPerSec.toPx() }
    val scrollState = rememberScrollState()
    var timelineWidthPx by remember { mutableIntStateOf(1080) }

    // Sync playhead -> scroll while playing
    LaunchedEffect(isPlaying, project.totalDurationMs) {
        val tickMs = 40L
        while (isPlaying) {
            delay(tickMs)
            val next = playheadMs + tickMs
            if (next >= project.totalDurationMs) {
                playheadMs = 0L
                isPlaying = false
                scrollState.scrollTo(0)
            } else {
                playheadMs = next
                val targetScroll = ((next / 1000f) * pxPerSec).toInt()
                scrollState.scrollTo(targetScroll)
            }
        }
    }

    // Sync user drag scroll -> playhead
    LaunchedEffect(scrollState.value, isPlaying, pxPerSec) {
        if (!isPlaying && pxPerSec > 0f) {
            val newMs = ((scrollState.value / pxPerSec) * 1000f).toLong()
                .coerceIn(0L, project.totalDurationMs)
            if (kotlin.math.abs(newMs - playheadMs) > 20L) {
                playheadMs = newMs
            }
        }
    }

    // ExoPlayer for video preview
    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_OFF }
    }
    DisposableEffect(Unit) { onDispose { exoPlayer.release() } }

    LaunchedEffect(activeClip?.id, activeClip?.uriString, activeClip?.isImage) {
        val clip = activeClip ?: return@LaunchedEffect
        if (!clip.isImage) {
            val item = MediaItem.Builder()
                .setUri(Uri.parse(clip.uriString))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
                        .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 300L))
                        .build()
                )
                .build()
            exoPlayer.setMediaItem(item)
            exoPlayer.prepare()
            exoPlayer.playbackParameters = PlaybackParameters(clip.speed.coerceIn(0.25f, 4f))
            exoPlayer.volume = if (isMuted) 0f else clip.volume.coerceIn(0f, 1f)
            exoPlayer.playWhenReady = isPlaying
        } else {
            exoPlayer.pause()
        }
    }

    LaunchedEffect(isPlaying, isMuted, activeClip?.volume, activeClip?.speed) {
        val clip = activeClip ?: return@LaunchedEffect
        if (!clip.isImage) {
            exoPlayer.volume = if (isMuted) 0f else clip.volume.coerceIn(0f, 1f)
            exoPlayer.playbackParameters = PlaybackParameters(clip.speed.coerceIn(0.25f, 4f))
            exoPlayer.playWhenReady = isPlaying
        }
    }

    // Chroma key live preview
    var chromaPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(
        activeClip?.id,
        activeClip?.cutout?.mode,
        activeClip?.cutout?.keyColorHex,
        activeClip?.cutout?.similarity
    ) {
        val clip = activeClip
        if (clip != null && clip.cutout.mode == CutoutMode.CHROMA_KEY) {
            val bmp = withContext(Dispatchers.IO) {
                val raw = MediaUtils.extractFrameBitmap(context, Uri.parse(clip.uriString), clip.trimStartMs + activeLocalMs, clip.isImage)
                if (raw != null) {
                    val scaled = Bitmap.createScaledBitmap(raw, (raw.width / 2).coerceAtLeast(240), (raw.height / 2).coerceAtLeast(240), true)
                    val keyInt = runCatching { android.graphics.Color.parseColor(clip.cutout.keyColorHex) }.getOrDefault(android.graphics.Color.GREEN)
                    MediaUtils.applyChromaKey(scaled, keyInt, clip.cutout.similarity, clip.cutout.smoothness)
                } else null
            }
            chromaPreviewBitmap = bmp
        } else {
            chromaPreviewBitmap = null
        }
    }

    // Real-time transition & effect math
    val transitionProgress = remember(activeClip, activeLocalMs) {
        val clip = activeClip ?: return@remember 0f
        val td = clip.transitionDurationMs.coerceAtLeast(200L)
        if (clip.transitionAfter != TransitionType.NONE && activeLocalMs > clip.effectiveDurationMs - td) {
            ((activeLocalMs - (clip.effectiveDurationMs - td)).toFloat() / td).coerceIn(0f, 1f)
        } else 0f
    }

    val tSec = playheadMs / 1000f
    val fx = activeClip?.effect ?: EffectPreset.NONE
    val fxPower = activeClip?.effectIntensity ?: 0.7f
    val pulseZoom = if (fx == EffectPreset.ZOOM_PULSE) 1f + 0.1f * fxPower * (0.5f + 0.5f * sin(tSec * 6f)) else 1f
    val shakeX = if (fx == EffectPreset.SHAKE) sin(tSec * 42f) * 14f * fxPower else 0f
    val shakeY = if (fx == EffectPreset.SHAKE) sin(tSec * 37f) * 8f * fxPower else 0f
    val flashAlpha = if (fx == EffectPreset.FLASH_BEAT) ((sin(tSec * 8f) - 0.65f).coerceAtLeast(0f) * 2.2f * fxPower).coerceIn(0f, 0.85f) else 0f

    val colorFilter = remember(activeClip?.filter, activeClip?.adjustment) {
        activeClip?.let {
            androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                ColorMatrix(MediaUtils.buildColorMatrixArray(it.filter, it.adjustment))
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. EXACT CAPCUT TOP BAR (compact, clean, pure black)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, "Close", tint = TextPrimary, modifier = Modifier.size(22.dp))
            }

            Spacer(Modifier.weight(1f))

            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showResMenu = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = project.exportResolution.label.uppercase(),
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
                DropdownMenu(
                    expanded = showResMenu,
                    onDismissRequest = { showResMenu = false },
                    modifier = Modifier.background(SurfaceElevated)
                ) {
                    ExportResolution.entries.forEach { res ->
                        DropdownMenuItem(
                            text = { Text(res.label.uppercase(), color = if (project.exportResolution == res) AccentTeal else TextPrimary) },
                            onClick = {
                                mutateProject(project.copy(exportResolution = res))
                                showResMenu = false
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            Button(
                onClick = onOpenExport,
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black),
                modifier = Modifier.height(28.dp)
            ) {
                Text("Export", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(6.dp))
        }

        // 2. FULL-STAGE VIDEO PREVIEW
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            var stageSize by remember { mutableStateOf(IntSize(1, 1)) }
            val trType = activeClip?.transitionAfter ?: TransitionType.NONE
            val bgCutout = runCatching {
                Color(android.graphics.Color.parseColor(activeClip?.cutout?.backgroundColorHex ?: "#141416"))
            }.getOrDefault(SurfaceDark)

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(project.aspectRatio.ratio, matchHeightConstraintsFirst = true)
                    .background(if (activeClip?.cutout?.mode != CutoutMode.NONE) bgCutout else Color(0xFF0A0A0C))
                    .clipToBounds()
                    .onSizeChanged { stageSize = it }
            ) {
                if (activeClip != null) {
                    val trScale = when (trType) {
                        TransitionType.ZOOM_IN -> 1f + transitionProgress * 0.45f
                        TransitionType.ZOOM_OUT -> (1.35f - transitionProgress * 0.35f).coerceAtLeast(1f)
                        else -> 1f
                    }
                    val trOffsetX = when (trType) {
                        TransitionType.SLIDE_LEFT -> -transitionProgress * stageSize.width
                        TransitionType.SLIDE_RIGHT -> transitionProgress * stageSize.width
                        else -> 0f
                    }
                    val trAlpha = when (trType) {
                        TransitionType.FADE, TransitionType.DIP_BLACK -> 1f - transitionProgress
                        else -> 1f
                    }
                    val trRot = if (trType == TransitionType.SPIN) transitionProgress * 180f else 0f

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = pulseZoom * trScale * (if (activeClip.flipHorizontal) -1f else 1f)
                                scaleY = pulseZoom * trScale
                                translationX = shakeX + trOffsetX
                                translationY = shakeY
                                rotationZ = activeClip.rotationDegrees.toFloat() + trRot
                                alpha = trAlpha
                            }
                    ) {
                        when {
                            activeClip.cutout.mode == CutoutMode.AI_CUTOUT && !activeClip.cutout.aiCutoutUri.isNullOrBlank() -> {
                                AsyncImage(
                                    model = Uri.parse(activeClip.cutout.aiCutoutUri),
                                    contentDescription = "AI Cutout",
                                    contentScale = ContentScale.Fit,
                                    colorFilter = colorFilter,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            activeClip.cutout.mode == CutoutMode.CHROMA_KEY && chromaPreviewBitmap != null -> {
                                Image(
                                    bitmap = chromaPreviewBitmap!!.asImageBitmap(),
                                    contentDescription = "Chroma Key",
                                    contentScale = ContentScale.Crop,
                                    colorFilter = colorFilter,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            activeClip.isImage -> {
                                AsyncImage(
                                    model = Uri.parse(activeClip.uriString),
                                    contentDescription = activeClip.label,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = colorFilter,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            else -> {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            useController = false
                                            player = exoPlayer
                                            layoutParams = FrameLayout.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                        }
                                    },
                                    update = { it.player = exoPlayer },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }

                    // Effects overlay layer
                    if (fx == EffectPreset.VIGNETTE) {
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f * fxPower)))
                            )
                        )
                    }
                    if (fx == EffectPreset.VHS) {
                        Box(Modifier.fillMaxSize().background(Color(0xFF281845).copy(alpha = 0.2f * fxPower)))
                    }
                    if (fx == EffectPreset.NEON_GLOW) {
                        Box(Modifier.fillMaxSize().border((3 * fxPower).dp, AccentTeal.copy(alpha = 0.75f)))
                    }
                    if (fx == EffectPreset.GLITCH || fx == EffectPreset.CHROMATIC) {
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.horizontalGradient(
                                    listOf(AccentPink.copy(alpha = 0.14f * fxPower), Color.Transparent, AccentTeal.copy(alpha = 0.14f * fxPower))
                                )
                            )
                        )
                    }
                    if (flashAlpha > 0f || (trType == TransitionType.FLASH_WHITE && transitionProgress > 0f)) {
                        Box(
                            Modifier.fillMaxSize().background(
                                Color.White.copy(alpha = maxOf(flashAlpha, if (trType == TransitionType.FLASH_WHITE) transitionProgress else 0f))
                            )
                        )
                    }

                    // Draggable AI Sticker Overlays
                    project.stickerOverlays.filter { playheadMs in it.startMs..it.endMs }.forEach { s ->
                        var dx by remember(s.id) { mutableFloatStateOf(s.xFraction) }
                        var dy by remember(s.id) { mutableFloatStateOf(s.yFraction) }
                        AsyncImage(
                            model = Uri.parse(s.imageUri),
                            contentDescription = s.label,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (dx * stageSize.width - 52.dp.toPx()).roundToInt(),
                                        (dy * stageSize.height - 52.dp.toPx()).roundToInt()
                                    )
                                }
                                .size((104 * s.scale).dp)
                                .pointerInput(s.id) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            mutateProject(
                                                project.copy(stickerOverlays = project.stickerOverlays.map {
                                                    if (it.id == s.id) it.copy(xFraction = dx, yFraction = dy) else it
                                                })
                                            )
                                        }
                                    ) { change, amt ->
                                        change.consume()
                                        dx = (dx + amt.x / stageSize.width.coerceAtLeast(1)).coerceIn(0.08f, 0.92f)
                                        dy = (dy + amt.y / stageSize.height.coerceAtLeast(1)).coerceIn(0.08f, 0.92f)
                                    }
                                }
                        )
                    }

                    // Draggable Text Overlays
                    project.textOverlays.filter { playheadMs in it.startMs..it.endMs }.forEach { t ->
                        var dx by remember(t.id) { mutableFloatStateOf(t.xFraction) }
                        var dy by remember(t.id) { mutableFloatStateOf(t.yFraction) }
                        val fg = runCatching { Color(android.graphics.Color.parseColor(t.colorHex)) }.getOrDefault(Color.White)
                        val bg = runCatching { Color(android.graphics.Color.parseColor(t.bgHex)) }.getOrDefault(Color.Black.copy(alpha = 0.55f))
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (dx * stageSize.width - 70.dp.toPx()).roundToInt(),
                                        (dy * stageSize.height - 20.dp.toPx()).roundToInt()
                                    )
                                }
                                .clip(RoundedCornerShape(6.dp))
                                .background(bg)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .pointerInput(t.id) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            mutateProject(
                                                project.copy(textOverlays = project.textOverlays.map {
                                                    if (it.id == t.id) it.copy(xFraction = dx, yFraction = dy) else it
                                                })
                                            )
                                        }
                                    ) { change, amt ->
                                        change.consume()
                                        dx = (dx + amt.x / stageSize.width.coerceAtLeast(1)).coerceIn(0.08f, 0.92f)
                                        dy = (dy + amt.y / stageSize.height.coerceAtLeast(1)).coerceIn(0.08f, 0.92f)
                                    }
                                }
                        ) {
                            Text(t.text, color = fg, fontSize = t.fontSizeSp.sp, fontWeight = if (t.bold) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }

        // 3. EXACT CAPCUT PLAYBACK CONTROL BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = MediaUtils.formatTimeShort(playheadMs),
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = " / ${MediaUtils.formatTimeShort(project.totalDurationMs)}",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            // Signature clean bold white Play/Pause icon (no circle)
            IconButton(
                onClick = { isPlaying = !isPlaying },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }

            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    enabled = undoStack.isNotEmpty(),
                    onClick = {
                        val prev = undoStack.removeLastOrNull() ?: return@IconButton
                        redoStack.add(project)
                        onUpdateProject(prev)
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Undo,
                        "Undo",
                        tint = if (undoStack.isNotEmpty()) TextPrimary else TextMuted.copy(alpha = 0.45f),
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    enabled = redoStack.isNotEmpty(),
                    onClick = {
                        val next = redoStack.removeLastOrNull() ?: return@IconButton
                        undoStack.add(project)
                        onUpdateProject(next)
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Redo,
                        "Redo",
                        tint = if (redoStack.isNotEmpty()) TextPrimary else TextMuted.copy(alpha = 0.45f),
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onOpenExport, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Fullscreen, "Export View", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }

        // 4. EXACT CAPCUT CENTERED-PLAYHEAD FILMSTRIP TIMELINE
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .background(Color(0xFF0B0B0D))
                .onSizeChanged { timelineWidthPx = it.width }
        ) {
            val halfWidthDp = with(density) { (timelineWidthPx / 2f).toDp() }
            val totalSecs = ceil(project.totalDurationMs / 1000f).toInt().coerceAtLeast(1)

            // Horizontally scrolling tracks beneath fixed white center playhead
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(scrollState)
                    .padding(horizontal = halfWidthDp)
            ) {
                // Timecode Ruler
                Row(
                    modifier = Modifier.height(22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (sec in 0..totalSecs) {
                        Box(modifier = Modifier.width(dpPerSec)) {
                            Text(
                                text = "%02d:%02d".format(sec / 60, sec % 60),
                                color = TextMuted,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                // Filmstrip Video Track Row
                Row(
                    modifier = Modifier.height(56.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left-pinned Mute button just like CapCut
                    Column(
                        modifier = Modifier
                            .offset(x = (-42).dp)
                            .width(34.dp)
                            .clickable { isMuted = !isMuted },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            "Mute",
                            tint = if (isMuted) AccentPink else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text("Mute", color = TextMuted, fontSize = 7.sp)
                    }

                    // Video / Image Filmstrip Clips
                    project.clips.forEachIndexed { index, clip ->
                        val isSelected = clip.id == selectedClip?.id
                        val clipWidthDp = ((clip.effectiveDurationMs / 1000f) * dpPerSec.value).coerceAtLeast(52f).dp

                        Box(
                            modifier = Modifier
                                .width(clipWidthDp)
                                .height(54.dp)
                                .clip(RoundedCornerShape(if (isSelected) 6.dp else 4.dp))
                                .border(
                                    width = if (isSelected) 2.5.dp else 0.5.dp,
                                    color = if (isSelected) Color.White else Color.Black,
                                    shape = RoundedCornerShape(if (isSelected) 6.dp else 4.dp)
                                )
                                .clickable {
                                    selectedClipId = clip.id
                                    isPlaying = false
                                    var cPos = 0L
                                    for (i in 0 until index) cPos += project.clips[i].effectiveDurationMs
                                    playheadMs = cPos
                                    scope.launch {
                                        scrollState.animateScrollTo(((cPos / 1000f) * pxPerSec).toInt())
                                    }
                                }
                        ) {
                            // Real tiled filmstrip thumbnails!
                            ClipFilmstripRow(clip = clip, widthDp = clipWidthDp.value)

                            // Selected clip white left/right drag handle bars (signature CapCut detail!)
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .width(9.dp)
                                        .fillMaxHeight()
                                        .background(Color.White)
                                ) {
                                    Box(
                                        Modifier.align(Alignment.Center).width(2.dp).height(18.dp).background(Color.Black.copy(alpha = 0.7f))
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .width(9.dp)
                                        .fillMaxHeight()
                                        .background(Color.White)
                                ) {
                                    Box(
                                        Modifier.align(Alignment.Center).width(2.dp).height(18.dp).background(Color.Black.copy(alpha = 0.7f))
                                    )
                                }
                            }

                            // Subtle duration pill
                            if (clip.filter != FilterPreset.NORMAL || clip.effect != EffectPreset.NONE) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(start = 12.dp, bottom = 3.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = buildString {
                                            if (clip.filter != FilterPreset.NORMAL) append(clip.filter.label)
                                            if (clip.effect != EffectPreset.NONE) {
                                                if (isNotEmpty()) append(" • ")
                                                append("FX")
                                            }
                                        },
                                        color = AccentTeal,
                                        fontSize = 7.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Signature CapCut square white Transition icon between clips
                        if (index < project.clips.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .offset(x = (-10).dp)
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (clip.transitionAfter != TransitionType.NONE) AccentTeal else Color.White)
                                    .border(1.dp, Color.Black, RoundedCornerShape(4.dp))
                                    .clickable {
                                        selectedClipId = clip.id
                                        activeTool = EditorTool.TRANSITIONS
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (clip.transitionAfter != TransitionType.NONE) clip.transitionAfter.shortCode else "|",
                                    color = Color.Black,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    // Append clip "+" square (exact CapCut white square)
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White)
                            .clickable { onAddMoreMedia() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Add, "Add Clip", tint = Color.Black, modifier = Modifier.size(20.dp))
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Sub-track: Add Audio row (exact CapCut styling)
                Row(
                    modifier = Modifier
                        .height(24.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (project.audioTracks.isEmpty()) SurfaceDark else Color(0xFF1E3A5F))
                        .clickable { audioPicker.launch("audio/*") }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.MusicNote, null, tint = if (project.audioTracks.isEmpty()) TextSecondary else AccentTeal, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (project.audioTracks.isEmpty()) "Add audio" else project.audioTracks.joinToString(" • ") { it.name },
                        color = if (project.audioTracks.isEmpty()) TextSecondary else Color.White,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }

                Spacer(Modifier.height(4.dp))

                // Sub-track: Text & AI Sticker pills
                if (project.textOverlays.isNotEmpty() || project.stickerOverlays.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.height(22.dp)) {
                        project.textOverlays.forEach { t ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFFB85A14))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("T  ${t.text.take(18)}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        project.stickerOverlays.forEach { s ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFFA82B5E))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("★  ${s.label}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            // FIXED CENTER WHITE VERTICAL PLAYHEAD LINE (EXACT CAPCUT SIGNATURE!)
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White)
            )
        }

        // 5. SLIDING TOOL PANEL (Only shown when a tool is active, just like CapCut!)
        activeTool?.let { tool ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121214))
            ) {
                // Panel header with title + ✓ check button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(tool.label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { activeTool = null }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Check, "Done", tint = AccentTeal, modifier = Modifier.size(18.dp))
                    }
                }

                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    when (tool) {
                        EditorTool.EDIT -> CapCutEditPanel(
                            clip = selectedClip,
                            onSplit = {
                                val target = selectedClip ?: return@CapCutEditPanel
                                if (target.effectiveDurationMs > 1000L) {
                                    val mid = (target.trimStartMs + target.trimEndMs) / 2L
                                    val first = target.copy(trimEndMs = mid, label = "${target.label} A")
                                    val second = target.copy(id = java.util.UUID.randomUUID().toString(), trimStartMs = mid, label = "${target.label} B")
                                    val idx = project.clips.indexOfFirst { it.id == target.id }
                                    val list = project.clips.toMutableList()
                                    list.removeAt(idx)
                                    list.add(idx, second)
                                    list.add(idx, first)
                                    mutateProject(project.copy(clips = list))
                                }
                            },
                            onSpeedChange = { s -> mutateSelectedClip { it.copy(speed = s) } },
                            onRotate = { mutateSelectedClip { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) } },
                            onFlip = { mutateSelectedClip { it.copy(flipHorizontal = !it.flipHorizontal) } },
                            onDuplicate = {
                                val c = selectedClip ?: return@CapCutEditPanel
                                mutateProject(project.copy(clips = project.clips + c.copy(id = java.util.UUID.randomUUID().toString())))
                            },
                            onDelete = {
                                if (project.clips.size > 1 && selectedClip != null) {
                                    val rem = project.clips.filterNot { it.id == selectedClip.id }
                                    mutateProject(project.copy(clips = rem))
                                    selectedClipId = rem.firstOrNull()?.id
                                }
                            }
                        )

                        EditorTool.TRANSITIONS -> CapCutTransitionsPanel(
                            selected = selectedClip?.transitionAfter ?: TransitionType.NONE,
                            durationMs = selectedClip?.transitionDurationMs ?: 500L,
                            onSelect = { tr -> mutateSelectedClip { it.copy(transitionAfter = tr) } },
                            onDurationChange = { d -> mutateSelectedClip { it.copy(transitionDurationMs = d) } },
                            onApplyAll = {
                                val tr = selectedClip?.transitionAfter ?: TransitionType.FADE
                                val d = selectedClip?.transitionDurationMs ?: 500L
                                mutateProject(project.copy(clips = project.clips.map { it.copy(transitionAfter = tr, transitionDurationMs = d) }))
                            }
                        )

                        EditorTool.EFFECTS -> CapCutEffectsPanel(
                            selected = selectedClip?.effect ?: EffectPreset.NONE,
                            intensity = selectedClip?.effectIntensity ?: 0.7f,
                            onSelect = { f -> mutateSelectedClip { it.copy(effect = f) } },
                            onIntensity = { v -> mutateSelectedClip { it.copy(effectIntensity = v) } }
                        )

                        EditorTool.FILTERS -> CapCutFiltersPanel(
                            selected = selectedClip?.filter ?: FilterPreset.NORMAL,
                            adjustment = selectedClip?.adjustment ?: AdjustmentConfig(),
                            onSelect = { f -> mutateSelectedClip { it.copy(filter = f) } },
                            onAdjust = { a -> mutateSelectedClip { it.copy(adjustment = a) } }
                        )

                        EditorTool.CUTOUT -> CapCutCutoutPanel(
                            clip = selectedClip,
                            isLoading = cutoutLoading,
                            statusText = cutoutStatus,
                            onModeSelect = { m -> mutateSelectedClip { it.copy(cutout = it.cutout.copy(mode = m)) } },
                            onKeyColor = { hex -> mutateSelectedClip { it.copy(cutout = it.cutout.copy(keyColorHex = hex)) } },
                            onBgColor = { hex -> mutateSelectedClip { it.copy(cutout = it.cutout.copy(backgroundColorHex = hex)) } },
                            onSimilarity = { s -> mutateSelectedClip { it.copy(cutout = it.cutout.copy(similarity = s)) } },
                            onRunAiCutout = {
                                val clip = selectedClip ?: return@CapCutCutoutPanel
                                cutoutLoading = true
                                cutoutStatus = "Extracting transparent PNG via Nano Banana 3..."
                                scope.launch {
                                    val bmp = withContext(Dispatchers.IO) {
                                        MediaUtils.extractFrameBitmap(context, Uri.parse(clip.uriString), clip.trimStartMs + activeLocalMs, clip.isImage)
                                    }
                                    if (bmp == null) {
                                        cutoutLoading = false
                                        cutoutStatus = "Could not extract frame."
                                        return@launch
                                    }
                                    val res = apiClient.extractSubjectCutout(settings.apiKey, settings.imageModel, bmp)
                                    cutoutLoading = false
                                    res.onSuccess { out ->
                                        cutoutStatus = "AI Cutout applied!"
                                        mutateSelectedClip { it.copy(cutout = it.cutout.copy(mode = CutoutMode.AI_CUTOUT, aiCutoutUri = out.uriString)) }
                                    }.onFailure { err -> cutoutStatus = err.message }
                                }
                            }
                        )

                        EditorTool.TEXT -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showAddTextDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add text", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(onClick = { onOpenAiStudio(2) }, modifier = Modifier.height(34.dp)) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = AccentPurple, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("AI Captions", fontSize = 12.sp, color = TextPrimary)
                            }
                        }

                        EditorTool.AUDIO -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { audioPicker.launch("audio/*") },
                                colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated, contentColor = TextPrimary),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Outlined.MusicNote, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick Audio File", fontSize = 12.sp)
                            }
                            Text("${project.audioTracks.size} track(s)", color = TextMuted, fontSize = 11.sp)
                        }

                        EditorTool.RATIO -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AspectRatioOption.entries.forEach { r ->
                                FilterChip(
                                    selected = project.aspectRatio == r,
                                    onClick = { mutateProject(project.copy(aspectRatio = r)) },
                                    label = { Text(r.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                )
                            }
                        }

                        EditorTool.AI -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onOpenAiStudio(0) }, colors = ButtonDefaults.buttonColors(containerColor = AccentPink)) {
                                Text("Omni Video", fontSize = 11.sp)
                            }
                            Button(onClick = { onOpenAiStudio(1) }, colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black)) {
                                Text("Nano Banana", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // 6. EXACT CAPCUT BOTTOM TOOLBAR (pitch black, crisp white outline icons, tiny labels)
        HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF1E1E22))
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .background(BgDark),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = 6.dp)
        ) {
            items(EditorTool.entries) { tool ->
                val isSelected = activeTool == tool
                Column(
                    modifier = Modifier
                        .width(62.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (tool == EditorTool.AI) onOpenAiStudio(0)
                            else activeTool = if (activeTool == tool) null else tool
                        }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = tool.label,
                        tint = when {
                            isSelected -> AccentTeal
                            tool == EditorTool.AI -> AccentPink
                            else -> Color(0xFFE5E5EA)
                        },
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = tool.label,
                        color = if (isSelected) AccentTeal else TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }

    if (showAddTextDialog) {
        var textValue by remember { mutableStateOf("") }
        var colorHex by remember { mutableStateOf("#FFFFFF") }
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Add Text", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        label = { Text("Enter text") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("#FFFFFF", "#00D6F0", "#FFD60A", "#FF375F").forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(android.graphics.Color.parseColor(hex)))
                                    .border(if (colorHex == hex) 2.dp else 0.dp, Color.White, CircleShape)
                                    .clickable { colorHex = hex }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (textValue.isNotBlank()) {
                            mutateProject(
                                project.copy(
                                    textOverlays = project.textOverlays + TextOverlay(
                                        text = textValue.trim(),
                                        startMs = playheadMs,
                                        endMs = (playheadMs + 4000L).coerceAtMost(project.totalDurationMs + 2000L),
                                        colorHex = colorHex
                                    )
                                )
                            )
                        }
                        showAddTextDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black)
                ) { Text("Add", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showAddTextDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}

@Composable
private fun ClipFilmstripRow(clip: VideoClip, widthDp: Float) {
    val context = LocalContext.current
    val tileCount = (widthDp / 42f).toInt().coerceIn(2, 10)
    val thumbs = remember(clip.id, clip.uriString, tileCount) { mutableStateListOf<Bitmap?>() }

    LaunchedEffect(clip.id, clip.uriString, tileCount) {
        val loaded = withContext(Dispatchers.IO) {
            (0 until tileCount).map { i ->
                val sampleMs = if (clip.isImage) 0L else {
                    clip.trimStartMs + ((clip.trimEndMs - clip.trimStartMs) * i / tileCount.coerceAtLeast(1))
                }
                MediaUtils.loadThumbnailBitmap(context, clip.uriString, sampleMs, clip.isImage)
            }
        }
        thumbs.clear()
        thumbs.addAll(loaded)
    }

    Row(modifier = Modifier.fillMaxSize().background(SurfaceElevated)) {
        if (thumbs.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(clip.label, color = TextSecondary, fontSize = 10.sp, maxLines = 1)
            }
        } else {
            thumbs.forEach { bmp ->
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                } else {
                    Box(Modifier.weight(1f).fillMaxHeight().background(SurfaceElevated))
                }
            }
        }
    }
}

@Composable
private fun CapCutEditPanel(
    clip: VideoClip?,
    onSplit: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onRotate: () -> Unit,
    onFlip: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { MiniToolChip("Split", Icons.Rounded.ContentCut, onSplit) }
            item { MiniToolChip("Rotate", Icons.Rounded.Rotate90DegreesCw, onRotate) }
            item { MiniToolChip("Mirror", Icons.Rounded.Flip, onFlip) }
            item { MiniToolChip("Duplicate", Icons.Rounded.ContentCopy, onDuplicate) }
            item { MiniToolChip("Delete", Icons.Outlined.Delete, onDelete, AccentPink) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Speed ${clip?.speed ?: 1f}x", color = TextSecondary, fontSize = 10.sp, modifier = Modifier.width(66.dp))
            Slider(
                value = clip?.speed ?: 1f,
                onValueChange = { onSpeedChange(((it * 4).roundToInt() / 4f).coerceIn(0.25f, 3f)) },
                valueRange = 0.25f..3f,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentTeal),
                modifier = Modifier.weight(1f).height(20.dp)
            )
        }
    }
}

@Composable
private fun CapCutTransitionsPanel(
    selected: TransitionType,
    durationMs: Long,
    onSelect: (TransitionType) -> Unit,
    onDurationChange: (Long) -> Unit,
    onApplyAll: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(TransitionType.entries) { tr ->
                FilterChip(
                    selected = selected == tr,
                    onClick = { onSelect(tr) },
                    label = { Text(tr.label, fontSize = 11.sp) }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${durationMs / 1000f}s", color = TextSecondary, fontSize = 10.sp, modifier = Modifier.width(34.dp))
            Slider(
                value = durationMs.toFloat(),
                onValueChange = { onDurationChange(it.toLong()) },
                valueRange = 200f..1500f,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentTeal),
                modifier = Modifier.weight(1f).height(20.dp)
            )
            TextButton(onClick = onApplyAll) { Text("Apply to all", color = AccentTeal, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun CapCutEffectsPanel(
    selected: EffectPreset,
    intensity: Float,
    onSelect: (EffectPreset) -> Unit,
    onIntensity: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(EffectPreset.entries) { fx ->
                FilterChip(selected = selected == fx, onClick = { onSelect(fx) }, label = { Text(fx.label, fontSize = 11.sp) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${(intensity * 100).toInt()}%", color = TextSecondary, fontSize = 10.sp, modifier = Modifier.width(36.dp))
            Slider(
                value = intensity,
                onValueChange = onIntensity,
                valueRange = 0.1f..1f,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentTeal),
                modifier = Modifier.weight(1f).height(20.dp)
            )
        }
    }
}

@Composable
private fun CapCutFiltersPanel(
    selected: FilterPreset,
    adjustment: AdjustmentConfig,
    onSelect: (FilterPreset) -> Unit,
    onAdjust: (AdjustmentConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(FilterPreset.entries) { f ->
                FilterChip(selected = selected == f, onClick = { onSelect(f) }, label = { Text(f.label, fontSize = 11.sp) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Contrast", color = TextSecondary, fontSize = 10.sp)
            Slider(
                value = adjustment.contrast,
                onValueChange = { onAdjust(adjustment.copy(contrast = it)) },
                valueRange = 0.6f..1.6f,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentTeal),
                modifier = Modifier.weight(1f).height(18.dp)
            )
            Text("Sat", color = TextSecondary, fontSize = 10.sp)
            Slider(
                value = adjustment.saturation,
                onValueChange = { onAdjust(adjustment.copy(saturation = it)) },
                valueRange = 0f..2f,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentAmber),
                modifier = Modifier.weight(1f).height(18.dp)
            )
        }
    }
}

@Composable
private fun CapCutCutoutPanel(
    clip: VideoClip?,
    isLoading: Boolean,
    statusText: String?,
    onModeSelect: (CutoutMode) -> Unit,
    onKeyColor: (String) -> Unit,
    onBgColor: (String) -> Unit,
    onSimilarity: (Float) -> Unit,
    onRunAiCutout: () -> Unit
) {
    val mode = clip?.cutout?.mode ?: CutoutMode.NONE
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            CutoutMode.entries.forEach { m ->
                FilterChip(selected = mode == m, onClick = { onModeSelect(m) }, label = { Text(m.label, fontSize = 11.sp) })
            }
            if (mode == CutoutMode.AI_CUTOUT) {
                Button(
                    onClick = onRunAiCutout,
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp)
                ) { Text(if (isLoading) "..." else "Extract PNG", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
        if (mode == CutoutMode.CHROMA_KEY) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Key", color = TextSecondary, fontSize = 10.sp)
                listOf("#00FF00", "#0066FF", "#000000").forEach { hex ->
                    Box(
                        Modifier.size(18.dp).clip(CircleShape).background(Color(android.graphics.Color.parseColor(hex)))
                            .border(if (clip?.cutout?.keyColorHex == hex) 2.dp else 1.dp, Color.White, CircleShape)
                            .clickable { onKeyColor(hex) }
                    )
                }
                Slider(
                    value = clip?.cutout?.similarity ?: 0.38f,
                    onValueChange = onSimilarity,
                    valueRange = 0.08f..0.8f,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AccentTeal),
                    modifier = Modifier.weight(1f).height(18.dp)
                )
                Text("BG", color = TextSecondary, fontSize = 10.sp)
                listOf("#141416", "#FF375F", "#BF5AF2").forEach { hex ->
                    Box(Modifier.size(16.dp).clip(RoundedCornerShape(3.dp)).background(Color(android.graphics.Color.parseColor(hex))).clickable { onBgColor(hex) })
                }
            }
        }
        statusText?.let { Text(it, color = AccentTeal, fontSize = 10.sp, maxLines = 1) }
    }
}

@Composable
private fun MiniToolChip(label: String, icon: ImageVector, onClick: () -> Unit, tint: Color = TextPrimary) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onClick() }
    ) {
        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, color = tint, fontSize = 11.sp)
        }
    }
}
