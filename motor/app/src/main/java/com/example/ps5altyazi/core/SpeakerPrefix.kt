package com.example.ps5altyazi.core

/** Diyalog işareti, yerel paket eşleştirmesinden önce ayrılır ve Türkçe çeviriye geri eklenir. */
object SpeakerPrefix {
    private val pattern = Regex("^(?:[-–—]+|>{1,3})\\s*")
    fun split(text: String): Pair<String, String> {
        val trimmed = text.trim()
        val match = pattern.find(trimmed) ?: return "" to trimmed
        return match.value to trimmed.substring(match.value.length).trim()
    }
}
