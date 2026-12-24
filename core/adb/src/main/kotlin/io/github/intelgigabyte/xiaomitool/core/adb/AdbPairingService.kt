package io.github.intelgigabyte.xiaomitool.core.adb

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shizuku-style Foreground Service for on-device Android 11–17 Wireless Debugging pairing.
 * Uses [XiaomiAdbMdns] (with MulticastLock + Wi-Fi interface socket check) so HyperOS pairing
 * ports are reliably discovered and can be answered via notification RemoteInput without closing Settings.
 */
@AndroidEntryPoint
class AdbPairingService : Service() {

    @Inject
    lateinit var sessionRepository: AdbSessionRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var adbMdns: XiaomiAdbMdns? = null

    @Volatile
    private var discoveredHost: String = "127.0.0.1"

    @Volatile
    private var discoveredPort: Int = -1

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSearch()
        sessionRepository.markDisconnectedIfIdle()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                restartSearch()
                sessionRepository.markPairingListening()
                showForegroundNotification(buildSearchingNotification())
            }
            ACTION_REPLY -> {
                val code = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_REMOTE_INPUT)
                    ?.toString()
                    ?.filter { it.isDigit() }
                    .orEmpty()
                val host = intent.getStringExtra(EXTRA_HOST) ?: discoveredHost
                val port = intent.getIntExtra(EXTRA_PORT, discoveredPort)
                if (port > 0 && code.length == 6) {
                    handlePairingReply(host, port, code)
                } else {
                    restartSearch()
                    sessionRepository.markPairingListening()
                    showForegroundNotification(buildSearchingNotification())
                }
            }
            ACTION_STOP -> {
                stopSearch()
                sessionRepository.markDisconnectedIfIdle()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
        return START_REDELIVER_INTENT
    }

    private fun restartSearch() {
        stopSearch()
        discoveredHost = AdbNetworkUtils.getActiveWifiIpv4(this) ?: "127.0.0.1"
        discoveredPort = -1

        adbMdns = XiaomiAdbMdns(
            context = this,
            serviceType = XiaomiAdbMdns.SERVICE_PAIRING,
            onServiceFound = { host, port ->
                discoveredHost = host
                discoveredPort = port
                sessionRepository.markPairingPortFound(host, port)
                notifyManager().notify(NOTIFICATION_ID, buildInputNotification(host, port))
            },
            onServiceLost = {
                discoveredPort = -1
                if (!sessionRepository.isConnected) {
                    sessionRepository.markPairingListening()
                    notifyManager().notify(NOTIFICATION_ID, buildSearchingNotification())
                }
            },
        ).also { it.start() }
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
                // Keep listening in case the user opens a fresh pairing code dialog right away in Settings
                restartSearch()
                notifyManager().notify(
                    NOTIFICATION_ID,
                    buildResultNotification(success = false, detail = err.message ?: "Unknown error"),
                )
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
        } catch (_: Throwable) {
            notifyManager().notify(NOTIFICATION_ID, notification)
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

    private fun startPendingIntent(): PendingIntent {
        val intent = Intent(this, AdbPairingService::class.java).setAction(ACTION_START)
        return PendingIntent.getService(
            this,
            REQ_RETRY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun stopPendingIntent(): PendingIntent {
        val intent = Intent(this, AdbPairingService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(
            this,
            REQ_STOP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun launchAppPendingIntent(): PendingIntent? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } ?: return null
        return PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            launchIntent,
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
            .setStyle(Notification.BigTextStyle().bigText(getString(R.string.adb_pairing_found_text)))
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
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)

        launchAppPendingIntent()?.let { builder.setContentIntent(it) }

        if (!success) {
            val retryAction = Notification.Action.Builder(
                null,
                getString(R.string.adb_pairing_action_retry),
                startPendingIntent(),
            ).build()
            val stopAction = Notification.Action.Builder(
                null,
                getString(R.string.adb_pairing_action_stop),
                stopPendingIntent(),
            ).build()
            builder.addAction(retryAction)
            builder.addAction(stopAction)
        }
        return builder.build()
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
        private const val REQ_RETRY = 4104
        private const val REQ_OPEN_APP = 4105

        private const val ACTION_START = "com.manhdung.xiaomitool.action.START_PAIRING"
        private const val ACTION_REPLY = "com.manhdung.xiaomitool.action.REPLY_PAIRING"
        private const val ACTION_STOP = "com.manhdung.xiaomitool.action.STOP_PAIRING"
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
            runCatching { context.startService(intent) }
        }
    }
}
