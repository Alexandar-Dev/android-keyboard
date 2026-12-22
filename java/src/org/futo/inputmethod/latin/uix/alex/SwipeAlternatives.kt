package org.futo.inputmethod.latin.uix.alex

// alex: za AI proveru - za svaku svajpovanu rec pamti koje je jos reci swipe ponudio.
// AI tada ne pogadja naslepo, nego bira medju stvarnim kandidatima ("Ste" -> ponudjeno i "Šta").
// Samo u memoriji, poslednjih MAX reci.
object SwipeAlternatives {
    private const val MAX = 150
    private const val MAX_LINES = 40

    private data class Entry(val word: String, val alts: List<String>)

    private val entries = ArrayDeque<Entry>()

    @JvmStatic
    @Synchronized
    fun record(word: String, candidates: List<String>) {
        if (word.isBlank()) return
        val alts = candidates.filter { it.isNotBlank() && !it.equals(word, ignoreCase = true) }
            .distinctBy { it.lowercase() }.take(4)
        if (alts.isEmpty()) return
        entries.addLast(Entry(word, alts))
        while (entries.size > MAX) entries.removeFirst()
    }

    /** korisnik je posle swipe-a tapnuo drugu rec: poslednji zapis za [shown] postaje zapis za [picked] */
    @JvmStatic
    @Synchronized
    fun picked(shown: String, picked: String) {
        val i = entries.indexOfLast { it.word == shown }
        if (i < 0) return
        val e = entries[i]
        entries[i] = Entry(picked, (listOf(shown) + e.alts).filter { !it.equals(picked, ignoreCase = true) }.take(4))
    }

    /** druge reci koje je swipe ponudio za [word] (najnoviji zapis), ili prazno */
    @JvmStatic
    @Synchronized
    fun altsFor(word: String): List<String> =
        entries.lastOrNull { it.word == word }?.alts ?: emptyList()

    /**
     * za tap na rec u tekstu: alternative najnovijeg swipe-a te reci (prvo tacno ista, pa bez obzira
     * na velika slova), sa velikim pocetnim slovom ako ga rec u tekstu ima
     */
    @JvmStatic
    @Synchronized
    fun altsForTapped(word: String): List<String> {
        if (word.isBlank()) return emptyList()
        val e = entries.lastOrNull { it.word == word }
            ?: entries.lastOrNull { it.word.equals(word, ignoreCase = true) }
            ?: return emptyList()
        val cap = word[0].isUpperCase()
        return e.alts.map { a ->
            if (cap && a.isNotEmpty() && a[0].isLowerCase()) a.replaceFirstChar { it.titlecase() } else a
        }.filter { it != word }.distinctBy { it.lowercase() }
    }

    /**
     * izbor u prozorcicu (tap na rec): nova rec dobija svoj zapis, da sledeci tap na nju opet nudi izbor -
     * prvo reci blizu nje po tasterima (korisnik bira slicnu rec da bi dosao do prave), pa prethodna
     * rec i ranije swipe alternative
     */
    @JvmStatic
    fun chainPick(shown: String, picked: String) {
        if (picked.isBlank()) return
        val near = try { DictCandidates.nearWords(picked) } catch (_: Exception) { emptyList() }
        synchronized(this) {
            val old = (entries.lastOrNull { it.word == shown }
                ?: entries.lastOrNull { it.word.equals(shown, ignoreCase = true) })?.alts ?: emptyList()
            val alts = (near.take(3) + shown + old)
                .filter { it.isNotBlank() && !it.equals(picked, ignoreCase = true) }
                .distinctBy { it.lowercase() }.take(4)
            if (alts.isEmpty()) return
            entries.addLast(Entry(picked, alts))
            while (entries.size > MAX) entries.removeFirst()
        }
    }

    /** redovi "rec: alt1, alt2" za reci koje se nalaze u tekstu (najnovije prvo), ili null */
    @JvmStatic
    @Synchronized
    fun hintsFor(text: String): String? {
        val words = Regex("[\\p{L}\\d']+").findAll(text).map { it.value }.toSet()
        val seen = HashSet<String>()
        val lines = ArrayList<String>()
        for (e in entries.reversed()) {
            if (e.word !in words || !seen.add(e.word)) continue
            lines.add(e.word + ": " + e.alts.joinToString(", "))
            if (lines.size >= MAX_LINES) break
        }
        return if (lines.isEmpty()) null else lines.reversed().joinToString("\n")
    }
}
