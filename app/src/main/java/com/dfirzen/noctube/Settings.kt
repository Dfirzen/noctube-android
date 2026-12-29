package com.dfirzen.noctube

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Configurações de formato salvas (vídeo e áudio separados), persistentes.
 * A tela inicial só tem "Baixar vídeo" e "Baixar áudio"; a decisão técnica
 * mora aqui, feita uma vez em "Configurar formato" e lembrada depois.
 */
object FormatSettings {
    private const val PREFS = "noctube-settings"
    private const val KEY_VIDEO = "video_format"
    private const val KEY_AUDIO = "audio_format"

    val DEFAULT_VIDEO = CustomFormat() // melhor qualidade
    val DEFAULT_AUDIO = CustomFormat(audioCodec = "mp3", audioOnly = true)

    fun video(context: Context): CustomFormat {
        val raw = prefs(context).getString(KEY_VIDEO, null) ?: return DEFAULT_VIDEO
        return CustomFormat.decode(raw).copy(audioOnly = false)
    }

    fun audio(context: Context): CustomFormat {
        val raw = prefs(context).getString(KEY_AUDIO, null) ?: return DEFAULT_AUDIO
        return CustomFormat.decode(raw).copy(audioOnly = true)
    }

    fun save(context: Context, video: CustomFormat, audio: CustomFormat) {
        prefs(context).edit()
            .putString(KEY_VIDEO, video.copy(audioOnly = false).encode())
            .putString(KEY_AUDIO, audio.copy(audioOnly = true).encode())
            .apply()
    }

    fun restoreDefaults(context: Context) = save(context, DEFAULT_VIDEO, DEFAULT_AUDIO)

    fun videoSpec(context: Context): FormatSpec = FormatSpec.custom(video(context))
    fun audioSpec(context: Context): FormatSpec = FormatSpec.custom(audio(context))

    /** Linha única de resumo da tela inicial. */
    fun summaryLine(context: Context): String =
        "Vídeo: ${videoSummary(video(context))} · Áudio: ${audioSummary(audio(context))}"

    fun videoSummary(c: CustomFormat): String {
        if (c == DEFAULT_VIDEO) return "melhor qualidade"
        if (c.maxHeight == 0 && c.container == "mp4" && c.videoCodec == "h264" &&
            (c.audioCodec == "aac" || c.audioCodec == "m4a") && !c.subtitles
        ) return "MP4 compatível"
        val parts = mutableListOf<String>()
        parts += if (c.maxHeight > 0) "até ${c.maxHeight}p" else "melhor qualidade"
        if (c.container != "auto") parts += c.container.uppercase()
        when (c.videoCodec) {
            "h264" -> parts += "H.264"; "vp9" -> parts += "VP9"; "av1" -> parts += "AV1"
        }
        when (c.audioCodec) {
            "aac", "m4a" -> parts += "áudio AAC"; "opus" -> parts += "áudio Opus"
            "mp3" -> parts += "áudio MP3"
        }
        if (c.audioQualityKbps > 0) parts += "áudio ${c.audioQualityKbps} kbps"
        if (c.subtitles) parts += "legendas"
        return parts.joinToString(" · ")
    }

    fun audioSummary(c: CustomFormat): String {
        val format = when (c.audioCodec) {
            "mp3" -> "MP3"; "m4a" -> "M4A"; "aac" -> "AAC"; "opus" -> "Opus"
            else -> "automático"
        }
        val quality = if (c.audioQualityKbps > 0) "${c.audioQualityKbps} kbps"
        else "melhor qualidade"
        return "$format, $quality"
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Atualização inteligente do motor (yt-dlp): sem botão na tela. Antes de
 * baixar, se a última atualização tem mais de 14 dias, atualiza com rede de
 * segurança (backup + teste com vídeo conhecido + rollback). Se o YouTube
 * recusar (403/429/PO token), atualiza uma vez e repete a operação.
 */
object EngineUpdater {
    private const val PREFS = "noctube-engine"
    private const val KEY_LAST_UPDATE = "last_update_ms"
    const val STALE_AFTER_DAYS = 14L
    private const val TEST_VIDEO_URL = "https://www.youtube.com/watch?v=Tg-50gO2kLA"

    /** Motor já atualizado/verificado nesta sessão (evita loop de tentativas). */
    @Volatile var refreshedThisSession = false
        private set

    enum class Result { FRESH, UPDATED, ALREADY_UP_TO_DATE, FAILED }

    /** Data da última atualização; na primeira abertura, hoje é a base. */
    fun lastUpdateMs(context: Context): Long {
        val prefs = prefs(context)
        var value = prefs.getLong(KEY_LAST_UPDATE, 0L)
        if (value == 0L) {
            value = System.currentTimeMillis()
            prefs.edit().putLong(KEY_LAST_UPDATE, value).apply()
        }
        return value
    }

    fun daysSinceUpdate(context: Context): Long {
        val diff = System.currentTimeMillis() - lastUpdateMs(context)
        return TimeUnit.MILLISECONDS.toDays(diff).coerceAtLeast(0)
    }

    fun footerText(context: Context): String = when (val days = daysSinceUpdate(context)) {
        0L -> "Motor de download atualizado hoje"
        1L -> "Motor de download atualizado ontem"
        else -> "Motor de download atualizado há $days dias"
    }

    fun isStale(context: Context): Boolean = daysSinceUpdate(context) > STALE_AFTER_DAYS

    /**
     * Verifica as dependências antes do download. [onStage] recebe os textos
     * da jornada ("Atualizando o motor de download…" etc.). Nunca lança:
     * falha de atualização não bloqueia o download.
     */
    fun checkDependencies(context: Context, onStage: (String) -> Unit): Result {
        if (!isStale(context)) return Result.FRESH
        onStage("Atualizando o motor de download…")
        val result = forceUpdate(context)
        when (result) {
            Result.UPDATED, Result.ALREADY_UP_TO_DATE -> onStage("Motor atualizado ✓")
            Result.FAILED -> onStage(
                "Não consegui atualizar o motor agora. " +
                    "Vou tentar baixar com a versão atual."
            )
            Result.FRESH -> Unit
        }
        return result
    }

    /** Atualiza com backup, teste e rollback. Chamar fora da thread principal. */
    @Synchronized
    fun forceUpdate(context: Context): Result {
        val appContext = context.applicationContext
        return try {
            Engine.ensureInit(appContext)
            val backup = backup(appContext)
            val status = YoutubeDL.getInstance()
                .updateYoutubeDL(appContext, YoutubeDL.UpdateChannel.STABLE)
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> {
                    // Testa a versão nova com um vídeo conhecido antes de confiar.
                    try {
                        val testRequest =
                            com.yausername.youtubedl_android.YoutubeDLRequest(TEST_VIDEO_URL)
                        testRequest.addOption("--no-playlist")
                        testRequest.addOption("--simulate")
                        testRequest.addOption("--no-warnings")
                        YoutubeDL.getInstance().execute(testRequest, null, null)
                    } catch (testError: Exception) {
                        restore(appContext, backup)
                        DownloadJob.appendLog(
                            "yt-dlp novo falhou no teste; rollback feito: " +
                                (testError.message ?: testError.toString())
                        )
                        return Result.FAILED
                    }
                    markUpdated(appContext)
                    Result.UPDATED
                }
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> {
                    markUpdated(appContext)
                    Result.ALREADY_UP_TO_DATE
                }
                else -> Result.FAILED
            }
        } catch (e: Exception) {
            DownloadJob.appendLog(
                "Falha ao atualizar o yt-dlp: " + (e.message ?: e.toString())
            )
            Result.FAILED
        }
    }

    private fun markUpdated(context: Context) {
        refreshedThisSession = true
        prefs(context).edit()
            .putLong(KEY_LAST_UPDATE, System.currentTimeMillis())
            .apply()
    }

    private data class Backup(val binary: File?, val version: String?, val versionName: String?)

    private fun binaryFile(context: Context): File =
        File(File(context.noBackupFilesDir, "youtubedl-android"), "yt-dlp/yt-dlp")

    private fun backup(context: Context): Backup {
        val libPrefs = context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
        val binary = binaryFile(context)
        val copy = File(context.filesDir, "yt-dlp-backup")
        val saved = runCatching {
            if (binary.exists()) {
                binary.copyTo(copy, overwrite = true)
                copy
            } else null
        }.getOrNull()
        return Backup(
            saved,
            libPrefs.getString("dlpVersion", null),
            libPrefs.getString("dlpVersionName", null)
        )
    }

    private fun restore(context: Context, backup: Backup) {
        runCatching {
            val binary = binaryFile(context)
            if (backup.binary != null && backup.binary.exists()) {
                binary.parentFile?.mkdirs()
                backup.binary.copyTo(binary, overwrite = true)
            }
            val libPrefs =
                context.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
            libPrefs.edit().apply {
                if (backup.version != null) putString("dlpVersion", backup.version)
                else remove("dlpVersion")
                if (backup.versionName != null) putString("dlpVersionName", backup.versionName)
                else remove("dlpVersionName")
                apply()
            }
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
