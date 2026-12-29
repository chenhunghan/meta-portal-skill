package local.portal.muse

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** The conversation, over whatever app is in front. Touches outside it reach that app. */
class Card(private val c: Context, private val end: () -> Unit) {
    private val windows = c.getSystemService(WindowManager::class.java)
    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()
    private fun text(size: Float, color: Int, lines: Int) = TextView(c).apply {
        textSize = size; setTextColor(color); maxLines = lines; ellipsize = TextUtils.TruncateAt.START }
    private val phase = text(18f, Color.parseColor("#8AB4F8"), 1)
    private val you = text(20f, Color.parseColor("#B8B8C0"), 2)
    private val muse = text(26f, Color.WHITE, 5)
    private var box: LinearLayout? = null

    private fun build() = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(16), dp(24), dp(16))
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(Color.parseColor("#F01C1C24")) }
        addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(phase, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Button(c).apply { text = "End"; textSize = 18f; minHeight = dp(48); setOnClickListener { end() } })
        })
        addView(you); addView(muse)
    }

    fun show(t: Talk?) {
        if (t == null || !Settings.canDrawOverlays(c)) {
            box?.let { runCatching { windows.removeView(it) }; it.removeAllViews(); phase.parent?.let { p -> (p as LinearLayout).removeView(phase) } }
            box = null
            return
        }
        if (box == null) {
            val screen = c.resources.displayMetrics.widthPixels
            box = build().also {
                windows.addView(it, WindowManager.LayoutParams(minOf(screen - dp(32), dp(760)), -2,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(24); title = "Hey Muse" })
            }
        }
        phase.text = t.phase
        you.text = t.you; you.visibility = if (t.you.isBlank()) 8 else 0
        muse.text = t.muse; muse.visibility = if (t.muse.isBlank()) 8 else 0
    }
}
