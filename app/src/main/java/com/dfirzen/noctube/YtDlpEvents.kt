package com.dfirzen.noctube

/**
 * Parser dos eventos do yt-dlp, separado da UI: traduz as linhas cruas do
 * motor para eventos da jornada amigável. O log cru nunca vai para a tela;
 * só alimenta os "detalhes técnicos" recolhidos, já sanitizado.
 */
sealed class YtEvent {
    /** Extração em andamento (webpage, player API, formatos…). */
    object Extracting : YtEvent()

    /** Formatos escolhidos; [separateTracks] = vídeo e áudio separados. */
    data class FormatsChosen(val separateTracks: Boolean) : YtEvent()

    /** Começou a baixar um arquivo (trilha). */
    data class Destination(val fileName: String) : YtEvent()

    data class Progress(
        val percent: Float,
        val totalBytes: Long?,
        val downloadedBytes: Long?,
        val speedBps: Long?,
        val etaSec: Long?
    ) : YtEvent()

    /** Juntando vídeo e áudio (ffmpeg merge). */
    object Merging : YtEvent()

    /** Extraindo/convertendo áudio. */
    object ExtractingAudio : YtEvent()

    object Embedding : YtEvent()
    object Other : YtEvent()
}

object YtDlpEventParser {

    // [download]  12.3% of ~199.98MiB at  350.12KiB/s ETA 09:45
    // [download] 100% of 199.98MiB in 00:09:41 at 350.12KiB/s
    private val progressRegex = Regex(
        """\[download]\s+(\d+(?:\.\d+)?)%\s+of\s+~?\s*([\d.]+)\s*([KMGT]?i?B)""" +
            """(?:\s+at\s+([\d.]+)\s*([KMGT]?i?B)/s)?(?:\s+ETA\s+(\d+):(\d+)(?::(\d+))?)?"""
    )
    private val destinationRegex = Regex("""\[download]\s+Destination:\s*(.+)""")
    private val formatsRegex = Regex("""\[info]\s+.*?:\s+Downloading\s+\d+\s+format\(s\):\s*(.+)""")

    fun parse(line: String): YtEvent {
        val l = line.trim()
        progressRegex.find(l)?.let { m ->
            val percent = m.groupValues[1].toFloatOrNull() ?: return YtEvent.Other
            val total = toBytes(m.groupValues[2].toDoubleOrNull(), m.groupValues[3])
            val speed = toBytes(m.groupValues[4].toDoubleOrNull(), m.groupValues[5])
            val eta = when {
                m.groupValues[8].isNotEmpty() ->
                    (m.groupValues[6].toLongOrNull() ?: 0) * 3600 +
                        (m.groupValues[7].toLongOrNull() ?: 0) * 60 +
                        (m.groupValues[8].toLongOrNull() ?: 0)
                m.groupValues[6].isNotEmpty() ->
                    (m.groupValues[6].toLongOrNull() ?: 0) * 60 +
                        (m.groupValues[7].toLongOrNull() ?: 0)
                else -> null
            }
            return YtEvent.Progress(
                percent = percent,
                totalBytes = total,
                downloadedBytes = total?.let { (it * percent / 100.0).toLong() },
                speedBps = speed,
                etaSec = eta
            )
        }
        destinationRegex.find(l)?.let { m ->
            return YtEvent.Destination(m.groupValues[1].substringAfterLast('/'))
        }
        formatsRegex.find(l)?.let { m ->
            return YtEvent.FormatsChosen(separateTracks = m.groupValues[1].contains('+'))
        }
        return when {
            l.contains("[Merger]") -> YtEvent.Merging
            l.contains("[ExtractAudio]") -> YtEvent.ExtractingAudio
            l.contains("[EmbedThumbnail]") || l.contains("[EmbedSubtitle]") -> YtEvent.Embedding
            // Qualquer extrator: "[soundcloud] ...", "[TikTok] ...",
            // "[generic] ..." — a etapa de análise é a mesma.
            l.startsWith("[info]") ||
                Regex("""^\[[^\]]+]\s+.*(Downloading|Extracting|Resolving)""")
                    .containsMatchIn(l) ||
                l.contains("Downloading webpage") || l.contains("player API") ->
                YtEvent.Extracting
            else -> YtEvent.Other
        }
    }

    private fun toBytes(value: Double?, unit: String): Long? {
        if (value == null || unit.isEmpty()) return null
        val multiplier = when (unit) {
            "B" -> 1.0
            "KiB" -> 1024.0; "MiB" -> 1024.0 * 1024; "GiB" -> 1024.0 * 1024 * 1024
            "TiB" -> 1024.0 * 1024 * 1024 * 1024
            "KB" -> 1000.0; "MB" -> 1000.0 * 1000; "GB" -> 1000.0 * 1000 * 1000
            "TB" -> 1000.0 * 1000 * 1000 * 1000
            else -> return null
        }
        return (value * multiplier).toLong()
    }

    /** Remove URLs assinadas e qualquer rastro de credencial do log. */
    fun sanitize(line: String): String {
        var s = line
        s = s.replace(Regex("""https?://\S+"""), "[link]")
        s = s.replace(
            Regex("""(?i)(cookie|token|signature|sig|key|password|authorization)[=:]\S+"""),
            "$1=[oculto]"
        )
        return s.trim()
    }
}

/** Erros traduzidos por categoria, a partir das mensagens do yt-dlp. */
data class FriendlyError(val title: String, val message: String)

object ErrorTaxonomy {

    fun classify(
        rawMessage: String?, logTail: String, site: SiteInfo? = null
    ): FriendlyError {
        val siteName = site?.name
        val subject = site?.subjectPhrase() ?: "O site"
        val deSite = site?.dePhrase() ?: "do site"
        // Falha só de legenda é acessório: nunca vira "YouTube recusou"
        // nem dispara atualização do motor + nova tentativa. As linhas de
        // legenda saem da análise; o resto do log continua valendo.
        val text = ((rawMessage ?: "") + "\n" + logTail).lowercase()
            .lines()
            .filterNot { it.contains("subtitle") || it.contains("legenda") }
            .joinToString("\n")
        return when {
            containsAny(
                text, "unable to resolve host", "name or service not known",
                "network is unreachable", "connection reset", "timed out",
                "temporary failure in name resolution", "no address associated",
                "failed to establish a new connection", "connection aborted"
            ) -> FriendlyError(
                "Sem conexão com a internet",
                "Não consegui falar com ${siteName ?: "o site"}. Confira o Wi-Fi ou os dados móveis e tente de novo."
            )
            containsAny(
                text, "private video", "video unavailable", "this video is unavailable",
                "this content is unavailable", "media not found", "404: not found",
                "http error 404", "this post is unavailable",
                "has been removed", "account associated with this video has been terminated",
                "video is no longer available", "not available in your country",
                "blocked it in your country", "copyright"
            ) -> FriendlyError(
                "Conteúdo indisponível",
                "Esse conteúdo está privado, foi removido ou não está disponível para download."
            )
            containsAny(
                text, "sign in to confirm your age", "age-restricted", "age restricted",
                "login required", "members-only", "join this channel",
                "sign in to confirm you're not a bot", "confirm you are not a bot",
                "login required to access", "please log in", "you need to log in",
                "this content is not available to guests"
            ) -> FriendlyError(
                "Esse conteúdo pede login",
                "Conteúdo com restrição de idade ou só para membros ainda não baixa no Noctube, " +
                    "porque ele não usa sua conta. Tente outro link."
            )
            containsAny(
                text, "requested format is not available", "no video formats found",
                "no formats found"
            ) -> FriendlyError(
                "Formato indisponível",
                "O formato escolhido não existe para esse conteúdo. Tente “Melhor qualidade” ou ajuste em Configurar formato."
            )
            containsAny(
                text, "no space left", "not enough space", "disk full", "enospc"
            ) -> FriendlyError(
                "Sem espaço no celular",
                "Não há espaço livre suficiente para esse download. Libere um pouco de espaço ou escolha uma qualidade menor."
            )
            containsAny(
                text, "http error 403", "403: forbidden", "http error 429",
                "too many requests", "throttl", "player response", "po token",
                "unable to extract", "signature extraction failed", "nsig extraction failed"
            ) -> FriendlyError(
                "$subject recusou temporariamente",
                "Isso costuma acontecer quando o site muda algo do lado dele. " +
                    "Já tentei atualizar o motor de download e repetir; " +
                    "espere um pouco e tente de novo."
            )
            containsAny(text, "unsupported url", "is not a valid url", "invalid url") ->
                FriendlyError(
                    "Link não reconhecido",
                    "Esse link não parece ser de um vídeo ou áudio. Confira se copiou o endereço completo."
                )
            else -> FriendlyError(
                "Não consegui baixar esse conteúdo",
                "Algo deu errado no meio do caminho. Tente de novo; se continuar, " +
                    "copie os detalhes técnicos para a gente investigar."
            )
        }
    }

    private fun containsAny(text: String, vararg needles: String): Boolean =
        needles.any { text.contains(it) }
}

/**
 * A falha é recusa temporária do site (403/429/PO token/extração)?
 * Vale para qualquer site: atualiza o motor uma vez e repete.
 */
fun FriendlyError.isTemporaryRefusal(): Boolean =
    title.endsWith("recusou temporariamente")
