package com.example.ps5altyazi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.example.ps5altyazi.core.OcrNoise
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors

class CaptureService : Service() {

    companion object {
        const val ACT_START = "start"
        const val ACT_REGION = "region"
        const val ACT_PAUSE = "pause"
        const val ACT_STOP = "stop"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CH = "cap"

        @Volatile var running = false
    }

    private lateinit var cfg: Cfg
    private lateinit var overlay: SubtitleOverlay
    private lateinit var nm: NotificationManager
    private lateinit var dictionary: GameDictionary

    private var projection: MediaProjection? = null
    private var projCb: MediaProjection.Callback? = null
    private var vd: VirtualDisplay? = null
    @Volatile private var reader: ImageReader? = null
    private var w = 0
    private var h = 0
    private var dpi = 0

    private val thread = HandlerThread("ocr").apply { start() }
    private val bg = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val net = Executors.newSingleThreadExecutor()
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private var translator: Translator? = null
    private var tLang = ""
    private var modelReady = false

    @Volatile private var busy = false
    private var paused = false
    private var lastRaw = ""
    private var pending = ""
    private var lastShown = ""
    private var lastAnchorY: Int? = null
    private var empty = 0
    private var seq = 0
    private var geminiNext = 0L
    private var deferredMlText: Triple<String, Int, Int>? = null
    private var cropOriginY = 0
    private var ocrScale = 1f
    private var ocrFrameWidth = 1
    private var ocrFrameHeight = 1
    private val resultCache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 500
    }
    private val history = ArrayList<String>()
    private var regionView: View? = null
    private var status = "Hazırlanıyor"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cfg = Cfg(this)
        overlay = SubtitleOverlay(this, cfg)
        dictionary = GameDictionary(this)
        nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Altyazı", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            ACT_START -> start(i)
            ACT_REGION -> if (running) openRegion()
            ACT_PAUSE -> if (running) {
                paused = !paused
                if (paused) overlay.hide()
                setStatus(if (paused) "Duraklatıldı" else "Çalışıyor")
            }
            ACT_STOP -> stopSelf()
        }
        return START_NOT_STICKY
    }

    // ---------- Başlatma ----------

    private fun start(i: Intent) {
        if (running) return
        ServiceCompat.startForeground(this, 1, notif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val data = IntentCompat.getParcelableExtra(i, EXTRA_DATA, Intent::class.java)
        if (data == null) { stopSelf(); return }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = mpm.getMediaProjection(i.getIntExtra(EXTRA_CODE, 0), data)
        projection = p
        val cb = object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopSelf() } }
        }
        projCb = cb
        p.registerCallback(cb, main)

        val sc = realScreen(this)
        w = sc[0]; h = sc[1]; dpi = sc[2]
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        vd = p.createVirtualDisplay(
            "cap", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null
        )
        running = true
        val pack = try { dictionary.load(cfg.gameId) } catch (_: Exception) { null }
        setStatus(if (pack != null)
            "${pack.title}: ${pack.entryCount} kayıt yüklendi · yerel eşleştirme hazır"
        else "Yerel JSON paketi yüklenemedi")
        main.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            prepareTranslator()
            if (!paused && !busy) {
                busy = true
                // Overlay kendi çevirisini OCR'ın tekrar okumasını engellemek için kare alınırken gizle.
                overlay.hide()
                bg.postDelayed({
                    if (!capture()) {
                        busy = false
                        main.post { if (lastShown.isNotEmpty() && !paused) overlay.show(lastShown, lastAnchorY) }
                    }
                }, 65L)
            }
            main.postDelayed(this, cfg.intervalMs.toLong())
        }
    }

    private fun prepareTranslator() {
        val lang = cfg.srcLang
        if (lang == tLang && translator != null) return
        translator?.close()
        modelReady = false
        tLang = lang
        val t = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(lang)
                .setTargetLanguage(TranslateLanguage.TURKISH)
                .build()
        )
        translator = t
        t.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                if (translator === t) {
                    modelReady = true
                    val waiting = deferredMlText
                    deferredMlText = null
                    if (waiting != null) runMlFallback(waiting.first, waiting.second, waiting.third)
                    else setStatus("OCR hazır · yerel kaynak eşlemesi bekleniyor")
                }
            }
            .addOnFailureListener { setStatus("Model indirilemedi: internete bağlan") }
    }

    // ---------- Yakalama + OCR ----------

    private fun resize(sc: IntArray) {
        w = sc[0]; h = sc[1]; dpi = sc[2]
        val old = reader
        val nr = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = nr
        vd?.resize(w, h, dpi)
        vd?.surface = nr.surface
        old?.close()
    }

    /** bg thread'de çalışır. OCR başlatıldıysa true döner. */
    private fun capture(): Boolean {
        val r = reader ?: return false
        val sc = realScreen(this)
        if (sc[0] != w || sc[1] != h) { resize(sc); return false }
        val img = r.acquireLatestImage() ?: return false

        val crop = try {
            val pl = img.planes[0]
            val rowPx = pl.rowStride / pl.pixelStride
            val full = Bitmap.createBitmap(rowPx, h, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(pl.buffer)
            // Tam ekran modunda seçili dikdörtgeni yok say; normal modda yalnızca seçim karesini tara.
            // ImageReader satır dolgusu içerebilir; OCR'a yalnızca gerçek ekran genişliğini ver.
            val screen = Bitmap.createBitmap(full, 0, 0, w, h)
            full.recycle()
            val c = if (cfg.fullScreenScan) {
                cropOriginY = 0
                screen
            } else {
                val x = (cfg.rl * w).toInt().coerceIn(0, w - 2)
                val y = (cfg.rt * h).toInt().coerceIn(0, h - 2)
                val cw = ((cfg.rr - cfg.rl) * w).toInt().coerceIn(2, w - x)
                val ch = ((cfg.rb - cfg.rt) * h).toInt().coerceIn(2, h - y)
                cropOriginY = y
                Bitmap.createBitmap(screen, x, y, cw, ch).also { screen.recycle() }
            }
            c
        } finally {
            img.close()
        }

        // Kare overlay gizliyken alındı. Bitmap artık bağımsız; çeviriyi yeniden gösterebiliriz.
        main.post { if (lastShown.isNotEmpty() && !paused) overlay.show(lastShown, lastAnchorY) }

        // Büyüt + gri tonlama + kontrast artır: OCR doğruluğu için
        val scale = (1500f / crop.width).coerceIn(1f, 3f)
        val out = Bitmap.createBitmap(
            (crop.width * scale).toInt(), (crop.height * scale).toInt(), Bitmap.Config.ARGB_8888
        )
        ocrScale = scale
        ocrFrameWidth = out.width
        ocrFrameHeight = out.height
        val k = 1.7f
        val t = (-0.5f * k + 0.5f) * 255f
        val cm = ColorMatrix().apply { setSaturation(0f) }
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    k, 0f, 0f, 0f, t,
                    0f, k, 0f, 0f, t,
                    0f, 0f, k, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
        Canvas(out).drawBitmap(crop, null, Rect(0, 0, out.width, out.height), paint)
        crop.recycle()

        recognizer.process(InputImage.fromBitmap(out, 0))
            .addOnSuccessListener { onText(it); busy = false; out.recycle() }
            .addOnFailureListener { busy = false; out.recycle() }
        return true
    }

    // ---------- Metin işleme (main thread) ----------

    private fun onText(result: Text) {
        // Tam ekran taramada ekranın altındaki altyazı satırlarına odaklan.
        // Seçili alan modunda kullanıcı zaten altyazı bölgesini çizmiştir.
        data class Candidate(val text: String, val top: Int, val centerY: Int)
        val candidates = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            val cleaned = OcrNoise.clean(line.text).trim()
            if (cleaned.length < 3 || cleaned.count { it.isLetter() } < cleaned.length * 0.45) return@mapNotNull null
            val centerX = box.centerX()
            if (centerX < (ocrFrameWidth * 0.08f).toInt() || centerX > (ocrFrameWidth * 0.92f).toInt()) return@mapNotNull null
            val centerY = box.centerY()
            val minY = (ocrFrameHeight * 0.04f).toInt()
            if (centerY < minY) return@mapNotNull null
            Candidate(cleaned, box.top, centerY)
        }
        val bottom = candidates.maxOfOrNull { it.centerY }
        // Tam ekran modunda görünen metinlerin tamamını sırayla birleştir;
        // normal modda altyazının en altındaki satır kümesini kullan.
        val selected = if (cfg.fullScreenScan) {
            candidates.sortedBy { it.top }
        } else if (bottom == null) {
            emptyList()
        } else {
            candidates.filter { bottom - it.centerY <= (ocrFrameHeight * 0.20f).toInt() }
                .sortedBy { it.top }
        }
        val text = selected.joinToString("\n") { it.text }.trim()
        val anchorY = selected.minOfOrNull { it.top }?.let { cropOriginY + (it / ocrScale).toInt() }
        val letters = text.count { it.isLetter() }
        if (text.length < 3 || letters < text.length * 0.5) {
            if (++empty >= 3 && lastShown.isNotEmpty()) {
                overlay.hide(); lastShown = ""; lastRaw = ""; pending = ""
            }
            return
        }
        empty = 0
        if (norm(text) == norm(lastShown)) return
        if (similar(text, lastRaw)) return
        if (!similar(text, pending)) { pending = text; return }
        lastRaw = text
        translate(text, anchorY ?: (realScreen(this)[1] * cfg.posY / 100))
    }

    private fun translate(src: String, anchorY: Int) {
        val my = ++seq
        val cacheKey = norm(src)
        resultCache[cacheKey]?.let { show(it, anchorY); setStatus("Çeviri kaynağı: önbellek"); return }

        val mode = cfg.translationMode
        if (mode == "auto" || mode == "dictionary") {
            dictionary.lookupOcrMatch(src)?.let { match ->
                resultCache[cacheKey] = match.text
                show(match.text, anchorY)
                setStatus("Çeviri kaynağı: ${match.packId ?: "oyun"} kütüphanesi")
                return
            }
            if (mode == "dictionary") {
                setStatus("Oyun kütüphanesinde eşleşme bulunamadı")
                return
            }
            setStatus("Kütüphanede bulunamadı · Gemini deneniyor")
        }
        if (mode == "mlkit") {
            runMlFallback(src, my, anchorY)
            return
        }
        if (mode == "gemini") setStatus("Çeviri kaynağı: Gemini seçildi")
        val ctx = history.toList()
        history.add(src)
        while (history.size > 4) history.removeAt(0)
        val key = cfg.apiKey.trim()
        val now = SystemClock.elapsedRealtime()
        if ((mode == "auto" || mode == "gemini") && key.isNotEmpty() && now >= geminiNext) {
            geminiNext = now + 4000
            setStatus("Çeviri kaynağı: Gemini")
            net.execute {
                val translated = Gemini.translate(
                    key,
                    cfg.model.ifBlank { "gemini-3.5-flash-lite" },
                    cfg.game.ifBlank { cfg.gameId },
                    ctx,
                    src
                )
                main.post {
                    if (my != seq) return@post
                    if (!translated.isNullOrBlank()) {
                        resultCache[cacheKey] = translated
                        show(translated, anchorY)
                        setStatus("Çeviri kaynağı: Gemini")
                    } else if (mode == "auto") {
                        setStatus("Gemini başarısız · ML Kit'e geçiliyor")
                        runMlFallback(src, my, anchorY)
                    } else setStatus("Gemini çevirisi başarısız")
                }
            }
        } else if (mode == "auto") {
            runMlFallback(src, my, anchorY)
        } else if (mode == "gemini") {
            setStatus(if (key.isBlank()) "Gemini seçili · API anahtarı eksik" else "Gemini bekleme süresinde")
        }
    }

    private fun runMlFallback(src: String, requestSeq: Int, anchorY: Int) {
        if (requestSeq != seq) return
        val t = translator
        if (t == null || !modelReady) {
            deferredMlText = Triple(src, requestSeq, anchorY)
            setStatus("Gemini kullanılamadı · ML Kit hazırlanıyor")
            return
        }
        t.translate(src).addOnSuccessListener { out ->
            if (requestSeq != seq) return@addOnSuccessListener
            val result = fix(out, glossary())
            resultCache[norm(src)] = result
            show(result, anchorY)
            setStatus("Çeviri kaynağı: ML Kit")
        }.addOnFailureListener {
            if (requestSeq == seq) setStatus("Çeviri başarısız: Gemini ve ML Kit")
        }
    }

    private fun show(s: String, anchorY: Int) {
        lastShown = s
        lastAnchorY = anchorY
        overlay.show(s, anchorY)
    }

    private fun glossary(): Map<String, String> =
        cfg.glossary.lines().mapNotNull { l ->
            val s = l.trim()
            if (s.isEmpty() || s.startsWith("#") || !s.contains("=")) null
            else s.substringBefore("=").trim().lowercase() to s.substringAfter("=").trim()
        }.filter { it.first.isNotEmpty() }.toMap()

    private fun fix(t: String, d: Map<String, String>): String {
        var o = t
        for ((k, v) in d) {
            o = Regex("(?<![\\p{L}])" + Regex.escape(k) + "(?![\\p{L}])", RegexOption.IGNORE_CASE)
                .replace(o, Regex.escapeReplacement(v))
        }
        return o
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun similar(a: String, b: String): Boolean {
        val x = norm(a); val y = norm(b)
        if (x == y) return true
        if (x.isEmpty() || y.isEmpty() || x.length > 400 || y.length > 400) return false
        if (Math.abs(x.length - y.length) > 8) return false
        return lev(x, y) <= maxOf(x.length, y.length) / 10
    }

    private fun lev(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    // ---------- Bildirim ----------

    private fun act(a: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, CaptureService::class.java).setAction(a),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun notif(): Notification = NotificationCompat.Builder(this, CH)
        .setSmallIcon(android.R.drawable.ic_menu_view)
        .setContentTitle("PS5 Altyazı")
        .setContentText(status)
        .setOngoing(true)
        .addAction(0, "Alan seç", act(ACT_REGION, 1))
        .addAction(0, if (paused) "Devam" else "Duraklat", act(ACT_PAUSE, 2))
        .addAction(0, "Durdur", act(ACT_STOP, 3))
        .build()

    private fun setStatus(s: String) { status = s; nm.notify(1, notif()) }

    // ---------- Altyazı alanı seçici ----------

    private fun openRegion() {
        if (regionView != null) return
        val rv = RegionView(this, cfg)
        val root = FrameLayout(this)
        root.addView(rv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val bar = LinearLayout(this)
        bar.addView(Button(this).apply {
            text = "Kaydet"
            setOnClickListener {
                val f = rv.fractions()
                if (f[2] - f[0] > 0.05f && f[3] - f[1] > 0.02f) {
                    cfg.rl = f[0]; cfg.rt = f[1]; cfg.rr = f[2]; cfg.rb = f[3]
                }
                closeRegion()
            }
        })
        bar.addView(Button(this).apply { text = "İptal"; setOnClickListener { closeRegion() } })
        root.addView(
            bar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        )
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        try {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(root, lp)
            regionView = root
        } catch (_: Exception) {}
    }

    private fun closeRegion() {
        regionView?.let {
            try { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {}
        }
        regionView = null
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        closeRegion()
        overlay.hide()
        projCb?.let { projection?.unregisterCallback(it) }
        vd?.release()
        reader?.close()
        projection?.stop()
        translator?.close()
        recognizer.close()
        net.shutdown()
        thread.quitSafely()
        super.onDestroy()
    }
}

/** Ekranda parmakla sürükleyerek dikdörtgen çizdiren görünüm. */
class RegionView(c: android.content.Context, private val cfg: Cfg) : View(c) {
    private var l = 0f
    private var t = 0f
    private var r = 0f
    private var b = 0f
    private var ready = false
    private val dim = Paint().apply { color = 0xAA000000.toInt() }
    private val line = Paint().apply {
        color = 0xFF00E676.toInt(); style = Paint.Style.STROKE; strokeWidth = 6f
    }
    private val txt = Paint().apply {
        color = Color.WHITE; textSize = 44f; isAntiAlias = true; setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (!ready) {
            l = cfg.rl * w; t = cfg.rt * h; r = cfg.rr * w; b = cfg.rb * h
            ready = true
        }
    }

    fun fractions() = floatArrayOf(
        minOf(l, r) / width, minOf(t, b) / height, maxOf(l, r) / width, maxOf(t, b) / height
    )

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { l = e.x; t = e.y; r = e.x; b = e.y }
            MotionEvent.ACTION_MOVE -> { r = e.x; b = e.y }
        }
        invalidate()
        return true
    }

    override fun onDraw(c: Canvas) {
        val L = minOf(l, r); val R = maxOf(l, r)
        val T = minOf(t, b); val B = maxOf(t, b)
        val W = width.toFloat(); val H = height.toFloat()
        c.drawRect(0f, 0f, W, T, dim)
        c.drawRect(0f, B, W, H, dim)
        c.drawRect(0f, T, L, B, dim)
        c.drawRect(R, T, W, B, dim)
        c.drawRect(L, T, R, B, line)
        c.drawText("Oyunun orijinal altyazısının olduğu alanı sürükleyerek çiz", 40f, H / 2f, txt)
    }
}
