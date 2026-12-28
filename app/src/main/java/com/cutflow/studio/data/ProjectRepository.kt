package com.cutflow.studio.data

import android.content.Context
import com.cutflow.studio.model.*
import org.json.JSONArray
import org.json.JSONObject

class ProjectRepository(context: Context) {
    private val prefs = context.getSharedPreferences("cutflow_studio_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): AiSettings {
        return AiSettings(
            apiKey = prefs.getString("gemini_api_key", "") ?: "",
            imageModel = prefs.getString("gemini_image_model", "gemini-nano-banana-3") ?: "gemini-nano-banana-3",
            videoModel = prefs.getString("gemini_video_model", "gemini-omni-1.2-flash") ?: "gemini-omni-1.2-flash",
            textModel = prefs.getString("gemini_text_model", "gemini-helium") ?: "gemini-helium"
        )
    }

    fun saveSettings(settings: AiSettings) {
        prefs.edit()
            .putString("gemini_api_key", settings.apiKey.trim())
            .putString("gemini_image_model", settings.imageModel)
            .putString("gemini_video_model", settings.videoModel)
            .putString("gemini_text_model", settings.textModel)
            .apply()
    }

    fun loadProjects(): List<ProjectData> {
        val raw = prefs.getString("projects_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { projectFromJson(arr.getJSONObject(it)) }
                .sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    fun saveProject(project: ProjectData) {
        val current = loadProjects().filterNot { it.id == project.id }.toMutableList()
        current.add(0, project.copy(updatedAtMs = System.currentTimeMillis()))
        persistProjects(current)
    }

    fun deleteProject(projectId: String) {
        val updated = loadProjects().filterNot { it.id == projectId }
        persistProjects(updated)
    }

    private fun persistProjects(projects: List<ProjectData>) {
        val arr = JSONArray()
        projects.forEach { arr.put(projectToJson(it)) }
        prefs.edit().putString("projects_json", arr.toString()).apply()
    }

    private fun projectToJson(p: ProjectData): JSONObject {
        return JSONObject().apply {
            put("id", p.id)
            put("name", p.name)
            put("aspectRatio", p.aspectRatio.name)
            put("exportResolution", p.exportResolution.name)
            put("updatedAtMs", p.updatedAtMs)

            put("clips", JSONArray().apply {
                p.clips.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("uriString", c.uriString)
                        put("label", c.label)
                        put("isImage", c.isImage)
                        put("sourceDurationMs", c.sourceDurationMs)
                        put("trimStartMs", c.trimStartMs)
                        put("trimEndMs", c.trimEndMs)
                        put("speed", c.speed.toDouble())
                        put("volume", c.volume.toDouble())
                        put("rotationDegrees", c.rotationDegrees)
                        put("flipHorizontal", c.flipHorizontal)
                        put("transitionAfter", c.transitionAfter.name)
                        put("transitionDurationMs", c.transitionDurationMs)
                        put("filter", c.filter.name)
                        put("effect", c.effect.name)
                        put("effectIntensity", c.effectIntensity.toDouble())
                        put("brightness", c.adjustment.brightness.toDouble())
                        put("contrast", c.adjustment.contrast.toDouble())
                        put("saturation", c.adjustment.saturation.toDouble())
                        put("warmth", c.adjustment.warmth.toDouble())
                        put("cutoutMode", c.cutout.mode.name)
                        put("keyColorHex", c.cutout.keyColorHex)
                        put("similarity", c.cutout.similarity.toDouble())
                        put("smoothness", c.cutout.smoothness.toDouble())
                        put("backgroundColorHex", c.cutout.backgroundColorHex)
                        put("aiCutoutUri", c.cutout.aiCutoutUri ?: JSONObject.NULL)
                    })
                }
            })

            put("texts", JSONArray().apply {
                p.textOverlays.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("text", t.text)
                        put("startMs", t.startMs)
                        put("endMs", t.endMs)
                        put("xFraction", t.xFraction.toDouble())
                        put("yFraction", t.yFraction.toDouble())
                        put("colorHex", t.colorHex)
                        put("bgHex", t.bgHex)
                        put("fontSizeSp", t.fontSizeSp.toDouble())
                        put("bold", t.bold)
                        put("animation", t.animation.name)
                    })
                }
            })

            put("stickers", JSONArray().apply {
                p.stickerOverlays.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("imageUri", s.imageUri)
                        put("label", s.label)
                        put("startMs", s.startMs)
                        put("endMs", s.endMs)
                        put("xFraction", s.xFraction.toDouble())
                        put("yFraction", s.yFraction.toDouble())
                        put("scale", s.scale.toDouble())
                    })
                }
            })

            put("audios", JSONArray().apply {
                p.audioTracks.forEach { a ->
                    put(JSONObject().apply {
                        put("id", a.id)
                        put("uriString", a.uriString)
                        put("name", a.name)
                        put("volume", a.volume.toDouble())
                        put("muted", a.muted)
                        put("durationMs", a.durationMs)
                    })
                }
            })
        }
    }

    private fun projectFromJson(o: JSONObject): ProjectData {
        val clipsArr = o.optJSONArray("clips") ?: JSONArray()
        val clips = (0 until clipsArr.length()).map { i ->
            val c = clipsArr.getJSONObject(i)
            VideoClip(
                id = c.getString("id"),
                uriString = c.getString("uriString"),
                label = c.optString("label", "Clip"),
                isImage = c.optBoolean("isImage", false),
                sourceDurationMs = c.optLong("sourceDurationMs", 5000L),
                trimStartMs = c.optLong("trimStartMs", 0L),
                trimEndMs = c.optLong("trimEndMs", 5000L),
                speed = c.optDouble("speed", 1.0).toFloat(),
                volume = c.optDouble("volume", 1.0).toFloat(),
                rotationDegrees = c.optInt("rotationDegrees", 0),
                flipHorizontal = c.optBoolean("flipHorizontal", false),
                transitionAfter = enumOrDefault(c.optString("transitionAfter"), TransitionType.NONE),
                transitionDurationMs = c.optLong("transitionDurationMs", 500L),
                filter = enumOrDefault(c.optString("filter"), FilterPreset.NORMAL),
                effect = enumOrDefault(c.optString("effect"), EffectPreset.NONE),
                effectIntensity = c.optDouble("effectIntensity", 0.7).toFloat(),
                adjustment = AdjustmentConfig(
                    brightness = c.optDouble("brightness", 0.0).toFloat(),
                    contrast = c.optDouble("contrast", 1.0).toFloat(),
                    saturation = c.optDouble("saturation", 1.0).toFloat(),
                    warmth = c.optDouble("warmth", 0.0).toFloat()
                ),
                cutout = CutoutConfig(
                    mode = enumOrDefault(c.optString("cutoutMode"), CutoutMode.NONE),
                    keyColorHex = c.optString("keyColorHex", "#00FF00"),
                    similarity = c.optDouble("similarity", 0.38).toFloat(),
                    smoothness = c.optDouble("smoothness", 0.12).toFloat(),
                    backgroundColorHex = c.optString("backgroundColorHex", "#14151C"),
                    aiCutoutUri = if (c.isNull("aiCutoutUri")) null else c.optString("aiCutoutUri")
                )
            )
        }

        val textsArr = o.optJSONArray("texts") ?: JSONArray()
        val texts = (0 until textsArr.length()).map { i ->
            val t = textsArr.getJSONObject(i)
            TextOverlay(
                id = t.getString("id"),
                text = t.getString("text"),
                startMs = t.optLong("startMs", 0L),
                endMs = t.optLong("endMs", 4000L),
                xFraction = t.optDouble("xFraction", 0.5).toFloat(),
                yFraction = t.optDouble("yFraction", 0.75).toFloat(),
                colorHex = t.optString("colorHex", "#FFFFFF"),
                bgHex = t.optString("bgHex", "#80000000"),
                fontSizeSp = t.optDouble("fontSizeSp", 22.0).toFloat(),
                bold = t.optBoolean("bold", true),
                animation = enumOrDefault(t.optString("animation"), TextAnimation.POP)
            )
        }

        val stickersArr = o.optJSONArray("stickers") ?: JSONArray()
        val stickers = (0 until stickersArr.length()).map { i ->
            val s = stickersArr.getJSONObject(i)
            StickerOverlay(
                id = s.getString("id"),
                imageUri = s.getString("imageUri"),
                label = s.optString("label", "AI Sticker"),
                startMs = s.optLong("startMs", 0L),
                endMs = s.optLong("endMs", 4000L),
                xFraction = s.optDouble("xFraction", 0.5).toFloat(),
                yFraction = s.optDouble("yFraction", 0.35).toFloat(),
                scale = s.optDouble("scale", 1.0).toFloat()
            )
        }

        val audiosArr = o.optJSONArray("audios") ?: JSONArray()
        val audios = (0 until audiosArr.length()).map { i ->
            val a = audiosArr.getJSONObject(i)
            AudioTrack(
                id = a.getString("id"),
                uriString = a.getString("uriString"),
                name = a.optString("name", "Audio"),
                volume = a.optDouble("volume", 0.8).toFloat(),
                muted = a.optBoolean("muted", false),
                durationMs = a.optLong("durationMs", 10000L)
            )
        }

        return ProjectData(
            id = o.getString("id"),
            name = o.optString("name", "Untitled Project"),
            clips = clips,
            textOverlays = texts,
            stickerOverlays = stickers,
            audioTracks = audios,
            aspectRatio = enumOrDefault(o.optString("aspectRatio"), AspectRatioOption.PORTRAIT_9_16),
            exportResolution = enumOrDefault(o.optString("exportResolution"), ExportResolution.FHD_1080),
            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
        )
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String, default: T): T {
        return runCatching { enumValueOf<T>(name) }.getOrDefault(default)
    }
}
