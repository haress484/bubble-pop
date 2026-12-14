package com.kubick.bubblepop

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.util.concurrent.Executors

class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.kubick.bubblepop.STOP"
        private const val CHANNEL_ID = "bubble_pop"
        private const val NOTIF_ID = 1
        private const val PREFS = "bubble_pop"
        private const val KEY_X = "bubble_x"
        private const val KEY_Y = "bubble_y"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, OverlayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private lateinit var params: WindowManager.LayoutParams
    private var bubble: TextView? = null

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Синхронизируем кружок, даже если инверсию переключили в настройках вручную.
    private val inversionObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            renderBubble(Inversion.isEnabled(this@OverlayService))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        if (!Settings.canDrawOverlays(this)) {
            toast(getString(R.string.err_no_overlay))
            stopSelf()
            return
        }

        startInForeground()
        if (!addBubble()) return
        contentResolver.registerContentObserver(Inversion.uri, false, inversionObserver)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || bubble == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { contentResolver.unregisterContentObserver(inversionObserver) }
        bubble?.let { runCatching { wm.removeViewImmediate(it) } }
        bubble = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
        )

        val contentPi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bubble)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setOngoing(true)
            .setContentIntent(contentPi)
            .addAction(0, getString(R.string.action_stop), stopPi)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            ServiceCompat.startForeground(
                this, NOTIF_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun addBubble(): Boolean {
        val size = dp(64)
        val metrics = resources.displayMetrics

        val view = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            setOnTouchListener(BubbleTouchListener())
        }

        params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(KEY_X, metrics.widthPixels - size - dp(16))
            y = prefs.getInt(KEY_Y, metrics.heightPixels / 3)
        }
        clampPosition()

        return runCatching { wm.addView(view, params) }
            .onSuccess {
                bubble = view
                renderBubble(Inversion.isEnabled(this))
            }
            .onFailure {
                toast(getString(R.string.err_no_overlay))
                stopSelf()
            }
            .isSuccess
    }

    private fun renderBubble(on: Boolean) {
        val v = bubble ?: return
        v.setText(if (on) R.string.bubble_on else R.string.bubble_off)
        v.setBackgroundResource(if (on) R.drawable.bubble_on else R.drawable.bubble_off)
        v.setTextColor(if (on) 0xFF052E16.toInt() else 0xFFE5E7EB.toInt())
    }

    private fun toggleInversion() {
        val target = !Inversion.isEnabled(this)
        worker.execute {
            val ok = Inversion.setEnabled(this, target)
            main.post {
                if (ok) {
                    renderBubble(Inversion.isEnabled(this))
                } else {
                    toast(getString(R.string.err_no_secure))
                }
            }
        }
    }

    private fun clampPosition() {
        val m = resources.displayMetrics
        val size = dp(64)
        params.x = params.x.coerceIn(0, (m.widthPixels - size).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (m.heightPixels - size).coerceAtLeast(0))
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
    ).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    /** Тап — инверсия; перетаскивание — перемещение (порог touchSlop). */
    private inner class BubbleTouchListener : View.OnTouchListener {
        private var downX = 0
        private var downY = 0
        private var touchX = 0f
        private var touchY = 0f
        private var moved = false
        private val slop = ViewConfiguration.get(this@OverlayService).scaledTouchSlop

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = params.x
                    downY = params.y
                    touchX = e.rawX
                    touchY = e.rawY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - touchX
                    val dy = e.rawY - touchY
                    if (!moved && dx * dx + dy * dy > slop * slop) moved = true
                    if (moved) {
                        params.x = downX + dx.toInt()
                        params.y = downY + dy.toInt()
                        clampPosition()
                        runCatching { wm.updateViewLayout(v, params) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        prefs.edit()
                            .putInt(KEY_X, params.x)
                            .putInt(KEY_Y, params.y)
                            .apply()
                    } else {
                        v.performClick()
                        toggleInversion()
                    }
                }
                MotionEvent.ACTION_CANCEL -> moved = false
            }
            return true
        }
    }
}
