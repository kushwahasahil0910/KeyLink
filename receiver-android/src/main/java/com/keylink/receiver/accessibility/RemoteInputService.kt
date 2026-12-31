package com.keylink.receiver.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import com.keylink.core.InputSink
import com.keylink.receiver.R
import com.keylink.receiver.network.ReceiverHub
import com.keylink.receiver.ui.MainActivity

/** Runs the receiver while enabled by the user in system accessibility settings. */
class RemoteInputService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var pointer: PointerController
    private lateinit var keyboard: KeyboardExecutor
    private val hub by lazy { ReceiverHub.get(this) }

    private val sink = InputSink { event -> main.post { pointer.handle(event) || keyboard.handle(event) } }

    override fun onServiceConnected() {
        instance = this
        pointer = PointerController(this, hub::warn)
        keyboard = KeyboardExecutor(this, pointer, hub::warn)
        if (hub.enabled) startReceiver()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onCreateInputMethod(): InputMethod = InputMethod(this)

    fun startReceiver() = hub.start(sink) { peer ->
        main.post {
            if (peer == null) { pointer.hide(); cancelNotification() } else showNotification(peer)
        }
    }

    fun stopReceiver() {
        hub.stop()
        main.post { pointer.hide(); cancelNotification() }
    }

    private fun showNotification(peer: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Remote control", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            1,
            Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_logo)
                .setContentTitle("$peer is controlling this device")
                .setContentText("Tap to disconnect or stop receiving")
                .setContentIntent(open).setOngoing(true).build(),
        )
    }

    private fun cancelNotification() = getSystemService(NotificationManager::class.java).cancel(1)

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        hub.stop()
        if (::pointer.isInitialized) { pointer.hide(); cancelNotification() }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "remote"
        var instance: RemoteInputService? = null
            private set
    }
}
