package org.futo.inputmethod.latin.uix.alex

// alex: za AI proveru - za reci kojih nema u recniku tastatura sama nadje prave reci koje su blizu
// po tasterima (susedni taster, kvacica, slovo vise/manje, zamenjena slova; do 2 zamene slova).
// AI onda bira medju njima po smislu, umesto da pogadja ("sodas" -> dodaš, "uoipeš" -> upišeš).
object DictCandidates {
    /** da li je rec u recniku (postavlja GeneralIME) */
    @Volatile var isWord: ((String) -> Boolean)? = null
    /** frekvencija reci u recniku, < 0 ako je nema (postavlja GeneralIME) */
    @Volatile var frequency: ((String) -> Int)? = null

    private const val MAX_WORDS = 15
    private const val MAX_CANDS = 5

    private val ROWS = listOf("qwertzuiopš", "asdfghjklčćž", "yxcvbnm")
    private const val LETTERS = "abcčćdđefghijklmnopqrsštuvwxyzž"
    private val DIAC = mapOf(
        's' to "š", 'š' to "s", 'c' to "čć", 'č' to "cć", 'ć' to "cč",
        'z' to "ž", 'ž' to "z", 'd' to "đ", 'đ' to "d"
    )

    // susedi na tastaturi (isti red +-1, red iznad/ispod priblizno ista kolona)
    private val NEIGH: Map<Char, String> = buildMap {
        for ((r, row) in ROWS.withIndex()) for ((i, ch) in row.withIndex()) {
            val sb = StringBuilder()
            row.getOrNull(i - 1)?.let { sb.append(it) }; row.getOrNull(i + 1)?.let { sb.append(it) }
            for (rr in listOf(r - 1, r + 1)) {
                val o = ROWS.getOrNull(rr) ?: continue
                // donji red (yxcvbnm) je pomeren udesno za ~pola tastera
                val base = if (rr > r) i - 1 else i
                for (j in base..base + 1) o.getOrNull(j)?.let { sb.append(it) }
            }
            put(ch, sb.toString())
        }
    }

    private fun subs(c: Char): String = (NEIGH[c] ?: "") + (DIAC[c] ?: "")

    private fun candidates(word: String): List<String> {
        val known = isWord ?: return emptyList()
        val freq = frequency
        val w = word.lowercase()
        if (w.length < 2 || w.length > 18) return emptyList()
        val cost = HashMap<String, Int>()
        fun add(c: String, k: Int) { if (c != w && c.isNotEmpty()) { val o = cost[c]; if (o == null || k < o) cost[c] = k } }
        // 1 izmena: brisanje, zamena slova (susedno/kvacica), umetanje, zamena mesta
        for (i in w.indices) {
            add(w.removeRange(i, i + 1), 1)
            for (s in subs(w[i])) add(w.substring(0, i) + s + w.substring(i + 1), if (DIAC[w[i]]?.contains(s) == true) 0 else 1)
            if (i + 1 < w.length) add(w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2), 1)
        }
        for (i in 0..w.length) for (l in LETTERS) add(w.substring(0, i) + l + w.substring(i), 1)
        // 2 zamene slova (susedno/kvacica)
        for (i in w.indices) for (si in subs(w[i])) for (j in i + 1 until w.length) for (sj in subs(w[j])) {
            val ch = w.toCharArray(); ch[i] = si; ch[j] = sj
            val k = (if (DIAC[w[i]]?.contains(si) == true) 0 else 1) + (if (DIAC[w[j]]?.contains(sj) == true) 0 else 1)
            add(String(ch), k)
        }
        val found = ArrayList<Triple<String, Int, Int>>()
        for ((c, k) in cost) {
            val ok = try { known(c) } catch (_: Exception) { false }
            if (!ok) continue
            val f = try { freq?.invoke(c) ?: 0 } catch (_: Exception) { 0 }
            found.add(Triple(c, k, f))
        }
        val cap = word.first().isUpperCase()
        return found.sortedWith(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third })
            .take(MAX_CANDS)
            .map { if (cap) it.first.replaceFirstChar { ch -> ch.uppercaseChar() } else it.first }
    }

    /** redovi "rec: kand1, kand2" za reci iz teksta kojih nema u recniku, ili null */
    @JvmStatic
    fun hintsFor(text: String): String? {
        val known = isWord ?: return null
        val lines = ArrayList<String>()
        val seen = HashSet<String>()
        for (m in Regex("[\\p{L}]+").findAll(text)) {
            val word = m.value
            if (word.length < 2 || !seen.add(word.lowercase())) continue
            val ok = try { known(word) || known(word.lowercase()) } catch (_: Exception) { true }
            if (ok) continue
            val c = try { candidates(word) } catch (_: Exception) { emptyList() }
            if (c.isNotEmpty()) lines.add(word + ": " + c.joinToString(", "))
            if (lines.size >= MAX_WORDS) break
        }
        return if (lines.isEmpty()) null else lines.joinToString("\n")
    }
}
