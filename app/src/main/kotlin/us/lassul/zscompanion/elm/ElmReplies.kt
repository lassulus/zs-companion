package us.lassul.zscompanion.elm

/** Non-empty, trimmed lines of a response (CR and LF both end a line). */
fun responseLines(response: String): List<String> =
    response.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }

private val VOLTAGE = Regex("""(\d{1,2}(?:\.\d+)?)V""")

/** Parses the `ATRV` reply (`13.7V`); null if it is anything else. */
fun parseVoltage(response: String): Double? {
    val lines = responseLines(response)
    if (lines.size != 1) return null
    return VOLTAGE.matchEntire(lines[0])?.groupValues?.get(1)?.toDouble()
}

/** True if the reply to an AT setting command is `OK`. */
fun isOk(response: String): Boolean = responseLines(response).lastOrNull() == "OK"

sealed interface DidReply {
    /** The data bytes after the `62 <DID>` echo. */
    class Data(val bytes: ByteArray) : DidReply

    /** Negative response `7F 22 <nrc>`. */
    data class Negative(val nrc: Int) : DidReply

    /** `NO DATA`, `?`, `CAN ERROR`, unparseable or mismatching reply. */
    data class Error(val reason: String) : DidReply
}

private val HEX = Regex("[0-9A-F]+")

/**
 * Parses the reply to a service 22 request for [did], sent with headers on
 * (`ATH1`) and spaces off (`ATS0`): `7ED0562B04602B4` is the 11-bit ID
 * `7ED`, the ISO-TP single frame PCI `05` and the 5 bytes `62 B0 46 02 B4`.
 * Only lines from [rxHeader] are considered. Multi-frame replies are not
 * supported (none of the polled DIDs needs one).
 */
fun parseDidReply(response: String, rxHeader: String, did: Int): DidReply {
    val lines = responseLines(response)
    if (lines.isEmpty()) return DidReply.Error("empty")
    var result: DidReply = DidReply.Error("no reply from $rxHeader: ${lines.joinToString(" ")}")
    for (line in lines) {
        if (!HEX.matches(line)) return DidReply.Error(line)
        if (line.length < 5 || !line.startsWith(rxHeader)) continue
        val pci = line.substring(3, 5).toInt(16)
        if (pci shr 4 != 0) return DidReply.Error("not a single frame: $line")
        val len = pci and 0x0F
        if (line.length < 5 + 2 * len || len == 0) return DidReply.Error("short frame: $line")
        val data = ByteArray(len) { line.substring(5 + 2 * it, 7 + 2 * it).toInt(16).toByte() }
        val sid = data[0].toInt() and 0xFF
        result = when {
            sid == 0x7F && len >= 3 && (data[1].toInt() and 0xFF) == 0x22 -> {
                val nrc = data[2].toInt() and 0xFF
                // 0x78: response pending, the real reply follows on a later line.
                if (nrc == 0x78) continue
                DidReply.Negative(nrc)
            }
            sid == 0x62 && len >= 3 &&
                (data[1].toInt() and 0xFF) == did shr 8 &&
                (data[2].toInt() and 0xFF) == did and 0xFF ->
                DidReply.Data(data.copyOfRange(3, len))
            else -> DidReply.Error("unexpected: $line")
        }
        return result
    }
    return result
}
