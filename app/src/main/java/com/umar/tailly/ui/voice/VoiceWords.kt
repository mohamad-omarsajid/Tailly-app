package com.umar.tailly.ui.voice

/**
 * Tailly's own fixer for what speech recognition gets wrong, on the phone, no internet.
 *
 * Speech engines know English words far better than Pakistani names, so they swap a name for the English word
 * that sounds closest: "Meezan" → "amazon", "JazzCash" → "jazz cash", "Faysal" → "facial". Those pairs differ in
 * vowels but share their consonant sounds (m‑z‑n, j‑z‑k‑s, f‑s‑l). So every word or run of up to 3 words is
 * reduced to its consonant "sound skeleton" and, when that matches one of YOUR words (accounts, categories,
 * people, known banks and wallets), it is replaced by your word. Only towards your words, never anything else,
 * and only skeletons of 3+ sounds (short ones match too much).
 *
 * [pick] then chooses, among the recognizer's alternatives, the one that says most in your words and that
 * Tailly can read as an entry or task.
 */
object VoiceWords {

    // Built once: skeleton() runs for every heard word
    private val SOFT_C = Regex("c(?=[eiy])")
    private val SPACES = Regex("\\s+")

    /** A word list ready for matching: sound skeleton → how to write it. */
    class Vocabulary internal constructor(internal val byKey: Map<String, String>)

    /** Filler words dropped from names before matching their important part ("Meezan Bank" → "Meezan"). */
    private val FILLER = setOf("bank", "of", "the", "pakistan", "limited", "ltd", "uk", "and")

    fun vocabulary(words: Collection<String>): Vocabulary {
        val map = LinkedHashMap<String, String>()
        fun add(phrase: String, write: String) {
            val k = skeleton(phrase)
            if (k.length >= 3 && k !in map) map[k] = write
        }
        for (raw in words) {
            val w = raw.trim()
            if (w.isEmpty()) continue
            add(w, w) // the whole name, spaces ignored: "jazz cash" → JazzCash
            // and its important words on their own: "amazon" → Meezan (of "Meezan Bank")
            val parts = w.split(' ').filter { it.length >= 3 && it.lowercase() !in FILLER }
            if (parts.size > 1) parts.forEach { add(it, it) }
            else if (parts.size == 1 && parts[0] != w) add(parts[0], parts[0])
        }
        return Vocabulary(map)
    }

    /**
     * The consonant sounds of [text]: lower case, letters only; soft c (ce, ci, cy) and z → s, other c/k/q → k,
     * ph → f, x → ks, w → v; then vowels,
     * y and h dropped, doubled letters merged. "Meezan", "amazon" and "mason" → "msn"; "JazzCash" and "jazz cash" → "jsks".
     */
    fun skeleton(text: String): String {
        var s = text.lowercase().filter { it in 'a'..'z' }
        // "cache" is said exactly like "cash", and the recognizer likes to write it: "jazz cache" → JazzCash
        s = s.replace("cache", "cash")
        s = s.replace("ph", "f").replace("ck", "k").replace(SOFT_C, "s").replace('q', 'k').replace('c', 'k')
            .replace('z', 's')
            .replace("x", "ks").replace('w', 'v')
        val out = StringBuilder()
        for (ch in s) {
            if (ch in "aeiouyh") continue
            if (out.isNotEmpty() && out.last() == ch) continue
            out.append(ch)
        }
        return out.toString()
    }

    /** Same sentence with misheard words replaced by your words ("amazon 500" → "Meezan 500"). */
    fun fix(text: String, vocab: Vocabulary): String = fixCounting(text, vocab).first

    /** The fixed sentence and how many of its words are now your words. */
    fun fixCounting(text: String, vocab: Vocabulary): Pair<String, Int> {
        val words = text.trim().split(SPACES).filter { it.isNotEmpty() }
        if (words.isEmpty() || vocab.byKey.isEmpty()) return text to 0
        val out = mutableListOf<String>()
        var hits = 0
        var i = 0
        while (i < words.size) {
            var matched = false
            // Longest first: "easy paisa" before "easy"
            for (n in minOf(3, words.size - i) downTo 1) {
                val window = words.subList(i, i + n)
                // Numbers and amounts are never names
                if (window.any { w -> w.any { it.isDigit() } }) continue
                val key = skeleton(window.joinToString(""))
                val word = vocab.byKey[key] ?: continue
                if (key.length < 3) continue
                // Keep the punctuation that followed the last word ("amazon," → "Meezan,")
                val tail = window.last().takeLastWhile { !it.isLetterOrDigit() }
                out += word + tail
                hits++
                i += n
                matched = true
                break
            }
            if (!matched) { out += words[i]; i++ }
        }
        return out.joinToString(" ") to hits
    }

    /**
     * The best of the recognizer's guesses (most likely first): each one fixed, then the one Tailly can read
     * that uses most of your words; if none can be read, the first fixed guess.
     */
    fun pick(options: List<String>, vocab: Vocabulary, readable: (String) -> Boolean): String? {
        if (options.isEmpty()) return null
        val fixed = options.map { fixCounting(it, vocab) }
        val readableOnes = fixed.withIndex().filter { readable(it.value.first) }
        val best = readableOnes.maxWithOrNull(compareBy<IndexedValue<Pair<String, Int>>> { it.value.second }.thenBy { -it.index })
        return (best ?: fixed.withIndex().first()).value.first
    }
}
