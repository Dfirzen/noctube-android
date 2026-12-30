package com.dfirzen.noctube

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização do próprio app pelo GitHub Releases (v0.4.1).
 *
 * Ao abrir, no máximo 1x por dia, consulta a última release pública de
 * Dfirzen/noctube-android. Se houver versão maior que a instalada, a tela
 * mostra um banner discreto; "Atualizar" baixa o asset .apk e abre o
 * instalador do Android. Sem internet ou qualquer falha: silêncio total.
 * O botão "Verificar atualizações" (v0.4.3) força a consulta na hora e
 * devolve um resultado amigável para a tela mostrar.
 *
 * Segurança: nenhum token embutido (repositório público); só aceita asset
 * cuja URL seja github.com/Dfirzen/noctube-android/releases/download/… e
 * confere o tamanho baixado com o tamanho informado pela API.
 */
object UpdateChecker {

    private const val PREFS = "noctube_update"
    private const val API_URL =
        "https://api.github.com/repos/Dfirzen/noctube-android/releases/latest"
    private const val RELEASE_PATH_PREFIX =
        "/Dfirzen/noctube-android/releases/download/"
    private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    private const val DISMISS_MS = 3L * 24 * 60 * 60 * 1000

    /** Resultado da verificação manual (botão "Verificar atualizações"). */
    sealed interface ManualResult {
        data class Available(val info: UpdateInfo) : ManualResult
        data object UpToDate : ManualResult
        data object Failed : ManualResult
    }

    data class UpdateInfo(
        val tag: String,
        val version: String,
        val apkUrl: String,
        val apkSize: Long,
        val apkName: String
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun installedVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "0.0.0"

    /**
     * Devolve a atualização disponível (se houver e não tiver sido adiada),
     * consultando a rede no máximo 1x por dia. Chamar fora da thread de UI.
     * Qualquer falha devolve o cache (ou null) sem fazer barulho.
     */
    fun check(context: Context): UpdateInfo? {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        val due = now - p.getLong("last_check_ms", 0L) >= CHECK_INTERVAL_MS
        if (due) {
            // Marca a tentativa mesmo se falhar: sem internet não vira
            // tentativa a cada abertura do app.
            p.edit().putLong("last_check_ms", now).apply()
            fetchLatest()?.let { cachePending(context, it) }
        }
        val info = cachedPending(context) ?: return null
        if (!isNewer(info.version, installedVersion(context))) return null
        // "Depois": esconde esta versão por alguns dias; uma versão ainda
        // mais nova volta a aparecer na hora.
        if (p.getString("dismissed_tag", null) == info.tag &&
            now < p.getLong("dismissed_until_ms", 0L)
        ) return null
        return info
    }

    /**
     * Verificação manual: consulta o GitHub na hora, ignorando o limite de
     * 1x por dia (e o "Depois" — quem tocou quer saber agora), atualizando
     * o registro da última consulta. Chamar fora da thread de UI.
     */
    fun checkNow(context: Context): ManualResult {
        prefs(context).edit()
            .putLong("last_check_ms", System.currentTimeMillis()).apply()
        val info = fetchLatest() ?: return ManualResult.Failed
        cachePending(context, info)
        return if (isNewer(info.version, installedVersion(context))) {
            ManualResult.Available(info)
        } else {
            ManualResult.UpToDate
        }
    }

    private fun cachePending(context: Context, info: UpdateInfo) {
        prefs(context).edit()
            .putString("pending_tag", info.tag)
            .putString("pending_version", info.version)
            .putString("pending_url", info.apkUrl)
            .putLong("pending_size", info.apkSize)
            .putString("pending_name", info.apkName)
            .apply()
    }

    private fun cachedPending(context: Context): UpdateInfo? {
        val p = prefs(context)
        return UpdateInfo(
            tag = p.getString("pending_tag", null) ?: return null,
            version = p.getString("pending_version", null) ?: return null,
            apkUrl = p.getString("pending_url", null) ?: return null,
            apkSize = p.getLong("pending_size", 0L),
            apkName = p.getString("pending_name", null) ?: "noctube.apk"
        )
    }

    fun dismiss(context: Context, info: UpdateInfo) {
        prefs(context).edit()
            .putString("dismissed_tag", info.tag)
            .putLong("dismissed_until_ms", System.currentTimeMillis() + DISMISS_MS)
            .apply()
    }

    private fun fetchLatest(): UpdateInfo? = runCatching {
        val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Noctube-Android")
        }
        try {
            if (conn.responseCode != 200) return null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name").trim()
            val version = tag.removePrefix("v").removePrefix("V")
            if (version.isBlank() || parseVersion(version) == null) return null
            val assets = json.optJSONArray("assets") ?: return null
            var best: UpdateInfo? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (!name.lowercase().endsWith(".apk")) continue
                val url = asset.optString("browser_download_url")
                if (!isTrustedAssetUrl(url)) continue
                val info = UpdateInfo(
                    tag = tag,
                    version = version,
                    apkUrl = url,
                    apkSize = asset.optLong("size", 0L),
                    apkName = name
                )
                // Prefere o asset com o nome do app, se houver mais de um.
                if (best == null || name.lowercase().startsWith("noctube")) best = info
            }
            best
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    /** Só asset da release oficial deste repositório. */
    fun isTrustedAssetUrl(url: String): Boolean = runCatching {
        val u = URL(url)
        u.protocol == "https" &&
            u.host.equals("github.com", ignoreCase = true) &&
            u.path.startsWith(RELEASE_PATH_PREFIX)
    }.getOrDefault(false)

    private fun parseVersion(v: String): List<Int>? {
        val parts = v.trim().split(".")
        if (parts.isEmpty() || parts.size > 4) return null
        return parts.map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
        }
    }

    fun isNewer(candidate: String, installed: String): Boolean {
        val c = parseVersion(candidate) ?: return false
        val i = parseVersion(installed) ?: return false
        for (idx in 0 until maxOf(c.size, i.size)) {
            val cv = c.getOrElse(idx) { 0 }
            val iv = i.getOrElse(idx) { 0 }
            if (cv != iv) return cv > iv
        }
        return false
    }

    /**
     * Baixa o APK para o cache interno, reportando 0..100 (ou -1 sem total).
     * Confere o tamanho final com o da API; divergiu, apaga e lança erro.
     * Chamar fora da thread de UI.
     */
    fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): File {
        require(isTrustedAssetUrl(info.apkUrl)) { "URL de atualização não confiável" }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Nome seguro, sempre sem espaços (extensão .apk intacta).
        val safeName = info.apkName.replace(Regex("[^A-Za-z0-9._-]"), "-")
            .ifBlank { "noctube-${info.version}.apk" }
        val target = File(dir, safeName)
        val tmp = File(dir, "$safeName.part")
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Noctube-Android")
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            val total = if (info.apkSize > 0) info.apkSize else conn.contentLengthLong
            var downloaded = 0L
            var lastPercent = -1
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val percent =
                            if (total > 0) (downloaded * 100 / total).toInt() else -1
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
            }
            if (info.apkSize > 0 && tmp.length() != info.apkSize) {
                val got = tmp.length()
                tmp.delete()
                throw IllegalStateException(
                    "Tamanho baixado ($got) difere do esperado (${info.apkSize})"
                )
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            onProgress(100)
            return target
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    /** O Android já autorizou este app a instalar APKs? */
    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** Abre a tela de configurações "instalar apps desconhecidos" do Noctube. */
    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                )
            }
        }
    }

    /** Abre o instalador do Android com o APK baixado. */
    fun launchInstaller(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}
