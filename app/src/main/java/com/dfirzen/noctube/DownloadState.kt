package com.dfirzen.noctube

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

/** Inicialização do motor (yt-dlp + FFmpeg), uma vez só, de qualquer tela. */
object Engine {
    @Volatile private var ready = false

    val isReady: Boolean get() = ready

    @Synchronized
    fun ensureInit(context: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(context.applicationContext)
        FFmpeg.getInstance().init(context.applicationContext)
        ready = true
    }

    fun ytDlpVersion(context: Context): String? =
        runCatching { YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull()
}

enum class Phase {
    IDLE,        // tela inicial
    ANALYZING,   // buscando metadados para a prévia
    PREVIEW,     // prévia na tela, aguardando confirmação
    RUNNING,     // download no serviço em primeiro plano
    SUCCESS,
    ERROR,
    CANCELLED
}

/** Etapas da jornada, na ordem em que aparecem para o usuário. */
object Stages {
    const val DEPENDENCIES = 0
    const val ANALYZING_LINK = 1
    const val VERIFYING = 2
    const val COMPATIBILITY = 3
    const val PREPARING = 4
    const val DOWNLOADING = 5
    const val FINISHING = 6
    const val SAVING = 7
    const val DONE = 8
}

data class JobSnapshot(
    val phase: Phase = Phase.IDLE,
    val stage: Int = Stages.DEPENDENCIES,
    val stageText: String = "",
    val url: String = "",
    val format: FormatSpec = FormatSpec.PRESETS[0],
    val meta: VideoMeta? = null,
    val site: SiteInfo? = null,          // site reconhecido do link (selo)
    val previewNotice: String? = null,   // aviso na prévia (ex.: só áudio)
    val estimateBytes: Long? = null,
    val percent: Float? = null,          // null = indeterminado (sem inventar número)
    val downloadedBytes: Long? = null,
    val totalBytes: Long? = null,
    val speedBps: Long? = null,
    val etaSec: Long? = null,
    val trackLabel: String? = null,      // "Baixando o vídeo" / "Baixando o áudio"
    val savedName: String? = null,
    val savedUri: Uri? = null,
    val savedMime: String? = null,
    val successNotice: String? = null,  // aviso discreto no sucesso (ex.: legenda não veio)
    val error: FriendlyError? = null,
    val logTail: List<String> = emptyList(),
    val processId: String? = null
) {
    val isBusy: Boolean get() = phase == Phase.ANALYZING || phase == Phase.RUNNING
}

/**
 * Máquina de estados do job, fora da Activity: sobrevive a girar a tela e a
 * sair do app. O serviço em primeiro plano escreve aqui; a tela só observa.
 */
object DownloadJob {
    @Volatile
    var snapshot: JobSnapshot = JobSnapshot()
        private set

    private val listeners = mutableSetOf<(JobSnapshot) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val logLines = ArrayDeque<String>()

    fun addListener(listener: (JobSnapshot) -> Unit) {
        synchronized(listeners) { listeners += listener }
        listener(snapshot)
    }

    fun removeListener(listener: (JobSnapshot) -> Unit) {
        synchronized(listeners) { listeners -= listener }
    }

    fun update(transform: (JobSnapshot) -> JobSnapshot) {
        val next: JobSnapshot
        synchronized(this) {
            next = transform(snapshot).copy(logTail = logLines.toList())
            snapshot = next
        }
        notifyListeners(next)
    }

    fun appendLog(rawLine: String) {
        val line = YtDlpEventParser.sanitize(rawLine)
        if (line.isBlank()) return
        synchronized(this) {
            logLines.addLast(line)
            while (logLines.size > 60) logLines.removeFirst()
        }
    }

    fun clearLog() {
        synchronized(this) { logLines.clear() }
    }

    fun reset(keepUrlAndFormat: Boolean = true) {
        clearLog()
        val old = snapshot
        val next = if (keepUrlAndFormat) {
            JobSnapshot(url = old.url, format = old.format, site = old.site)
        } else JobSnapshot()
        synchronized(this) { snapshot = next }
        notifyListeners(next)
    }

    private fun notifyListeners(snap: JobSnapshot) {
        val copy = synchronized(listeners) { listeners.toList() }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            copy.forEach { it(snap) }
        } else {
            mainHandler.post { copy.forEach { it(snap) } }
        }
    }
}

/** Formatação amigável de tamanhos, velocidade e tempo. */
object Humanize {
    fun bytes(bytes: Long?): String {
        if (bytes == null) return "—"
        val mb = bytes / (1024.0 * 1024)
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
            mb < 1024 -> if (mb < 10) "%.1f MB".format(mb) else "%.0f MB".format(mb)
            else -> "%.2f GB".format(mb / 1024)
        }
    }

    fun speed(bps: Long?): String {
        if (bps == null || bps <= 0) return ""
        val kb = bps / 1024.0
        return if (kb < 1024) "%.0f KB/s".format(kb) else "%.1f MB/s".format(kb / 1024)
    }

    fun eta(seconds: Long?): String {
        if (seconds == null || seconds < 0) return "calculando o tempo…"
        return when {
            seconds < 60 -> "faltam ~${seconds}s"
            seconds < 3600 -> "faltam ~${seconds / 60}min ${seconds % 60}s"
            else -> "faltam ~${seconds / 3600}h ${(seconds % 3600) / 60}min"
        }
    }
}
