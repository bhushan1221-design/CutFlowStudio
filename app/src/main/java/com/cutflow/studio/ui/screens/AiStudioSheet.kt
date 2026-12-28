package com.cutflow.studio.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cutflow.studio.ai.AiMediaResult
import com.cutflow.studio.ai.GeminiApiClient
import com.cutflow.studio.model.AiSettings
import com.cutflow.studio.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun AiStudioScreen(
    initialTab: Int = 0,
    settings: AiSettings,
    onClose: () -> Unit,
    onAddVideoClip: (AiMediaResult, String, Int) -> Unit,
    onAddImageAsClip: (AiMediaResult, String) -> Unit,
    onAddImageAsSticker: (AiMediaResult, String) -> Unit,
    onAddTextOverlay: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val apiClient = remember(context) { GeminiApiClient(context) }

    var selectedTab by remember { mutableIntStateOf(initialTab) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Omni Video state
    var videoPrompt by remember { mutableStateOf("Cinematic slow-motion shot of Mumbai Marine Drive at golden sunset with glowing city lights, smooth drone motion") }
    var videoDuration by remember { mutableFloatStateOf(6f) }
    var videoAspect by remember { mutableStateOf("9:16") }
    var videoRes by remember { mutableStateOf("720p") }
    var firstFrameUri by remember { mutableStateOf<Uri?>(null) }
    var lastFrameUri by remember { mutableStateOf<Uri?>(null) }
    var lastVideoResult by remember { mutableStateOf<AiMediaResult?>(null) }

    // Nano Banana state
    var imagePrompt by remember { mutableStateOf("Vibrant neon glowing fire wings sticker graphic, clean vector edges, Bollywood reel style") }
    var imageAspect by remember { mutableStateOf("1:1") }
    var transparentBg by remember { mutableStateOf(true) }
    var refImageUri by remember { mutableStateOf<Uri?>(null) }
    var lastImageResult by remember { mutableStateOf<AiMediaResult?>(null) }

    // Creator Copy state
    var copyTopic by remember { mutableStateOf("Travel reel from Goa sunset beaches with friends") }
    var copyLanguage by remember { mutableStateOf("Hinglish") }
    var copyResult by remember { mutableStateOf<String?>(null) }

    val firstFramePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) firstFrameUri = uri
    }
    val lastFramePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) lastFrameUri = uri
    }
    val refImgPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) refImageUri = uri
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Gemini AI Studio", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Omni 1.2 Flash • Nano Banana 3 • Gemini Helium", color = AccentTeal, fontSize = 11.sp)
            }
        }

        // Tabs
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = SurfaceDark,
            contentColor = AccentTeal
        ) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0; errorMsg = null }) {
                Row(modifier = Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Omni Video", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1; errorMsg = null }) {
                Row(modifier = Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Brush, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Nano Banana", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2; errorMsg = null }) {
                Row(modifier = Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Subtitles, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Captions", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (settings.apiKey.isBlank()) {
                Surface(
                    color = AccentAmber.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AccentAmber.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Key, null, tint = AccentAmber)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Add your Gemini API key in Home → Settings to run Omni Video & Nano Banana generations.",
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            when (selectedTab) {
                0 -> {
                    // Gemini Omni 1.2 Flash Video Generator
                    Text("Prompt (Text or Image → Video)", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = videoPrompt,
                        onValueChange = { videoPrompt = it },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Describe the video scene, camera movement, and mood...") }
                    )

                    // Optional Keyframes
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { firstFramePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Image, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (firstFrameUri != null) "Start Set ✓" else "First Frame", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { lastFramePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Filter, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (lastFrameUri != null) "End Set ✓" else "Last Frame", fontSize = 12.sp)
                        }
                    }

                    // Duration
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Duration", color = TextSecondary, fontSize = 13.sp)
                        Text("${videoDuration.toInt()}s", color = AccentTeal, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = videoDuration,
                        onValueChange = { videoDuration = it },
                        valueRange = 3f..10f,
                        steps = 6,
                        colors = SliderDefaults.colors(thumbColor = AccentTeal, activeTrackColor = AccentTeal)
                    )

                    // Aspect & Resolution chips
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("9:16", "16:9").forEach { ar ->
                            FilterChip(
                                selected = videoAspect == ar,
                                onClick = { videoAspect = ar },
                                label = { Text(ar) }
                            )
                        }
                        listOf("360p", "720p", "1080p").forEach { r ->
                            FilterChip(
                                selected = videoRes == r,
                                onClick = { videoRes = r },
                                label = { Text(r) }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            errorMsg = null
                            isLoading = true
                            scope.launch {
                                val res = apiClient.generateOmniVideo(
                                    apiKey = settings.apiKey,
                                    model = settings.videoModel,
                                    prompt = videoPrompt,
                                    durationSeconds = videoDuration.toInt(),
                                    aspectRatio = videoAspect,
                                    resolution = videoRes,
                                    firstFrameUri = firstFrameUri,
                                    lastFrameUri = lastFrameUri
                                )
                                isLoading = false
                                res.onSuccess { lastVideoResult = it }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                        enabled = !isLoading && videoPrompt.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentPink, contentColor = Color.White)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Generating with Omni 1.2 Flash...")
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Generate AI Video", fontWeight = FontWeight.Bold)
                        }
                    }

                    lastVideoResult?.let { result ->
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.CheckCircle, null, tint = AccentTeal)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Video Ready: ${result.file.name}", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                }
                                Text("Saved locally (${result.file.length() / 1024} KB)", color = TextSecondary, fontSize = 12.sp)
                                Button(
                                    onClick = { onAddVideoClip(result, "AI Omni Clip", videoDuration.toInt()) },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black)
                                ) {
                                    Icon(Icons.Rounded.AddToQueue, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Add to Timeline", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // Nano Banana 3 / 2.1 Image & Transparent Sticker Generator
                    Text("Nano Banana Prompt (${settings.imageModel})", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = imagePrompt,
                        onValueChange = { imagePrompt = it },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Describe a sticker, cutout, B-roll background, or thumbnail...") }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Transparent Background (Cutout PNG)", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("Best with Nano Banana 3 for stickers & overlays", color = TextMuted, fontSize = 11.sp)
                        }
                        Switch(
                            checked = transparentBg,
                            onCheckedChange = { transparentBg = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = AccentTeal)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("1:1", "9:16", "16:9").forEach { ar ->
                            FilterChip(
                                selected = imageAspect == ar,
                                onClick = { imageAspect = ar },
                                label = { Text(ar) }
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            refImgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) {
                            Icon(Icons.Rounded.AddPhotoAlternate, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (refImageUri != null) "Ref ✓" else "Ref Img", fontSize = 12.sp)
                        }
                    }

                    Button(
                        onClick = {
                            errorMsg = null
                            isLoading = true
                            scope.launch {
                                val res = apiClient.generateNanoBananaImage(
                                    apiKey = settings.apiKey,
                                    model = settings.imageModel,
                                    prompt = imagePrompt,
                                    aspectRatio = imageAspect,
                                    transparentBackground = transparentBg,
                                    imageSize = "1K",
                                    referenceImageUri = refImageUri
                                )
                                isLoading = false
                                res.onSuccess { lastImageResult = it }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                        enabled = !isLoading && imagePrompt.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Generating with Nano Banana...")
                        } else {
                            Icon(Icons.Rounded.Brush, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Generate with Nano Banana", fontWeight = FontWeight.Bold)
                        }
                    }

                    lastImageResult?.let { result ->
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                AsyncImage(
                                    model = result.file,
                                    contentDescription = "Nano Banana Output",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF232533)),
                                    contentScale = ContentScale.Fit
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onAddImageAsSticker(result, "Nano Sticker") },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black)
                                    ) {
                                        Text("Add as Sticker", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { onAddImageAsClip(result, "Nano Scene") },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Add as Clip", fontSize = 12.sp, color = TextPrimary)
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    // Creator Hooks / Captions (India friendly)
                    Text("Reel / Short Topic", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = copyTopic,
                        onValueChange = { copyTopic = it },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Hinglish", "Hindi", "English").forEach { lang ->
                            FilterChip(
                                selected = copyLanguage == lang,
                                onClick = { copyLanguage = lang },
                                label = { Text(lang) }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            errorMsg = null
                            isLoading = true
                            scope.launch {
                                val res = apiClient.generateCreatorCopy(
                                    apiKey = settings.apiKey,
                                    model = settings.textModel,
                                    topic = copyTopic,
                                    language = copyLanguage
                                )
                                isLoading = false
                                res.onSuccess { copyResult = it }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                        enabled = !isLoading && copyTopic.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentPurple, contentColor = Color.White)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Writing hooks...")
                        } else {
                            Icon(Icons.Rounded.Subtitles, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Generate Hooks & Hashtags", fontWeight = FontWeight.Bold)
                        }
                    }

                    copyResult?.let { txt ->
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(txt, color = TextPrimary, fontSize = 13.sp, lineHeight = 19.sp)
                                Button(
                                    onClick = {
                                        val firstLine = txt.lines().firstOrNull { it.isNotBlank() }?.take(60) ?: "Watch till the end!"
                                        onAddTextOverlay(firstLine)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black)
                                ) {
                                    Text("Insert First Hook as Text Overlay", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            errorMsg?.let { err ->
                Surface(
                    color = AccentPink.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        color = Color(0xFFFFB4C6),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}
