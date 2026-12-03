package com.givenvoice.wearable

/**
 * The sentence bar of the Cboard test joins several stored phrases into one string. The ESP32 speaker
 * box plays one clip per request (a newer request interrupts the one playing), so the app splits the
 * text back into stored phrases and sends them one after another. These are the lengths of the clips,
 * in milliseconds, worked out from the MP3 files in hardware/switch_audio/audio_src
 * (128 kbit/s, so size * 8 / 128; the 44-byte ID3 tag is not part of the firmware copy).
 */
object PhraseTimings {
    private val MS = mapOf(1 to 1358, 2 to 1228, 3 to 1280, 4 to 1698, 5 to 1306, 6 to 1228, 7 to 1541, 8 to 1306, 9 to 1463, 10 to 1463, 11 to 940, 12 to 1541, 13 to 1515, 14 to 1463, 15 to 1698, 16 to 1541, 17 to 2142, 18 to 1698, 19 to 1541, 20 to 1306, 21 to 1228, 22 to 1410, 23 to 1463, 24 to 1933, 25 to 1698, 26 to 1698, 27 to 2142, 28 to 1646, 29 to 1776, 30 to 1646, 31 to 1228, 32 to 1175, 33 to 1463, 34 to 2064, 35 to 2429, 36 to 1515, 37 to 1933, 38 to 2194, 39 to 1280, 40 to 1228, 41 to 1541, 42 to 1959, 43 to 1358, 44 to 1698, 45 to 1541, 46 to 2377, 47 to 1593)

    fun ms(id: Int): Long = (MS[id] ?: 2500).toLong()

    /**
     * Splits [text] into stored phrases, in order, or returns null if any part of it is not a stored
     * phrase (then the caller speaks the whole text on the glasses instead).
     */
    fun splitIntoPhrases(text: String): List<Phrase>? {
        val out = mutableListOf<Phrase>()
        var rest = text.trim()
        while (rest.isNotEmpty()) {
            val p = PhraseBank.all
                .filter {
                    rest.startsWith(it.text, ignoreCase = true) &&
                        (rest.length == it.text.length || rest[it.text.length].isWhitespace())
                }
                .maxByOrNull { it.text.length } ?: return null
            out += p
            rest = rest.substring(p.text.length).trimStart()
        }
        return out.ifEmpty { null }
    }
}
