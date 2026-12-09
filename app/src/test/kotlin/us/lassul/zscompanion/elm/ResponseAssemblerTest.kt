package us.lassul.zscompanion.elm

import org.junit.Assert.assertEquals
import org.junit.Test

class ResponseAssemblerTest {
    @Test
    fun responseSplitOverNotifications() {
        val a = ResponseAssembler()
        assertEquals(emptyList<String>(), a.feed("7ED0562B0"))
        assertEquals(emptyList<String>(), a.feed("4602B4\r"))
        assertEquals(listOf("7ED0562B04602B4\r\r"), a.feed("\r>"))
    }

    @Test
    fun promptStartsTheNextResponse() {
        val a = ResponseAssembler()
        assertEquals(listOf("OK\r"), a.feed("OK\r>13."))
        assertEquals(listOf("13.7V\r"), a.feed("7V\r>"))
    }

    @Test
    fun nulPaddingIsDropped() {
        assertEquals(listOf("OK"), ResponseAssembler().feed("\u0000O\u0000K>"))
    }
}
