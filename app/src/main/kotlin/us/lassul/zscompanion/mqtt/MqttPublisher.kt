package us.lassul.zscompanion.mqtt

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONArray
import org.json.JSONObject
import us.lassul.zscompanion.TAG
import us.lassul.zscompanion.obd.SENSORS
import us.lassul.zscompanion.obd.Sensor

data class MqttConfig(
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
    val prefix: String,
)

/**
 * Allowed topic prefixes. The prefix is also the Home Assistant node_id,
 * which allows only these characters, and no MQTT wildcards or levels.
 */
val TOPIC_PREFIX = Regex("[A-Za-z0-9_-]+")

fun stateTopic(prefix: String, s: Sensor) = "$prefix/${s.id}/state"

fun availabilityTopic(prefix: String) = "$prefix/availability"

/**
 * `homeassistant/<component>/<node_id>/<object_id>/config` with node_id =
 * the topic prefix, so a broker ACL of `<prefix>/#` and
 * `homeassistant/+/<prefix>/#` covers every topic the app writes.
 */
fun discoveryTopic(prefix: String, s: Sensor) = "homeassistant/sensor/$prefix/${s.id}/config"

/**
 * Publishes sensor states to [stateTopic], `online`/`offline` to
 * [availabilityTopic] (offline also as last will) and retained Home
 * Assistant discovery configs ([discoveryTopic]) for one device. Values
 * published while the broker is unreachable are dropped.
 */
class MqttPublisher(private val config: MqttConfig) {
    private val prefix = config.prefix
    private val availability = availabilityTopic(prefix)

    @Volatile
    private var client: MqttAsyncClient? = null

    /** Connects, and reconnects, until [scope] is cancelled. */
    fun start(scope: CoroutineScope): Job = scope.launch(Dispatchers.IO) {
        if (config.host.isBlank()) {
            Log.i(TAG, "MQTT: no broker configured")
            return@launch
        }
        val host = if (':' in config.host) "[${config.host}]" else config.host
        val c = MqttAsyncClient("tcp://$host:${config.port}", MqttAsyncClient.generateClientId(), MemoryPersistence())
        client = c
        try {
            while (isActive) {
                if (!c.isConnected) {
                    try {
                        c.connect(options()).waitForCompletion(TIMEOUT_MS)
                        Log.i(TAG, "MQTT: connected to ${config.host}:${config.port}")
                        announce(c)
                    } catch (e: MqttException) {
                        Log.w(TAG, "MQTT: ${e.message} (${e.reasonCode})")
                    }
                }
                delay(RETRY_MS)
            }
        } finally {
            client = null
            try {
                if (c.isConnected) {
                    c.publish(availability, "offline".toByteArray(), 1, true).waitForCompletion(TIMEOUT_MS)
                    c.disconnect().waitForCompletion(TIMEOUT_MS)
                }
                c.close()
            } catch (e: MqttException) {
                Log.w(TAG, "MQTT: close: ${e.message}")
            }
        }
    }

    fun publish(sensor: Sensor, state: String) {
        val c = client ?: return
        if (!c.isConnected) return
        try {
            c.publish(stateTopic(prefix, sensor), state.toByteArray(), 0, false)
        } catch (e: MqttException) {
            Log.w(TAG, "MQTT: dropped ${sensor.id}: ${e.message}")
        }
    }

    private fun options() = MqttConnectOptions().apply {
        isCleanSession = true
        isAutomaticReconnect = false
        connectionTimeout = (TIMEOUT_MS / 1000).toInt()
        keepAliveInterval = 30
        maxInflight = 100
        if (config.username.isNotEmpty()) userName = config.username
        if (config.password.isNotEmpty()) password = config.password.toCharArray()
        setWill(availability, "offline".toByteArray(), 1, true)
    }

    private fun announce(c: MqttAsyncClient) {
        c.publish(availability, "online".toByteArray(), 1, true)
        val device = JSONObject()
            .put("identifiers", JSONArray().put(prefix))
            .put("name", "MG ZS EV")
            .put("manufacturer", "MG")
            .put("model", "ZS EV (zs-companion)")
        for (s in SENSORS) {
            val cfg = JSONObject()
                .put("name", s.name)
                .put("unique_id", "${prefix}_${s.id}")
                .put("state_topic", stateTopic(prefix, s))
                .put("availability_topic", availability)
                .put("device", device)
            s.unit?.let { cfg.put("unit_of_measurement", it).put("suggested_display_precision", s.decimals) }
            s.deviceClass?.let { cfg.put("device_class", it) }
            s.stateClass?.let { cfg.put("state_class", it) }
            c.publish(discoveryTopic(prefix, s), cfg.toString().toByteArray(), 1, true)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val RETRY_MS = 15_000L
    }
}
