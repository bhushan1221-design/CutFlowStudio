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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class EditorTool(val label: String, val icon: ImageVector) {
    EDIT("Edit", Icons.Rounded.ContentCut),
    TRANSITIONS("Transitions", Icons.Rounded.CompareArrows),
    EFFECTS("Effects", Icons.Rounded.AutoFixHigh),
    FILTERS("Filters", Icons.Rounded.FilterVintage),
    CUTOUT("Cutout", Icons.Rounded.PersonRemove),
    TEXT("Text", Icons.Rounded.Title),
    AUDIO("Audio", Icons.Rounded.MusicNote),
    RATIO("Ratio", Icons.Rounded.AspectRatio),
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
    val apiClient = remember(context) { GeminiApiClient(context) }

    var selectedClipId by remember(project.clips.size) {
        mutableStateOf(project.clips.firstOrNull()?.id)
    }
    var activeTool by remember { mutableStateOf<EditorTool?>(EditorTool.EDIT) }
    var isPlaying by remember { mutableStateOf(false) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var isMuted by remember { mutableStateOf(false) }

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
        val newClips = project.clips.map { if (it.id == targetId) transform(it) else it }
        mutateProject(project.copy(clips = newClips))
    }

    // Audio picker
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

    // AI cutout status
    var cutoutLoading by remember { mutableStateOf(false) }
    var cutoutStatus by remember { mutableStateOf<String?>(null) }

    // Determine active clip & local offset from playhead
    val clipTiming = remember(project.clips, playheadMs) {
        var cursor = 0L
        var foundClip: VideoClip? = project.clips.firstOrNull()
        var foundLocalMs = 0L
        for (c in project.clips) {
            val dur = c.effectiveDurationMs
            if (playheadMs >= cursor && playheadMs < cursor + dur) {
                foundClip = c
                foundLocalMs = playheadMs - cursor
                break
            }
            cursor += dur
        }
        Triple(foundClip, foundLocalMs, foundClip?.let { playheadMs - cursor + it.effectiveDurationMs } ?: 0L)
    }
    val activeClip = clipTiming.first
    val activeLocalMs = clipTiming.second
    val selectedClip = project.clips.find { it.id == selectedClipId } ?: activeClip

    // Playback loop advancing playhead
    LaunchedEffect(isPlaying, project.totalDurationMs) {
        val tickMs = 40L
        while (isPlaying) {
            delay(tickMs)
            val next = playheadMs + tickMs
            if (next >= project.totalDurationMs) {
                playheadMs = 0L
                isPlaying = false
            } else {
                playheadMs = next
            }
        }
    }

    // ExoPlayer for video preview
    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }
    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    // Load active video clip into ExoPlayer when clip changes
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

    // Chroma key live bitmap preview when chroma mode is on
    var chromaPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(
        activeClip?.id,
        activeClip?.cutout?.mode,
        activeClip?.cutout?.keyColorHex,
        activeClip?.cutout?.similarity,
        activeClip?.cutout?.smoothness
    ) {
        val clip = activeClip
        if (clip != null && clip.cutout.mode == CutoutMode.CHROMA_KEY) {
            val raw = MediaUtils.extractFrameBitmap(context, Uri.parse(clip.uriString), clip.trimStartMs + activeLocalMs, clip.isImage)
            if (raw != null) {
                val scaled = Bitmap.createScaledBitmap(raw, (raw.width / 2).coerceAtLeast(240), (raw.height / 2).coerceAtLeast(240), true)
                val keyInt = runCatching { android.graphics.Color.parseColor(clip.cutout.keyColorHex) }.getOrDefault(android.graphics.Color.GREEN)
                chromaPreviewBitmap = MediaUtils.applyChromaKey(scaled, keyInt, clip.cutout.similarity, clip.cutout.smoothness)
            }
        } else {
            chromaPreviewBitmap = null
        }
    }

    // Transition animation progress on clip entry/exit
    val transitionProgress = remember(activeClip, activeLocalMs) {
        val clip = activeClip ?: return@remember 0f
        val transDur = clip.transitionDurationMs.coerceAtLeast(200L)
        if (clip.transitionAfter != TransitionType.NONE && activeLocalMs > clip.effectiveDurationMs - transDur) {
            ((activeLocalMs - (clip.effectiveDurationMs - transDur)).toFloat() / transDur).coerceIn(0f, 1f)
        } else 0f
    }

    // Effect pulse factor
    val tSec = playheadMs / 1000f
    val activeEffect = activeClip?.effect ?: EffectPreset.NONE
    val intensity = activeClip?.effectIntensity ?: 0.7f
    val pulseZoom = if (activeEffect == EffectPreset.ZOOM_PULSE) 1f + 0.10f * intensity * (0.5f + 0.5f * sin(tSec * 6f)) else 1f
    val shakeX = if (activeEffect == EffectPreset.SHAKE) (sin(tSec * 42f) * 14f * intensity) else 0f
    val shakeY = if (activeEffect == EffectPreset.SHAKE) (sin(tSec * 37f) * 8f * intensity) else 0f
    val flashAlpha = if (activeEffect == EffectPreset.FLASH_BEAT) ((sin(tSec * 8f) - 0.65f).coerceAtLeast(0f) * 2.2f * intensity).coerceIn(0f, 0.85f) else 0f

    // ColorMatrix Filter
    val colorFilter = remember(activeClip?.filter, activeClip?.adjustment) {
        activeClip?.let {
            val arr = MediaUtils.buildColorMatrixArray(it.filter, it.adjustment)
            androidx.compose.ui.graphics.ColorFilter.colorMatrix(ColorMatrix(arr))
        }
    }

    // Text Dialog State
    var showAddTextDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // TOP BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${project.aspectRatio.label} • ${project.exportResolution.label}",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
            Button(
                onClick = onOpenExport,
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black),
                modifier = Modifier.height(34.dp)
            ) {
                Text("Export", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            }
            Spacer(Modifier.width(6.dp))
        }

        // PREVIEW STAGE
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            var stageSize by remember { mutableStateOf(IntSize(1, 1)) }
            val transType = activeClip?.transitionAfter ?: TransitionType.NONE
            val bgCutoutColor = runCatching {
                Color(android.graphics.Color.parseColor(activeClip?.cutout?.backgroundColorHex ?: "#14151C"))
            }.getOrDefault(SurfaceDark)

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(project.aspectRatio.ratio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (activeClip?.cutout?.mode != CutoutMode.NONE) bgCutoutColor else Color.Black)
                    .clipToBounds()
                    .onSizeChanged { stageSize = it }
            ) {
                if (activeClip != null) {
                    val transScale = when (transType) {
                        TransitionType.ZOOM_IN -> 1f + transitionProgress * 0.45f
                        TransitionType.ZOOM_OUT -> (1.35f - transitionProgress * 0.35f).coerceAtLeast(1f)
                        else -> 1f
                    }
                    val transOffsetX = when (transType) {
                        TransitionType.SLIDE_LEFT -> -transitionProgress * stageSize.width
                        TransitionType.SLIDE_RIGHT -> transitionProgress * stageSize.width
                        else -> 0f
                    }
                    val transAlpha = when (transType) {
                        TransitionType.FADE, TransitionType.DIP_BLACK -> 1f - transitionProgress
                        else -> 1f
                    }
                    val transRot = if (transType == TransitionType.SPIN) transitionProgress * 180f else 0f

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = pulseZoom * transScale * (if (activeClip.flipHorizontal) -1f else 1f)
                                scaleY = pulseZoom * transScale
                                translationX = shakeX + transOffsetX
                                translationY = shakeY
                                rotationZ = activeClip.rotationDegrees.toFloat() + transRot
                                alpha = transAlpha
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
                                    contentDescription = "Chroma Key Preview",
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

                    // Visual Effect Overlays
                    if (activeEffect == EffectPreset.VIGNETTE) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.radialGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f * intensity))
                                    )
                                )
                        )
                    }
                    if (activeEffect == EffectPreset.VHS) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF281845).copy(alpha = 0.18f * intensity))
                        )
                    }
                    if (activeEffect == EffectPreset.NEON_GLOW) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .border(
                                    width = (4 * intensity).dp,
                                    color = AccentTeal.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                        )
                    }
                    if (activeEffect == EffectPreset.GLITCH || activeEffect == EffectPreset.CHROMATIC) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            AccentPink.copy(alpha = 0.14f * intensity),
                                            Color.Transparent,
                                            AccentTeal.copy(alpha = 0.14f * intensity)
                                        )
                                    )
                                )
                        )
                    }
                    if (flashAlpha > 0f || (transType == TransitionType.FLASH_WHITE && transitionProgress > 0f)) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = maxOf(flashAlpha, if (transType == TransitionType.FLASH_WHITE) transitionProgress else 0f)))
                        )
                    }

                    // Active Sticker Overlays (Draggable)
                    project.stickerOverlays.filter { playheadMs in it.startMs..it.endMs }.forEach { sticker ->
                        var dragX by remember(sticker.id) { mutableFloatStateOf(sticker.xFraction) }
                        var dragY by remember(sticker.id) { mutableFloatStateOf(sticker.yFraction) }
                        AsyncImage(
                            model = Uri.parse(sticker.imageUri),
                            contentDescription = sticker.label,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (dragX * stageSize.width - 55.dp.toPx()).roundToInt(),
                                        (dragY * stageSize.height - 55.dp.toPx()).roundToInt()
                                    )
                                }
                                .size((110 * sticker.scale).dp)
                                .pointerInput(sticker.id) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            mutateProject(
                                                project.copy(
                                                    stickerOverlays = project.stickerOverlays.map {
                                                        if (it.id == sticker.id) it.copy(xFraction = dragX, yFraction = dragY) else it
                                                    }
                                                )
                                            )
                                        }
                                    ) { change, dragAmount ->
                                        change.consume()
                                        dragX = (dragX + dragAmount.x / stageSize.width.coerceAtLeast(1)).coerceIn(0.1f, 0.9f)
                                        dragY = (dragY + dragAmount.y / stageSize.height.coerceAtLeast(1)).coerceIn(0.1f, 0.9f)
                                    }
                                }
                        )
                    }

                    // Active Text Overlays (Draggable)
                    project.textOverlays.filter { playheadMs in it.startMs..it.endMs }.forEach { overlay ->
                        var dragX by remember(overlay.id) { mutableFloatStateOf(overlay.xFraction) }
                        var dragY by remember(overlay.id) { mutableFloatStateOf(overlay.yFraction) }
                        val fg = runCatching { Color(android.graphics.Color.parseColor(overlay.colorHex)) }.getOrDefault(Color.White)
                        val bg = runCatching { Color(android.graphics.Color.parseColor(overlay.bgHex)) }.getOrDefault(Color.Black.copy(alpha = 0.55f))

                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (dragX * stageSize.width - 80.dp.toPx()).roundToInt(),
                                        (dragY * stageSize.height - 22.dp.toPx()).roundToInt()
                                    )
                                }
                                .clip(RoundedCornerShape(8.dp))
                                .background(bg)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .pointerInput(overlay.id) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            mutateProject(
                                                project.copy(
                                                    textOverlays = project.textOverlays.map {
                                                        if (it.id == overlay.id) it.copy(xFraction = dragX, yFraction = dragY) else it
                                                    }
                                                )
                                            )
                                        }
                                    ) { change, dragAmount ->
                                        change.consume()
                                        dragX = (dragX + dragAmount.x / stageSize.width.coerceAtLeast(1)).coerceIn(0.1f, 0.9f)
                                        dragY = (dragY + dragAmount.y / stageSize.height.coerceAtLeast(1)).coerceIn(0.1f, 0.9f)
                                    }
                                }
                        ) {
                            Text(
                                text = overlay.text,
                                color = fg,
                                fontSize = overlay.fontSizeSp.sp,
                                fontWeight = if (overlay.bold) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                } else {
                    Text("Add media to preview", color = TextMuted, modifier = Modifier.align(Alignment.Center))
                }
            }
        }

        // TRANSPORT BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceDark)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${MediaUtils.formatTimeMs(playheadMs)} / ${MediaUtils.formatTimeMs(project.totalDurationMs)}",
                color = TextSecondary,
                fontSize = 12.sp
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    onClick = { isMuted = !isMuted },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        "Mute",
                        tint = if (isMuted) AccentPink else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = { isPlaying = !isPlaying },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(TextPrimary)
                ) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play/Pause",
                        tint = Color.Black,
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(
                    enabled = undoStack.isNotEmpty(),
                    onClick = {
                        val prev = undoStack.removeLastOrNull() ?: return@IconButton
                        redoStack.add(project)
                        onUpdateProject(prev)
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.Undo, "Undo", tint = if (undoStack.isNotEmpty()) TextPrimary else TextMuted, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    enabled = redoStack.isNotEmpty(),
                    onClick = {
                        val next = redoStack.removeLastOrNull() ?: return@IconButton
                        undoStack.add(project)
                        onUpdateProject(next)
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.Redo, "Redo", tint = if (redoStack.isNotEmpty()) TextPrimary else TextMuted, modifier = Modifier.size(20.dp))
                }
            }
        }

        // TIMELINE SCRUBBER
        Slider(
            value = playheadMs.toFloat(),
            onValueChange = {
                isPlaying = false
                playheadMs = it.toLong()
            },
            valueRange = 0f..project.totalDurationMs.toFloat().coerceAtLeast(1000f),
            colors = SliderDefaults.colors(
                thumbColor = TextPrimary,
                activeTrackColor = AccentTeal,
                inactiveTrackColor = BorderSubtle
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .padding(horizontal = 12.dp)
        )

        // MULTI-TRACK TIMELINE
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgDark)
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(project.clips, key = { _, c -> c.id }) { index, clip ->
                    val isSelected = clip.id == selectedClip?.id
                    val widthDp = ((clip.effectiveDurationMs / 1000f) * 32f).coerceIn(72f, 220f).dp
                    Box(
                        modifier = Modifier
                            .width(widthDp)
                            .height(50.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) AccentTeal.copy(alpha = 0.25f) else SurfaceElevated)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) AccentTeal else BorderSubtle,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                selectedClipId = clip.id
                                var cPos = 0L
                                for (i in 0 until index) cPos += project.clips[i].effectiveDurationMs
                                playheadMs = cPos
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Column(modifier = Modifier.align(Alignment.CenterStart)) {
                            Text(
                                text = clip.label,
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${(clip.effectiveDurationMs / 1000f)}s" +
                                    (if (clip.filter != FilterPreset.NORMAL) " • ${clip.filter.label}" else "") +
                                    (if (clip.effect != EffectPreset.NONE) " • FX" else ""),
                                color = TextSecondary,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }
                    }

                    // Transition button between adjacent clips (signature CapCut UX)
                    if (index < project.clips.lastIndex) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (clip.transitionAfter != TransitionType.NONE) AccentTeal else SurfaceElevated
                                )
                                .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                                .clickable {
                                    selectedClipId = clip.id
                                    activeTool = EditorTool.TRANSITIONS
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (clip.transitionAfter != TransitionType.NONE) clip.transitionAfter.shortCode else "|",
                                color = if (clip.transitionAfter != TransitionType.NONE) Color.Black else TextSecondary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Append media button
                item {
                    Box(
                        modifier = Modifier
                            .size(width = 46.dp, height = 50.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceElevated)
                            .clickable { onAddMoreMedia() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Add, "Add Clip", tint = TextPrimary)
                    }
                }
            }

            // Secondary Track Pills (Text / Audio / Stickers)
            if (project.textOverlays.isNotEmpty() || project.audioTracks.isNotEmpty() || project.stickerOverlays.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(project.textOverlays) { t ->
                        Surface(color = AccentAmber.copy(alpha = 0.22f), shape = RoundedCornerShape(6.dp)) {
                            Text("T: ${t.text.take(18)}", color = AccentAmber, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    items(project.stickerOverlays) { s ->
                        Surface(color = AccentPink.copy(alpha = 0.22f), shape = RoundedCornerShape(6.dp)) {
                            Text("★ ${s.label}", color = AccentPink, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    items(project.audioTracks) { a ->
                        Surface(color = AccentPurple.copy(alpha = 0.22f), shape = RoundedCornerShape(6.dp)) {
                            Text("♪ ${a.name.take(18)}", color = AccentPurple, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                }
            }
        }

        // ACTIVE TOOL DRAWER
        activeTool?.let { tool ->
            Surface(
                color = SurfaceDark,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp, max = 148.dp)
            ) {
                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    when (tool) {
                        EditorTool.EDIT -> EditToolPanel(
                            clip = selectedClip,
                            onSplit = {
                                val target = selectedClip ?: return@EditToolPanel
                                if (target.effectiveDurationMs > 1000L) {
                                    val mid = (target.trimStartMs + target.trimEndMs) / 2L
                                    val first = target.copy(trimEndMs = mid, label = "${target.label} A")
                                    val second = target.copy(
                                        id = java.util.UUID.randomUUID().toString(),
                                        trimStartMs = mid,
                                        label = "${target.label} B"
                                    )
                                    val idx = project.clips.indexOfFirst { it.id == target.id }
                                    val list = project.clips.toMutableList()
                                    list.removeAt(idx)
                                    list.add(idx, second)
                                    list.add(idx, first)
                                    mutateProject(project.copy(clips = list))
                                }
                            },
                            onSpeedChange = { spd -> mutateSelectedClip { it.copy(speed = spd) } },
                            onRotate = { mutateSelectedClip { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) } },
                            onFlip = { mutateSelectedClip { it.copy(flipHorizontal = !it.flipHorizontal) } },
                            onDuplicate = {
                                val c = selectedClip ?: return@EditToolPanel
                                val copy = c.copy(id = java.util.UUID.randomUUID().toString(), label = "${c.label} Copy")
                                mutateProject(project.copy(clips = project.clips + copy))
                            },
                            onDelete = {
                                if (project.clips.size > 1 && selectedClip != null) {
                                    val rem = project.clips.filterNot { it.id == selectedClip.id }
                                    mutateProject(project.copy(clips = rem))
                                    selectedClipId = rem.firstOrNull()?.id
                                }
                            }
                        )

                        EditorTool.TRANSITIONS -> TransitionsToolPanel(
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

                        EditorTool.EFFECTS -> EffectsToolPanel(
                            selected = selectedClip?.effect ?: EffectPreset.NONE,
                            intensity = selectedClip?.effectIntensity ?: 0.7f,
                            onSelect = { fx -> mutateSelectedClip { it.copy(effect = fx) } },
                            onIntensity = { v -> mutateSelectedClip { it.copy(effectIntensity = v) } }
                        )

                        EditorTool.FILTERS -> FiltersToolPanel(
                            selected = selectedClip?.filter ?: FilterPreset.NORMAL,
                            adjustment = selectedClip?.adjustment ?: AdjustmentConfig(),
                            onSelect = { f -> mutateSelectedClip { it.copy(filter = f) } },
                            onAdjust = { a -> mutateSelectedClip { it.copy(adjustment = a) } }
                        )

                        EditorTool.CUTOUT -> CutoutToolPanel(
                            clip = selectedClip,
                            isLoading = cutoutLoading,
                            statusText = cutoutStatus,
                            onModeSelect = { mode -> mutateSelectedClip { it.copy(cutout = it.cutout.copy(mode = mode)) } },
                            onKeyColor = { hex -> mutateSelectedClip { it.copy(cutout = it.cutout.copy(keyColorHex = hex)) } },
                            onBgColor = { hex -> mutateSelectedClip { it.copy(cutout = it.cutout.copy(backgroundColorHex = hex)) } },
                            onSimilarity = { s -> mutateSelectedClip { it.copy(cutout = it.cutout.copy(similarity = s)) } },
                            onRunAiCutout = {
                                val clip = selectedClip ?: return@CutoutToolPanel
                                cutoutLoading = true
                                cutoutStatus = "Running Nano Banana 3 cutout..."
                                scope.launch {
                                    val bmp = MediaUtils.extractFrameBitmap(context, Uri.parse(clip.uriString), clip.trimStartMs + activeLocalMs, clip.isImage)
                                    if (bmp == null) {
                                        cutoutLoading = false
                                        cutoutStatus = "Could not extract frame."
                                        return@launch
                                    }
                                    val res = apiClient.extractSubjectCutout(settings.apiKey, settings.imageModel, bmp)
                                    cutoutLoading = false
                                    res.onSuccess { out ->
                                        cutoutStatus = "AI Cutout applied!"
                                        mutateSelectedClip {
                                            it.copy(cutout = it.cutout.copy(mode = CutoutMode.AI_CUTOUT, aiCutoutUri = out.uriString))
                                        }
                                    }.onFailure { err ->
                                        cutoutStatus = err.message
                                    }
                                }
                            }
                        )

                        EditorTool.TEXT -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { showAddTextDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black),
                                    modifier = Modifier.height(36.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Text", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { onOpenAiStudio(2) },
                                    modifier = Modifier.height(36.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(14.dp), tint = AccentPurple)
                                    Spacer(Modifier.width(4.dp))
                                    Text("AI Hooks", color = TextPrimary, fontSize = 12.sp)
                                }
                            }
                            Text(
                                "Drag text directly on the preview screen to position it.",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }

                        EditorTool.AUDIO -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { audioPicker.launch("audio/*") },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentPurple, contentColor = Color.White),
                                modifier = Modifier.height(38.dp)
                            ) {
                                Icon(Icons.Rounded.LibraryMusic, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Music / Audio", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Text("${project.audioTracks.size} track(s)", color = TextSecondary, fontSize = 12.sp)
                        }

                        EditorTool.RATIO -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AspectRatioOption.entries.forEach { r ->
                                FilterChip(
                                    selected = project.aspectRatio == r,
                                    onClick = { mutateProject(project.copy(aspectRatio = r)) },
                                    label = { Text(r.label, fontWeight = FontWeight.SemiBold) }
                                )
                            }
                        }

                        EditorTool.AI -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onOpenAiStudio(0) },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentPink, contentColor = Color.White)
                            ) { Text("Omni Video", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            Button(
                                onClick = { onOpenAiStudio(1) },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black)
                            ) { Text("Nano Banana", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            Button(
                                onClick = { onOpenAiStudio(2) },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentPurple, contentColor = Color.White)
                            ) { Text("Captions", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        // BOTTOM CAPCUT TOOLBAR
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E0F15))
                .padding(vertical = 8.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(EditorTool.entries) { tool ->
                val isSelected = activeTool == tool
                Column(
                    modifier = Modifier
                        .width(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) SurfaceElevated else Color.Transparent)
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
                        tint = if (isSelected) AccentTeal else if (tool == EditorTool.AI) AccentPink else TextSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.height(2.dp))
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
            title = { Text("Add Text Overlay", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = textValue,
                        onValueChange = { textValue = it },
                        label = { Text("Caption / Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("#FFFFFF", "#00E5CC", "#FFD60A", "#FF3B6B").forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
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
private fun EditToolPanel(
    clip: VideoClip?,
    onSplit: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onRotate: () -> Unit,
    onFlip: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { ActionPill("Split", Icons.Rounded.CallSplit, onSplit) }
            item { ActionPill("Rotate", Icons.Rounded.RotateRight, onRotate) }
            item { ActionPill("Mirror", Icons.Rounded.Flip, onFlip) }
            item { ActionPill("Copy", Icons.Rounded.ContentCopy, onDuplicate) }
            item { ActionPill("Delete", Icons.Rounded.DeleteOutline, onDelete, tint = AccentPink) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Speed ${(clip?.speed ?: 1f)}x", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(82.dp))
            Slider(
                value = clip?.speed ?: 1f,
                onValueChange = { onSpeedChange(((it * 4).roundToInt() / 4f).coerceIn(0.25f, 3.0f)) },
                valueRange = 0.25f..3.0f,
                colors = SliderDefaults.colors(thumbColor = AccentTeal, activeTrackColor = AccentTeal),
                modifier = Modifier.weight(1f).height(24.dp)
            )
        }
    }
}

@Composable
private fun TransitionsToolPanel(
    selected: TransitionType,
    durationMs: Long,
    onSelect: (TransitionType) -> Unit,
    onDurationChange: (Long) -> Unit,
    onApplyAll: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
            Text("Dur ${durationMs / 1000f}s", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(64.dp))
            Slider(
                value = durationMs.toFloat(),
                onValueChange = { onDurationChange(it.toLong()) },
                valueRange = 200f..1500f,
                modifier = Modifier.weight(1f).height(22.dp),
                colors = SliderDefaults.colors(thumbColor = AccentTeal, activeTrackColor = AccentTeal)
            )
            TextButton(onClick = onApplyAll) { Text("Apply All", color = AccentTeal, fontSize = 11.sp) }
        }
    }
}

@Composable
private fun EffectsToolPanel(
    selected: EffectPreset,
    intensity: Float,
    onSelect: (EffectPreset) -> Unit,
    onIntensity: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(EffectPreset.entries) { fx ->
                FilterChip(
                    selected = selected == fx,
                    onClick = { onSelect(fx) },
                    label = { Text(fx.label, fontSize = 11.sp) }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Power ${(intensity * 100).toInt()}%", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(74.dp))
            Slider(
                value = intensity,
                onValueChange = onIntensity,
                valueRange = 0.1f..1.0f,
                modifier = Modifier.weight(1f).height(22.dp),
                colors = SliderDefaults.colors(thumbColor = AccentPink, activeTrackColor = AccentPink)
            )
        }
    }
}

@Composable
private fun FiltersToolPanel(
    selected: FilterPreset,
    adjustment: AdjustmentConfig,
    onSelect: (FilterPreset) -> Unit,
    onAdjust: (AdjustmentConfig) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(FilterPreset.entries) { f ->
                FilterChip(
                    selected = selected == f,
                    onClick = { onSelect(f) },
                    label = { Text(f.label, fontSize = 11.sp) }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Contrast", color = TextSecondary, fontSize = 10.sp)
            Slider(
                value = adjustment.contrast,
                onValueChange = { onAdjust(adjustment.copy(contrast = it)) },
                valueRange = 0.6f..1.6f,
                modifier = Modifier.weight(1f).height(20.dp),
                colors = SliderDefaults.colors(thumbColor = AccentTeal, activeTrackColor = AccentTeal)
            )
            Text("Sat", color = TextSecondary, fontSize = 10.sp)
            Slider(
                value = adjustment.saturation,
                onValueChange = { onAdjust(adjustment.copy(saturation = it)) },
                valueRange = 0f..2.0f,
                modifier = Modifier.weight(1f).height(20.dp),
                colors = SliderDefaults.colors(thumbColor = AccentAmber, activeTrackColor = AccentAmber)
            )
        }
    }
}

@Composable
private fun CutoutToolPanel(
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
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CutoutMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { onModeSelect(m) },
                    label = { Text(m.label, fontSize = 11.sp) }
                )
            }
            if (mode == CutoutMode.AI_CUTOUT) {
                Button(
                    onClick = onRunAiCutout,
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(if (isLoading) "Working..." else "Extract PNG", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (mode == CutoutMode.CHROMA_KEY) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Key:", color = TextSecondary, fontSize = 10.sp)
                listOf("#00FF00", "#0066FF", "#000000").forEach { hex ->
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(android.graphics.Color.parseColor(hex)))
                            .border(if (clip?.cutout?.keyColorHex == hex) 2.dp else 1.dp, Color.White, CircleShape)
                            .clickable { onKeyColor(hex) }
                    )
                }
                Slider(
                    value = clip?.cutout?.similarity ?: 0.38f,
                    onValueChange = onSimilarity,
                    valueRange = 0.08f..0.80f,
                    modifier = Modifier.weight(1f).height(20.dp),
                    colors = SliderDefaults.colors(thumbColor = AccentTeal, activeTrackColor = AccentTeal)
                )
                Text("BG:", color = TextSecondary, fontSize = 10.sp)
                listOf("#14151C", "#FF3B6B", "#8B5CF6").forEach { hex ->
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(android.graphics.Color.parseColor(hex)))
                            .clickable { onBgColor(hex) }
                    )
                }
            }
        }
        statusText?.let { Text(it, color = AccentTeal, fontSize = 10.sp, maxLines = 1) }
    }
}

@Composable
private fun ActionPill(label: String, icon: ImageVector, onClick: () -> Unit, tint: Color = TextPrimary) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}
