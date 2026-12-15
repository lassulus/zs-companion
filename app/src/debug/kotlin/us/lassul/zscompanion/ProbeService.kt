package us.lassul.zscompanion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import us.lassul.zscompanion.ble.BleTransport
import us.lassul.zscompanion.elm.ElmSession

/**
 * Debug-only alarm test: sends one CAN request to the car every few
 * seconds with NO gate, to find out which requests a locked car tolerates.
 * Stops by itself after `minutes`. Replies are logged under [TAG].
 *
 *     am start-foreground-service -n us.lassul.zscompanion.probe/us.lassul.zscompanion.ProbeService \
 *       --es addr D2:E0:2F:8D:5E:6C --es header 7E3 --es request 22B18C --ei everyS 10 --ei minutes 10
 *     am stopservice -n us.lassul.zscompanion.probe/us.lassul.zscompanion.ProbeService
 */
class ProbeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("probe", "Probe", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, "probe")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("OBD probe running")
            .setOngoing(true)
            .build()
        startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zs-companion:probe")
            .apply { acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val addr = intent?.getStringExtra("addr").orEmpty()
        val header = intent?.getStringExtra("header").orEmpty().uppercase()
        val request = intent?.getStringExtra("request").orEmpty().uppercase()
        val everyS = intent?.getIntExtra("everyS", 10) ?: 10
        val minutes = intent?.getIntExtra("minutes", 10) ?: 10
        val hex = Regex("[0-9A-F]+")
        if (addr.isEmpty() || !header.matches(hex) || !request.matches(hex) || header == "740") {
            Log.w(TAG, "probe: bad arguments addr=$addr header=$header request=$request")
            stopSelf()
            return START_NOT_STICKY
        }
        job?.cancel()
        job = scope.launch {
            Log.i(TAG, "probe: start $header $request every $everyS s for $minutes min")
            var transport: BleTransport? = null
            try {
                withTimeoutOrNull(minutes * 60_000L) {
                    transport = BleTransport.connect(this@ProbeService, addr)
                    val elm = ElmSession(transport!!)
                    for (cmd in listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATSP6", "ATSH$header")) elm.command(cmd)
                    while (true) {
                        elm.command("ATRV")
                        elm.command(request)
                        delay(everyS * 1000L)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "probe: ${e.message}")
            } finally {
                transport?.close()
                Log.i(TAG, "probe: end")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock.release()
        super.onDestroy()
    }
}
