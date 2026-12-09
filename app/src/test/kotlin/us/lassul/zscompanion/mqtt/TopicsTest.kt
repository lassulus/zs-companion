package us.lassul.zscompanion.mqtt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import us.lassul.zscompanion.obd.SENSORS

class TopicsTest {
    /** MQTT topic filter match with `+` and `#`. */
    private fun matches(filter: String, topic: String): Boolean {
        val f = filter.split('/')
        val t = topic.split('/')
        for ((i, level) in f.withIndex()) {
            if (level == "#") return true
            if (i >= t.size || (level != "+" && level != t[i])) return false
        }
        return f.size == t.size
    }

    @Test
    fun everyTopicIsInsideTheBrokerAcl() {
        val prefix = "zs-companion"
        val acl = listOf("$prefix/#", "homeassistant/+/$prefix/#")
        val topics = listOf(availabilityTopic(prefix)) +
            SENSORS.flatMap { listOf(stateTopic(prefix, it), discoveryTopic(prefix, it)) }
        for (t in topics) assertTrue(t, acl.any { matches(it, t) })
    }

    @Test
    fun discoveryNodeIdIsThePrefix() {
        assertEquals("homeassistant/sensor/car1/soc/config", discoveryTopic("car1", SENSORS.single { it.id == "soc" }))
    }

    @Test
    fun prefixesThatBreakTheNodeIdOrTopicsAreRejected() {
        assertTrue(TOPIC_PREFIX.matches("zs-companion_2"))
        for (bad in listOf("", "car/zs", "zs#", "zs+", "zs companion", "zs.ev")) assertFalse(bad, TOPIC_PREFIX.matches(bad))
    }
}
