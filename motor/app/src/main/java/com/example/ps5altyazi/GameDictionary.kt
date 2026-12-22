package com.example.ps5altyazi

import android.content.Context
import com.example.ps5altyazi.core.GamePackLibrary
import com.example.ps5altyazi.core.PackTranslation

/**
 * GameTranslator Android kaynaklarındaki gerçek paket okuyucusunu kullanır.
 * Paketler hash anahtarlı olduğu için OCR metni PackLookup/PackFuzzy üzerinden eşleştirilir.
 */
class GameDictionary(private val context: Context) {
    data class Info(val title: String, val entryCount: Int)

    private var loadedGame = ""
    private var library: GamePackLibrary? = null
    var info: Info? = null
        private set

    @Synchronized
    fun load(gameId: String): Info {
        if (loadedGame == gameId && info != null) return info!!
        val fileName = when (gameId) {
            "rdr2" -> "red-dead-redemption-2.json.gz"
            "elden-ring" -> "elden-ring.json.gz"
            else -> throw IllegalArgumentException("Bilinmeyen oyun: $gameId")
        }
        val packLibrary = GamePackLibrary(
            bundled = {
                listOf(fileName to {
                    context.assets.open("packs/$fileName").use { it.readBytes() }
                })
            },
            userDirectory = null
        )
        val packInfo = packLibrary.infos.firstOrNull()
            ?: throw IllegalStateException("Oyun paketi okunamadı: $fileName")
        packLibrary.pinPack(packInfo.id)
        library = packLibrary
        info = Info(packInfo.title, packInfo.entries)
        loadedGame = gameId
        return info!!
    }

    /** İngilizce OCR metnini önce tam hash, sonra OCR toleranslı fuzzy paket eşleştirmesiyle arar. */
    fun lookupOcrMatch(source: String) = library?.let { current ->
        if (source.isBlank()) null else PackTranslation.match(source) { query ->
            current.findWithPack(query) ?: current.nearestWithPack(query)
        }
    }

    fun lookupOcrText(source: String): String? = lookupOcrMatch(source)?.text
}
