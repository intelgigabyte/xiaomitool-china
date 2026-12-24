package io.github.intelgigabyte.xiaomitool.core.adb

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import dagger.hilt.android.AndroidEntryPoint
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shizuku-style Foreground Service for on-device Android 11–15 Wireless Debugging pairing.
 * Discovers the dynamic `_adb-tls-pairing._tcp` port via mDNS and posts a RemoteInput notification
 * so the user can enter the 6-digit pairing code without leaving Android's Settings dialog.
 */
@AndroidEntryPoint
class AdbPairingService : Service() {

    @Inject
    lateinit var sessionRepository: AdbSessionRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var adbMdns: AdbMdns? = null
    private var discoveredHost: String = "127.0.0.1"
    private var discoveredPort: Int = -1

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSearch()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startSearch()
                sessionRepository.markPairingListening()
                showForegroundNotification(buildSearchingNotification())
            }
            ACTION_REPLY -> {
                val code = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_REMOTE_INPUT)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                val host = intent.getStringExtra(EXTRA_HOST) ?: discoveredHost
                val port = intent.getIntExtra(EXTRA_PORT, discoveredPort)
                if (port > 0 && code.isNotEmpty()) {
                    handlePairingReply(host, port, code)
                } else {
                    startSearch()
                    showForegroundNotification(buildSearchingNotification())
                }
            }
            ACTION_STOP -> {
                stopSearch()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
        return START_REDELIVER_INTENT
    }

    private fun startSearch() {
        if (adbMdns != null) return
        adbMdns = AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { hostAddress, port ->
            if (port > 0) {
                val host = hostAddress?.hostAddress ?: "127.0.0.1"
                discoveredHost = host
                discoveredPort = port
                sessionRepository.markPairingPortFound(host, port)
                notifyManager().notify(NOTIFICATION_ID, buildInputNotification(host, port))
            }
        }.apply {
            runCatching { start() }
        }
    }

    private fun stopSearch() {
        runCatching { adbMdns?.stop() }
        adbMdns = null
    }

    private fun handlePairingReply(host: String, port: Int, code: String) {
        notifyManager().notify(NOTIFICATION_ID, buildWorkingNotification())
        serviceScope.launch {
            val result = sessionRepository.pairAndConnect(host, port, code)
            result.onSuccess {
                stopSearch()
                notifyManager().notify(NOTIFICATION_ID, buildResultNotification(success = true, detail = null))
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }.onFailure { err ->
                notifyManager().notify(
                    NOTIFICATION_ID,
                    buildResultNotification(success = false, detail = err.message ?: "Unknown error"),
                )
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
    }

    private fun showForegroundNotification(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Throwable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                notifyManager().notify(NOTIFICATION_ID, notification)
            } else {
                notifyManager().notify(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.adb_pairing_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(null, null)
            setShowBadge(false)
        }
        notifyManager().createNotificationChannel(channel)
    }

    private fun notifyManager(): NotificationManager =
        getSystemService(NotificationManager::class.java)

    private fun stopPendingIntent(): PendingIntent {
        val intent = Intent(this, AdbPairingService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(
            this,
            REQ_STOP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildSearchingNotification(): Notification {
        val stopAction = Notification.Action.Builder(
            null,
            getString(R.string.adb_pairing_action_stop),
            stopPendingIntent(),
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.adb_pairing_searching_title))
            .setContentText(getString(R.string.adb_pairing_searching_text))
            .setStyle(Notification.BigTextStyle().bigText(getString(R.string.adb_pairing_searching_text)))
            .setOngoing(true)
            .addAction(stopAction)
            .build()
    }

    private fun buildInputNotification(host: String, port: Int): Notification {
        val remoteInput = RemoteInput.Builder(KEY_REMOTE_INPUT)
            .setLabel(getString(R.string.adb_pairing_input_hint))
            .build()

        val replyIntent = Intent(this, AdbPairingService::class.java)
            .setAction(ACTION_REPLY)
            .putExtra(EXTRA_HOST, host)
            .putExtra(EXTRA_PORT, port)

        // Mutable PendingIntent is required by Android 12+ for RemoteInput direct reply
        val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPendingIntent = PendingIntent.getService(this, REQ_REPLY, replyIntent, replyFlags)

        val replyAction = Notification.Action.Builder(
            null,
            getString(R.string.adb_pairing_action_enter_code),
            replyPendingIntent,
        )
            .addRemoteInput(remoteInput)
            .build()

        val stopAction = Notification.Action.Builder(
            null,
            getString(R.string.adb_pairing_action_stop),
            stopPendingIntent(),
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.adb_pairing_found_title, port))
            .setContentText(getString(R.string.adb_pairing_found_text))
            .setOngoing(true)
            .addAction(replyAction)
            .addAction(stopAction)
            .build()
    }

    private fun buildWorkingNotification(): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.adb_pairing_working_title))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
    }

    private fun buildResultNotification(success: Boolean, detail: String?): Notification {
        val title = if (success) {
            getString(R.string.adb_pairing_success_title)
        } else {
            getString(R.string.adb_pairing_failed_title)
        }
        val text = if (success) {
            getString(R.string.adb_pairing_success_text)
        } else {
            getString(R.string.adb_pairing_failed_text, detail.orEmpty())
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
    }

    override fun onDestroy() {
        stopSearch()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "xiaomitool_adb_pairing"
        private const val NOTIFICATION_ID = 4101
        private const val REQ_REPLY = 4102
        private const val REQ_STOP = 4103

        private const val ACTION_START = "io.github.intelgigabyte.xiaomitool.action.START_PAIRING"
        private const val ACTION_REPLY = "io.github.intelgigabyte.xiaomitool.action.REPLY_PAIRING"
        private const val ACTION_STOP = "io.github.intelgigabyte.xiaomitool.action.STOP_PAIRING"
        private const val KEY_REMOTE_INPUT = "pairing_code"
        private const val EXTRA_HOST = "host"
        private const val EXTRA_PORT = "port"

        fun start(context: Context) {
            val intent = Intent(context, AdbPairingService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AdbPairingService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
