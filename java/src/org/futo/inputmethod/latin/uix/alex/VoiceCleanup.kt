package org.futo.inputmethod.latin.uix.alex

// alex: Whisper (ucen na YouTube titlovima) kad se zbuni izmisli recenicu sa kraja klipa.
// Ovde se te fraze brisu iz rezultata diktiranja. Samo fraze koje se u normalnom govoru skoro ne javljaju.
// Srpski Whisper (Sagicc small-sr) pise cirilicu -> pretvara se u latinicu.
object VoiceCleanup {
    private val PHRASES = listOf(
        "i hope you liked this video", "i hope you enjoyed this video", "thanks for watching",
        "thank you for watching", "thank you very much for watching", "please subscribe",
        "don't forget to subscribe", "like and subscribe", "see you in the next video",
        "subtitles by", "transcribed by",
        "hvala na gledanju", "hvala što ste gledali", "hvala sto ste gledali",
        "pretplatite se na kanal", "vidimo se u sledećem videu", "vidimo se u sljedećem videu",
        "titlovao", "prevod i obrada", "titlovi:", "titlove uradio"
    )

    private val CYR = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'ђ' to "đ", 'е' to "e", 'ж' to "ž",
        'з' to "z", 'и' to "i", 'ј' to "j", 'к' to "k", 'л' to "l", 'љ' to "lj", 'м' to "m", 'н' to "n",
        'њ' to "nj", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'ћ' to "ć", 'у' to "u",
        'ф' to "f", 'х' to "h", 'ц' to "c", 'ч' to "č", 'џ' to "dž", 'ш' to "š"
    )

    /** srpska cirilica -> latinica (Љ na pocetku reci -> Lj, cela rec velikim -> LJ) */
    fun toLatin(text: String): String {
        if (text.none { it in 'Ѐ'..'ӿ' }) return text
        val sb = StringBuilder(text.length + 8)
        for ((i, ch) in text.withIndex()) {
            val lower = ch.lowercaseChar()
            val lat = CYR[lower]
            if (lat == null) { sb.append(ch); continue }
            if (ch == lower) { sb.append(lat); continue }
            // veliko slovo: ako je i sledece veliko (rec velikim slovima), ceo digraf veliki
            val next = text.getOrNull(i + 1)
            val allCaps = next != null && next.isLetter() && next.isUpperCase()
            sb.append(if (allCaps) lat.uppercase() else lat.replaceFirstChar { it.uppercaseChar() })
        }
        return sb.toString()
    }

    fun clean(text: String): String {
        var t = toLatin(text)
        for (p in PHRASES) {
            // fraza + ostatak te recenice se brise, bez obzira na velika slova
            val r = Regex("(?i)" + Regex.escape(p) + "[^.!?\\n]*[.!?]?")
            t = r.replace(t, "")
        }
        // srpski Whisper (yodas) stavlja diktat u navodnike i note: „Tekst“, „tekst“ / ♪ tekst ♪ -> bez njih
        t = t.replace("♪", "")
        t = t.replace(Regex("[“”\"]\\s*,\\s*[„“\"]"), ", ")
        t = t.replace(Regex("[„“”\"«»]"), "")
        t = t.replace(Regex("\\s{2,}"), " ").replace(Regex("^[\\s,.;:]+"), "").trim()
        return t
    }
}
