package us.lassul.zscompanion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import us.lassul.zscompanion.ble.BleTransport
import us.lassul.zscompanion.elm.ElmSession
import us.lassul.zscompanion.mqtt.MqttPublisher
import us.lassul.zscompanion.obd.ADAPTER_VOLTAGE
import us.lassul.zscompanion.obd.Sensor
import us.lassul.zscompanion.obd.format
import us.lassul.zscompanion.poll.Movement
import us.lassul.zscompanion.poll.Poller
import us.lassul.zscompanion.poll.TelemetrySink

/**
 * Foreground service: connects to the adapter, runs the [Poller] and
 * publishes via MQTT. Reconnects with backoff when the adapter drops
 * (it sleeps after ~70 s without traffic). Holds a partial wake lock: the
 * box has no screen of its own and must keep polling with it off.
 */
class PollService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Status", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Polling the OBD adapter")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zs-companion:poll")
            .apply { acquire() }
        Log.i(TAG, "service started")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (loop == null || intent?.action == ACTION_RELOAD) {
            val old = loop
            old?.cancel()
            loop = scope.launch {
                old?.join()
                pollLoop()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock.release()
        Telemetry.connection = "stopped"
        Telemetry.carOn = null
        Log.i(TAG, "service stopped")
        super.onDestroy()
    }

    private suspend fun pollLoop() = coroutineScope {
        val settings = Settings.load(this@PollService)
        Log.i(TAG, "settings: adapter ${settings.adapterAddress}, ${settings.pollConfig()}")
        val mqtt = MqttPublisher(settings.mqttConfig())
        mqtt.start(this)
        val sink = object : TelemetrySink {
            override fun adapterVoltage(volts: Double?, carOn: Boolean) {
                Telemetry.carOn = carOn
                if (volts != null) reading(ADAPTER_VOLTAGE, ADAPTER_VOLTAGE.format(volts))
            }

            override fun reading(sensor: Sensor, state: String) {
                Telemetry.values[sensor.id] = Telemetry.Value(state, SystemClock.elapsedRealtime())
                mqtt.publish(sensor, state)
            }
        }
        val movement = Movement(this@PollService, settings.minSpeedKmh).apply { start() }
        coroutineContext.job.invokeOnCompletion { movement.stop() }
        if (settings.adapterAddress.isEmpty()) {
            Telemetry.connection = "no adapter selected"
            awaitCancellation()
        }
        var backoff = MIN_BACKOFF_MS
        while (true) {
            Telemetry.connection = "connecting"
            var transport: BleTransport? = null
            try {
                transport = BleTransport.connect(this@PollService, settings.adapterAddress)
                Telemetry.connection = "connected"
                backoff = MIN_BACKOFF_MS
                Poller(ElmSession(transport), settings.pollConfig(), sink, movement).run()
            } catch (e: IOException) {
                Log.w(TAG, "adapter: ${e.message}")
            } catch (e: SecurityException) {
                Log.w(TAG, "adapter: ${e.message}")
            } finally {
                transport?.close()
            }
            Telemetry.carOn = null
            Telemetry.connection = "disconnected, retry in ${backoff / 1000} s"
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    companion object {
        private const val CHANNEL = "status"
        private const val ACTION_RELOAD = "us.lassul.zscompanion.RELOAD"
        private const val MIN_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 30_000L

        /** Starts the service; [reload] restarts its loop with fresh settings. */
        fun start(context: Context, reload: Boolean = false) {
            if (!context.canConnect()) {
                Log.w(TAG, "not starting: Bluetooth permission missing")
                return
            }
            val intent = Intent(context, PollService::class.java)
            if (reload) intent.action = ACTION_RELOAD
            context.startForegroundService(intent)
        }
    }
}
