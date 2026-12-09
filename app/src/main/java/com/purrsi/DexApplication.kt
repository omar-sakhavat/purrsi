package com.purrsi

import android.app.Application
import android.content.Context
import android.util.Log
import com.purrsi.audio.PurrsiSoundEngine
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DexApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder(this)
        runCatching { com.purrsi.ui.skin.DexSkinState.load(this) }
        runCatching { com.purrsi.diag.DexTestBuild.install(this) } // no-op in official builds
        runCatching { com.purrsi.data.PurrsiPreferences.clearLegacyGitHub(this) } // 1.1: the app no longer talks to GitHub
        runCatching { com.purrsi.update.DexUpdater.schedule(this) }
        runCatching { com.purrsi.core.DexPowerSaver.install(this) } // 1.1 battery saver + widget battery reactions
        runCatching { PurrsiSoundEngine.ensureInitialized(this) }
        // v13.14: offline + free — network watcher, offline packs state, Purrsi's offline voice lines
        runCatching { com.purrsi.net.DexConnectivity.init(this) }
        runCatching { com.purrsi.feature.offline.DexOfflinePacks.refresh(this) }
        runCatching { com.purrsi.feature.offline.DexOfflineTranslate.refresh() }
        runCatching { com.purrsi.feature.today.DexVoiceClips.ensureAsync(this) }
    }

    companion object {
        private const val PREF_CRASH = "purr_crash_diagnostics"
        private const val KEY_LAST_CRASH = "last_crash_trace"

        fun getLastCrashTrace(context: Context): String? {
            return context.getSharedPreferences(PREF_CRASH, Context.MODE_PRIVATE)
                .getString(KEY_LAST_CRASH, null)
                ?.takeIf { it.isNotBlank() }
        }

        fun clearLastCrashTrace(context: Context) {
            context.getSharedPreferences(PREF_CRASH, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_LAST_CRASH)
                .apply()
        }

        private fun installCrashRecorder(appContext: Context) {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                    // Mask API keys and tokens: exception messages and stack frames can carry request data.
                    val trace = com.purrsi.diag.DexDiagLog.sanitizeFreeText("[$stamp] Thread=${thread.name}\n$sw", 8000)
                    Log.e("DexCrashGuard", trace)
                    appContext.getSharedPreferences(PREF_CRASH, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_LAST_CRASH, trace)
                        .commit()
                }
                previous?.uncaughtException(thread, throwable)
            }
        }
    }
}
