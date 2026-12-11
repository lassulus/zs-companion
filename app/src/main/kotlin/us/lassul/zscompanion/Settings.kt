package us.lassul.zscompanion

import android.content.Context
import us.lassul.zscompanion.mqtt.MqttConfig
import us.lassul.zscompanion.poll.PollConfig

/** User settings, stored in SharedPreferences. The defaults live here. */
data class Settings(
    val adapterAddress: String = "",
    val adapterName: String = "",
    val mqttHost: String = "",
    val mqttPort: Int = 1883,
    val mqttUsername: String = "",
    val mqttPassword: String = "",
    val topicPrefix: String = "zs-companion",
    val onThresholdVolts: Double = 13.0,
    val minSpeedKmh: Double = 7.0,
    /** Package to open when a drive ends near [homeLat]/[homeLon]; empty: off. */
    val openAppAfterDrive: String = "",
    val homeLat: Double? = null,
    val homeLon: Double? = null,
    val homeRadiusM: Int = 150,
    val offBelowVolts: Double = 12.5,
    /** Client WiFi off at boot until AA connects, at most this long standing still; 0: off. */
    val wifiOffForAaMinutes: Int = 0,
    val voltagePollSeconds: Int = 2,
    val pidPollSeconds: Int = 10,
) {
    fun pollConfig() = PollConfig(onThresholdVolts, voltagePollSeconds * 1000L, pidPollSeconds * 1000L)

    fun mqttConfig() = MqttConfig(mqttHost, mqttPort, mqttUsername, mqttPassword, topicPrefix)

    fun save(context: Context) {
        prefs(context).edit()
            .putString("adapterAddress", adapterAddress)
            .putString("adapterName", adapterName)
            .putString("mqttHost", mqttHost)
            .putInt("mqttPort", mqttPort)
            .putString("mqttUsername", mqttUsername)
            .putString("mqttPassword", mqttPassword)
            .putString("topicPrefix", topicPrefix)
            .putFloat("onThresholdVolts", onThresholdVolts.toFloat())
            .putFloat("minSpeedKmh", minSpeedKmh.toFloat())
            .putString("openAppAfterDrive", openAppAfterDrive)
            .putString("homeLat", homeLat?.toString() ?: "")
            .putString("homeLon", homeLon?.toString() ?: "")
            .putInt("homeRadiusM", homeRadiusM)
            .putFloat("offBelowVolts", offBelowVolts.toFloat())
            .putInt("wifiOffForAaMinutes", wifiOffForAaMinutes)
            .putInt("voltagePollSeconds", voltagePollSeconds)
            .putInt("pidPollSeconds", pidPollSeconds)
            .apply()
    }

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

        fun load(context: Context): Settings {
            val p = prefs(context)
            val d = Settings()
            return Settings(
                adapterAddress = p.getString("adapterAddress", d.adapterAddress)!!,
                adapterName = p.getString("adapterName", d.adapterName)!!,
                mqttHost = p.getString("mqttHost", d.mqttHost)!!,
                mqttPort = p.getInt("mqttPort", d.mqttPort),
                mqttUsername = p.getString("mqttUsername", d.mqttUsername)!!,
                mqttPassword = p.getString("mqttPassword", d.mqttPassword)!!,
                topicPrefix = p.getString("topicPrefix", d.topicPrefix)!!,
                // Float keeps e.g. 13.0 exact enough; round away float noise.
                onThresholdVolts = Math.round(p.getFloat("onThresholdVolts", d.onThresholdVolts.toFloat()) * 100) / 100.0,
                minSpeedKmh = Math.round(p.getFloat("minSpeedKmh", d.minSpeedKmh.toFloat()) * 100) / 100.0,
                openAppAfterDrive = p.getString("openAppAfterDrive", d.openAppAfterDrive)!!,
                homeLat = p.getString("homeLat", "")!!.toDoubleOrNull(),
                homeLon = p.getString("homeLon", "")!!.toDoubleOrNull(),
                homeRadiusM = p.getInt("homeRadiusM", d.homeRadiusM),
                offBelowVolts = Math.round(p.getFloat("offBelowVolts", d.offBelowVolts.toFloat()) * 100) / 100.0,
                wifiOffForAaMinutes = p.getInt("wifiOffForAaMinutes", d.wifiOffForAaMinutes),
                voltagePollSeconds = p.getInt("voltagePollSeconds", d.voltagePollSeconds),
                pidPollSeconds = p.getInt("pidPollSeconds", d.pidPollSeconds),
            )
        }
    }
}
