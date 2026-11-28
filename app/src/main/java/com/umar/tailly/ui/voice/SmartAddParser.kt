package com.umar.tailly.ui.voice

import com.umar.tailly.data.money.EntryRules
import com.umar.tailly.data.local.EntryType
import java.time.DayOfWeek
import java.time.LocalDate

/** One thing Tailly understood from a sentence: a money entry or a task. */
sealed interface SmartItem {
    /**
     * A money entry. [categoryHint] is a category NAME ("Transport"), [accountHint] an account word
     * ("cash", "jazzcash", "bank"); SmartAdd turns them into ids.
     */
    data class Money(
        val type: EntryType,
        val amountPaisa: Long,
        val title: String?,
        val categoryHint: String?,
        val accountHint: String?,
    ) : SmartItem

    /** A task. [timeMinutes] = minutes after midnight (10:00 = 600). */
    data class TaskItem(
        val title: String,
        val due: LocalDate?,
        val timeMinutes: Int?,
    ) : SmartItem
}

/**
 * Rule-based reader for the SmartAddBox and voice entry (PLAN.md "Voice entry").
 * No Android code: unit-tested in SmartAddParserTest.
 *
 *   "Rickshaw 300"          → Expense 300, Transport
 *   "lunch 450 cash"        → Expense 450, Food, Cash
 *   "got 25000 from client" → Income 25,000, Freelance
 *   "Call Ali tomorrow"     → Task "Call Ali", tomorrow
 *   "Rickshaw 300 from cash, and remind me to call Ali tomorrow at 10" → both
 *
 * English plus common Roman Urdu words: kal (tomorrow), aaj, parson, baje, mila, udhaar diye/liye, wapas.
 */
object SmartAddParser {

    // Built once, not on every sentence or clause
    private val THOUSANDS_COMMA = Regex("(?<=\\d),(?=\\d{3})")
    private val SEPARATOR = Regex("\\s*(?:[,;]|\\s(?:and|aur|then|phir|&)\\s)\\s*", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")

    /** Every item in the sentence, in order. Empty = couldn't read it. */
    fun parse(text: String, today: LocalDate): List<SmartItem> {
        val cleaned = text
            .replace('’', '\'').replace('“', '"').replace('”', '"')
            .replace(THOUSANDS_COMMA, "") // 25,000 → 25000
            .trim()
            // A command in the middle starts a new item, even with no "and" before it:
            // "rickshaw 300 add a task call Ali" → "rickshaw 300, add a task call Ali"
            .replace(COMMAND_INSIDE, ", ")
        if (cleaned.isEmpty()) return emptyList()

        // Split into clauses on , ; "and" "aur" "then" "phir" "&", keeping the separators so a clause
        // that means nothing alone ("lunch with friends" of "lunch with friends and family 450") is re-joined.
        val separator = SEPARATOR
        val pieces = mutableListOf<String>()
        val seps = mutableListOf<String>()
        var last = 0
        for (m in separator.findAll(cleaned)) {
            pieces += cleaned.substring(last, m.range.first)
            seps += m.value
            last = m.range.last + 1
        }
        pieces += cleaned.substring(last)

        val items = mutableListOf<SmartItem>()
        var pending = ""
        pieces.forEachIndexed { i, piece ->
            val sepBefore = if (i > 0) seps[i - 1] else ""
            val candidate = (if (pending.isEmpty()) piece.trim() else (pending + sepBefore + piece).trim())
                .replace(LEADING_JOINER, "")
            if (candidate.isBlank()) return@forEachIndexed
            val item = parseClause(candidate, today)
            if (item != null) {
                items += item
                pending = ""
            } else {
                pending = candidate
            }
        }
        return items
    }

    private val LEADING_JOINER = Regex("^(?:and|aur|then|phir|&|also|plus)\\s+", RegexOption.IGNORE_CASE)

    // ───────────── One clause ─────────────

    private class Tok(val raw: String) {
        val low: String = raw.lowercase().trim('"', '\'', '!', '?', '(', ')', ':').removeSuffix(".")
        var used = false
    }

    fun parseClause(clause: String, today: LocalDate): SmartItem? {
        val toks = clause.split(SPACES).filter { it.isNotBlank() }.map { Tok(it) }
        if (toks.isEmpty()) return null

        val forcedTask = consumeTaskLead(toks)
        val due = consumeDate(toks, today)
        val time = consumeTime(toks)
        val amount = if (forcedTask) null else consumeAmount(toks)
        val type = consumeType(toks)
        val account = if (forcedTask) null else consumeAccount(toks)
        consumeFillers(toks, keepVerbs = forcedTask || amount == null)

        val title = titleOf(toks)

        if (amount != null) {
            val entryType = type ?: EntryType.EXPENSE
            val hint = categoryFor(toks.map { it.low }, entryType)
            return SmartItem.Money(entryType, amount, title, hint, account)
        }
        if (title == null) return null
        val firstWord = title.substringBefore(' ').lowercase()
        if (forcedTask || due != null || time != null || firstWord in TASK_VERBS) {
            return SmartItem.TaskItem(title, due ?: time?.let { today }, time)
        }
        return null
    }

    // ───────────── Pieces ─────────────

    private fun next(toks: List<Tok>, from: Int): Int {
        var i = from
        while (i < toks.size && toks[i].used) i++
        return i
    }

    /**
     * Words at the start that say "this is a task": "add a task", "new task", "create a reminder",
     * "remind me to", "remind me", "reminder", "yaad dilana", "todo", "task".
     *
     * The opposite command is understood too: "add an expense lunch 450" or "new entry 300 rickshaw".
     * Those words are only removed (they are not part of the name); the amount still decides it is money.
     */
    private fun consumeTaskLead(toks: List<Tok>): Boolean {
        val w = toks.map { it.low.trimEnd(':', ',', '.') }
        fun use(n: Int) { for (i in 0 until n) toks[i].used = true }

        // "add a task", "add task", "new task", "create a reminder", "make a to-do"...
        val verb = w.getOrNull(0) in COMMAND_VERBS
        val afterArticle = if (w.getOrNull(1) in ARTICLES) 2 else 1
        if (verb && w.getOrNull(afterArticle) in TASK_NOUNS) { use(afterArticle + 1); return true }
        // "add an expense", "new entry", "add income": drop the command, it is not a task
        if (verb && w.getOrNull(afterArticle) in MONEY_NOUNS) { use(afterArticle + 1); return false }

        return when {
            w.size >= 3 && w[0] == "remind" && w[1] == "me" && w[2] == "to" -> { use(3); true }
            w.size >= 2 && w[0] == "remind" && w[1] == "me" -> { use(2); true }
            w.isNotEmpty() && w[0] in setOf("remind", "reminder", "todo", "to-do", "task") -> { use(1); true }
            w.size >= 2 && w[0] == "yaad" && w[1] in setOf("dilana", "dila", "dilao") -> { use(2); true }
            w.size >= 2 && w[w.size - 2] == "yaad" && w.last() in setOf("dilana", "dila", "dilao") -> { toks[w.size - 2].used = true; toks.last().used = true; true }
            else -> false
        }
    }

    /** The gap (and any "and"/"then") in front of a command that is not at the start of the sentence. */
    private val COMMAND_INSIDE = Regex(
        "(?<=\\S)\\s+(?:(?:and|aur|then|phir)\\s+)?" +
            "(?=(?:(?:add|new|create|make)\\s+(?:(?:a|an|the)\\s+)?(?:task|todo|to-do|reminder|expense|entry|income|payment)\\b)|(?:remind\\s+me\\b))",
        RegexOption.IGNORE_CASE,
    )

    private val COMMAND_VERBS = setOf("add", "new", "create", "make", "set")
    private val ARTICLES = setOf("a", "an", "the", "one")
    private val TASK_NOUNS = setOf("task", "todo", "to-do", "reminder")
    private val MONEY_NOUNS = setOf("expense", "entry", "income", "payment", "spend", "spending")

    private val WEEKDAYS = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY, "peer" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "mangal" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY, "budh" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "jumeraat" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY, "jumma" to DayOfWeek.FRIDAY, "juma" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY, "hafta" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY, "itwar" to DayOfWeek.SUNDAY, "itwaar" to DayOfWeek.SUNDAY,
    )
    private val DATE_PREPS = setOf("on", "by", "this", "next", "coming", "ko")

    private fun consumeDate(toks: List<Tok>, today: LocalDate): LocalDate? {
        var result: LocalDate? = null
        var i = 0
        while (i < toks.size) {
            val t = toks[i]
            if (t.used) { i++; continue }
            val w = t.low
            val n1 = toks.getOrNull(i + 1)?.low
            val n2 = toks.getOrNull(i + 2)?.low
            var span = 0
            var date: LocalDate? = null
            when {
                w == "day" && n1 == "after" && n2 == "tomorrow" -> { span = 3; date = today.plusDays(2) }
                w in setOf("parson", "parso", "parsoon", "parsun") -> { span = 1; date = today.plusDays(2) }
                w in setOf("tomorrow", "tmrw", "tmr", "tomorow", "kal") -> { span = 1; date = today.plusDays(1) }
                w in setOf("today", "aaj", "aj", "tonight") -> { span = 1; date = today }
                w == "next" && n1 == "week" -> { span = 2; date = today.plusWeeks(1) }
                w == "next" && n1 == "month" -> { span = 2; date = today.plusMonths(1) }
                w == "in" && n1?.toIntOrNull() != null && n2 in setOf("days", "day", "din") -> { span = 3; date = today.plusDays(n1!!.toLong()) }
                w in WEEKDAYS -> {
                    span = 1
                    val target = WEEKDAYS.getValue(w)
                    var d = today.plusDays(1)
                    while (d.dayOfWeek != target) d = d.plusDays(1)
                    date = d
                }
            }
            if (date != null) {
                for (k in i until i + span) toks[k].used = true
                // "on Monday", "next Friday", "by tomorrow"
                val prev = toks.getOrNull(i - 1)
                if (prev != null && !prev.used && prev.low in DATE_PREPS) prev.used = true
                if (result == null) result = date
                i += span
            } else i++
        }
        return result
    }

    private val TIME_RE = Regex("^(\\d{1,2})(?:[:.](\\d{2}))?(am|pm|a\\.m|p\\.m)?$")
    private val MORNING = setOf("subah", "morning", "am", "a.m")
    private val EVENING = setOf("shaam", "sham", "evening", "raat", "night", "pm", "p.m", "afternoon", "dopahar", "dopehar")

    /** "at 10", "at 5:30", "10am", "5 pm", "10 baje", "subah 9 baje". Returns minutes after midnight. */
    private fun consumeTime(toks: List<Tok>): Int? {
        for (i in toks.indices) {
            val t = toks[i]
            if (t.used) continue
            val m = TIME_RE.matchEntire(t.low) ?: continue
            var hour = m.groupValues[1].toInt()
            val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
            var suffix = m.groupValues[3]
            val prev = toks.getOrNull(i - 1)
            val nextTok = toks.getOrNull(i + 1)
            val hasColon = m.groupValues[2].isNotEmpty()
            val nextIsMarker = nextTok != null && !nextTok.used && nextTok.low in setOf("am", "pm", "a.m", "p.m", "baje", "bje", "o'clock", "oclock")
            val prevIsAt = prev != null && !prev.used && prev.low in setOf("at", "@")
            if (suffix.isEmpty() && !nextIsMarker && !prevIsAt) continue
            if (hour > 23 || minute > 59) continue
            if (prevIsAt && !hasColon && suffix.isEmpty() && !nextIsMarker && hour > 12) continue

            t.used = true
            if (prevIsAt) prev!!.used = true
            if (nextIsMarker) {
                nextTok!!.used = true
                if (nextTok.low.startsWith("a") || nextTok.low.startsWith("p")) suffix = nextTok.low
            }
            // "subah 9", "raat 10 baje"
            val around = listOfNotNull(toks.getOrNull(i - 1), toks.getOrNull(i - 2), toks.getOrNull(i + 2))
                .firstOrNull { !it.used && (it.low in MORNING || it.low in EVENING) }
            if (suffix.isEmpty() && around != null) {
                suffix = if (around.low in MORNING) "am" else "pm"
                around.used = true
            }
            hour = when {
                suffix.startsWith("p") -> if (hour < 12) hour + 12 else hour
                suffix.startsWith("a") -> if (hour == 12) 0 else hour
                hour in 1..6 -> hour + 12 // "at 5" means 5 PM
                else -> hour
            }
            return hour * 60 + minute
        }
        return null
    }

    private val AMOUNT_RE = Regex("^(?:rs\\.?|pkr)?(\\d+(?:\\.\\d{1,2})?)(k)?(?:/-)?$")
    private val CURRENCY = setOf("rs", "rs.", "pkr", "rupees", "rupee", "rupay", "rupaye", "rupe", "/-")

    private fun consumeAmount(toks: List<Tok>): Long? {
        for (i in toks.indices) {
            val t = toks[i]
            if (t.used) continue
            val m = AMOUNT_RE.matchEntire(t.low) ?: continue
            var value = m.groupValues[1].toBigDecimal()
            if (m.groupValues[2] == "k") value = value.multiply(1000.toBigDecimal())
            t.used = true
            val nextTok = toks.getOrNull(i + 1)
            if (nextTok != null && !nextTok.used) {
                val mult = when (nextTok.low) {
                    "k", "thousand", "hazar", "hazaar", "hazār", "hajar" -> 1000
                    "lakh", "lac", "lakhs" -> 100000
                    else -> null
                }
                if (mult != null) { value = value.multiply(mult.toBigDecimal()); nextTok.used = true }
            }
            toks.forEach { if (!it.used && it.low in CURRENCY) it.used = true }
            // Anything over the app's limit is not an amount: a phone number, an ID, a mis-heard figure.
            // (Checked as BigDecimal, before turning it into a Long, so a huge number can't wrap around.)
            val paisa = value.multiply(100.toBigDecimal())
            if (paisa > EntryRules.MAX_AMOUNT_PAISA.toBigDecimal()) return null
            val whole = paisa.setScale(0, java.math.RoundingMode.HALF_UP).toLong()
            return if (whole > 0) whole else null
        }
        return null
    }

    /** Income / lent / borrowed / got back / paid back words. null = an expense. */
    private fun consumeType(toks: List<Tok>): EntryType? {
        val w = toks.map { it.low }
        fun has(vararg words: String) = words.all { it in w }
        fun use(vararg words: String) = words.forEach { word -> toks.firstOrNull { it.low == word && !it.used }?.used = true }
        return when {
            has("got", "back") -> { use("got", "back"); EntryType.GOT_BACK }
            has("wapas") && w.any { it in setOf("mile", "mila", "mili", "liye", "liya", "aaye", "aye") } -> {
                use("wapas"); toks.firstOrNull { it.low in setOf("mile", "mila", "mili", "liye", "liya", "aaye", "aye") }?.used = true
                EntryType.GOT_BACK
            }
            has("paid", "back") || has("returned") || has("repaid") -> { use("paid", "back", "returned", "repaid"); EntryType.PAID_BACK }
            has("wapas") && w.any { it in setOf("diye", "diya", "kiye", "kiya", "kardiye") } -> {
                use("wapas"); toks.firstOrNull { it.low in setOf("diye", "diya", "kiye", "kiya", "kardiye") }?.used = true
                EntryType.PAID_BACK
            }
            w.any { it in setOf("lent", "lend", "loaned") } -> { toks.filter { it.low in setOf("lent", "lend", "loaned") }.forEach { it.used = true }; EntryType.LENT }
            (has("udhaar") || has("udhar") || has("qarz")) && w.any { it in setOf("diye", "diya", "di") } -> {
                toks.filter { it.low in setOf("udhaar", "udhar", "qarz", "diye", "diya", "di") }.forEach { it.used = true }; EntryType.LENT
            }
            w.any { it in setOf("borrowed", "borrow") } -> { toks.filter { it.low in setOf("borrowed", "borrow") }.forEach { it.used = true }; EntryType.BORROWED }
            (has("udhaar") || has("udhar") || has("qarz")) && w.any { it in setOf("liye", "liya", "li") } -> {
                toks.filter { it.low in setOf("udhaar", "udhar", "qarz", "liye", "liya", "li") }.forEach { it.used = true }; EntryType.BORROWED
            }
            w.any { it in INCOME_VERBS } -> { toks.filter { it.low in INCOME_VERBS }.forEach { it.used = true }; EntryType.INCOME }
            w.any { it in INCOME_WORDS } -> EntryType.INCOME
            else -> null
        }
    }

    private val INCOME_VERBS = setOf("got", "received", "receive", "recieved", "earned", "earn", "mila", "mile", "mili", "aaye", "aye", "aaya", "aya")
    private val INCOME_WORDS = setOf("salary", "tankhwa", "tankhah", "income", "bonus", "freelance", "invoice", "client")

    private val ACCOUNTS = setOf("cash", "jazzcash", "easypaisa", "bank", "card", "meezan", "hbl", "ubl", "mcb", "sadapay", "nayapay", "wallet", "debit", "credit")
    private val ACCOUNT_PREPS = setOf("from", "via", "by", "with", "in", "se", "using", "through", "thru")

    private fun consumeAccount(toks: List<Tok>): String? {
        for (i in toks.indices) {
            val t = toks[i]
            if (t.used) continue
            var hint: String? = null
            var span = 1
            when {
                t.low in ACCOUNTS -> hint = t.low
                t.low == "jazz" && toks.getOrNull(i + 1)?.low == "cash" -> { hint = "jazzcash"; span = 2 }
                t.low == "easy" && toks.getOrNull(i + 1)?.low in setOf("paisa", "pesa", "paisa.") -> { hint = "easypaisa"; span = 2 }
            }
            if (hint == null) continue
            for (k in i until i + span) toks[k].used = true
            // "card" in "credit card": keep it one hint
            if (hint in setOf("debit", "credit") && toks.getOrNull(i + 1)?.low == "card") { toks[i + 1].used = true; hint = "card" }
            val prev = toks.getOrNull(i - 1)
            if (prev != null && !prev.used && prev.low in ACCOUNT_PREPS) prev.used = true
            return hint
        }
        return null
    }

    /** Words that only glue the sentence together: "spent 300 on lunch" → "lunch". */
    private fun consumeFillers(toks: List<Tok>, keepVerbs: Boolean) {
        val fillers = mutableSetOf("spent", "spend", "kharch", "kharche", "kharcha", "kiye", "kiya", "diye", "diya")
        if (!keepVerbs) fillers += setOf("paid", "pay", "bought", "buy")
        toks.forEach { if (!it.used && it.low in fillers) it.used = true }
        // "ke liye" = "for"
        for (i in 0 until toks.size - 1) {
            if (!toks[i].used && toks[i].low == "ke" && toks[i + 1].low == "liye") { toks[i].used = true; toks[i + 1].used = true }
        }
    }

    private val EDGE_STOPWORDS = setOf(
        "from", "to", "for", "on", "at", "with", "the", "a", "an", "of", "in", "by",
        "se", "ko", "ka", "ki", "ke", "me", "mein", "main", "my", "and", "aur", "please", "pls",
    )

    private val SPOKEN_DIGIT_WORDS = setOf("4", "2")
    private val MISHEARD = mapOf("patrol" to "petrol", "patrols" to "petrol")

    private fun titleOf(toks: List<Tok>): String? {
        val words = toks.filter { !it.used }.map { it.raw.trim(',', ';', '"', '\'', '!', '?').removeSuffix(".") }.toMutableList()
        // Speech often writes "for" and "to" as digits: "3,000 rupees 4 bike petrol". A lone 4 or 2 left at the start
        // (the amount was already taken) is that word, not part of the title.
        if (words.size > 1 && words.first() in SPOKEN_DIGIT_WORDS) words.removeAt(0)
        // Common mishearings in a money sentence
        for (i in words.indices) MISHEARD[words[i].lowercase()]?.let { fix -> words[i] = if (words[i].first().isUpperCase()) fix.replaceFirstChar { it.uppercaseChar() } else fix }
        while (words.isNotEmpty() && words.first().lowercase() in EDGE_STOPWORDS) words.removeAt(0)
        while (words.isNotEmpty() && words.last().lowercase() in EDGE_STOPWORDS) words.removeAt(words.size - 1)
        val text = words.joinToString(" ").trim()
        if (text.isEmpty()) return null
        return text.replaceFirstChar { it.uppercaseChar() }
    }

    /** Verbs that make a short sentence without an amount a task: "Call Ali", "Buy milk". */
    private val TASK_VERBS = setOf(
        "call", "email", "mail", "text", "message", "msg", "meet", "visit", "buy", "pay", "submit", "send", "book",
        "pick", "collect", "finish", "complete", "clean", "review", "fix", "check", "renew", "return", "bring",
        "get", "go", "take", "write", "read", "study", "prepare", "order", "cancel", "schedule", "plan", "remember",
        "recharge", "deposit", "withdraw", "transfer", "ask", "tell", "wish",
    )

    // ───────────── Category guess ─────────────

    private val EXPENSE_CATEGORIES = mapOf(
        "Transport" to setOf(
            "rickshaw", "rikshaw", "riksha", "auto", "uber", "careem", "bykea", "indrive", "indriver", "taxi", "cab", "bus",
            "metro", "train", "fuel", "petrol", "diesel", "fare", "kiraya", "parking", "toll", "travel", "ride", "chingchi", "qingqi",
            // "patrol": how speech recognition often writes "petrol"
            "patrol", "bike", "motorbike", "car", "cng", "mechanic", "tyre", "tire", "puncture",
        ),
        "Food" to setOf(
            "lunch", "dinner", "breakfast", "food", "khana", "chai", "tea", "coffee", "snack", "snacks", "pizza", "burger",
            "biryani", "shawarma", "restaurant", "dhaba", "meal", "juice", "ice", "icecream", "naashta", "nashta", "fries",
        ),
        "Bills" to setOf(
            "bill", "bills", "electricity", "bijli", "gas", "water", "internet", "wifi", "ptcl", "phone", "load", "recharge",
            "package", "rent", "kiraya-ghar", "netflix", "subscription",
        ),
        "Shopping" to setOf(
            "shopping", "groceries", "grocery", "sabzi", "doodh", "milk", "clothes", "kapray", "kapre", "shoes", "jooty",
            "daraz", "mart", "store", "bread", "eggs", "anday", "fruit", "fruits",
        ),
        "Health" to setOf("medicine", "medicines", "dawai", "dawa", "doctor", "pharmacy", "hospital", "clinic", "lab", "test", "gym"),
        "Education" to setOf("books", "book", "fees", "fee", "tuition", "course", "school", "university", "uni", "college", "stationery", "notes"),
        "Family" to setOf("family", "ammi", "abbu", "brother", "sister", "bhai", "behen", "allowance", "eidi", "gift"),
    )
    private val INCOME_CATEGORIES = mapOf(
        "Salary" to setOf("salary", "tankhwa", "tankhah", "pay", "payroll", "bonus"),
        "Freelance" to setOf("client", "freelance", "project", "invoice", "fiverr", "upwork", "design", "logo", "website"),
        "Teaching" to setOf("tuition", "teaching", "students", "student", "class", "academy"),
    )

    /** A category name for these words, or null. Only INCOME and EXPENSE have categories. */
    fun categoryFor(words: List<String>, type: EntryType): String? {
        val map = when (type) {
            EntryType.EXPENSE -> EXPENSE_CATEGORIES
            EntryType.INCOME -> INCOME_CATEGORIES
            else -> return null
        }
        for (w in words) for ((name, keys) in map) if (w in keys) return name
        return null
    }
}
