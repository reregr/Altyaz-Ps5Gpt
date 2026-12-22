package com.example.ps5altyazi

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Gemini {
    /** Başarısız olursa (limit, internet, hatalı anahtar) null döner. Arka plan thread'inde çağır. */
    fun translate(key: String, model: String, game: String, ctx: List<String>, text: String): String? {
        return try {
            val prompt = buildString {
                append("Sen profesyonel bir video oyunu altyazı çevirmenisin.")
                if (game.isNotBlank()) append(" Oyun: $game.")
                append(" Aşağıdaki metin ekrandan OCR ile okundu ve hata içerebilir; hataları düzelterek ")
                append("doğal, akıcı, konuşma diline uygun Türkçeye çevir. Karakterin tonunu koru. ")
                append("Sadece çeviriyi yaz, açıklama ekleme.\n")
                if (ctx.isNotEmpty()) append("Önceki replikler (sadece bağlam, çevirme):\n${ctx.joinToString("\n")}\n")
                append("Çevrilecek metin:\n$text")
            }
            val body = JSONObject().put(
                "contents",
                JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            )
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key")
            val c = url.openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 6000
            c.readTimeout = 8000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode != 200) return null
            val resp = c.inputStream.bufferedReader().readText()
            JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                .getString("text").trim()
        } catch (e: Exception) {
            null
        }
    }
}
