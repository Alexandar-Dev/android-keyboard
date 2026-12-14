package org.futo.inputmethod.latin.uix.alex

import org.futo.inputmethod.latin.SuggestedWords
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo

// alex: pri kucanju, kad je srednji predlog oblik bez "o" (čita, nudi, stavi), oblik sa "o" (čitao,
// nudio, stavio) ide desno od njega u traci. Srednji i levi predlog ostaju, ispravka se ne menja.
// Kad postoji auto-ispravka traka se ne dira (desno je tada ono sto je otkucano).
// Simulacija na 1.881 izboru iz trake (14.12.2026): izgubljen 1.
object PastForm {
    private const val MIN_FREQ = 80
    private const val VOWELS = "aieu"

    /** "čita" -> "čitao" ako takva rec postoji u recniku, inace null */
    fun withO(word: String, frequency: (String) -> Int): String? {
        if (word.length < 3 || word.last() !in VOWELS || !word.all { it.isLetter() }) return null
        val w = word + "o"
        return w.takeIf { frequency(it.lowercase()) >= MIN_FREQ }
    }

    fun apply(words: SuggestedWords, frequency: (String) -> Int, isOk: (String) -> Boolean): SuggestedWords {
        if (words.mWillAutoCorrect || words.isPrediction) return words
        val all = words.mSuggestedWordInfoList
        // isti redosled kao u traci: [0] sredina, [1] levo, [2] desno (sa emodzijem je [1] desno)
        val shown = all.filter {
            !it.isKindOf(SuggestedWordInfo.KIND_TYPED) && !it.isKindOf(SuggestedWordInfo.KIND_EMOJI_SUGGESTION)
        }
        val base = shown.firstOrNull() ?: return words
        val form = withO(base.mWord, frequency) ?: return words
        if (!isOk(form)) return words

        val slot = if (shown.size < all.count { !it.isKindOf(SuggestedWordInfo.KIND_TYPED) }) 1 else 2
        val have = shown.indexOfFirst { it.mWord == form }
        if (have in 0..slot) return words

        val info = if (have >= 0) shown[have] else SuggestedWordInfo(
            form, "", base.mScore, SuggestedWordInfo.KIND_COMPLETION, base.mSourceDict,
            SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE
        )
        val list = ArrayList(all)
        list.remove(info)
        val next = shown.getOrNull(slot)
        val at = if (next == null) -1 else list.indexOfFirst { it === next }
        if (at >= 0) list.add(at, info) else list.add(info)

        return SuggestedWords(
            list, words.mRawSuggestions, words.mTypedWordInfo, words.mTypedWordValid,
            words.mWillAutoCorrect, words.mIsObsoleteSuggestions, words.mInputStyle, words.mSequenceNumber
        )
    }
}
