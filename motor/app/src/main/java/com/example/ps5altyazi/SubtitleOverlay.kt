package com.example.ps5altyazi

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.ForegroundColorSpan
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

fun realScreen(ctx: Context): IntArray {
    val dm = DisplayMetrics()
    @Suppress("DEPRECATION")
    (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
        .getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(dm)
    return intArrayOf(dm.widthPixels, dm.heightPixels, dm.densityDpi)
}

class SubtitleOverlay(ctx: Context, private val cfg: Cfg) {
    private val app = ctx.applicationContext
    private val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val tv = TextView(app)
    private var attached = false
    private var sourceAnchorY: Int? = null

    companion object {
        val COLORS = intArrayOf(0xFFD2D2D2.toInt(), Color.WHITE, Color.YELLOW, 0xFF80F0FF.toInt())
    }

    private fun params(): WindowManager.LayoutParams {
        val sc = realScreen(app)
        return WindowManager.LayoutParams(
            sc[0] * cfg.widthPct / 100,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (sourceAnchorY ?: (sc[1] * cfg.posY / 100)).coerceIn(0, (sc[1] - 80).coerceAtLeast(0))
        }
    }

    /** Ayarları okuyup görünümü günceller. */
    fun apply() {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, cfg.textSize.toFloat())
        tv.setTextColor(Color.WHITE)
        val gameTypeface = if (cfg.useGameFont) {
            try {
                when (cfg.gameId) {
                    "rdr2" -> Typeface.createFromAsset(app.assets, "fonts/rdr2-chinese-rocks.ttf")
                    "elden-ring" -> Typeface.createFromAsset(app.assets, "fonts/elden-ring-agmena-pro-book.ttf")
                    else -> Typeface.DEFAULT
                }
            } catch (_: Exception) { Typeface.DEFAULT }
        } else Typeface.DEFAULT
        tv.typeface = gameTypeface
        // Kalınlık yalnızca konuşmacı etiketine Spannable ile uygulanır.
        tv.paint.isFakeBoldText = false
        tv.gravity = Gravity.CENTER
        tv.setShadowLayer(6f, 0f, 0f, Color.BLACK)
        val pad = (12 * app.resources.displayMetrics.density).toInt()
        tv.setPadding(pad, pad / 2, pad, pad / 2)
        tv.background = GradientDrawable().apply {
            setColor(Color.argb(cfg.bgAlpha * 255 / 100, 0, 0, 0))
            cornerRadius = pad.toFloat()
        }
        if (attached) try { wm.updateViewLayout(tv, params()) } catch (_: Exception) {}
    }

    fun show(text: String, anchorY: Int? = null) {
        sourceAnchorY = anchorY
        val styled = SpannableString(text)
        // Konuşmacı adı kalın; diyalog metni normal ağırlıkta kalır.
        val speaker = Regex("(?m)^\\s*([\\p{L}][\\p{L} .'-]{0,28}:)").find(text)
        if (speaker != null) {
            styled.setSpan(StyleSpan(Typeface.BOLD), speaker.range.first, speaker.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            styled.setSpan(ForegroundColorSpan(0xFFD2D2D2.toInt()), speaker.range.first, speaker.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        tv.text = styled
        apply()
        if (!attached) {
            try { wm.addView(tv, params()); attached = true } catch (_: Exception) {}
        }
    }

    fun hide() {
        if (attached) {
            try { wm.removeView(tv) } catch (_: Exception) {}
            attached = false
        }
    }
}
