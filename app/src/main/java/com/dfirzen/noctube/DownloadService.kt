package com.dfirzen.noctube

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Serviço em primeiro plano dono do download: continua com o app fechado ou
 * a tela girada, mostra progresso na notificação e cancela por ela também.
 */
class DownloadService : Service() {

    @Volatile private var processId: String? = null
    @Volatile private var cancelRequested = false
    @Volatile private var embedProcess: Process? = null
    private var lastNotificationAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelRequested = true
                runCatching { embedProcess?.destroy() }
                val id = processId
                if (id == null) stopSelf()
                if (id != null) {
                    thread(name = "noctube-cancel") {
                        runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
                    }
                }
            }
            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val format = FormatSpec.decode(intent.getStringExtra(EXTRA_FORMAT))
                startForegroundCompat(buildNotification("Preparando o download…", null))
                if (url.isNotBlank()) runDownload(url, format) else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    // --------------------------------------------------------------- download

    private fun runDownload(url: String, format: FormatSpec, retriedAfterUpdate: Boolean = false) {
        val id = UUID.randomUUID().toString()
        processId = id
        cancelRequested = false
        val meta = DownloadJob.snapshot.meta
        val site = DownloadJob.snapshot.site
            ?: SiteRecognizer.fromMeta(meta?.extractorKey, url)
        // Sem prévia (meta null) mas site só de áudio: baixa o áudio
        // com a configuração de áudio salva, sem erro de formato.
        val effectiveFormat = if (!format.audioOnly && site?.audioOnlySite == true &&
            meta?.hasVideoContent != true
        ) FormatSettings.audioSpec(this) else format
        val estimate = effectiveFormat.estimateBytes(meta)
        DownloadJob.update {
            it.copy(
                phase = Phase.RUNNING, stage = Stages.COMPATIBILITY,
                stageText = "Analisando compatibilidade…",
                url = url, format = effectiveFormat, site = site,
                estimateBytes = estimate,
                percent = null, downloadedBytes = null, totalBytes = null,
                speedBps = null, etaSec = null, trackLabel = null,
                savedName = null, savedUri = null, successNotice = null,
                error = null, processId = id
            )
        }
        updateNotification("Analisando compatibilidade…", null, force = true)

        thread(name = "noctube-download") {
            var retryAfterUpdate = false
            val workDir = File(
                getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "tmp-$id"
            )
            try {
                Engine.ensureInit(this)
                workDir.mkdirs()

                // Espaço livre: estimativa + margem, antes de baixar arquivo grande.
                val free = runCatching { StatFs(workDir.absolutePath).availableBytes }
                    .getOrDefault(Long.MAX_VALUE)
                if (estimate != null && estimate > free) {
                    throw YoutubeDLException(
                        "No space left on device: estimativa de " +
                            "${Humanize.bytes(estimate)}, livre ${Humanize.bytes(free)}"
                    )
                }

                // Legendas primeiro, em etapa separada e best-effort: se o
                // YouTube recusar a legenda (ex.: HTTP 429), o download
                // principal segue normalmente e o sucesso avisa com calma.
                // Antes elas iam no mesmo comando e um erro de legenda
                // abortava o vídeo inteiro.
                var subtitleNotice: String? = null
                if (effectiveFormat.shouldFetchSubtitles(meta, site)) {
                    DownloadJob.update {
                        it.copy(stage = Stages.PREPARING, stageText = "Buscando legendas…")
                    }
                    updateNotification("Buscando legendas…", null, force = true)
                    if (!fetchSubtitles(url, effectiveFormat, workDir, id)) {
                        subtitleNotice =
                            "As legendas não vieram desta vez."
                    }
                    if (cancelRequested) throw YoutubeDL.CanceledException()
                }

                DownloadJob.update {
                    it.copy(stage = Stages.PREPARING, stageText = "Preparando o download…")
                }

                val request = YoutubeDLRequest(url)
                request.addOption("--no-playlist")
                request.addOption("--no-mtime")
                request.addOption("--newline")
                request.addOption(
                    "-o", File(workDir, "%(title).120s.%(ext)s").absolutePath
                )
                for ((key, value) in effectiveFormat.args()) {
                    if (value == null) request.addOption(key)
                    else request.addOption(key, value)
                }

                var destinationsSeen = 0
                var separateTracks = false
                val speedSamples = ArrayDeque<Long>()
                var lastUiAt = 0L

                YoutubeDL.getInstance().execute(request, id) { _, _, line ->
                    if (line.isNotBlank()) DownloadJob.appendLog(line)
                    when (val event = YtDlpEventParser.parse(line)) {
                        is YtEvent.Extracting -> {
                            val snap = DownloadJob.snapshot
                            if (snap.stage < Stages.PREPARING) {
                                DownloadJob.update {
                                    it.copy(
                                        stage = Stages.COMPATIBILITY,
                                        stageText = "Analisando compatibilidade…"
                                    )
                                }
                            }
                        }
                        is YtEvent.FormatsChosen -> separateTracks = event.separateTracks
                        is YtEvent.Destination -> {
                            destinationsSeen++
                            val label = when {
                                effectiveFormat.audioOnly -> "Baixando o áudio…"
                                separateTracks && destinationsSeen >= 2 -> "Baixando o áudio…"
                                separateTracks -> "Baixando o vídeo…"
                                else -> "Baixando…"
                            }
                            DownloadJob.update {
                                it.copy(
                                    stage = Stages.DOWNLOADING, stageText = label,
                                    trackLabel = label, percent = null,
                                    downloadedBytes = null, totalBytes = null,
                                    speedBps = null, etaSec = null
                                )
                            }
                            updateNotification(label, null, force = true)
                        }
                        is YtEvent.Progress -> {
                            event.speedBps?.let { speed ->
                                speedSamples.addLast(speed)
                                while (speedSamples.size > 5) speedSamples.removeFirst()
                            }
                            val avgSpeed = if (speedSamples.isEmpty()) event.speedBps
                            else speedSamples.average().toLong()
                            val eta = when {
                                event.totalBytes != null &&
                                    event.downloadedBytes != null &&
                                    avgSpeed != null && avgSpeed > 0 ->
                                    (event.totalBytes - event.downloadedBytes) / avgSpeed
                                else -> event.etaSec
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastUiAt >= 400 || event.percent >= 100f) {
                                lastUiAt = now
                                val snap = DownloadJob.snapshot
                                val label = snap.trackLabel ?: "Baixando…"
                                DownloadJob.update {
                                    it.copy(
                                        stage = Stages.DOWNLOADING, stageText = label,
                                        percent = event.percent,
                                        downloadedBytes = event.downloadedBytes,
                                        totalBytes = event.totalBytes,
                                        speedBps = avgSpeed, etaSec = eta
                                    )
                                }
                                updateNotification(
                                    "$label ${event.percent.toInt()}%",
                                    event.percent.toInt()
                                )
                            }
                        }
                        is YtEvent.Merging -> finishing("Juntando vídeo e áudio…")
                        is YtEvent.ExtractingAudio -> finishing(effectiveFormat.finishLabel)
                        is YtEvent.Embedding -> finishing("Quase pronto…")
                        is YtEvent.Other -> Unit
                    }
                }

                if (cancelRequested) throw YoutubeDL.CanceledException()

                fun currentOutputs() = workDir.listFiles()
                    ?.filter {
                        it.isFile && !it.name.endsWith(".part") &&
                            !it.name.endsWith(".ytdl") && !it.name.endsWith(".temp")
                    }
                    .orEmpty()
                var outputs = currentOutputs()
                val subtitleFiles = outputs.filter { isSubtitleFile(it) }
                val mediaFiles = outputs.filterNot { isSubtitleFile(it) }
                    .sortedByDescending { it.length() }
                if (mediaFiles.isEmpty()) {
                    throw YoutubeDLException(
                        "O download terminou, mas nenhum arquivo foi gerado."
                    )
                }
                // Embutir a legenda quando o contêiner permite (MKV, ou
                // automático que resultou em MKV). Se embutir falhar, a
                // legenda vai como arquivo ao lado — nunca perde o download.
                val primaryMedia = mediaFiles.first()
                if (effectiveFormat.embedSubtitles && subtitleFiles.isNotEmpty() &&
                    primaryMedia.extension.equals("mkv", ignoreCase = true)
                ) {
                    finishing("Embutindo legendas…")
                    if (embedSubtitle(primaryMedia, subtitleFiles.first())) {
                        subtitleFiles.forEach { it.delete() }
                    }
                    if (cancelRequested) throw YoutubeDL.CanceledException()
                    outputs = currentOutputs()
                }
                // Mídia primeiro (arquivo principal), legendas depois.
                outputs = outputs.sortedWith(
                    compareBy<File> { isSubtitleFile(it) }
                        .thenByDescending { it.length() }
                )

                DownloadJob.update {
                    it.copy(
                        stage = Stages.SAVING, stageText = "Salvando…",
                        percent = null, speedBps = null, etaSec = null
                    )
                }
                updateNotification("Salvando em Downloads/Noctube…", null, force = true)

                var primaryName: String? = null
                var primaryUri: Uri? = null
                var primaryMime: String? = null
                for (file in outputs) {
                    val (savedName, savedUri) = saveToDownloads(file)
                    if (primaryName == null) {
                        primaryName = savedName
                        primaryUri = savedUri
                        primaryMime = mimeTypeFor(file.extension)
                    }
                    file.delete()
                }

                DownloadJob.update {
                    it.copy(
                        phase = Phase.SUCCESS, stage = Stages.DONE,
                        stageText = "Download concluído!",
                        percent = 100f, savedName = primaryName,
                        savedUri = primaryUri, savedMime = primaryMime,
                        successNotice = listOfNotNull(
                            if (effectiveFormat !== format && format.audioOnly.not()) {
                                "Este site só tem áudio — baixei o áudio 🌙"
                            } else null,
                            subtitleNotice
                        ).joinToString(" ").ifBlank { null },
                        processId = null
                    )
                }
                notifyFinished(primaryName)
            } catch (e: Exception) {
                val cancelled = cancelRequested ||
                    e is YoutubeDL.CanceledException ||
                    e.message?.contains("destroyed", ignoreCase = true) == true ||
                    e is InterruptedException
                if (cancelled) {
                    DownloadJob.update {
                        it.copy(
                            phase = Phase.CANCELLED, stageText = "Download cancelado.",
                            percent = null, processId = null
                        )
                    }
                } else {
                    DownloadJob.appendLog(e.message ?: e.toString())
                    val friendly = ErrorTaxonomy.classify(
                        e.message, DownloadJob.snapshot.logTail.joinToString("\n"), site
                    )
                    // O site recusou: atualiza o motor uma vez e repete o
                    // download antes de mostrar erro. Sem loop infinito.
                    if (friendly.isTemporaryRefusal() && !retriedAfterUpdate &&
                        !EngineUpdater.refreshedThisSession && !cancelRequested
                    ) {
                        DownloadJob.update {
                            it.copy(
                                stage = Stages.DEPENDENCIES,
                                stageText = "Atualizando o motor de download…",
                                percent = null, speedBps = null, etaSec = null
                            )
                        }
                        updateNotification("Atualizando o motor de download…", null, force = true)
                        val result = EngineUpdater.forceUpdate(this@DownloadService)
                        if ((result == EngineUpdater.Result.UPDATED ||
                                result == EngineUpdater.Result.ALREADY_UP_TO_DATE) &&
                            !cancelRequested
                        ) {
                            DownloadJob.update {
                                it.copy(stageText = "Motor atualizado ✓")
                            }
                            updateNotification("Motor atualizado ✓", null, force = true)
                            Thread.sleep(600)
                            retryAfterUpdate = true
                        }
                    }
                    if (!retryAfterUpdate) {
                        DownloadJob.update {
                            it.copy(
                                phase = Phase.ERROR, stageText = friendly.title,
                                error = friendly, percent = null, processId = null
                            )
                        }
                        notifyError(friendly.title)
                    }
                }
            } finally {
                workDir.deleteRecursively()
                if (retryAfterUpdate) {
                    runDownload(url, effectiveFormat, retriedAfterUpdate = true)
                } else {
                    processId = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun isSubtitleFile(file: File): Boolean =
        file.extension.lowercase() in setOf("vtt", "srt", "ass", "ssa")

    /**
     * Busca a legenda em português em comando separado (--skip-download).
     * Manual primeiro; automática só se não houver manual. Qualquer falha
     * (429, rede, sem legenda) devolve false sem lançar — legenda é
     * acessório. Cancelamento do usuário, esse sim, propaga.
     */
    private fun fetchSubtitles(
        url: String, format: FormatSpec, workDir: File, processId: String
    ): Boolean {
        for (auto in listOf(false, true)) {
            try {
                val request = YoutubeDLRequest(url)
                request.addOption("--no-playlist")
                request.addOption("--no-mtime")
                request.addOption("--newline")
                request.addOption(
                    "-o", File(workDir, "%(title).120s.%(ext)s").absolutePath
                )
                for ((key, value) in format.subtitleArgs(auto)) {
                    if (value == null) request.addOption(key)
                    else request.addOption(key, value)
                }
                YoutubeDL.getInstance().execute(request, processId) { _, _, line ->
                    if (line.isNotBlank()) DownloadJob.appendLog(line)
                }
            } catch (e: Exception) {
                if (cancelRequested || e is YoutubeDL.CanceledException) {
                    throw YoutubeDL.CanceledException()
                }
                // Erro na legenda (ex.: 429): não insiste com outro pedido
                // para não piorar o bloqueio; o vídeo baixa sem ela.
                DownloadJob.appendLog(
                    "Legenda não veio (${e.message ?: e}); seguindo sem ela."
                )
                return false
            }
            val found = workDir.listFiles()
                ?.any { it.isFile && isSubtitleFile(it) && it.length() > 0 } == true
            if (found) return true
            // Sem legenda manual: tenta a automática uma vez.
        }
        DownloadJob.appendLog("Nenhuma legenda em português encontrada.")
        return false
    }

    /**
     * Embute a legenda no MKV com o FFmpeg embutido, sem recodificar.
     * Best-effort: qualquer falha devolve false e a legenda fica ao lado.
     */
    private fun embedSubtitle(video: File, subtitle: File): Boolean {
        val ffmpeg = File(applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpeg.exists()) return false
        val embedded = File(video.parentFile, video.nameWithoutExtension + ".embedded.mkv")
        return try {
            val process = ProcessBuilder(
                ffmpeg.absolutePath, "-y",
                "-i", video.absolutePath,
                "-i", subtitle.absolutePath,
                "-map", "0", "-map", "1",
                "-c", "copy", "-c:s", "srt",
                "-metadata:s:s:0", "language=por",
                embedded.absolutePath
            ).redirectErrorStream(true).apply {
                environment()["LD_LIBRARY_PATH"] = applicationInfo.nativeLibraryDir
            }.start()
            embedProcess = process
            process.inputStream.bufferedReader().forEachLine { line ->
                if (line.isNotBlank()) DownloadJob.appendLog(line)
            }
            val exit = process.waitFor()
            embedProcess = null
            if (exit == 0 && embedded.exists() && embedded.length() > 0 &&
                !cancelRequested
            ) {
                val originalName = video.name
                video.delete()
                embedded.renameTo(File(video.parentFile, originalName))
            } else {
                embedded.delete()
                false
            }
        } catch (e: Exception) {
            embedProcess = null
            embedded.delete()
            if (cancelRequested) throw YoutubeDL.CanceledException()
            DownloadJob.appendLog("Não consegui embutir a legenda; ela vai ao lado.")
            false
        }
    }

    private fun finishing(label: String) {
        val snap = DownloadJob.snapshot
        if (snap.stage >= Stages.FINISHING && snap.stageText == label) return
        DownloadJob.update {
            it.copy(
                stage = Stages.FINISHING, stageText = label,
                percent = null, speedBps = null, etaSec = null
            )
        }
        updateNotification(label, null, force = true)
    }

    // ----------------------------------------------------------------- salvar

    /** Publica o arquivo completo em Downloads/Noctube; devolve nome e Uri. */
    private fun saveToDownloads(file: File): Pair<String, Uri> {
        val cleanName = sanitizeFileName(file.name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val finalName = uniqueDownloadsName(cleanName)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, finalName)
                put(MediaStore.Downloads.MIME_TYPE, mimeTypeFor(file.extension))
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/Noctube"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri: Uri = contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
            ) ?: throw YoutubeDLException("Não consegui criar o arquivo em Downloads/Noctube.")
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                } ?: throw YoutubeDLException("Não consegui gravar em Downloads/Noctube.")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            } catch (e: Exception) {
                runCatching { contentResolver.delete(uri, null, null) }
                throw e
            }
            return finalName to uri
        }

        // Android 9 ou anterior (minSdk 26): pasta pública direta + FileProvider.
        @Suppress("DEPRECATION")
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Noctube"
        )
        dir.mkdirs()
        var dest = File(dir, cleanName)
        var counter = 1
        while (dest.exists()) {
            val base = cleanName.substringBeforeLast('.')
            val ext = cleanName.substringAfterLast('.', "")
            dest = File(dir, if (ext.isEmpty()) "$base ($counter)" else "$base ($counter).$ext")
            counter++
        }
        file.copyTo(dest, overwrite = false)
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", dest)
        return dest.name to uri
    }

    private fun uniqueDownloadsName(name: String): String {
        val existing = mutableSetOf<String>()
        val projection = arrayOf(MediaStore.Downloads.DISPLAY_NAME)
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("%${Environment.DIRECTORY_DOWNLOADS}/Noctube%")
        runCatching {
            contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null
            )?.use { cursor ->
                while (cursor.moveToNext()) existing += cursor.getString(0)
            }
        }
        if (name !in existing) return name
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var counter = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$base ($counter)" else "$base ($counter).$ext"
            if (candidate !in existing) return candidate
            counter++
        }
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name
            .replace(Regex("""[/\\:*?"<>|\u0000-\u001F]"""), "_")
            .trim()
            .trim('.')
            .ifBlank { "noctube-download" }
        return if (cleaned.length > 140) {
            val ext = cleaned.substringAfterLast('.', "")
            val base = cleaned.substringBeforeLast('.').take(140 - ext.length - 1)
            if (ext.isEmpty()) base else "$base.$ext"
        } else cleaned
    }

    private fun mimeTypeFor(extension: String): String = when (extension.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/opus"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        "vtt" -> "text/vtt"
        "srt" -> "application/x-subrip"
        else -> "application/octet-stream"
    }

    // ------------------------------------------------------------ notificação

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String, percent: Int?, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotificationAt < 1000) return
        lastNotificationAt = now
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text, percent))
    }

    private fun buildNotification(text: String, percent: Int?): Notification {
        ensureChannel()
        val title = DownloadJob.snapshot.meta?.title ?: "Noctube"
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this, 1,
            Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(null, "Cancelar", cancelIntent).build()
            )
        if (percent != null) {
            builder.setProgress(100, percent.coerceIn(0, 100), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun notifyFinished(fileName: String?) {
        ensureChannel()
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle("Download concluído! 🌙")
            .setContentText(fileName ?: "Salvo em Downloads/Noctube")
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_DONE_ID, notification)
    }

    private fun notifyError(title: String) {
        ensureChannel()
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_moon)
            .setContentTitle(title)
            .setContentText("Toque para ver o que aconteceu.")
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_DONE_ID, notification)
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "Downloads do Noctube",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Progresso dos downloads em andamento"
                }
            )
        }
    }

    companion object {
        const val ACTION_START = "com.dfirzen.noctube.START_DOWNLOAD"
        const val ACTION_CANCEL = "com.dfirzen.noctube.CANCEL_DOWNLOAD"
        const val EXTRA_URL = "url"
        const val EXTRA_FORMAT = "format"
        private const val CHANNEL_ID = "noctube-downloads"
        private const val NOTIFICATION_ID = 1001
        private const val NOTIFICATION_DONE_ID = 1002

        fun start(context: Context, url: String, format: FormatSpec) {
            val intent = Intent(context, DownloadService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_FORMAT, format.encode())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            val intent = Intent(context, DownloadService::class.java)
                .setAction(ACTION_CANCEL)
            context.startService(intent)
        }
    }
}
