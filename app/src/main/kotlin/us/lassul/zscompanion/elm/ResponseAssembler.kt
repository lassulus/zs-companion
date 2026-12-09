package us.lassul.zscompanion.elm

/**
 * Joins adapter output, which can arrive split over several BLE
 * notifications, into complete responses. A response ends with the `>`
 * prompt; the returned text is everything before it.
 */
class ResponseAssembler {
    private val buffer = StringBuilder()

    /** Adds [chunk]; returns the responses it completed, oldest first. */
    fun feed(chunk: String): List<String> {
        val done = mutableListOf<String>()
        for (c in chunk) {
            when (c) {
                '>' -> {
                    done += buffer.toString()
                    buffer.setLength(0)
                }
                // Some adapters pad with NULs.
                '\u0000' -> Unit
                else -> buffer.append(c)
            }
        }
        return done
    }

    fun clear() = buffer.setLength(0)
}
