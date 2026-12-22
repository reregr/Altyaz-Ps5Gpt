package com.example.ps5altyazi

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var cfg: Cfg
    private var preview: SubtitleOverlay? = null
    private lateinit var etKey: EditText
    private lateinit var etModel: EditText
    private lateinit var etGame: EditText
    private lateinit var etGloss: EditText
    private lateinit var spLang: Spinner
    private lateinit var spGame: Spinner
    private lateinit var spColor: Spinner
    private lateinit var spTranslationMode: Spinner
    private var changingGameProfile = false

    private val langs = arrayOf(
        "en" to "İngilizce", "es" to "İspanyolca", "fr" to "Fransızca",
        "de" to "Almanca", "it" to "İtalyanca", "pt" to "Portekizce"
    )
    private val colors = arrayOf("Beyaz", "Sarı", "Açık mavi")
    private val translationModes = arrayOf(
        "Otomatik (Oyun kütüphanesi → Gemini → ML Kit)" to "auto",
        "Yalnızca oyun kütüphanesi" to "dictionary",
        "Yalnızca Gemini" to "gemini",
        "Yalnızca ML Kit" to "mlkit"
    )
    private val games = arrayOf("rdr2" to "Red Dead Redemption 2", "elden-ring" to "Elden Ring")
    private val sample = "Örnek altyazı: Evlat, bu savaş daha bitmedi."

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        cfg = Cfg(this)
        cfg.loadGameProfile(cfg.gameId)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        build()
    }

    private fun title(root: LinearLayout, t: String) {
        root.addView(TextView(this).apply {
            text = t; textSize = 18f; setPadding(0, dp(22), 0, dp(4))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
    }

    private fun note(root: LinearLayout, t: String) {
        root.addView(TextView(this).apply { text = t; textSize = 12f; setPadding(0, dp(2), 0, dp(2)) })
    }

    private fun edit(root: LinearLayout, hint: String, value: String, multi: Boolean = false): EditText {
        val e = EditText(this).apply {
            this.hint = hint
            setText(value)
            if (multi) { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; minLines = 3 }
            else setSingleLine(true)
        }
        root.addView(e)
        return e
    }

    private fun seek(root: LinearLayout, label: String, lo: Int, hi: Int, cur: Int, unit: String, set: (Int) -> Unit) {
        val tv = TextView(this).apply { setPadding(0, dp(10), 0, 0) }
        fun upd(v: Int) { tv.text = "$label: $v$unit" }
        upd(cur)
        val sb = SeekBar(this)
        sb.max = hi - lo
        sb.progress = cur - lo
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                val v = p + lo
                upd(v); set(v); preview?.apply()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        root.addView(tv); root.addView(sb)
    }

    private fun button(root: LinearLayout, t: String, onClick: (Button) -> Unit): Button {
        val b = Button(this).apply { text = t; setOnClickListener { onClick(this) } }
        root.addView(b)
        return b
    }

    private fun build() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(18), dp(18), dp(40)) }
        setContentView(ScrollView(this).apply { addView(root) })

        title(root, "PS5 Remote Play Altyazı")
        note(root, "1) İzinleri ver  2) Ayarları yap  3) Başlat'a bas, sonra Remote Play'i aç.")

        button(root, "Üstte gösterme iznini ver") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        title(root, "Oyun ve yerel paket")
        spGame = Spinner(this)
        spGame.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, games.map { it.second })
        spGame.setSelection(games.indexOfFirst { it.first == cfg.gameId }.coerceAtLeast(0))
        root.addView(spGame)
        var firstGameSelection = true
        spGame.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (firstGameSelection) { firstGameSelection = false; return }
                val nextId = games[position].first
                if (nextId == cfg.gameId) return
                val previousId = cfg.gameId
                saveFields()
                cfg.gameId = previousId
                cfg.saveGameProfile(previousId)
                cfg.gameId = nextId
                cfg.loadGameProfile(nextId)
                changingGameProfile = true
                recreate()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        note(root, "RDR2: Chinese Rocks fontu · Elden Ring: Agmena Pro Book fontu")
        root.addView(CheckBox(this).apply {
            text = "Oyunun kendi fontunu kullan"
            isChecked = cfg.useGameFont
            setOnCheckedChangeListener { _, checked -> cfg.useGameFont = checked; preview?.apply() }
        })
        note(root, "RDR2 ve Elden Ring çevrimdışı oyun paketleri uygulamaya dahildir.")

        title(root, "Dil ve çeviri")
        root.addView(TextView(this).apply { text = "Çeviri motoru" })
        spTranslationMode = Spinner(this)
        spTranslationMode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, translationModes.map { it.first })
        spTranslationMode.setSelection(translationModes.indexOfFirst { it.second == cfg.translationMode }.coerceAtLeast(0))
        root.addView(spTranslationMode)
        note(root, "Otomatik modda önce oyun kütüphanesi denenir; bulunamazsa Gemini, o da başarısızsa ML Kit kullanılır. Geçiş bilgisi yalnızca Android bildiriminde görünür.")
        root.addView(TextView(this).apply { text = "Oyunun dili" })
        spLang = Spinner(this)
        spLang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langs.map { it.second })
        spLang.setSelection(langs.indexOfFirst { it.first == cfg.srcLang }.coerceAtLeast(0))
        root.addView(spLang)

        etGame = edit(root, "Oyun adı (Gemini'ye bağlam olur, örn: God of War)", cfg.game)
        etKey = edit(root, "Gemini API anahtarı (boş bırakırsan sadece ML Kit)", cfg.apiKey)
        etModel = edit(root, "Gemini model adı", cfg.model)
        note(root, "Anahtarı aistudio.google.com üzerinden ücretsiz alabilirsin. Limit dolarsa ML Kit çevirisi kalır.")
        title(root, "Sözlük")
        note(root, "Her satır: kelime=karşılık (örn: boy=Evlat). Çeviri çıktısındaki kelimeler değiştirilir.")
        etGloss = edit(root, "boy=Evlat", cfg.glossary, multi = true)

        title(root, "Altyazı görünümü")
        seek(root, "Yazı boyutu", 12, 48, cfg.textSize, " sp") { cfg.textSize = it }
        seek(root, "Arka plan koyuluğu", 0, 100, cfg.bgAlpha, " %") { cfg.bgAlpha = it }
        seek(root, "Dikey konum (üstten)", 0, 90, cfg.posY, " %") { cfg.posY = it }
        seek(root, "Kutu genişliği", 30, 100, cfg.widthPct, " %") { cfg.widthPct = it }
        root.addView(TextView(this).apply { text = "Yazı rengi"; setPadding(0, dp(10), 0, 0) })
        spColor = Spinner(this)
        spColor.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, colors)
        spColor.setSelection(cfg.color.coerceIn(0, colors.size - 1))
        spColor.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { cfg.color = pos; preview?.apply() }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        root.addView(spColor)
        root.addView(CheckBox(this).apply {
            text = "Kalın yazı"; isChecked = cfg.bold
            setOnCheckedChangeListener { _, c -> cfg.bold = c; preview?.apply() }
        })
        button(root, "Önizlemeyi aç / kapat") {
            if (!Settings.canDrawOverlays(this)) { toast("Önce üstte gösterme iznini ver"); return@button }
            val p = preview
            if (p == null) { preview = SubtitleOverlay(this, cfg).also { it.show(sample) } }
            else { p.hide(); preview = null }
        }
        button(root, "Bu oyunun ayarlarını kaydet") {
            saveFields()
            cfg.saveGameProfile(cfg.gameId)
            toast("${games.firstOrNull { it.first == cfg.gameId }?.second ?: cfg.gameId} ayarları kaydedildi. Bir sonraki açılışta aynı konum ve tarama alanı yüklenecek.")
        }
        note(root, "Her oyun için yazı boyutu, arka plan, renk, font seçimi, altyazı konumu, tarama alanı ve tam ekran modu ayrı kaydedilir.")

        title(root, "Tarama")
        root.addView(CheckBox(this).apply {
            text = "Tam ekran çeviri modu"
            isChecked = cfg.fullScreenScan
            setOnCheckedChangeListener { _, checked ->
                cfg.fullScreenScan = checked
                toast(if (checked) "Tam ekran tarama açık" else "Seçili alan taraması açık")
            }
        })
        note(root, "Açık: ekranın tamamındaki yazıları OCR ile tarar. Kapalı: yalnızca seçim karesini tarar. Çeviri, algılanan orijinal altyazının bulunduğu dikey hizaya yerleştirilir.")
        seek(root, "Tarama aralığı", 300, 2000, cfg.intervalMs, " ms") { cfg.intervalMs = it }
        note(root, "Düşük değer = daha hızlı ama daha çok pil/işlemci. 600-800 ms iyi bir denge.")
        button(root, "Çevrilecek alanı seç (seçim karesi)") {
            if (CaptureService.running) {
                startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACT_REGION))
            } else toast("Önce Başlat'a bas. Alanı Remote Play açıkken bildirimdeki 'Alan seç' ile yap.")
        }
        note(root, "Seçim karesi yalnızca tam ekran modu kapalıyken kullanılır. Altyazı kutusunu mümkünse kaynak yazıların üstüne gelmeyecek bir yere taşı.")

        title(root, "Çalıştır")
        button(root, "Başlat / Durdur") {
            saveFields()
            if (CaptureService.running) {
                startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACT_STOP))
            } else startCapture()
        }
        note(root, "Ekran paylaşımı sorulunca Tüm ekranı seç. Çeviri katmanı her OCR görüntüsü alınırken kısa süre gizlenir; böylece kendi yazısını kaynak altyazı sanıp tekrar okuması önlenir. Motor değişimleri Android bildiriminde gösterilir.")
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun saveFields() {
        cfg.srcLang = langs[spLang.selectedItemPosition].first
        cfg.translationMode = translationModes[spTranslationMode.selectedItemPosition].second
        cfg.gameId = games[spGame.selectedItemPosition].first
        cfg.game = games[spGame.selectedItemPosition].second
        cfg.apiKey = etKey.text.toString().trim()
        cfg.model = etModel.text.toString().trim()
        cfg.game = etGame.text.toString().trim()
        cfg.glossary = etGloss.text.toString()
    }

    private fun startCapture() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Önce üstte gösterme iznini ver")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), 100)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rq: Int, rc: Int, d: Intent?) {
        super.onActivityResult(rq, rc, d)
        if (rq == 100 && rc == RESULT_OK && d != null) {
            ContextCompat.startForegroundService(
                this,
                Intent(this, CaptureService::class.java)
                    .setAction(CaptureService.ACT_START)
                    .putExtra(CaptureService.EXTRA_CODE, rc)
                    .putExtra(CaptureService.EXTRA_DATA, d)
            )
            toast("Başladı. Remote Play'i aç; alanı bildirimdeki 'Alan seç' ile ayarla.")
            moveTaskToBack(true)
        }
    }

    override fun onPause() {
        super.onPause()
        if (!changingGameProfile) {
            saveFields()
            cfg.saveGameProfile(cfg.gameId)
        }
    }

    override fun onStop() {
        super.onStop()
        preview?.hide(); preview = null
    }
}
