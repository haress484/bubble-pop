package com.kubick.bubblepop

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * Системная инверсия через Settings.Secure.
 * Порядок: WRITE_SECURE_SETTINGS (выдан через ADB) -> root fallback -> отказ.
 */
object Inversion {

    const val KEY = "accessibility_display_inversion_enabled"
    private const val TAG = "Inversion"

    val uri: Uri get() = Settings.Secure.getUriFor(KEY)

    fun isEnabled(context: Context): Boolean = runCatching {
        Settings.Secure.getInt(context.contentResolver, KEY, 0) == 1
    }.getOrDefault(false)

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** Вызывать с фонового потока: root-fallback может занять время. */
    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val value = if (enabled) 1 else 0

        if (hasPermission(context)) {
            val ok = runCatching {
                Settings.Secure.putInt(context.contentResolver, KEY, value)
            }.onFailure { Log.w(TAG, "putInt failed", it) }.getOrDefault(false)
            if (ok) return true
        }

        // Root fallback: подтверждаем результат чтением настройки.
        val rootOk = runCatching {
            val process = Runtime.getRuntime()
                .exec(arrayOf("su", "-c", "settings put secure $KEY $value"))
            val finished = process.waitFor(3, TimeUnit.SECONDS)
            if (!finished) process.destroy()
            finished && process.exitValue() == 0
        }.getOrDefault(false)

        return rootOk && isEnabled(context) == enabled
    }
}
