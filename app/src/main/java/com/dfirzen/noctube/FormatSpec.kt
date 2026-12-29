package com.dfirzen.noctube

/**
 * Especificação de formato escolhida pelo usuário: um preset simples ou a
 * configuração personalizada (como a do desktop). Sabe virar argumentos do
 * yt-dlp, resumo legível e estimativa de tamanho a partir dos metadados.
 */
data class CustomFormat(
    val maxHeight: Int = 0,               // 0 = melhor
    val container: String = "auto",       // auto, mp4, mkv, webm
    val videoCodec: String = "auto",      // auto, h264, vp9, av1
    val audioCodec: String = "auto",      // auto, aac, m4a, opus, mp3
    val audioQualityKbps: Int = 0,        // 0 = melhor, 192, 128
    val audioOnly: Boolean = false,
    val subtitles: Boolean = false,
    val embedThumbnail: Boolean = false
) {
    fun encode(): String = listOf(
        maxHeight, container, videoCodec, audioCodec, audioQualityKbps,
        audioOnly, subtitles, embedThumbnail
    ).joinToString("|")

    companion object {
        fun decode(s: String): CustomFormat {
            val p = s.split("|")
            if (p.size < 8) return CustomFormat()
            return CustomFormat(
                maxHeight = p[0].toIntOrNull() ?: 0,
                container = p[1], videoCodec = p[2], audioCodec = p[3],
                audioQualityKbps = p[4].toIntOrNull() ?: 0,
                audioOnly = p[5].toBoolean(), subtitles = p[6].toBoolean(),
                embedThumbnail = p[7].toBoolean()
            )
        }
    }
}

class FormatSpec private constructor(
    val id: String,
    val label: String,
    val subtitle: String,
    val custom: CustomFormat? = null
) {
    val isCustom: Boolean get() = custom != null
    val audioOnly: Boolean
        get() = id == "mp3" || id == "m4a" || custom?.audioOnly == true

    /** Rótulo da etapa final (juntar/converter). */
    val finishLabel: String
        get() = when {
            !audioOnly -> "Juntando vídeo e áudio…"
            id == "mp3" || custom?.audioCodec == "mp3" -> "Convertendo para MP3…"
            id == "m4a" || custom?.audioCodec == "m4a" -> "Convertendo para M4A…"
            custom?.audioCodec == "aac" -> "Convertendo para AAC…"
            custom?.audioCodec == "opus" -> "Convertendo para Opus…"
            else -> "Preparando o áudio…"
        }

    fun encode(): String = if (custom != null) "custom:" + custom.encode() else id

    fun summary(): String {
        val c = custom ?: return label
        return if (c.audioOnly) "Áudio: " + FormatSettings.audioSummary(c)
        else "Vídeo: " + FormatSettings.videoSummary(c)
    }

    /** A combinação pode exigir transcodificação no celular? */
    fun mayNeedConversion(): Boolean {
        val c = custom ?: return false
        if (c.audioOnly) return c.audioCodec == "mp3"
        // MP4/WebM com codec que não mora bem no contêiner força reencode ou
        // o yt-dlp troca o contêiner; avisamos em vez de prometer.
        if (c.container == "mp4" && (c.videoCodec == "vp9" || c.videoCodec == "av1")) return true
        if (c.container == "webm" && c.videoCodec == "h264") return true
        if (c.audioCodec == "mp3") return true
        return false
    }

    /** Argumentos do yt-dlp (pares opção/valor; valor null = flag). */
    fun args(): List<Pair<String, String?>> {
        val out = mutableListOf<Pair<String, String?>>()
        when (id) {
            "best" -> out += "-f" to "bv*+ba/b"
            "mp4" -> {
                out += "-f" to
                    "bv*[ext=mp4][vcodec^=avc]+ba[ext=m4a]/b[ext=mp4][vcodec^=avc]/" +
                    "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b"
                out += "--merge-output-format" to "mp4"
            }
            "720" -> out += "-f" to "bv*[height<=720]+ba/b[height<=720]/bv*+ba/b"
            "480" -> out += "-f" to "bv*[height<=480]+ba/b[height<=480]/bv*+ba/b"
            "mp3" -> {
                out += "-f" to "ba/b"
                out += "-x" to null
                out += "--audio-format" to "mp3"
                out += "--audio-quality" to "0"
            }
            "m4a" -> {
                out += "-f" to "ba[ext=m4a]/ba/b"
                out += "-x" to null
                out += "--audio-format" to "m4a"
            }
            else -> out += customArgs(custom ?: CustomFormat())
        }
        return out
    }

    private fun customArgs(c: CustomFormat): List<Pair<String, String?>> {
        val out = mutableListOf<Pair<String, String?>>()
        val heightFilter = if (c.maxHeight > 0) "[height<=${c.maxHeight}]" else ""
        val vcodecFilter = when (c.videoCodec) {
            "h264" -> "[vcodec^=avc]"
            "vp9" -> "[vcodec^=vp9]"
            "av1" -> "[vcodec^=av01]"
            else -> ""
        }
        val acodecFilter = when (c.audioCodec) {
            "aac", "m4a" -> "[acodec^=mp4a]"
            "opus" -> "[acodec^=opus]"
            else -> ""
        }
        if (c.audioOnly) {
            out += "-f" to "ba$acodecFilter/ba/b"
            out += "-x" to null
            out += "--audio-format" to when (c.audioCodec) {
                "mp3" -> "mp3"; "m4a" -> "m4a"; "aac" -> "aac"
                "opus" -> "opus"; else -> "best"
            }
            out += "--audio-quality" to
                if (c.audioQualityKbps > 0) "${c.audioQualityKbps}K" else "0"
            if (c.embedThumbnail) out += "--embed-thumbnail" to null
        } else {
            val video = "bv*$heightFilter$vcodecFilter"
            val audio = "ba$acodecFilter"
            // Com filtros específicos, cai para alternativas mais simples se
            // não existir a combinação exata — nunca promete o impossível.
            val selector = buildString {
                append("$video+$audio/")
                if (vcodecFilter.isNotEmpty()) append("bv*$heightFilter+$audio/")
                if (acodecFilter.isNotEmpty()) append("bv*$heightFilter+ba/")
                append("b$heightFilter/bv*+ba/b")
            }
            out += "-f" to selector
            if (c.container != "auto") out += "--merge-output-format" to c.container
            if (c.audioQualityKbps > 0) {
                // Qualidade de áudio em vídeo: prefere trilha até o teto pedido.
                out += "--audio-quality" to "${c.audioQualityKbps}K"
            }
        }
        // Legendas NÃO vão neste comando: são acessório e nunca podem
        // derrubar o download principal (um 429 na legenda abortava tudo).
        // Elas são buscadas em etapa separada, best-effort — ver
        // subtitleArgs() e DownloadService.fetchSubtitles().
        return out
    }

    /** O usuário pediu legendas nesta configuração de vídeo? */
    val wantsSubtitles: Boolean
        get() = custom?.subtitles == true && !audioOnly

    /**
     * Vale tentar legenda neste conteúdo? Só onde faz sentido: o usuário
     * pediu, é vídeo, e os metadados indicam legenda ou o site é conhecido
     * de vídeo. Sem metadados, tenta (best-effort, nunca derruba nada).
     */
    fun shouldFetchSubtitles(meta: VideoMeta?, site: SiteInfo?): Boolean {
        if (!wantsSubtitles) return false
        if (meta != null && meta.isAudioOnlyContent) return false
        if (site?.audioOnlySite == true) return false
        if (meta != null) return meta.hasSubtitles || site?.known == true
        return true
    }

    /** Embutir a legenda no arquivo (só onde o contêiner aceita bem)? */
    val embedSubtitles: Boolean
        get() = wantsSubtitles &&
            (custom?.container == "mkv" || custom?.container == "auto")

    /**
     * Argumentos da etapa separada de legendas: só português, um pedido por
     * vez (manual primeiro; automática só como fallback se não houver
     * manual). Antes eram pt, pt-PT, en-orig e en no mesmo comando — quatro
     * pedidos que ajudavam a tomar HTTP 429.
     */
    fun subtitleArgs(auto: Boolean): List<Pair<String, String?>> = listOf(
        "--skip-download" to null,
        if (auto) "--write-auto-subs" to null else "--write-subs" to null,
        "--sub-langs" to "pt",
        "--sub-format" to "vtt/best"
    )

    /**
     * Estimativa de tamanho em bytes a partir dos formatos dos metadados.
     * Retorna null quando não dá para estimar com honestidade.
     */
    fun estimateBytes(meta: VideoMeta?): Long? {
        if (meta == null) return null
        // Sem duração ainda dá para estimar pelos tamanhos dos formatos;
        // só as contas por bitrate/conversão precisam da duração.
        val formats = meta.formats
        fun sizeOf(f: VideoMeta.FormatInfo): Long? {
            if (f.fileSize > 0) return f.fileSize
            if (f.fileSizeApprox > 0) return f.fileSizeApprox
            if (f.tbrKbps > 0 && meta.durationSec > 0) {
                return (f.tbrKbps * 1000.0 / 8 * meta.durationSec).toLong()
            }
            return null
        }
        val audioOnlyFormats = formats.filter { it.isAudioOnly }
        val bestAudio = audioOnlyFormats.maxByOrNull { it.abrKbps }
        val audioBytes = bestAudio?.let { sizeOf(it) }

        if (audioOnly) {
            val qualityCap = when {
                id == "mp3" -> 320
                custom != null && custom.audioQualityKbps > 0 -> custom.audioQualityKbps
                else -> 0
            }
            val abr = bestAudio?.abrKbps?.takeIf { it > 0 } ?: 128.0
            val effective = if (qualityCap > 0) minOf(abr, qualityCap.toDouble()) else abr
            // MP3 converte: tamanho segue a qualidade de saída, não a de origem.
            if (id == "mp3" || custom?.audioCodec == "mp3") {
                if (meta.durationSec <= 0) return audioBytes
                val outKbps = if (qualityCap > 0) qualityCap else 320
                return (outKbps * 1000.0 / 8 * meta.durationSec).toLong()
            }
            if (audioBytes != null) return audioBytes
            return if (meta.durationSec > 0) {
                (effective * 1000.0 / 8 * meta.durationSec).toLong()
            } else null
        }

        val maxHeight = when (id) {
            "720" -> 720; "480" -> 480
            else -> custom?.maxHeight ?: 0
        }
        var candidates = formats.filter { it.hasVideo }
        if (maxHeight > 0) {
            val within = candidates.filter { it.height in 1..maxHeight }
            if (within.isNotEmpty()) candidates = within
        }
        if (id == "mp4" || custom?.container == "mp4") {
            val mp4 = candidates.filter { it.ext == "mp4" }
            if (mp4.isNotEmpty()) candidates = mp4
        }
        val video = candidates.maxWithOrNull(
            compareBy<VideoMeta.FormatInfo> { it.height }.thenBy { it.tbrKbps }
        ) ?: return null
        val videoBytes = sizeOf(video) ?: return null
        // Formato progressivo já traz áudio; senão soma a melhor trilha.
        return if (video.hasAudio) videoBytes else videoBytes + (audioBytes ?: 0L)
    }

    companion object {
        val PRESETS: List<FormatSpec> = listOf(
            FormatSpec("best", "Melhor qualidade", "Máxima, contêiner automático"),
            FormatSpec("mp4", "MP4 compatível", "Abre em qualquer player, sem converter"),
            FormatSpec("720", "Até 720p", "Menor e mais rápido"),
            FormatSpec("480", "Até 480p", "Economiza espaço"),
            FormatSpec("mp3", "Áudio MP3", "Só o som, convertido"),
            FormatSpec("m4a", "Áudio M4A", "Só o som, sem converter quando dá")
        )

        fun preset(id: String): FormatSpec =
            PRESETS.firstOrNull { it.id == id } ?: PRESETS[0]

        fun custom(c: CustomFormat): FormatSpec =
            FormatSpec("custom", "Personalizado", "Do seu jeito, como no desktop", c)

        fun decode(s: String?): FormatSpec {
            if (s == null) return PRESETS[0]
            return if (s.startsWith("custom:")) {
                custom(CustomFormat.decode(s.removePrefix("custom:")))
            } else preset(s)
        }
    }
}
