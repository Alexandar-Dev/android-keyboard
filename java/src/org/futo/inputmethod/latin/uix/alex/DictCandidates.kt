package org.futo.inputmethod.latin.uix.alex

// alex: za AI proveru - za reci kojih nema u recniku tastatura sama nadje prave reci koje su blizu
// po tasterima (susedni taster, kvacica, slovo vise/manje, zamenjena slova; do 2 zamene slova).
// AI onda bira medju njima po smislu, umesto da pogadja ("sodas" -> dodaš, "uoipeš" -> upišeš).
object DictCandidates {
    /** da li je rec u recniku (postavlja GeneralIME) */
    @Volatile var isWord: ((String) -> Boolean)? = null
    /** frekvencija reci u recniku, < 0 ako je nema (postavlja GeneralIME) */
    @Volatile var frequency: ((String) -> Int)? = null
    /** frekvencija reci u recniku jezika na kojem se sada pise (najvise poverenja), -1 ako je nema */
    @JvmStatic
    @Volatile var frequencyInCurrentLanguage: ((String) -> Int)? = null
    // rec iz jezika na kojem se sada pise ide ispred (engleska recenica -> engleske ispravke prve)
    private const val LANG_BONUS = 40

    private const val MAX_WORDS = 15
    private const val MAX_CANDS = 6
    private const val RARE = 60

    private val ROWS = listOf("qwertzuiopš", "asdfghjklčćž", "yxcvbnm")
    private const val VOWELS = "aeiou"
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

    // tasteri do ~2 mesta dalje (a nisu susedi) - "teno" -> "tamo" (e i a nisu susedni)
    private val FAR: Map<Char, String> = buildMap {
        fun pos(r: Int, i: Int) = Pair(i + r * 0.5, r.toDouble())
        val all = ROWS.flatMapIndexed { r, row -> row.mapIndexed { i, ch -> Triple(ch, r, i) } }
        for ((ch, r, i) in all) {
            val (x, y) = pos(r, i)
            val sb = StringBuilder()
            for ((o, r2, i2) in all) {
                if (o == ch || NEIGH[ch]?.contains(o) == true) continue
                val (x2, y2) = pos(r2, i2)
                if (Math.hypot(x - x2, y - y2) <= 2.3) sb.append(o)
            }
            put(ch, sb.toString())
        }
    }

    private fun subs(c: Char): String = (NEIGH[c] ?: "") + (DIAC[c] ?: "")
    private fun subCost(from: Char, to: Char): Int = when {
        DIAC[from]?.contains(to) == true -> 0
        NEIGH[from]?.contains(to) == true -> 1
        else -> 2
    }

    private fun candidates(word: String, minFreq: Int = -1): List<String> {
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
        // 1 dalji taster (cena 2)
        for (i in w.indices) for (s in FAR[w[i]] ?: "") add(w.substring(0, i) + s + w.substring(i + 1), 2)
        // 2 zamene slova (susedno/kvacica/samoglasnik, a najvise jedna dalja)
        fun two(farFar: Boolean) { for (i in w.indices) for (j in i + 1 until w.length) {
            val si = subs(w[i]) + (FAR[w[i]] ?: "") + (if (w[i] in VOWELS) VOWELS else "")
            val sj = subs(w[j]) + (FAR[w[j]] ?: "") + (if (w[j] in VOWELS) VOWELS else "")
            for (a in si) for (b in sj) {
                if (a == w[i] || b == w[j]) continue
                val ka = subCost(w[i], a); val kb = subCost(w[j], b)
                if ((ka == 2 && kb == 2) != farFar) continue
                val ch = w.toCharArray(); ch[i] = a; ch[j] = b
                add(String(ch), ka + kb)
            }
        } }
        two(false)
        // samoglasnik umesto samoglasnika (pravopis, ne tasteri: premere -> primere), cena 2
        for (i in w.indices) if (w[i] in VOWELS) for (v in VOWELS) if (v != w[i])
            add(w.substring(0, i) + v + w.substring(i + 1), 2)
        // brisanje jednog slova + kvacica (komisija -> komšija), cena 1
        for (i in w.indices) {
            val d = w.removeRange(i, i + 1)
            for (j in d.indices) for (s in DIAC[d[j]] ?: "") add(d.substring(0, j) + s + d.substring(j + 1), 1)
        }
        val found = ArrayList<Triple<String, Int, Int>>()
        val checked = HashSet<String>()
        fun collect() {
            for ((c, k) in cost) {
                if (!checked.add(c)) continue
                val ok = try { known(c) } catch (_: Exception) { false }
                if (!ok) continue
                val f = try { freq?.invoke(c) ?: 0 } catch (_: Exception) { 0 }
                found.add(Triple(c, k, f))
            }
        }
        collect()
        // dva slova po dva tastera dalje (podrugi -> potrudi): skupo, samo kad nema dobre bliske reci
        if (w.length <= 12 && found.none { it.second <= 2 && it.third >= 100 }) { two(true); collect() }
        val cap = word.first().isUpperCase()
        // cesta rec malo dalje moze ispred retke bliske: ocena = frekvencija - 35 po koraku
        return found.filter { it.third > minFreq }
            .map { Triple(it.first, it.second, score(it.first, it.third, it.second)) }
            .sortedByDescending { it.third }
            .take(MAX_CANDS)
            .map { (if (cap) it.first.replaceFirstChar { ch -> ch.uppercaseChar() } else it.first) to it.third }
            .map { lastScores[it.first] = it.second; it.first }
    }

    // ocene poslednje pretrage (rec -> ocena), za mesanje sa swipe alternativama
    private val lastScores = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun score(w: String, f: Int, k: Int): Int {
        val inLang = try { (frequencyInCurrentLanguage?.invoke(w) ?: -1) >= 0 } catch (_: Exception) { false }
        return f - 35 * k + (if (inLang) LANG_BONUS else 0)
    }

    /** spojena rec ("ne" + "moj" -> "nemoj") ako postoji i nije retka, inace null */
    @JvmStatic
    fun merged(a: String, b: String): String? = try {
        val m = a + b.lowercase()
        val ml = m.lowercase()
        val ok = isWord?.invoke(ml) == true && (frequency?.invoke(ml) ?: 0) >= RARE
        if (ok && a.isNotEmpty() && b.isNotEmpty() && a.all { it.isLetter() } && b.all { it.isLetter() }) m else null
    } catch (_: Exception) { null }

    /**
     * tap na svajpovanu rec: swipe alternative i slicne reci iz recnika zajedno, po oceni
     * (swipe alternativa = 1 korak, posle druge 2), da jaka rec iz recnika (čeka, boje) ne ostane na kraju
     */
    @JvmStatic
    fun mixWithSwipe(word: String, swipe: List<String>, nearMax: Int = 4): List<String> = try {
        val near = nearWords(word).take(nearMax)
        val nearScored = near.map { it to (lastScores[it] ?: 0) }.toMutableList()
        // i slicne reci od prve 3 swipe alternative (Neko -> alt. Melo -> Malo), korak vise
        for (alt in swipe.take(3)) {
            if (alt.equals(word, ignoreCase = true)) continue
            for (n in nearWords(alt).take(2)) nearScored.add(n to ((lastScores[n] ?: 0) - 35))
        }
        val sw = swipe.mapIndexed { i, s ->
            val f = try { frequency?.invoke(s.lowercase()) ?: -1 } catch (_: Exception) { -1 }
            s to (if (f < 0) -100 - i else score(s.lowercase(), f, if (i < 2) 1 else 2))
        }
        (sw + nearScored).sortedByDescending { it.second }.map { it.first }.distinctBy { it.lowercase() }
    } catch (_: Exception) { swipe }

    /** reci iz recnika blizu po tasterima za bilo koju rec (tap na rec u AI proveri) */
    @JvmStatic
    fun nearWords(word: String): List<String> = try { candidates(word) } catch (_: Exception) { emptyList() }

    /**
     * tap na rec: ista rec sa drugim kvacicama (č/ć/c, š/s, ž/z, đ/d/dj) koja postoji u recniku i nije
     * retka (f >= RARE) - "Oče" -> "Oće". Najcesce prvo, najvise [max].
     */
    @JvmStatic
    fun diacriticVariants(word: String, max: Int = 2): List<String> = try {
        val known = isWord
        val freq = frequency
        val w = word.lowercase()
        if (known == null || w.length < 2 || w.length > 18) emptyList() else {
            var forms = listOf(w)
            for (i in w.indices) {
                val alt = DIAC[w[i]] ?: continue
                forms = forms.flatMap { f -> listOf(f) + alt.map { a -> f.substring(0, i) + a + f.substring(i + 1) } }
                if (forms.size > 64) break
            }
            // dj <-> đ
            val extra = ArrayList<String>()
            for (f in forms) {
                if (f.contains("dj")) extra.add(f.replace("dj", "đ"))
                if (f.contains("đ")) extra.add(f.replace("đ", "dj"))
            }
            val cap = word.first().isUpperCase()
            (forms + extra).asSequence().distinct().filter { it != w }
                .filter { try { known(it) } catch (_: Exception) { false } }
                .map { it to (try { freq?.invoke(it) ?: 0 } catch (_: Exception) { 0 }) }
                .filter { it.second >= RARE }
                .sortedByDescending { it.second }
                .take(max)
                .map { if (cap) it.first.replaceFirstChar { ch -> ch.uppercaseChar() } else it.first }
                .toList()
        }
    } catch (_: Exception) { emptyList() }

    // cesti nastavci (padezi, lica, vremena) za druge oblike iste reci
    private val ENDINGS = listOf(
        "a", "e", "i", "o", "u", "om", "em", "ama", "ima", "ih", "im", "og", "oj", "emu", "omu",
        "m", "š", "mo", "te", "ju", "eš", "emo", "ete", "imo", "ite", "ti", "la", "li", "lo", "le",
        "ao", "eo", "io", "uo", "ću", "ćeš", "će", "ćemo", "ćete"
    )

    /**
     * tap na rec: drugi oblici iste reci (isti pocetak, drugi nastavak) koji postoje u recniku i nisu
     * retki - "biću" -> "biće", "bićeš". Najcesci prvo, najvise [max].
     * Da ne nudi besmislice (tako -> takao, kako -> kakao): oblik mora biti skoro cest kao tapnuta rec
     * (f >= f(rec) - 60); kratke reci (<= 4 slova) menjaju samo poslednje slovo. Provereno na recniku v81.
     */
    @JvmStatic
    fun otherForms(word: String, max: Int = 3): List<String> = try {
        val known = isWord
        val freq = frequency
        val w = word.lowercase()
        // samo za reci koje postoje (teno nije rec -> tena/tene/tenu nemaju smisla)
        if (known == null || w.length < 3 || w.length > 18 || !(try { known(w) } catch (_: Exception) { false })) emptyList() else {
            val fw = try { freq?.invoke(w) ?: 0 } catch (_: Exception) { 0 }
            val minF = maxOf(RARE, fw - 60)
            val cands = LinkedHashSet<String>()
            for (cut in 1..(if (w.length <= 4) 1 else 2)) {
                val stem = w.dropLast(cut)
                if (stem.length < 3) break
                for (e in ENDINGS) cands.add(stem + e)
            }
            cands.remove(w)
            val cap = word.first().isUpperCase()
            cands.asSequence()
                .filter { try { known(it) } catch (_: Exception) { false } }
                .map { it to (try { freq?.invoke(it) ?: 0 } catch (_: Exception) { 0 }) }
                .filter { it.second >= minF }
                .sortedByDescending { it.second }
                .take(max)
                .map { if (cap) it.first.replaceFirstChar { ch -> ch.uppercaseChar() } else it.first }
                .toList()
        }
    } catch (_: Exception) { emptyList() }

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
            // retka rec iz recnika (npr. "teno", f=47) je cesto promasaj -> kandidati samo mnogo cesce reci
            val f = if (ok) (try { frequency?.invoke(word.lowercase()) ?: 255 } catch (_: Exception) { 255 }) else -1
            if (ok && (f < 0 || f >= RARE || word.first().isUpperCase())) continue
            val c = try { candidates(word, if (ok) f + 60 else -1) } catch (_: Exception) { emptyList() }
            if (c.isNotEmpty()) lines.add(word + ": " + c.joinToString(", "))
            if (lines.size >= MAX_WORDS) break
        }
        return if (lines.isEmpty()) null else lines.joinToString("\n")
    }
}
