package com.purrsi.feature.offline

import android.content.Context
import com.purrsi.data.PurrsiPreferences
import com.purrsi.diag.DexDiagLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * v13.14 — free offline speech packs (Vosk small models, Apache-2.0), downloaded once on demand so the APK stays
 * small. Sources, in order: the owner's Cloudflare relay mirror (`/packs/<id>`, fast and reachable without VPN),
 * then alphacephei.com directly. Downloads resume after a dropped connection and are verified (size + SHA-256)
 * before they are unpacked.
 */
enum class OfflinePack(
    val id: String,
    val lang: String,
    val url: String,
    val bytes: Long,
    val sha256: String,
    val fa: String,
    val en: String
) {
    SPEECH_FA(
        "vosk-fa", "fa", "https://alphacephei.com/vosk/models/vosk-model-small-fa-0.42.zip", 53_431_220L,
        "977cb5faa538f3a835ccfd35f5f6d8284b5c450b89c700b9bd4736b66536ad46",
        "گفتار فارسی آفلاین", "Offline Persian speech"
    ),
    SPEECH_EN(
        "vosk-en", "en", "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip", 41_205_931L,
        "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
        "گفتار انگلیسی آفلاین", "Offline English speech"
    );

    fun label(isFa: Boolean) = if (isFa) fa else en
    val megabytes: Int get() = ((bytes + 524_288L) / 1_048_576L).toInt()

    companion object {
        fun forLang(lang: String): OfflinePack? = entries.firstOrNull { it.lang == lang }
    }
}

data class PackState(
    val installed: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null
)

object DexOfflinePacks {
    private const val ROOT = "offline_packs"
    private const val OK_MARK = ".dex_ok"

    private val _states = MutableStateFlow<Map<OfflinePack, PackState>>(emptyMap())
    val states: StateFlow<Map<OfflinePack, PackState>> = _states

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    // ------------------------------------------------------------------ pure helpers (unit-tested)

    /** Download sources: relay mirror first (when this build/user has a relay), then the original host. */
    fun sources(pack: OfflinePack, relayBase: String): List<String> = buildList {
        if (relayBase.isNotBlank()) add(relayBase.trimEnd('/') + "/packs/" + pack.id)
        add(pack.url)
    }

    /** Zip entry → path inside the pack dir: drops the top folder ("vosk-model-small-fa-0.42/am/x" → "am/x"). */
    fun entryTarget(name: String): String? {
        val clean = name.replace('\\', '/').trimStart('/')
        val rel = clean.substringAfter('/', "")
        if (rel.isBlank() || rel.split('/').any { it == ".." }) return null
        return rel
    }

    // ------------------------------------------------------------------ storage

    fun root(c: Context) = File(c.filesDir, ROOT).apply { mkdirs() }
    fun dir(c: Context, p: OfflinePack) = File(root(c), p.id)
    fun isInstalled(c: Context, p: OfflinePack): Boolean {
        val d = dir(c, p)
        return File(d, OK_MARK).exists() && File(d, "am/final.mdl").exists()
    }

    fun installedLangs(c: Context): Set<String> = OfflinePack.entries.filter { isInstalled(c, it) }.map { it.lang }.toSet()

    fun refresh(c: Context) {
        val cur = _states.value
        _states.value = OfflinePack.entries.associateWith { p ->
            val old = cur[p]
            if (old?.downloading == true) old else PackState(installed = isInstalled(c, p), error = old?.error)
        }
    }

    private fun set(p: OfflinePack, s: PackState) {
        _states.value = _states.value.toMutableMap().apply { put(p, s) }
    }

    fun delete(c: Context, p: OfflinePack) {
        if (_states.value[p]?.downloading == true) return
        DexOfflineStt.release()
        dir(c, p).deleteRecursively()
        File(root(c), p.id + ".zip.part").delete()
        refresh(c)
        DexDiagLog.record("PACKS", "deleted ${p.id}")
    }

    /** Fire-and-forget download + verify + unpack. */
    fun download(c: Context, p: OfflinePack) {
        val app = c.applicationContext
        if (_states.value[p]?.downloading == true || isInstalled(app, p)) return
        set(p, PackState(downloading = true, progress = 0f))
        Thread({
            val isFa = PurrsiPreferences.getUiLanguage(app) == com.purrsi.data.UiLanguage.FA
            val err = runCatching { downloadBlocking(app, p) }.fold(
                onSuccess = { it },
                onFailure = { t ->
                    DexDiagLog.record("PACKS", "${p.id} crashed: ${t.javaClass.simpleName}")
                    "ERR"
                }
            )
            if (err == null) {
                set(p, PackState(installed = true))
                DexDiagLog.record("PACKS", "${p.id} installed")
            } else {
                set(p, PackState(installed = false, error = friendly(err, isFa)))
            }
        }, "purr-pack-${p.id}").apply { isDaemon = true }.start()
    }

    private fun friendly(err: String, isFa: Boolean): String = when (err) {
        "SPACE" -> if (isFa) "فضای خالی گوشی کافی نیست (حدود ۲۰۰ مگ لازم است)." else "Not enough free storage (about 200 MB needed)."
        "VERIFY" -> if (isFa) "فایل دانلودشده سالم نبود؛ دوباره امتحان کنید." else "The download was corrupted — please try again."
        else -> if (isFa) "دانلود نشد؛ اینترنت را بررسی کنید و دوباره بزنید (از همان‌جا ادامه می‌دهد)." else "Download failed — check the connection and tap again (it resumes)."
    }

    /** Returns null on success, else an error code. */
    private fun downloadBlocking(c: Context, p: OfflinePack): String? {
        if (root(c).usableSpace < p.bytes * 3) return "SPACE"
        val part = File(root(c), p.id + ".zip.part")
        if (part.exists() && part.length() > p.bytes) part.delete()
        var ok = false
        for (src in sources(p, PurrsiPreferences.getRelayBaseUrl(c))) {
            if (part.length() == p.bytes) { ok = true; break }
            ok = runCatching { fetchInto(src, p, part) }.getOrElse {
                DexDiagLog.record("PACKS", "${p.id} source failed: ${it.javaClass.simpleName}")
                false
            }
            if (ok) break
        }
        if (!ok) return "NET"
        set(p, PackState(downloading = true, progress = 1f))
        if (part.length() != p.bytes || sha256(part) != p.sha256) {
            part.delete()
            return "VERIFY"
        }
        val target = dir(c, p)
        val tmp = File(root(c), p.id + ".tmp")
        tmp.deleteRecursively(); tmp.mkdirs()
        ZipInputStream(part.inputStream().buffered()).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                val rel = entryTarget(e.name) ?: continue
                val out = File(tmp, rel)
                if (!out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) continue
                if (e.isDirectory) { out.mkdirs(); continue }
                out.parentFile?.mkdirs()
                FileOutputStream(out).use { zin.copyTo(it) }
            }
        }
        if (!File(tmp, "am/final.mdl").exists()) {
            tmp.deleteRecursively()
            return "VERIFY"
        }
        File(tmp, OK_MARK).writeText(p.sha256)
        target.deleteRecursively()
        if (!tmp.renameTo(target)) {
            tmp.deleteRecursively()
            return "ERR"
        }
        part.delete()
        return null
    }

    private fun fetchInto(url: String, p: OfflinePack, part: File): Boolean {
        val have = part.length()
        val req = Request.Builder().url(url).header("User-Agent", "okhttp/4.12.0 Purrsi").apply {
            if (have > 0) header("Range", "bytes=$have-")
        }.build()
        client.newCall(req).execute().use { resp ->
            val append = resp.code == 206 && have > 0
            if (!resp.isSuccessful) return false
            val body = resp.body ?: return false
            RandomAccessFile(part, "rw").use { raf ->
                if (append) raf.seek(have) else raf.setLength(0)
                var done = if (append) have else 0L
                val buf = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        raf.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit > 250) {
                            lastEmit = now
                            set(p, PackState(downloading = true, progress = (done.toFloat() / p.bytes).coerceIn(0f, 0.99f)))
                        }
                    }
                }
            }
        }
        return part.length() == p.bytes
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
