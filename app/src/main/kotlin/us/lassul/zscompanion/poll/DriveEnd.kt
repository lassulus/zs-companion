package us.lassul.zscompanion.poll

/**
 * Notices the end of a drive: the car moved, and now it stands still and
 * the 12 V at the adapter is below [offBelowVolts] or gone (the car is
 * switched off; the adapter may drop the link then). Fires once per drive.
 */
class DriveEnd(private val offBelowVolts: Double) {
    private var drove = false

    /** [volts] null = no reading or no link. True once when the drive ended. */
    fun update(volts: Double?, moving: Boolean): Boolean {
        if (moving) {
            drove = true
            return false
        }
        if (drove && (volts == null || volts < offBelowVolts)) {
            drove = false
            return true
        }
        return false
    }
}
