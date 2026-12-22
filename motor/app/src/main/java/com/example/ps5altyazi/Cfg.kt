package com.example.ps5altyazi

import android.content.Context

class Cfg(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    private fun s(k: String, d: String) = p.getString(k, d) ?: d
    private fun i(k: String, d: Int) = p.getInt(k, d)
    private fun f(k: String, d: Float) = p.getFloat(k, d)
    private fun b(k: String, d: Boolean) = p.getBoolean(k, d)

    var srcLang: String
        get() = s("srcLang", "en")
        set(v) = p.edit().putString("srcLang", v).apply()
    var apiKey: String
        get() = s("apiKey", "")
        set(v) = p.edit().putString("apiKey", v).apply()
    var model: String
        get() = s("model", "gemini-3.5-flash-lite")
        set(v) = p.edit().putString("model", v).apply()
    /** auto: sözlük→Gemini→ML Kit; diğerleri seçili motoru tek başına kullanır. */
    var translationMode: String
        get() = s("translationMode", "auto")
        set(v) = p.edit().putString("translationMode", v).apply()
    var gameId: String
        get() = s("gameId", "rdr2")
        set(v) = p.edit().putString("gameId", v).apply()
    var useGameFont: Boolean
        get() = b("useGameFont", true)
        set(v) = p.edit().putBoolean("useGameFont", v).apply()
    /** Açıkken OCR tüm ekranı tarar; kapalıyken seçilen dikdörtgeni tarar. */
    var fullScreenScan: Boolean
        get() = b("fullScreenScan", false)
        set(v) = p.edit().putBoolean("fullScreenScan", v).apply()
    var game: String
        get() = s("game", "")
        set(v) = p.edit().putString("game", v).apply()
    var glossary: String
        get() = s("glossary", "boy=Evlat\nrage=Öfke")
        set(v) = p.edit().putString("glossary", v).apply()

    // Altyazı görünümü
    var textSize: Int
        get() = i("textSize", 22)
        set(v) = p.edit().putInt("textSize", v).apply()
    var bgAlpha: Int
        get() = i("bgAlpha", 70)
        set(v) = p.edit().putInt("bgAlpha", v).apply()
    var posY: Int
        get() = i("posY", 6)
        set(v) = p.edit().putInt("posY", v).apply()
    var widthPct: Int
        get() = i("widthPct", 80)
        set(v) = p.edit().putInt("widthPct", v).apply()
    var intervalMs: Int
        get() = i("intervalMs", 700)
        set(v) = p.edit().putInt("intervalMs", v).apply()
    var color: Int
        get() = i("color", 0)
        set(v) = p.edit().putInt("color", v).apply()
    var bold: Boolean
        get() = b("bold", true)
        set(v) = p.edit().putBoolean("bold", v).apply()

    // Taranacak alan (ekranın oranı, 0..1)
    var rl: Float
        get() = f("rl", 0.10f)
        set(v) = p.edit().putFloat("rl", v).apply()
    var rt: Float
        get() = f("rt", 0.78f)
        set(v) = p.edit().putFloat("rt", v).apply()
    var rr: Float
        get() = f("rr", 0.90f)
        set(v) = p.edit().putFloat("rr", v).apply()
    var rb: Float
        get() = f("rb", 0.95f)
        set(v) = p.edit().putFloat("rb", v).apply()

    /** Seçili oyunun görünüm ve tarama ayarlarını ayrı profilde saklar. */
    fun saveGameProfile(id: String = gameId) {
        val e = p.edit()
        val prefix = "profile_${id}_"
        e.putBoolean(prefix + "useGameFont", useGameFont)
            .putBoolean(prefix + "fullScreenScan", fullScreenScan)
            .putInt(prefix + "textSize", textSize)
            .putInt(prefix + "bgAlpha", bgAlpha)
            .putInt(prefix + "posY", posY)
            .putInt(prefix + "widthPct", widthPct)
            .putInt(prefix + "intervalMs", intervalMs)
            .putInt(prefix + "color", color)
            .putBoolean(prefix + "bold", bold)
            .putFloat(prefix + "rl", rl)
            .putFloat(prefix + "rt", rt)
            .putFloat(prefix + "rr", rr)
            .putFloat(prefix + "rb", rb)
        e.apply()
    }

    /** Kayıtlı oyun profili varsa yükler; yoksa mevcut varsayılanlar korunur. */
    fun loadGameProfile(id: String = gameId) {
        val prefix = "profile_${id}_"
        if (!p.contains(prefix + "textSize")) return
        useGameFont = p.getBoolean(prefix + "useGameFont", true)
        fullScreenScan = p.getBoolean(prefix + "fullScreenScan", false)
        textSize = p.getInt(prefix + "textSize", 22)
        bgAlpha = p.getInt(prefix + "bgAlpha", 70)
        posY = p.getInt(prefix + "posY", 6)
        widthPct = p.getInt(prefix + "widthPct", 80)
        intervalMs = p.getInt(prefix + "intervalMs", 700)
        color = p.getInt(prefix + "color", 0)
        bold = p.getBoolean(prefix + "bold", true)
        rl = p.getFloat(prefix + "rl", 0.10f)
        rt = p.getFloat(prefix + "rt", 0.78f)
        rr = p.getFloat(prefix + "rr", 0.90f)
        rb = p.getFloat(prefix + "rb", 0.95f)
    }

}
