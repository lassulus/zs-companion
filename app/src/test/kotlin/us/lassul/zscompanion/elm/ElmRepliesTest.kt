package us.lassul.zscompanion.elm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElmRepliesTest {
    @Test
    fun voltage() {
        assertEquals(13.7, parseVoltage("13.7V\r\r")!!, 0.0)
        assertEquals(11.5, parseVoltage("\r11.5V\r")!!, 0.0)
        assertNull(parseVoltage("?\r"))
        assertNull(parseVoltage("7ED0562B04602B4\r"))
        assertNull(parseVoltage(""))
    }

    @Test
    fun ok() {
        assertTrue(isOk("OK\r\r"))
        assertTrue(!isOk("?\r"))
    }

    @Test
    fun positiveReply() {
        val r = parseDidReply("7ED0562B04602B4\r\r", "7ED", 0xB046)
        assertTrue(r is DidReply.Data)
        assertArrayEquals(byteArrayOf(0x02, 0xB4.toByte()), (r as DidReply.Data).bytes)
    }

    @Test
    fun otherHeadersAreIgnored() {
        val r = parseDidReply("7EA037F2231\r7ED0562B04602B4\r", "7ED", 0xB046)
        assertTrue(r is DidReply.Data)
    }

    @Test
    fun negativeReply() {
        assertEquals(DidReply.Negative(0x31), parseDidReply("7ED037F2231\r", "7ED", 0xB046))
    }

    @Test
    fun responsePendingIsSkipped() {
        val r = parseDidReply("7ED037F2278\r7ED0562B04602B4\r", "7ED", 0xB046)
        assertTrue(r is DidReply.Data)
        assertTrue(parseDidReply("7ED037F2278\r", "7ED", 0xB046) is DidReply.Error)
    }

    @Test
    fun errors() {
        for (text in listOf("NO DATA\r", "?\r", "CAN ERROR\r", "", "\r\r")) {
            assertTrue(text, parseDidReply(text, "7ED", 0xB046) is DidReply.Error)
        }
    }

    @Test
    fun wrongDidOrHeaderIsAnError() {
        assertTrue(parseDidReply("7ED0562B04202B4\r", "7ED", 0xB046) is DidReply.Error)
        assertTrue(parseDidReply("7680662B10101017C\r", "7ED", 0xB046) is DidReply.Error)
    }

    @Test
    fun shortOrMultiFrameIsAnError() {
        assertTrue(parseDidReply("7ED0562B046\r", "7ED", 0xB046) is DidReply.Error)
        assertTrue(parseDidReply("7ED101462B04601020304\r", "7ED", 0xB046) is DidReply.Error)
    }
}
