package com.cutflow.studio.model

import java.util.UUID

enum class AspectRatioOption(val label: String, val ratio: Float, val widthRef: Int, val heightRef: Int) {
    PORTRAIT_9_16("9:16", 9f / 16f, 1080, 1920),
    LANDSCAPE_16_9("16:9", 16f / 9f, 1920, 1080),
    SQUARE_1_1("1:1", 1f, 1080, 1080),
    PORTRAIT_4_5("4:5", 4f / 5f, 1080, 1350)
}

enum class ExportResolution(val label: String, val heightPx: Int) {
    HD_720("720p", 720),
    FHD_1080("1080p", 1080),
    UHD_4K("4K", 2160)
}

enum class TransitionType(val label: String, val shortCode: String) {
    NONE("None", "CUT"),
    FADE("Fade", "FD"),
    SLIDE_LEFT("Slide L", "SL"),
    SLIDE_RIGHT("Slide R", "SR"),
    ZOOM_IN("Zoom In", "ZI"),
    ZOOM_OUT("Zoom Out", "ZO"),
    FLASH_WHITE("Flash", "FL"),
    DIP_BLACK("Dip Black", "DB"),
    SPIN("Spin", "SP"),
    WIPE_RIGHT("Wipe", "WP")
}

enum class FilterPreset(val label: String) {
    NORMAL("Original"),
    VIVID("Vivid"),
    CINEMATIC("Cinema"),
    BOLLYWOOD("Bollywood"),
    GOLDEN("Golden"),
    WARM("Warm"),
    COOL("Cool"),
    VINTAGE("Vintage"),
    CYBERPUNK("Cyber"),
    BW("B&W")
}

enum class EffectPreset(val label: String) {
    NONE("None"),
    ZOOM_PULSE("Zoom Pulse"),
    GLITCH("Glitch"),
    VHS("VHS Retro"),
    NEON_GLOW("Neon Glow"),
    SHAKE("Beat Shake"),
    FLASH_BEAT("Flash Beat"),
    VIGNETTE("Vignette"),
    FILM_GRAIN("Film Grain"),
    CHROMATIC("RGB Split")
}

enum class CutoutMode(val label: String) {
    NONE("Off"),
    CHROMA_KEY("Chroma Key"),
    AI_CUTOUT("AI Cutout")
}

enum class TextAnimation(val label: String) {
    NONE("Static"),
    FADE("Fade"),
    POP("Pop"),
    SLIDE_UP("Slide Up")
}

data class CutoutConfig(
    val mode: CutoutMode = CutoutMode.NONE,
    val keyColorHex: String = "#00FF00",
    val similarity: Float = 0.38f,
    val smoothness: Float = 0.12f,
    val backgroundColorHex: String = "#14151C",
    val aiCutoutUri: String? = null
)

data class AdjustmentConfig(
    val brightness: Float = 0f,     // -0.5 to 0.5
    val contrast: Float = 1f,       // 0.5 to 1.8
    val saturation: Float = 1f,     // 0.0 to 2.0
    val warmth: Float = 0f          // -0.5 to 0.5
)

data class VideoClip(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val label: String = "Clip",
    val isImage: Boolean = false,
    val sourceDurationMs: Long = 5000L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 5000L,
    val speed: Float = 1.0f,
    val volume: Float = 1.0f,
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val transitionAfter: TransitionType = TransitionType.NONE,
    val transitionDurationMs: Long = 500L,
    val filter: FilterPreset = FilterPreset.NORMAL,
    val effect: EffectPreset = EffectPreset.NONE,
    val effectIntensity: Float = 0.7f,
    val adjustment: AdjustmentConfig = AdjustmentConfig(),
    val cutout: CutoutConfig = CutoutConfig()
) {
    val effectiveDurationMs: Long
        get() {
            val raw = (trimEndMs - trimStartMs).coerceAtLeast(300L)
            return (raw / speed.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(300L)
        }
}

data class TextOverlay(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val startMs: Long = 0L,
    val endMs: Long = 4000L,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.75f,
    val colorHex: String = "#FFFFFF",
    val bgHex: String = "#80000000",
    val fontSizeSp: Float = 22f,
    val bold: Boolean = true,
    val animation: TextAnimation = TextAnimation.POP
)

data class StickerOverlay(
    val id: String = UUID.randomUUID().toString(),
    val imageUri: String,
    val label: String = "AI Sticker",
    val startMs: Long = 0L,
    val endMs: Long = 4000L,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.35f,
    val scale: Float = 1.0f
)

data class AudioTrack(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val name: String = "Audio Track",
    val volume: Float = 0.8f,
    val muted: Boolean = false,
    val durationMs: Long = 10000L
)

data class ProjectData(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Untitled Project",
    val clips: List<VideoClip> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
    val stickerOverlays: List<StickerOverlay> = emptyList(),
    val audioTracks: List<AudioTrack> = emptyList(),
    val aspectRatio: AspectRatioOption = AspectRatioOption.PORTRAIT_9_16,
    val exportResolution: ExportResolution = ExportResolution.FHD_1080,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val totalDurationMs: Long
        get() = clips.sumOf { it.effectiveDurationMs }.coerceAtLeast(1000L)
}

data class AiSettings(
    val apiKey: String = "",
    val imageModel: String = "gemini-nano-banana-3",
    val videoModel: String = "gemini-omni-1.2-flash",
    val textModel: String = "gemini-helium"
)
