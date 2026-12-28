package com.cutflow.studio.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cutflow.studio.media.MediaUtils
import com.cutflow.studio.model.AiSettings
import com.cutflow.studio.model.ProjectData
import com.cutflow.studio.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun HomeScreen(
    projects: List<ProjectData>,
    settings: AiSettings,
    onNewProjectPickMedia: () -> Unit,
    onStartDemoProject: () -> Unit,
    onOpenProject: (ProjectData) -> Unit,
    onDeleteProject: (String) -> Unit,
    onOpenAiTool: (Int) -> Unit,
    onSaveSettings: (AiSettings) -> Unit
) {
    var showSettings by remember { mutableStateOf(false) }
    var activeBottomTab by remember { mutableIntStateOf(0) } // 0=Edit, 1=Templates, 2=AI Studio, 3=Me

    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            CapCutBottomNav(
                activeTab = activeBottomTab,
                onSelect = { tab ->
                    when (tab) {
                        0 -> activeBottomTab = 0
                        1 -> onStartDemoProject()
                        2 -> onOpenAiTool(0)
                        3 -> showSettings = true
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDark)
                .padding(padding)
                .statusBarsPadding()
        ) {
            // Exact CapCut Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCut,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "CutFlow",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(SurfaceElevated)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text("IN", color = AccentTeal, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // API status badge (subtle)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(SurfaceElevated)
                            .clickable { showSettings = true }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                null,
                                tint = if (settings.apiKey.isNotBlank()) AccentTeal else AccentAmber,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (settings.apiKey.isNotBlank()) "AI Ready" else "API Key",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    IconButton(onClick = { showSettings = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Settings, "Settings", tint = TextPrimary, modifier = Modifier.size(21.dp))
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                // Iconic CapCut "+ New project" cyan banner
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .height(106.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(CapCutCyanStart, CapCutCyanEnd)
                                )
                            )
                            .clickable { onNewProjectPickMedia() },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "New project",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "New project",
                                color = Color.Black,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Exact CapCut 4-Column Quick Tools Grid
                item {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CapCutToolTile("AI video", Icons.Rounded.AutoAwesome, "AI", AccentPink) { onOpenAiTool(0) }
                        CapCutToolTile("Nano Banana", Icons.Rounded.Brush, "NEW", AccentAmber) { onOpenAiTool(1) }
                        CapCutToolTile("Remove BG", Icons.Rounded.PersonRemove, null, AccentTeal) { onOpenAiTool(1) }
                        CapCutToolTile("Captions", Icons.Rounded.ClosedCaption, null, AccentPurple) { onOpenAiTool(2) }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CapCutToolTile("Demo edit", Icons.Rounded.PlayArrow, null, Color.White) { onStartDemoProject() }
                        CapCutToolTile("Enhance", Icons.Outlined.AutoFixHigh, null, Color.White) { onNewProjectPickMedia() }
                        CapCutToolTile("Audio", Icons.Outlined.MusicNote, null, Color.White) { onNewProjectPickMedia() }
                        CapCutToolTile("Settings", Icons.Outlined.Tune, null, Color.White) { showSettings = true }
                    }
                }

                // Projects Section Header (exact CapCut style)
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Projects",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "${projects.size} saved",
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                            Icon(Icons.Outlined.GridView, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                if (projects.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Outlined.VideoLibrary,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(34.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text("Your projects will appear here", color = TextSecondary, fontSize = 13.sp)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Tap New project or Demo edit to start",
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                } else {
                    items(projects, key = { it.id }) { project ->
                        CapCutProjectRow(
                            project = project,
                            onClick = { onOpenProject(project) },
                            onDelete = { onDeleteProject(project.id) }
                        )
                    }
                }
            }
        }
    }

    if (showSettings) {
        CapCutSettingsDialog(
            current = settings,
            onDismiss = { showSettings = false },
            onSave = {
                onSaveSettings(it)
                showSettings = false
            }
        )
    }
}

@Composable
private fun CapCutToolTile(
    label: String,
    icon: ImageVector,
    badge: String?,
    accent: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(78.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceDark)
                    .border(0.5.dp, BorderSubtle, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, label, tint = accent, modifier = Modifier.size(22.dp))
            }
            if (badge != null) {
                Box(
                    modifier = Modifier
                        .offset(x = 4.dp, y = (-3).dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (badge == "AI") AccentPink else AccentAmber)
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(badge, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun CapCutProjectRow(
    project: ProjectData,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val dateStr = remember(project.updatedAtMs) {
        SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(project.updatedAtMs))
    }
    val thumbUri = project.clips.firstOrNull()?.uriString

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (thumbUri != null) {
                AsyncImage(
                    model = Uri.parse(thumbUri),
                    contentDescription = project.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Rounded.MovieCreation, null, tint = TextMuted)
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = project.name,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "$dateStr  |  ${MediaUtils.formatTimeShort(project.totalDurationMs)}  |  ${project.aspectRatio.label}",
                color = TextMuted,
                fontSize = 11.sp
            )
        }

        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.MoreHoriz, contentDescription = "Options", tint = TextMuted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun CapCutBottomNav(
    activeTab: Int,
    onSelect: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().background(BgDark)) {
        HorizontalDivider(thickness = 0.5.dp, color = Color(0xFF1E1E22))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .navigationBarsPadding(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomNavItem("Edit", Icons.Rounded.ContentCut, activeTab == 0) { onSelect(0) }
            BottomNavItem("Templates", Icons.Outlined.SmartDisplay, activeTab == 1) { onSelect(1) }
            BottomNavItem("AI Studio", Icons.Rounded.AutoAwesome, activeTab == 2) { onSelect(2) }
            BottomNavItem("Me", Icons.Outlined.Person, activeTab == 3) { onSelect(3) }
        }
    }
}

@Composable
private fun BottomNavItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) TextPrimary else TextMuted,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = if (selected) TextPrimary else TextMuted,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun CapCutSettingsDialog(
    current: AiSettings,
    onDismiss: () -> Unit,
    onSave: (AiSettings) -> Unit
) {
    var apiKey by remember { mutableStateOf(current.apiKey) }
    var imageModel by remember { mutableStateOf(current.imageModel) }
    var showKey by remember { mutableStateOf(false) }

    val imageModels = listOf(
        "gemini-nano-banana-3" to "Nano Banana 3 (Best, Cutout PNG)",
        "gemini-nano-banana-2.1" to "Nano Banana 2.1 (Fast & Sharp)",
        "gemini-3.1-flash-lite-image" to "Nano Banana 2 Lite (Ultra-fast)"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Text("Gemini AI Settings", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Stored locally on your device only. Powers Omni 1.2 Flash video, Nano Banana images/cutouts, and Hinglish captions.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Gemini API Key") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                null,
                                tint = TextSecondary
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Image & Cutout Model", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                imageModels.forEach { (id, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (imageModel == id) SurfaceElevated else Color.Transparent)
                            .clickable { imageModel = id }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = imageModel == id,
                            onClick = { imageModel = id },
                            colors = RadioButtonDefaults.colors(selectedColor = AccentTeal)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(label, color = TextPrimary, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(current.copy(apiKey = apiKey, imageModel = imageModel)) },
                colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
