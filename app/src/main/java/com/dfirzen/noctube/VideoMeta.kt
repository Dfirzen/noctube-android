package com.dfirzen.noctube

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Metadados do vídeo para a prévia (título, canal, duração, miniatura). */
data class VideoMeta(
    val title: String,
    val uploader: String?,
    val durationSec: Long,
    val thumbnailUrl: String?,
    val formats: List<FormatInfo>,
    val extractorKey: String? = null,
    val hasSubtitles: Boolean = false,
    @Transient var thumbnail: Bitmap? = null
) {
    data class FormatInfo(
        val height: Int,
        val ext: String?,
        val vcodec: String?,
        val acodec: String?,
        val tbrKbps: Double,
        val abrKbps: Double,
        val fileSize: Long,
        val fileSizeApprox: Long
    ) {
        val hasVideo: Boolean get() = !vcodec.isNullOrBlank() && vcodec != "none"
        val hasAudio: Boolean get() = !acodec.isNullOrBlank() && acodec != "none"
        val isAudioOnly: Boolean get() = !hasVideo && hasAudio
    }

    /** Nenhuma trilha de vídeo, mas há áudio (SoundCloud e afins). */
    val isAudioOnlyContent: Boolean
        get() = formats.isNotEmpty() && formats.none { it.hasVideo } &&
            formats.any { it.hasAudio }

    val hasVideoContent: Boolean get() = formats.any { it.hasVideo }

    fun durationLabel(): String {
        if (durationSec <= 0) return ""
        val h = durationSec / 3600
        val m = (durationSec % 3600) / 60
        val s = durationSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    companion object {
        /** Interpreta a saída de `--dump-single-json` do yt-dlp. */
        fun fromJson(json: String): VideoMeta? {
            // A saída pode ter linhas de aviso antes do JSON.
            val start = json.indexOf('{')
            if (start < 0) return null
            val root = runCatching { JSONObject(json.substring(start)) }.getOrNull()
                ?: return null
            // Playlist devolve entries; pegamos o primeiro vídeo.
            val obj = root.optJSONArray("entries")?.optJSONObject(0) ?: root
            val title = obj.optString("title").ifBlank { obj.optString("fulltitle") }
                .ifBlank { obj.optString("alt_title") }
                .ifBlank { "Conteúdo sem título" }
            val formats = mutableListOf<FormatInfo>()
            val arr = obj.optJSONArray("formats")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val f = arr.optJSONObject(i) ?: continue
                    formats += FormatInfo(
                        height = f.optInt("height", 0),
                        ext = f.optString("ext").ifBlank { null },
                        vcodec = f.optString("vcodec").ifBlank { null },
                        acodec = f.optString("acodec").ifBlank { null },
                        tbrKbps = f.optDouble("tbr", 0.0),
                        abrKbps = f.optDouble("abr", 0.0),
                        fileSize = f.optLong("filesize", 0),
                        fileSizeApprox = f.optLong("filesize_approx", 0)
                    )
                }
            }
            // Miniatura: campo direto ou a maior da lista `thumbnails`.
            var thumbnail = obj.optString("thumbnail").ifBlank { null }
            if (thumbnail == null) {
                val thumbs = obj.optJSONArray("thumbnails")
                var bestWidth = -1
                if (thumbs != null) {
                    for (i in 0 until thumbs.length()) {
                        val t = thumbs.optJSONObject(i) ?: continue
                        val u = t.optString("url").ifBlank { null } ?: continue
                        val w = t.optInt("width", 0)
                        if (w >= bestWidth) { bestWidth = w; thumbnail = u }
                    }
                }
            }
            val subtitles = obj.optJSONObject("subtitles")
            val autoCaptions = obj.optJSONObject("automatic_captions")
            return VideoMeta(
                title = title,
                uploader = obj.optString("uploader").ifBlank {
                    obj.optString("channel").ifBlank {
                        obj.optString("creator").ifBlank {
                            obj.optString("artist").ifBlank { null }
                        }
                    }
                },
                durationSec = obj.optDouble("duration", 0.0).toLong(),
                thumbnailUrl = thumbnail,
                formats = formats,
                extractorKey = obj.optString("extractor_key").ifBlank {
                    obj.optString("extractor").ifBlank { null }
                },
                hasSubtitles = (subtitles != null && subtitles.length() > 0) ||
                    (autoCaptions != null && autoCaptions.length() > 0)
            )
        }

        /** Baixa a miniatura sem biblioteca de imagem (HttpURLConnection). */
        fun downloadThumbnail(url: String?): Bitmap? {
            if (url.isNullOrBlank()) return null
            return runCatching {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "Noctube/0.4")
                conn.inputStream.use { input ->
                    val bmp = BitmapFactory.decodeStream(input) ?: return null
                    val maxWidth = 720
                    if (bmp.width > maxWidth) {
                        val scale = maxWidth.toFloat() / bmp.width
                        Bitmap.createScaledBitmap(
                            bmp, maxWidth, (bmp.height * scale).toInt().coerceAtLeast(1), true
                        )
                    } else bmp
                }
            }.getOrNull()
        }
    }
}
