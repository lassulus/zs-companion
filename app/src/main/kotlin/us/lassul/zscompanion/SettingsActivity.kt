package us.lassul.zscompanion

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import us.lassul.zscompanion.mqtt.TOPIC_PREFIX

/** Adapter pick from a BLE scan, MQTT, threshold and interval settings. */
@SuppressLint("MissingPermission")
class SettingsActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var settings: Settings
    private lateinit var adapterButton: Button
    private lateinit var found: LinearLayout
    private val seen = mutableSetOf<String>()
    private var scanning = false

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val address = result.device.address
            if (!seen.add(address)) return
            val name = result.scanRecord?.deviceName ?: ""
            found.addView(Button(this@SettingsActivity).apply {
                text = "$name  $address  ${result.rssi} dBm"
                textSize = 22f
                setOnClickListener {
                    settings = settings.copy(adapterAddress = address, adapterName = name)
                    showAdapter()
                    stopScan()
                }
            })
        }

        override fun onScanFailed(errorCode: Int) {
            toast("Scan failed ($errorCode)")
            stopScan()
        }
    }

    private lateinit var host: EditText
    private lateinit var port: EditText
    private lateinit var user: EditText
    private lateinit var password: EditText
    private lateinit var prefix: EditText
    private lateinit var threshold: EditText
    private lateinit var minSpeed: EditText
    private lateinit var openApp: EditText
    private lateinit var home: EditText
    private lateinit var homeRadius: EditText
    private lateinit var offBelow: EditText
    private lateinit var wifiOffForAa: EditText
    private lateinit var voltageInterval: EditText
    private lateinit var pidInterval: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings.load(this)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
        }
        fun field(label: String, value: String, type: Int): EditText {
            form.addView(bigText(22f, label))
            return EditText(this).apply {
                setText(value)
                inputType = type
                textSize = 26f
                form.addView(this)
            }
        }
        val number = InputType.TYPE_CLASS_NUMBER
        val decimal = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val plain = InputType.TYPE_CLASS_TEXT

        form.addView(bigText(22f, "OBD adapter (tap to scan)"))
        adapterButton = Button(this).apply {
            textSize = 24f
            setOnClickListener { if (scanning) stopScan() else startScan() }
        }
        form.addView(adapterButton)
        found = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        form.addView(found)
        showAdapter()

        host = field("MQTT broker host (empty: no MQTT)", settings.mqttHost, plain or InputType.TYPE_TEXT_VARIATION_URI)
        port = field("MQTT port", settings.mqttPort.toString(), number)
        user = field("MQTT username", settings.mqttUsername, plain)
        password = field("MQTT password", settings.mqttPassword, plain or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        prefix = field("MQTT topic prefix", settings.topicPrefix, plain)
        threshold = field("Car on at 12V >= (V)", settings.onThresholdVolts.toString(), decimal)
        minSpeed = field("Query the car only above GPS speed (km/h)", settings.minSpeedKmh.toString(), decimal)
        offBelow = field("Car off at 12V < (V)", settings.offBelowVolts.toString(), decimal)
        openApp = field("App to open after a drive ends at home (package, empty: off)", settings.openAppAfterDrive, plain)
        home = field(
            "Home location (lat,lon)",
            if (settings.homeLat == null || settings.homeLon == null) "" else "${settings.homeLat},${settings.homeLon}",
            plain,
        )
        homeRadius = field("Home radius (m)", settings.homeRadiusM.toString(), number)
        wifiOffForAa = field(
            "Client WiFi off at boot until Android Auto connects, at most (min standing; 0: off)",
            settings.wifiOffForAaMinutes.toString(),
            number,
        )
        voltageInterval = field("Voltage poll interval (s)", settings.voltagePollSeconds.toString(), number)
        pidInterval = field("PID poll interval (s)", settings.pidPollSeconds.toString(), number)
        form.addView(Button(this).apply {
            text = "Save"
            textSize = 24f
            setOnClickListener { save() }
        })
        setContentView(ScrollView(this).apply { addView(form) })
    }

    override fun onPause() {
        stopScan()
        super.onPause()
    }

    private fun showAdapter() {
        adapterButton.text = when {
            scanning -> "Scanning… (tap to stop)"
            settings.adapterAddress.isEmpty() -> "none selected"
            else -> "${settings.adapterName}  ${settings.adapterAddress}"
        }
    }

    private fun startScan() {
        val missing = missingPermissions()
        if (missing.isNotEmpty()) return requestPermissions(missing.toTypedArray(), 1)
        val scanner = getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
            ?: return toast("Bluetooth is off")
        found.removeAllViews()
        seen.clear()
        scanner.startScan(scanCallback)
        scanning = true
        showAdapter()
        handler.postDelayed(::stopScan, 20_000)
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        handler.removeCallbacksAndMessages(null)
        getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        showAdapter()
    }

    private fun save() {
        val homeText = home.text.toString().trim()
        val homeLatLon = if (homeText.isEmpty()) {
            null
        } else {
            homeText.split(",").map { it.trim().toDoubleOrNull() }
                .takeIf { it.size == 2 && it.all { v -> v != null } }
                ?.let { it[0]!! to it[1]!! } ?: return toast("Home: lat,lon")
        }
        val new = settings.copy(
            mqttHost = host.text.toString().trim(),
            mqttPort = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 } ?: return toast("Bad port"),
            mqttUsername = user.text.toString(),
            mqttPassword = password.text.toString(),
            topicPrefix = prefix.text.toString().trim().takeIf { TOPIC_PREFIX.matches(it) }
                ?: return toast("Prefix: only letters, digits, _ and -"),
            onThresholdVolts = threshold.text.toString().toDoubleOrNull() ?: return toast("Bad threshold"),
            minSpeedKmh = minSpeed.text.toString().toDoubleOrNull()?.takeIf { it > 0 } ?: return toast("Bad speed"),
            offBelowVolts = offBelow.text.toString().toDoubleOrNull() ?: return toast("Bad off voltage"),
            openAppAfterDrive = openApp.text.toString().trim(),
            homeLat = homeLatLon?.first,
            homeLon = homeLatLon?.second,
            homeRadiusM = homeRadius.text.toString().toIntOrNull()?.takeIf { it > 0 } ?: return toast("Bad radius"),
            wifiOffForAaMinutes = wifiOffForAa.text.toString().toIntOrNull()?.takeIf { it >= 0 }
                ?: return toast("Bad WiFi minutes"),
            voltagePollSeconds = voltageInterval.text.toString().toIntOrNull()?.takeIf { it >= 1 }
                ?: return toast("Bad voltage interval"),
            pidPollSeconds = pidInterval.text.toString().toIntOrNull()?.takeIf { it >= 1 }
                ?: return toast("Bad PID interval"),
        )
        new.save(this)
        PollService.start(this, reload = true)
        finish()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
