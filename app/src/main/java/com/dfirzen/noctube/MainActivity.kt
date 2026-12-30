package com.dfirzen.noctube

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.text.Editable
import android.text.TextWatcher
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.util.UUID
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var headerBlock: LinearLayout
    private lateinit var cardUpdate: LinearLayout
    private lateinit var textUpdateDetail: TextView
    private lateinit var progressUpdate: ProgressBar
    private lateinit var btnUpdateNow: Button
    private lateinit var btnUpdateLater: Button
    private lateinit var linkBlock: LinearLayout
    private lateinit var inputUrl: EditText
    private lateinit var downloadButtonsRow: LinearLayout
    private lateinit var btnDownloadVideo: Button
    private lateinit var btnDownloadAudio: Button
    private lateinit var textSiteChip: TextView
    private lateinit var textConfigSummary: TextView
    private lateinit var btnConfigureFormat: Button
    private lateinit var btnCheckUpdates: Button
    private lateinit var cardPreview: LinearLayout
    private lateinit var imageThumbnail: ImageView
    private lateinit var textDuration: TextView
    private lateinit var textSiteBadge: TextView
    private lateinit var thumbnailFrame: View
    private lateinit var textPreviewTitle: TextView
    private lateinit var textPreviewMeta: TextView
    private lateinit var textPreviewHint: TextView
    private lateinit var previewActions: LinearLayout
    private lateinit var cardStatus: LinearLayout
    private lateinit var spinnerStage: ProgressBar
    private lateinit var textStage: TextView
    private lateinit var textPercent: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var textProgressDetail: TextView
    private lateinit var cardSuccess: LinearLayout
    private lateinit var textSavedName: TextView
    private lateinit var cardError: LinearLayout
    private lateinit var textErrorTitle: TextView
    private lateinit var textErrorMessage: TextView
    private lateinit var textNotice: TextView
    private lateinit var btnToggleDetails: Button
    private lateinit var detailsBox: LinearLayout
    private lateinit var textDetails: TextView

    private var detailsExpanded = false
    private var pendingStartAfterPermission = false
    private var pendingUpdate: UpdateChecker.UpdateInfo? = null
    private var updateDownloading = false
    private var pendingInstallAfterSettings = false
    private var lastStageText = ""

    private val jobListener: (JobSnapshot) -> Unit = { snap -> render(snap) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        // Primeira abertura: a data de hoje vira a base do motor.
        EngineUpdater.lastUpdateMs(this)
        refreshConfigSummary()

        findViewById<Button>(R.id.btnPaste).setOnClickListener { pasteFromClipboard() }
        inputUrl.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) = refreshSiteChip()
            override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, n: Int) = Unit
            override fun onTextChanged(c: CharSequence?, a: Int, b: Int, n: Int) = Unit
        })
        btnDownloadVideo.setOnClickListener { onDownloadClicked(audio = false) }
        btnDownloadAudio.setOnClickListener { onDownloadClicked(audio = true) }
        btnConfigureFormat.setOnClickListener { showFormatDialog() }
        btnCheckUpdates.text =
            "↻  Noctube v${UpdateChecker.installedVersion(this)} · Verificar atualizações"
        btnCheckUpdates.setOnClickListener { checkForUpdateManually() }
        findViewById<Button>(R.id.btnConfirmDownload).setOnClickListener { confirmDownload() }
        findViewById<Button>(R.id.btnChangeFormat).setOnClickListener {
            // Volta para escolher vídeo/áudio, mantendo o link.
            DownloadJob.update { it.copy(phase = Phase.IDLE, stageText = "", meta = null) }
            toast("Toque em Baixar vídeo ou Baixar áudio 🌙")
        }
        findViewById<Button>(R.id.btnCancel).setOnClickListener { cancelCurrent() }
        findViewById<Button>(R.id.btnOpenFile).setOnClickListener { openSavedFile() }
        findViewById<Button>(R.id.btnShareFile).setOnClickListener { shareSavedFile() }
        findViewById<Button>(R.id.btnDownloadAnother).setOnClickListener {
            DownloadJob.reset(keepUrlAndFormat = false)
            inputUrl.setText("")
        }
        findViewById<Button>(R.id.btnRetry).setOnClickListener { retryLast() }
        findViewById<Button>(R.id.btnErrorBack).setOnClickListener {
            DownloadJob.reset()
        }
        btnToggleDetails.setOnClickListener {
            detailsExpanded = !detailsExpanded
            render(DownloadJob.snapshot)
        }
        findViewById<Button>(R.id.btnCopyDiagnostics).setOnClickListener { copyDiagnostics() }
        btnUpdateNow.setOnClickListener { onUpdateClicked() }
        btnUpdateLater.setOnClickListener {
            pendingUpdate?.let { UpdateChecker.dismiss(this, it) }
            pendingUpdate = null
            cardUpdate.visibility = View.GONE
        }

        // Restaura estado (girar a tela, voltar ao app) a partir do job.
        val snap = DownloadJob.snapshot
        if (snap.url.isNotBlank() && inputUrl.text.isNullOrBlank()) {
            inputUrl.setText(snap.url)
        }
        savedInstanceState?.getString("url")?.let {
            if (inputUrl.text.isNullOrBlank()) inputUrl.setText(it)
        }

        initEngine()
        checkForUpdate()
        handleIncomingIntent(intent)
        DownloadJob.addListener(jobListener)
    }

    override fun onResume() {
        super.onResume()
        // Voltou das configurações de "instalar apps desconhecidos" já
        // autorizado: continua a atualização de onde parou.
        if (pendingInstallAfterSettings && pendingUpdate != null &&
            UpdateChecker.canInstall(this)
        ) {
            pendingInstallAfterSettings = false
            startUpdateDownload()
        }
    }

    override fun onDestroy() {
        DownloadJob.removeListener(jobListener)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("url", inputUrl.text.toString())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS && pendingStartAfterPermission) {
            pendingStartAfterPermission = false
            // Mesmo sem permissão o download anda; só não aparece na barra.
            startServiceDownload()
        }
    }

    private fun bindViews() {
        headerBlock = findViewById(R.id.headerBlock)
        cardUpdate = findViewById(R.id.cardUpdate)
        textUpdateDetail = findViewById(R.id.textUpdateDetail)
        progressUpdate = findViewById(R.id.progressUpdate)
        btnUpdateNow = findViewById(R.id.btnUpdateNow)
        btnUpdateLater = findViewById(R.id.btnUpdateLater)
        linkBlock = findViewById(R.id.linkBlock)
        inputUrl = findViewById(R.id.inputUrl)
        downloadButtonsRow = findViewById(R.id.downloadButtonsRow)
        btnDownloadVideo = findViewById(R.id.btnDownloadVideo)
        btnDownloadAudio = findViewById(R.id.btnDownloadAudio)
        textSiteChip = findViewById(R.id.textSiteChip)
        textConfigSummary = findViewById(R.id.textConfigSummary)
        btnConfigureFormat = findViewById(R.id.btnConfigureFormat)
        btnCheckUpdates = findViewById(R.id.btnCheckUpdates)
        cardPreview = findViewById(R.id.cardPreview)
        imageThumbnail = findViewById(R.id.imageThumbnail)
        textDuration = findViewById(R.id.textDuration)
        textSiteBadge = findViewById(R.id.textSiteBadge)
        thumbnailFrame = imageThumbnail.parent as View
        textPreviewTitle = findViewById(R.id.textPreviewTitle)
        textPreviewMeta = findViewById(R.id.textPreviewMeta)
        textPreviewHint = findViewById(R.id.textPreviewHint)
        previewActions = findViewById(R.id.previewActions)
        cardStatus = findViewById(R.id.cardStatus)
        spinnerStage = findViewById(R.id.spinnerStage)
        textStage = findViewById(R.id.textStage)
        textPercent = findViewById(R.id.textPercent)
        progressBar = findViewById(R.id.progressBar)
        textProgressDetail = findViewById(R.id.textProgressDetail)
        cardSuccess = findViewById(R.id.cardSuccess)
        textSavedName = findViewById(R.id.textSavedName)
        cardError = findViewById(R.id.cardError)
        textErrorTitle = findViewById(R.id.textErrorTitle)
        textErrorMessage = findViewById(R.id.textErrorMessage)
        textNotice = findViewById(R.id.textNotice)
        btnToggleDetails = findViewById(R.id.btnToggleDetails)
        detailsBox = findViewById(R.id.detailsBox)
        textDetails = findViewById(R.id.textDetails)
    }

    private fun refreshConfigSummary() {
        textConfigSummary.text = FormatSettings.summaryLine(this)
    }

    // ------------------------------------------------- atualização do app

    /** Consulta silenciosa (1x/dia) ao GitHub Releases; falha = nada. */
    private fun checkForUpdate() {
        thread(name = "noctube-update-check") {
            val info = runCatching { UpdateChecker.check(this) }.getOrNull()
                ?: return@thread
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                showUpdateBanner(info)
            }
        }
    }

    private fun showUpdateBanner(info: UpdateChecker.UpdateInfo) {
        pendingUpdate = info
        val size = if (info.apkSize > 0) {
            " · cerca de ${Humanize.bytes(info.apkSize)}"
        } else ""
        textUpdateDetail.text =
            "Versão ${info.version} (você está na " +
                "${UpdateChecker.installedVersion(this)})$size"
        progressUpdate.visibility = View.GONE
        btnUpdateNow.isEnabled = true
        btnUpdateLater.isEnabled = true
        cardUpdate.visibility = View.VISIBLE
    }

    /** Botão "Verificar atualizações": consulta na hora, com retorno. */
    private fun checkForUpdateManually() {
        if (updateDownloading) return
        btnCheckUpdates.isEnabled = false
        btnCheckUpdates.text = "↻  Verificando atualizações…"
        thread(name = "noctube-update-check-manual") {
            val result = runCatching { UpdateChecker.checkNow(this) }
                .getOrDefault(UpdateChecker.ManualResult.Failed)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnCheckUpdates.isEnabled = true
                btnCheckUpdates.text =
                    "↻  Noctube v${UpdateChecker.installedVersion(this)}" +
                        " · Verificar atualizações"
                when (result) {
                    is UpdateChecker.ManualResult.Available ->
                        showUpdateBanner(result.info)
                    UpdateChecker.ManualResult.UpToDate ->
                        toast("Você já está na versão mais recente 🌙")
                    UpdateChecker.ManualResult.Failed ->
                        toast(
                            "Não consegui verificar agora, " +
                                "tenta de novo daqui a pouco"
                        )
                }
            }
        }
    }

    private fun onUpdateClicked() {
        if (pendingUpdate == null || updateDownloading) return
        if (!UpdateChecker.canInstall(this)) {
            AlertDialog.Builder(this)
                .setTitle("Só falta uma autorização 🌙")
                .setMessage(
                    "Para o Noctube se atualizar sozinho, o Android pede sua " +
                        "permissão para ele instalar apps. Toque em \"Abrir " +
                        "configurações\", ative \"Permitir desta fonte\" e volte " +
                        "para cá — a atualização continua de onde parou."
                )
                .setPositiveButton("Abrir configurações") { _, _ ->
                    pendingInstallAfterSettings = true
                    UpdateChecker.openInstallPermissionSettings(this)
                }
                .setNegativeButton("Agora não", null)
                .show()
            return
        }
        startUpdateDownload()
    }

    private fun startUpdateDownload() {
        val info = pendingUpdate ?: return
        if (updateDownloading) return
        updateDownloading = true
        btnUpdateNow.isEnabled = false
        btnUpdateLater.isEnabled = false
        progressUpdate.visibility = View.VISIBLE
        progressUpdate.isIndeterminate = true
        textUpdateDetail.text = "Baixando a versão ${info.version}…"
        thread(name = "noctube-update-download") {
            try {
                val apk = UpdateChecker.downloadApk(this, info) { percent ->
                    runOnUiThread {
                        if (percent >= 0) {
                            progressUpdate.isIndeterminate = false
                            progressUpdate.progress = percent
                            textUpdateDetail.text =
                                "Baixando a versão ${info.version}… $percent%"
                        }
                    }
                }
                runOnUiThread {
                    updateDownloading = false
                    textUpdateDetail.text =
                        "Download pronto! Confirme a instalação 🌙"
                    runCatching { UpdateChecker.launchInstaller(this, apk) }
                        .onFailure {
                            toast(
                                "Não consegui abrir o instalador. " +
                                    "Toque em Atualizar para tentar de novo."
                            )
                            btnUpdateNow.isEnabled = true
                            btnUpdateLater.isEnabled = true
                        }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    updateDownloading = false
                    progressUpdate.visibility = View.GONE
                    btnUpdateNow.isEnabled = true
                    btnUpdateLater.isEnabled = true
                    textUpdateDetail.text =
                        "Não consegui baixar a atualização agora. " +
                            "Confira a internet e toque em Atualizar de novo."
                }
            }
        }
    }

    // ------------------------------------------------------------------ motor

    private fun initEngine() {
        render(DownloadJob.snapshot)
        thread(name = "noctube-init") {
            try {
                Engine.ensureInit(this)
                runOnUiThread { render(DownloadJob.snapshot) }
            } catch (e: Exception) {
                runOnUiThread {
                    DownloadJob.appendLog(e.message ?: e.toString())
                    showNotice("Não consegui preparar o motor de download. Feche e abra o app.")
                }
            }
        }
    }

    // --------------------------------------------------------------- análise

    private fun onDownloadClicked(audio: Boolean) {
        if (!Engine.isReady) {
            toast("Ainda preparando o motor de download, um instante…")
            return
        }
        if (DownloadJob.snapshot.isBusy) return
        val url = extractUrl(inputUrl.text.toString())
        if (url == null) {
            toast("Cole um link válido primeiro 🌙")
            inputUrl.requestFocus()
            return
        }
        val format = if (audio) FormatSettings.audioSpec(this)
        else FormatSettings.videoSpec(this)
        analyze(url, format, retriedAfterUpdate = false)
    }

    /**
     * Jornada: verifica dependências (atualiza o motor se estiver velho),
     * busca metadados para a prévia e, se o YouTube recusar, atualiza o
     * motor uma vez e repete antes de mostrar erro.
     */
    private fun analyze(url: String, format: FormatSpec, retriedAfterUpdate: Boolean) {
        val processId = UUID.randomUUID().toString()
        val site = SiteRecognizer.fromUrl(url)
        DownloadJob.clearLog()
        DownloadJob.update {
            JobSnapshot(
                phase = Phase.ANALYZING, stage = Stages.DEPENDENCIES,
                stageText = "Verificando dependências…", url = url, format = format,
                site = site, processId = processId
            )
        }
        thread(name = "noctube-analyze") {
            try {
                Engine.ensureInit(this)
                if (!retriedAfterUpdate) {
                    val result = EngineUpdater.checkDependencies(this) { text ->
                        DownloadJob.update {
                            it.copy(stage = Stages.DEPENDENCIES, stageText = text)
                        }
                    }
                    if (DownloadJob.snapshot.processId != processId) return@thread
                    when (result) {
                        EngineUpdater.Result.FRESH -> {
                            DownloadJob.update {
                                it.copy(stageText = "Dependências em dia ✓")
                            }
                            Thread.sleep(450)
                        }
                        EngineUpdater.Result.UPDATED,
                        EngineUpdater.Result.ALREADY_UP_TO_DATE -> Thread.sleep(700)
                        EngineUpdater.Result.FAILED -> Thread.sleep(1600)
                    }
                    if (DownloadJob.snapshot.processId != processId) return@thread
                }
                DownloadJob.update {
                    it.copy(
                        stage = Stages.ANALYZING_LINK,
                        stageText = if (site?.known == true) {
                            "Analisando o link ${site.dePhrase()}…"
                        } else "Analisando o link…"
                    )
                }
                Thread.sleep(350)
                if (DownloadJob.snapshot.processId != processId) return@thread
                DownloadJob.update {
                    it.copy(stage = Stages.VERIFYING, stageText = "Verificando disponibilidade…")
                }
                val request = YoutubeDLRequest(url)
                request.addOption("--no-playlist")
                request.addOption("--dump-single-json")
                request.addOption("--no-warnings")
                val response = YoutubeDL.getInstance().execute(request, processId) { _, _, line ->
                    if (line.isNotBlank() && !line.trimStart().startsWith("{")) {
                        DownloadJob.appendLog(line)
                    }
                }
                val meta = VideoMeta.fromJson(response.out)
                if (meta == null) {
                    // Sem prévia: segue direto para o download, sem bloquear.
                    runOnUiThread { startServiceDownload(url, format, meta = null) }
                    return@thread
                }
                meta.thumbnail = VideoMeta.downloadThumbnail(meta.thumbnailUrl)
                if (DownloadJob.snapshot.processId != processId) return@thread
                val metaSite = SiteRecognizer.fromMeta(meta.extractorKey, url) ?: site
                // Site só de áudio (ou conteúdo sem trilha de vídeo):
                // "Baixar vídeo" baixa o áudio com aviso, sem erro.
                val audioOnlyContent = meta.isAudioOnlyContent ||
                    (metaSite?.audioOnlySite == true && !meta.hasVideoContent)
                val effectiveFormat = if (!format.audioOnly && audioOnlyContent) {
                    FormatSettings.audioSpec(this)
                } else format
                val previewNotice = if (!format.audioOnly && audioOnlyContent) {
                    "Este site só tem áudio — vou baixar o áudio 🌙"
                } else null
                DownloadJob.update {
                    it.copy(
                        phase = Phase.PREVIEW, stage = Stages.COMPATIBILITY,
                        stageText = "Analisando compatibilidade…",
                        format = effectiveFormat,
                        meta = meta, site = metaSite,
                        previewNotice = previewNotice,
                        estimateBytes = effectiveFormat.estimateBytes(meta),
                        processId = null
                    )
                }
            } catch (e: Exception) {
                if (DownloadJob.snapshot.processId != processId) return@thread
                val cancelled = e is YoutubeDL.CanceledException ||
                    e.message?.contains("destroyed", ignoreCase = true) == true
                if (cancelled) {
                    DownloadJob.update {
                        it.copy(
                            phase = Phase.CANCELLED, stageText = "Download cancelado.",
                            processId = null
                        )
                    }
                    return@thread
                }
                DownloadJob.appendLog(e.message ?: e.toString())
                val friendly = ErrorTaxonomy.classify(
                    e.message, DownloadJob.snapshot.logTail.joinToString("\n"), site
                )
                // O site recusou: atualiza o motor uma vez e repete.
                if (friendly.isTemporaryRefusal() && !retriedAfterUpdate &&
                    !EngineUpdater.refreshedThisSession
                ) {
                    DownloadJob.update {
                        it.copy(
                            stage = Stages.DEPENDENCIES,
                            stageText = "Atualizando o motor de download…",
                            processId = null
                        )
                    }
                    val result = EngineUpdater.forceUpdate(this)
                    if (result == EngineUpdater.Result.UPDATED ||
                        result == EngineUpdater.Result.ALREADY_UP_TO_DATE
                    ) {
                        DownloadJob.update {
                            it.copy(stageText = "Motor atualizado ✓")
                        }
                        Thread.sleep(600)
                        analyze(url, format, retriedAfterUpdate = true)
                        return@thread
                    }
                }
                val blocking = friendly.title in setOf(
                    "Sem conexão com a internet", "Conteúdo indisponível",
                    "Esse conteúdo pede login", "Link não reconhecido"
                ) || friendly.isTemporaryRefusal()
                if (blocking) {
                    DownloadJob.update {
                        it.copy(
                            phase = Phase.ERROR, stageText = friendly.title,
                            error = friendly, processId = null
                        )
                    }
                } else {
                    // Prévia é opcional: erro de metadado não impede baixar.
                    runOnUiThread { startServiceDownload(url, format, meta = null) }
                }
            }
        }
    }

    private fun confirmDownload() {
        val snap = DownloadJob.snapshot
        if (snap.phase != Phase.PREVIEW) return
        // Espaço livre antes de começar download grande.
        val estimate = snap.format.estimateBytes(snap.meta)
        val free = runCatching {
            StatFs(getExternalFilesDir(null)?.absolutePath ?: filesDir.absolutePath)
                .availableBytes
        }.getOrDefault(Long.MAX_VALUE)
        if (estimate != null && estimate > free) {
            DownloadJob.update {
                it.copy(
                    phase = Phase.ERROR, stageText = "Sem espaço no celular",
                    error = FriendlyError(
                        "Sem espaço no celular",
                        "Esse download precisa de cerca de ${Humanize.bytes(estimate)} e " +
                            "só há ${Humanize.bytes(free)} livres. Libere espaço ou escolha " +
                            "uma qualidade menor em Configurar formato."
                    )
                )
            }
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            AlertDialog.Builder(this)
                .setTitle("Acompanhar pela notificação? 🌙")
                .setMessage(
                    "Se você permitir as notificações, o progresso aparece na barra do " +
                        "celular e dá para cancelar por lá, mesmo com o app fechado."
                )
                .setPositiveButton("Permitir") { _, _ ->
                    pendingStartAfterPermission = true
                    requestPermissions(
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        REQUEST_NOTIFICATIONS
                    )
                }
                .setNegativeButton("Agora não") { _, _ -> startServiceDownload() }
                .show()
            return
        }
        startServiceDownload()
    }

    private fun startServiceDownload() {
        val snap = DownloadJob.snapshot
        startServiceDownload(snap.url, snap.format, snap.meta)
    }

    private fun startServiceDownload(url: String, format: FormatSpec, meta: VideoMeta?) {
        DownloadJob.update {
            it.copy(
                phase = Phase.RUNNING, stage = Stages.PREPARING,
                stageText = "Preparando o download…", url = url, format = format,
                meta = meta ?: it.meta,
                site = SiteRecognizer.fromMeta(meta?.extractorKey, url) ?: it.site
                    ?: SiteRecognizer.fromUrl(url),
                error = null
            )
        }
        DownloadService.start(this, url, format)
    }

    private fun cancelCurrent() {
        val snap = DownloadJob.snapshot
        when (snap.phase) {
            Phase.ANALYZING -> {
                val id = snap.processId
                DownloadJob.update {
                    it.copy(
                        phase = Phase.CANCELLED, stageText = "Download cancelado.",
                        processId = null
                    )
                }
                if (id != null) {
                    thread(name = "noctube-cancel") {
                        runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
                    }
                }
            }
            Phase.RUNNING -> {
                DownloadJob.update { it.copy(stageText = "Cancelando…") }
                DownloadService.cancel(this)
            }
            else -> Unit
        }
    }

    private fun retryLast() {
        val snap = DownloadJob.snapshot
        val url = snap.url.ifBlank { extractUrl(inputUrl.text.toString()).orEmpty() }
        if (url.isBlank()) {
            DownloadJob.reset()
            return
        }
        analyze(url, snap.format, retriedAfterUpdate = false)
    }

    // ------------------------------------------------------- configurar formato

    private fun showFormatDialog() {
        val dialog = Dialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_format, null)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.BOTTOM)
        }

        val resolutions = listOf(
            "Melhor" to 0, "1080p" to 1080, "720p" to 720, "480p" to 480, "360p" to 360
        )
        val containers = listOf(
            "Automático" to "auto", "MP4" to "mp4", "MKV" to "mkv", "WebM" to "webm"
        )
        val videoCodecs = listOf(
            "Automático" to "auto", "H.264 (compatível)" to "h264",
            "VP9" to "vp9", "AV1" to "av1"
        )
        val videoAudioCodecs = listOf(
            "Automático" to "auto", "AAC" to "aac", "Opus" to "opus", "MP3" to "mp3"
        )
        val audioFormats = listOf(
            "MP3" to "mp3", "M4A" to "m4a", "Opus" to "opus", "AAC" to "aac"
        )
        val audioQualities = listOf(
            "Melhor" to 0, "192 kbps" to 192, "128 kbps" to 128
        )

        fun <T> setupSpinner(id: Int, options: List<Pair<String, T>>, selected: T): Spinner {
            val spinner = view.findViewById<Spinner>(id)
            spinner.adapter = ArrayAdapter(
                this, R.layout.spinner_item, options.map { it.first }
            ).apply {
                setDropDownViewResource(R.layout.spinner_dropdown_item)
            }
            spinner.setSelection(
                options.indexOfFirst { it.second == selected }.coerceAtLeast(0)
            )
            return spinner
        }

        fun <T> setSpinner(spinner: Spinner, options: List<Pair<String, T>>, value: T) {
            spinner.setSelection(
                options.indexOfFirst { it.second == value }.coerceAtLeast(0)
            )
        }

        val video = FormatSettings.video(this)
        val audio = FormatSettings.audio(this)

        val spinResolution = setupSpinner(R.id.spinResolution, resolutions, video.maxHeight)
        val spinContainer = setupSpinner(R.id.spinContainer, containers, video.container)
        val spinVideoCodec = setupSpinner(R.id.spinVideoCodec, videoCodecs, video.videoCodec)
        val spinVideoAudioCodec =
            setupSpinner(R.id.spinVideoAudioCodec, videoAudioCodecs, video.audioCodec)
        val spinVideoAudioQuality = setupSpinner(
            R.id.spinVideoAudioQuality, audioQualities, video.audioQualityKbps
        )
        val switchSubtitles = view.findViewById<Switch>(R.id.switchSubtitles)
        switchSubtitles.isChecked = video.subtitles
        val warning = view.findViewById<View>(R.id.conversionWarning)

        val spinAudioFormat = setupSpinner(R.id.spinAudioFormat, audioFormats, audio.audioCodec)
        val spinAudioQuality =
            setupSpinner(R.id.spinAudioQuality, audioQualities, audio.audioQualityKbps)
        val switchThumbnail = view.findViewById<Switch>(R.id.switchThumbnail)
        switchThumbnail.isChecked = audio.embedThumbnail

        fun readVideo(): CustomFormat = CustomFormat(
            maxHeight = resolutions[spinResolution.selectedItemPosition].second,
            container = containers[spinContainer.selectedItemPosition].second,
            videoCodec = videoCodecs[spinVideoCodec.selectedItemPosition].second,
            audioCodec = videoAudioCodecs[spinVideoAudioCodec.selectedItemPosition].second,
            audioQualityKbps = audioQualities[spinVideoAudioQuality.selectedItemPosition].second,
            audioOnly = false,
            subtitles = switchSubtitles.isChecked,
            embedThumbnail = false
        )

        fun readAudio(): CustomFormat = CustomFormat(
            audioCodec = audioFormats[spinAudioFormat.selectedItemPosition].second,
            audioQualityKbps = audioQualities[spinAudioQuality.selectedItemPosition].second,
            audioOnly = true,
            embedThumbnail = switchThumbnail.isChecked
        )

        fun fillVideo(c: CustomFormat) {
            setSpinner(spinResolution, resolutions, c.maxHeight)
            setSpinner(spinContainer, containers, c.container)
            setSpinner(spinVideoCodec, videoCodecs, c.videoCodec)
            setSpinner(spinVideoAudioCodec, videoAudioCodecs, c.audioCodec)
            setSpinner(spinVideoAudioQuality, audioQualities, c.audioQualityKbps)
            switchSubtitles.isChecked = c.subtitles
        }

        fun fillAudio(c: CustomFormat) {
            setSpinner(spinAudioFormat, audioFormats, c.audioCodec)
            setSpinner(spinAudioQuality, audioQualities, c.audioQualityKbps)
            switchThumbnail.isChecked = c.embedThumbnail
        }

        fun refreshWarning() {
            warning.visibility =
                if (FormatSpec.custom(readVideo()).mayNeedConversion()) View.VISIBLE
                else View.GONE
        }

        val watcher = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long
            ) = refreshWarning()
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        listOf(
            spinResolution, spinContainer, spinVideoCodec,
            spinVideoAudioCodec, spinVideoAudioQuality
        ).forEach { it.onItemSelectedListener = watcher }
        switchSubtitles.setOnCheckedChangeListener { _, _ -> refreshWarning() }
        refreshWarning()

        // Abas Vídeo / Áudio
        val tabVideo = view.findViewById<Button>(R.id.tabVideo)
        val tabAudio = view.findViewById<Button>(R.id.tabAudio)
        val sectionVideo = view.findViewById<View>(R.id.sectionVideo)
        val sectionAudio = view.findViewById<View>(R.id.sectionAudio)
        fun showTab(audioTab: Boolean) {
            sectionVideo.visibility = if (audioTab) View.GONE else View.VISIBLE
            sectionAudio.visibility = if (audioTab) View.VISIBLE else View.GONE
            tabVideo.setBackgroundResource(
                if (audioTab) R.drawable.bg_chip else R.drawable.bg_chip_selected
            )
            tabAudio.setBackgroundResource(
                if (audioTab) R.drawable.bg_chip_selected else R.drawable.bg_chip
            )
        }
        tabVideo.setOnClickListener { showTab(false) }
        tabAudio.setOnClickListener { showTab(true) }

        // Atalhos rápidos preenchem os campos da aba.
        view.findViewById<Button>(R.id.shortcutBest).setOnClickListener {
            fillVideo(FormatSettings.DEFAULT_VIDEO); refreshWarning()
        }
        view.findViewById<Button>(R.id.shortcutMp4).setOnClickListener {
            fillVideo(
                CustomFormat(container = "mp4", videoCodec = "h264", audioCodec = "aac")
            ); refreshWarning()
        }
        view.findViewById<Button>(R.id.shortcut720).setOnClickListener {
            fillVideo(CustomFormat(maxHeight = 720)); refreshWarning()
        }
        view.findViewById<Button>(R.id.shortcut480).setOnClickListener {
            fillVideo(CustomFormat(maxHeight = 480)); refreshWarning()
        }
        view.findViewById<Button>(R.id.shortcutMp3).setOnClickListener {
            fillAudio(readAudio().copy(audioCodec = "mp3"))
        }
        view.findViewById<Button>(R.id.shortcutM4a).setOnClickListener {
            fillAudio(readAudio().copy(audioCodec = "m4a"))
        }
        view.findViewById<Button>(R.id.btnUseMp4Compatible).setOnClickListener {
            fillVideo(
                CustomFormat(container = "mp4", videoCodec = "h264", audioCodec = "aac")
            ); refreshWarning()
        }

        view.findViewById<Button>(R.id.btnApplyFormat).setOnClickListener {
            FormatSettings.save(this, readVideo(), readAudio())
            refreshConfigSummary()
            // Se há prévia na tela, a estimativa acompanha a nova configuração.
            val snap = DownloadJob.snapshot
            if (snap.phase == Phase.PREVIEW && snap.meta != null) {
                val format = if (snap.format.audioOnly) FormatSettings.audioSpec(this)
                else FormatSettings.videoSpec(this)
                DownloadJob.update {
                    it.copy(format = format, estimateBytes = format.estimateBytes(it.meta))
                }
            }
            dialog.dismiss()
            toast("Formato salvo 🌙 ${FormatSettings.summaryLine(this)}")
        }
        view.findViewById<Button>(R.id.btnRestoreDefaults).setOnClickListener {
            FormatSettings.restoreDefaults(this)
            refreshConfigSummary()
            dialog.dismiss()
            toast("Padrões restaurados 🌙 ${FormatSettings.summaryLine(this)}")
        }
        dialog.show()
    }

    // ---------------------------------------------------------------- render

    /** Selo colorido do site (inicial + nome), sem logo de terceiros. */
    private fun applySiteBadge(view: TextView, site: SiteInfo?) {
        if (site == null) {
            view.visibility = View.GONE
            return
        }
        view.visibility = View.VISIBLE
        view.text = "${site.initial}  ${site.name}"
        val base = runCatching { Color.parseColor(site.colorHex) }
            .getOrDefault(Color.parseColor("#9D6BFF"))
        // Fundo translúcido da cor do site, texto branco legível no céu.
        val bg = GradientDrawable().apply {
            cornerRadius = 999f
            setColor(Color.argb(70, Color.red(base), Color.green(base), Color.blue(base)))
            setStroke(2, Color.argb(160, Color.red(base), Color.green(base), Color.blue(base)))
        }
        view.background = bg
    }

    private fun refreshSiteChip() {
        val url = extractUrl(inputUrl.text.toString())
        applySiteBadge(textSiteChip, url?.let { SiteRecognizer.fromUrl(it) })
    }

    private fun render(snap: JobSnapshot) {
        refreshSiteChip()
        val busy = snap.isBusy
        val ready = Engine.isReady
        btnDownloadVideo.isEnabled = ready && !busy && snap.phase != Phase.PREVIEW
        btnDownloadAudio.isEnabled = ready && !busy && snap.phase != Phase.PREVIEW
        // v0.3.2 (mockup): cabeçalho, link, botões e resumo ficam sempre
        // visíveis; durante a jornada eles só desabilitam. A prévia compacta
        // e o cartão de status cabem na mesma tela, sem rolar.
        downloadButtonsRow.visibility = View.VISIBLE
        headerBlock.visibility = View.VISIBLE
        linkBlock.visibility = View.VISIBLE
        textConfigSummary.visibility = View.VISIBLE
        btnConfigureFormat.visibility = View.VISIBLE
        btnConfigureFormat.isEnabled = !busy
        inputUrl.isEnabled = !busy

        // Prévia: espaço reservado desde o início do fluxo (esqueleto discreto),
        // miniatura entra sem empurrar o resto.
        val showPreview = busy || snap.phase == Phase.PREVIEW ||
            (snap.phase == Phase.SUCCESS && snap.meta != null)
        cardPreview.visibility = if (showPreview) View.VISIBLE else View.GONE
        if (showPreview) {
            val meta = snap.meta
            applySiteBadge(
                textSiteBadge,
                snap.site ?: SiteRecognizer.fromMeta(meta?.extractorKey, snap.url)
            )
            if (meta != null) {
                // Sem miniatura, o bloco some em vez de deixar buraco.
                thumbnailFrame.visibility =
                    if (meta.thumbnail != null) View.VISIBLE else View.GONE
                imageThumbnail.setImageBitmap(meta.thumbnail)
                textDuration.text = meta.durationLabel()
                textDuration.visibility =
                    if (meta.durationSec > 0) View.VISIBLE else View.INVISIBLE
                textPreviewTitle.text = meta.title
                val estimate = snap.format.estimateBytes(meta) ?: snap.estimateBytes
                val metaParts = mutableListOf<String>()
                meta.uploader?.let { metaParts += it }
                if (meta.durationSec > 0) metaParts += meta.durationLabel()
                metaParts += snap.format.summary()
                if (estimate != null) metaParts += "cerca de ${Humanize.bytes(estimate)}"
                textPreviewMeta.text = metaParts.joinToString(" · ")
            } else {
                thumbnailFrame.visibility = View.VISIBLE
                imageThumbnail.setImageBitmap(null)
                textDuration.visibility = View.INVISIBLE
                textPreviewTitle.text = "Buscando informações…"
                textPreviewMeta.text =
                    "A miniatura, o título e o tamanho estimado aparecem aqui."
            }
            val inPreview = snap.phase == Phase.PREVIEW
            textPreviewHint.text = snap.previewNotice
                ?: "É esse conteúdo mesmo? Confira o título e o tamanho estimado antes de baixar."
            textPreviewHint.visibility = if (inPreview) View.VISIBLE else View.GONE
            previewActions.visibility = if (inPreview) View.VISIBLE else View.GONE
        }

        // Jornada em área fixa: uma etapa por vez, no lugar da barra.
        cardStatus.visibility = if (busy) View.VISIBLE else View.GONE
        if (busy) {
            if (snap.stageText != lastStageText) {
                lastStageText = snap.stageText
                textStage.alpha = 0.25f
                textStage.animate().alpha(1f).setDuration(220).start()
            }
            textStage.text = snap.stageText
            val percent = snap.percent
            if (percent != null) {
                spinnerStage.visibility = View.INVISIBLE
                textPercent.visibility = View.VISIBLE
                textPercent.text = "${percent.toInt()}%"
                progressBar.isIndeterminate = false
                progressBar.progress = (percent * 10).toInt().coerceIn(0, 1000)
            } else {
                spinnerStage.visibility = View.VISIBLE
                textPercent.visibility = View.INVISIBLE
                progressBar.isIndeterminate = true
            }
            textProgressDetail.text = progressDetail(snap)
        } else {
            lastStageText = ""
        }

        // Sucesso / erro / aviso
        cardSuccess.visibility = if (snap.phase == Phase.SUCCESS) View.VISIBLE else View.GONE
        if (snap.phase == Phase.SUCCESS) {
            textSavedName.text = listOfNotNull(snap.savedName, snap.successNotice)
                .joinToString("\n")
        }
        cardError.visibility = if (snap.phase == Phase.ERROR) View.VISIBLE else View.GONE
        if (snap.phase == Phase.ERROR && snap.error != null) {
            textErrorTitle.text = snap.error.title
            textErrorMessage.text = snap.error.message
        }
        if (snap.phase == Phase.CANCELLED) {
            textNotice.text = "Download cancelado."
            textNotice.visibility = View.VISIBLE
        } else if (!noticeSticky) {
            textNotice.visibility = View.GONE
        }

        // Detalhes técnicos: recolhidos, principalmente no erro.
        val hasDetails = snap.logTail.isNotEmpty() ||
            snap.phase == Phase.ERROR || busy
        btnToggleDetails.visibility = if (hasDetails) View.VISIBLE else View.GONE
        btnToggleDetails.text =
            if (detailsExpanded) "Esconder detalhes técnicos" else "Ver detalhes técnicos"
        detailsBox.visibility =
            if (hasDetails && detailsExpanded) View.VISIBLE else View.GONE
        if (detailsExpanded) {
            textDetails.text = diagnosticsText(snap)
        }
    }

    private fun progressDetail(snap: JobSnapshot): String {
        val parts = mutableListOf<String>()
        when {
            snap.downloadedBytes != null && snap.totalBytes != null ->
                parts += "${Humanize.bytes(snap.downloadedBytes)} de ${Humanize.bytes(snap.totalBytes)}"
            snap.downloadedBytes != null ->
                parts += "${Humanize.bytes(snap.downloadedBytes)} baixados"
            snap.estimateBytes != null && snap.stage == Stages.DOWNLOADING ->
                parts += "cerca de ${Humanize.bytes(snap.estimateBytes)} no total"
        }
        Humanize.speed(snap.speedBps).takeIf { it.isNotEmpty() }?.let { parts += it }
        if (snap.percent != null) parts += Humanize.eta(snap.etaSec)
        if (parts.isNotEmpty()) return parts.joinToString(" · ")
        return when (snap.stage) {
            Stages.DEPENDENCIES -> "Conferindo se o motor de download está em dia."
            Stages.SAVING -> "Guardando em Downloads/Noctube…"
            Stages.FINISHING -> "Isso leva só alguns segundos."
            else -> "Isso leva só alguns segundos."
        }
    }

    private fun diagnosticsText(snap: JobSnapshot): String {
        val version = Engine.ytDlpVersion(this) ?: "desconhecida"
        val header = listOf(
            "Noctube ${UpdateChecker.installedVersion(this)}",
            "yt-dlp: $version",
            "Motor atualizado há ${EngineUpdater.daysSinceUpdate(this)} dia(s)",
            "Site: ${snap.site?.name ?: SiteRecognizer.fromUrl(snap.url)?.name ?: "—"}",
            "Formato: ${snap.format.summary()}",
            "Etapa: ${snap.stageText.ifBlank { "—" }}",
            "---"
        )
        val tail = snap.logTail.takeLast(25)
        return (header + tail).joinToString("\n")
    }

    private fun copyDiagnostics() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(
            ClipData.newPlainText("Diagnóstico Noctube", diagnosticsText(DownloadJob.snapshot))
        )
        toast("Diagnóstico copiado 🌙")
    }

    // ------------------------------------------------------------------ misc

    private var noticeSticky = false

    private fun showNotice(message: String) {
        noticeSticky = true
        textNotice.text = message
        textNotice.visibility = View.VISIBLE
        textNotice.postDelayed({
            noticeSticky = false
            if (DownloadJob.snapshot.phase != Phase.CANCELLED) {
                textNotice.visibility = View.GONE
            }
        }, 6000)
    }

    private fun openSavedFile() {
        val snap = DownloadJob.snapshot
        val uri = snap.savedUri ?: run {
            toast("Arquivo não encontrado.")
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, snap.savedMime ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(intent) }.onFailure {
            toast("Não achei um app para abrir esse arquivo. Ele está em Downloads/Noctube.")
        }
    }

    private fun shareSavedFile() {
        val snap = DownloadJob.snapshot
        val uri = snap.savedUri ?: run {
            toast("Arquivo não encontrado.")
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = snap.savedMime ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            startActivity(Intent.createChooser(intent, "Compartilhar arquivo"))
        }.onFailure { toast("Não consegui compartilhar esse arquivo.") }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
            val url = shared?.let { extractUrl(it) }
            if (url != null && !DownloadJob.snapshot.isBusy) {
                inputUrl.setText(url)
                DownloadJob.reset()
                showNotice("Link recebido 🌙 Toque em Baixar vídeo ou Baixar áudio.")
            }
        }
    }

    private fun pasteFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()
        val url = text?.let { extractUrl(it) }
        if (url != null) {
            inputUrl.setText(url)
            showNotice("Link colado 🌙 Toque em Baixar vídeo ou Baixar áudio.")
        } else {
            toast("Não achei um link na área de transferência.")
        }
    }

    private fun extractUrl(text: String): String? {
        val match = Regex("""https?://[^\s]+""").find(text.trim()) ?: return null
        return match.value.trimEnd(')', ']', '}', '"', '\'', ',')
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val REQUEST_NOTIFICATIONS = 42
    }
}
