package org.futo.inputmethod.latin.uix.alex

// alex: Whisper (ucen na YouTube titlovima) kad se zbuni izmisli recenicu sa kraja klipa.
// Ovde se te fraze brisu iz rezultata diktiranja. Samo fraze koje se u normalnom govoru skoro ne javljaju.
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

    fun clean(text: String): String {
        var t = text
        for (p in PHRASES) {
            // fraza + ostatak te recenice se brise, bez obzira na velika slova
            val r = Regex("(?i)" + Regex.escape(p) + "[^.!?\\n]*[.!?]?")
            t = r.replace(t, "")
        }
        t = t.replace(Regex("\\s{2,}"), " ").replace(Regex("^[\\s,.;:]+"), "").trim()
        return t
    }
}
