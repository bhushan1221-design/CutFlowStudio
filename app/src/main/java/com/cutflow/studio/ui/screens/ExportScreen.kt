package com.cutflow.studio.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.cutflow.studio.media.ExportCallback
import com.cutflow.studio.media.MediaUtils
import com.cutflow.studio.media.VideoExportEngine
import com.cutflow.studio.model.ExportResolution
import com.cutflow.studio.model.ProjectData
import com.cutflow.studio.ui.theme.*
import java.io.File

@Composable
fun ExportScreen(
    project: ProjectData,
    onChangeResolution: (ExportResolution) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val engine = remember(context) { VideoExportEngine(context) }

    var isExporting by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var outputFile by remember { mutableStateOf<File?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { engine.cancel() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, "Back", tint = TextPrimary)
            }
            Text("Export Video", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }

        Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(project.name, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    InfoBadge("Clips", "${project.clips.size}")
                    InfoBadge("Duration", MediaUtils.formatTimeMs(project.totalDurationMs))
                    InfoBadge("Ratio", project.aspectRatio.label)
                }

                Divider(color = BorderSubtle)

                Text("Resolution", color = TextSecondary, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExportResolution.entries.forEach { res ->
                        FilterChip(
                            selected = project.exportResolution == res,
                            onClick = { if (!isExporting) onChangeResolution(res) },
                            label = { Text(res.label, fontWeight = FontWeight.SemiBold) }
                        )
                    }
                }
                Text(
                    "Saves H.264 / AAC MP4 directly to Movies/CutFlow/ in your Android Gallery • Zero watermark.",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        if (isExporting) {
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Exporting MP4... $progress%", color = AccentTeal, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        color = AccentTeal,
                        trackColor = BorderSubtle
                    )
                    Text("Keep the app open while Media3 renders your video.", color = TextMuted, fontSize = 12.sp)
                }
            }
        }

        outputFile?.let { file ->
            Surface(
                color = AccentTeal.copy(alpha = 0.14f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = AccentTeal)
                        Spacer(Modifier.width(8.dp))
                        Text("Export Complete!", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("Saved to Gallery → Movies/CutFlow/${file.name}", color = TextSecondary, fontSize = 12.sp)
                    Button(
                        onClick = {
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file
                            )
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Share to Reels / Shorts / WhatsApp"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Rounded.Share, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Share Video", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        errorMsg?.let { err ->
            Surface(
                color = AccentPink.copy(alpha = 0.16f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(err, color = Color(0xFFFFB4C6), fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = {
                errorMsg = null
                outputFile = null
                progress = 0
                isExporting = true
                engine.exportProject(project, object : ExportCallback {
                    override fun onProgress(percent: Int) {
                        progress = percent
                    }

                    override fun onSuccess(exportedFile: File, galleryUri: android.net.Uri?) {
                        isExporting = false
                        outputFile = exportedFile
                    }

                    override fun onError(message: String) {
                        isExporting = false
                        errorMsg = message
                    }
                })
            },
            enabled = !isExporting && project.clips.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentTeal, contentColor = Color.Black)
        ) {
            Icon(Icons.Rounded.Download, null)
            Spacer(Modifier.width(8.dp))
            Text(
                if (isExporting) "Rendering..." else "Export ${project.exportResolution.label} MP4",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
private fun InfoBadge(label: String, value: String) {
    Column {
        Text(label, color = TextMuted, fontSize = 11.sp)
        Text(value, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
