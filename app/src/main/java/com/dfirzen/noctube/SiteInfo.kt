package com.dfirzen.noctube

import java.net.URI

/**
 * Reconhecimento do site a partir do link (e do extractor do yt-dlp).
 *
 * É só apresentação e comportamento gentil: o Noctube não tem lista de
 * sites permitidos nem bloqueados. Se o yt-dlp consegue baixar, o app
 * baixa — o selo só mostra de onde o conteúdo veio e ajuda nas
 * mensagens ("O SoundCloud recusou temporariamente").
 */
data class SiteInfo(
    val name: String,          // nome amigável: "SoundCloud", "example.com"
    val host: String?,         // host limpo do link, quando houver
    val known: Boolean,        // site conhecido tem selo próprio
    val audioOnlySite: Boolean,// site só de áudio (SoundCloud etc.)
    val colorHex: String       // cor do selo (sem baixar logo de terceiros)
) {
    /** Inicial do selo (ex.: "S" de SoundCloud, "▶" nunca; só letra). */
    val initial: String get() = name.firstOrNull { it.isLetterOrDigit() }
        ?.uppercase() ?: "•"

    /** "do YouTube", "do SoundCloud", "do TikTok", "de example.com". */
    fun dePhrase(): String = if (known) {
        when (name) {
            "Twitch", "Archive.org" -> "da $name"
            else -> "do $name"
        }
    } else "de $name"

    /** "O YouTube recusou…", "O SoundCloud recusou…", "O site recusou…". */
    fun subjectPhrase(): String = if (known) {
        when (name) {
            "Twitch", "Archive.org" -> "A $name"
            else -> "O $name"
        }
    } else "O site ($name)"
}

object SiteRecognizer {

    private data class KnownSite(
        val name: String,
        val colorHex: String,
        val audioOnly: Boolean = false,
        val hosts: List<String>,
        val extractorKeys: List<String>
    )

    private val KNOWN: List<KnownSite> = listOf(
        KnownSite("YouTube Music", "#FF4E45", true,
            listOf("music.youtube.com"), listOf("youtubemusic")),
        KnownSite("YouTube", "#FF3B30", false,
            listOf("youtube.com", "youtu.be", "youtube-nocookie.com"),
            listOf("youtube")),
        KnownSite("TikTok", "#25F4EE", false,
            listOf("tiktok.com"), listOf("tiktok")),
        KnownSite("Instagram", "#E1306C", false,
            listOf("instagram.com"), listOf("instagram")),
        KnownSite("Facebook", "#1877F2", false,
            listOf("facebook.com", "fb.watch", "fb.com"),
            listOf("facebook")),
        KnownSite("X", "#E7E9EA", false,
            listOf("x.com", "twitter.com"), listOf("twitter", "x")),
        KnownSite("Reddit", "#FF5700", false,
            listOf("reddit.com", "redd.it"), listOf("reddit")),
        KnownSite("Twitch", "#9146FF", false,
            listOf("twitch.tv"), listOf("twitch")),
        KnownSite("Vimeo", "#17B3E8", false,
            listOf("vimeo.com"), listOf("vimeo")),
        KnownSite("SoundCloud", "#FF5500", true,
            listOf("soundcloud.com", "snd.sc"), listOf("soundcloud")),
        KnownSite("Bandcamp", "#1DA0C3", true,
            listOf("bandcamp.com"), listOf("bandcamp")),
        KnownSite("Mixcloud", "#5000FF", true,
            listOf("mixcloud.com"), listOf("mixcloud")),
        KnownSite("Dailymotion", "#0A0A0A", false,
            listOf("dailymotion.com", "dai.ly"), listOf("dailymotion")),
        KnownSite("Rumble", "#85C742", false,
            listOf("rumble.com"), listOf("rumble")),
        KnownSite("Bilibili", "#FB7299", false,
            listOf("bilibili.com", "b23.tv"), listOf("bilibili")),
        KnownSite("Bluesky", "#0085FF", false,
            listOf("bsky.app"), listOf("bluesky")),
        KnownSite("Archive.org", "#B8A9D9", false,
            listOf("archive.org"), listOf("archive")),
        KnownSite("Globoplay", "#FF5A1F", false,
            listOf("globoplay.globo.com"), listOf("globoplay", "globo")),
        KnownSite("Kick", "#53FC18", false,
            listOf("kick.com"), listOf("kick")),
        KnownSite("Odysee", "#EF1970", false,
            listOf("odysee.com"), listOf("odysee")),
        KnownSite("Niconico", "#E8E8E8", false,
            listOf("nicovideo.jp", "nico.ms"), listOf("niconico")),
        KnownSite("Streamable", "#0F90FA", false,
            listOf("streamable.com"), listOf("streamable")),
        KnownSite("Threads", "#E7E9EA", false,
            listOf("threads.net", "threads.com"), listOf("threads")),
        KnownSite("Pinterest", "#E60023", false,
            listOf("pinterest.com", "pin.it"), listOf("pinterest")),
        KnownSite("Imgur", "#1BB76E", false,
            listOf("imgur.com"), listOf("imgur")),
        KnownSite("Audius", "#CC0FE0", true,
            listOf("audius.co"), listOf("audius")),
        KnownSite("TED", "#E62B1E", false,
            listOf("ted.com"), listOf("ted"))
    )

    /** Site a partir do link colado/compartilhado. Nunca bloqueia nada. */
    fun fromUrl(url: String?): SiteInfo? {
        val host = hostOf(url) ?: return null
        KNOWN.firstOrNull { site ->
            site.hosts.any { host == it || host.endsWith(".$it") }
        }?.let { return it.toInfo(host) }
        // Desconhecido: mostra o domínio limpo, sem tratar como erro.
        return SiteInfo(
            name = cleanDomain(host), host = host, known = false,
            audioOnlySite = false, colorHex = "#9D6BFF"
        )
    }

    /**
     * Site a partir dos metadados (extractor_key do yt-dlp), com o link
     * como reserva. É o que aparece no selo da prévia.
     */
    fun fromMeta(extractorKey: String?, url: String?): SiteInfo? {
        val key = extractorKey?.lowercase()?.replace(Regex("[^a-z0-9]"), "")
        if (!key.isNullOrBlank() && key != "generic") {
            KNOWN.firstOrNull { site ->
                site.extractorKeys.any { key == it || key.startsWith(it) }
            }?.let { return it.toInfo(hostOf(url)) }
        }
        return fromUrl(url)
    }

    private fun KnownSite.toInfo(host: String?) = SiteInfo(
        name = name, host = host, known = true,
        audioOnlySite = audioOnly, colorHex = colorHex
    )

    fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val raw = url.trim()
        val host = runCatching { URI(raw).host }.getOrNull()
            ?: Regex("""^(?:https?://)?([^/\s:?#]+)""").find(raw)?.groupValues?.get(1)
        return host?.lowercase()?.removePrefix("www.")?.ifBlank { null }
    }

    /** "www.example.com" → "example.com"; subdomínios úteis ficam. */
    private fun cleanDomain(host: String): String = host.removePrefix("www.")
}
