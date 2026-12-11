package us.lassul.zscompanion

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import us.lassul.zscompanion.obd.ADAPTER_VOLTAGE
import us.lassul.zscompanion.obd.SENSORS

/** Connection state, adapter voltage, gate state and the latest values with their age. */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var connection: TextView
    private lateinit var adapterVoltage: TextView
    private lateinit var gate: TextView
    private val rows = mutableMapOf<String, Pair<TextView, TextView>>()

    private val refresh = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        connection = bigText(26f)
        adapterVoltage = bigText(26f)
        gate = bigText(26f)
        val settings = Button(this).apply {
            text = "Settings"
            textSize = 22f
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val weight = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(connection, weight)
            addView(adapterVoltage, weight)
            addView(gate, weight)
            addView(settings)
        }
        val table = TableLayout(this).apply { setColumnStretchable(0, true) }
        for (s in SENSORS) {
            if (s == ADAPTER_VOLTAGE) continue
            val value = bigText()
            val age = bigText(22f).apply { setTextColor(Color.GRAY) }
            rows[s.id] = value to age
            table.addView(TableRow(this).apply {
                addView(bigText(text = s.name))
                addView(value)
                addView(age)
            })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
            addView(top)
            addView(ScrollView(this@MainActivity).apply { addView(table) })
        })

        val missing = missingPermissions()
        if (missing.isEmpty()) PollService.start(this) else requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        PollService.start(this)
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        connection.text = Telemetry.connection
        val v = Telemetry.values[ADAPTER_VOLTAGE.id]
        adapterVoltage.text = if (v == null) "12V: –" else "12V: ${v.state} V (${age(now - v.atMs)})"
        gate.text = when (Telemetry.carOn) {
            true -> "DRIVING"
            false -> "NOT DRIVING"
            null -> "car ?"
        }
        gate.setTextColor(if (Telemetry.carOn == true) Color.GREEN else Color.LTGRAY)
        for (s in SENSORS) {
            val (value, age) = rows[s.id] ?: continue
            val r = Telemetry.values[s.id]
            value.text = if (r == null) "–" else listOfNotNull(r.state, s.unit).joinToString(" ")
            age.text = if (r == null) "" else age(now - r.atMs)
        }
    }

    private fun age(ms: Long): String {
        val s = ms / 1000
        return when {
            s < 120 -> "$s s"
            s < 7200 -> "${s / 60} min"
            else -> "${s / 3600} h"
        }
    }
}
