package us.lassul.zscompanion

import android.content.Context
import android.util.TypedValue
import android.widget.TextView

/** Large text for the 1280x720 head unit screen. */
fun Context.bigText(sizeSp: Float = 30f, text: String = ""): TextView = TextView(this).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    this.text = text
    setPadding(16, 8, 16, 8)
}
