package com.kubick.bubblepop

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.kubick.bubblepop.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding

    // Сервис работает и без уведомления, поэтому запускаем независимо от результата.
    private val notifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { startBubble() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.btnPermission.setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }

        b.btnStart.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                toast(getString(R.string.err_no_overlay))
                return@setOnClickListener
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                startBubble()
            }
        }

        b.btnStop.setOnClickListener { OverlayService.stop(this) }

        b.btnAdb.setOnClickListener {
            val cmd = "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS"
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("adb", cmd))
            toast(getString(R.string.adb_copied))
        }

        b.btnAccessibility.setOnClickListener {
            runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                .onFailure { toast(getString(R.string.err_no_settings)) }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun startBubble() {
        OverlayService.start(this)
        toast(getString(R.string.started))
    }

    private fun refreshStatus() {
        b.statusOverlay.text = mark(Settings.canDrawOverlays(this)) +
            getString(R.string.status_overlay)
        b.statusSecure.text = mark(Inversion.hasPermission(this)) +
            getString(R.string.status_secure)
        b.statusInversion.text = mark(Inversion.isEnabled(this)) +
            getString(R.string.status_inversion)
    }

    private fun mark(ok: Boolean) = if (ok) "✅ " else "❌ "

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
