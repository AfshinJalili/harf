package com.afshinjalili.harf.text

import com.afshinjalili.harf.wordlist.LocalWordListReplacer
import com.afshinjalili.harf.wordlist.WordListEntry

/** User preference for digits in recognized text. */
enum class DigitStyle {
    /** Leave digits as the engine produced them. */
    Auto,

    /** Convert digits to Persian (۰-۹), keeping Latin code identifiers intact. */
    Persian,

    /** Convert digits to Latin (0-9). */
    Latin,
}

/** Local post-processing options matching Harf desktop (`harf-core/src/tidy.rs`). */
data class TidyOptions(
    val halfSpaces: Boolean = true,
    val dropFillers: Boolean = true,
    val spokenPunctuation: Boolean = true,
    val digits: DigitStyle = DigitStyle.Auto,
)

/**
 * Deterministic, fast post-processing ported from Harf desktop (`tidy.rs` + `persian.rs`):
 * Arabic-to-Persian letter normalization, filler removal, spoken punctuation commands, Persian
 * half-spaces (ZWNJ), hamza spelling fixes, script-aware punctuation, Word list exact-match
 * replacement, and digit normalization.
 */
object HarfTidy {
    private const val ZWNJ = '\u200C'

    fun tidy(
        text: String,
        options: TidyOptions = TidyOptions(),
        wordList: List<WordListEntry> = emptyList(),
        cleanedByOnline: Boolean = false,
    ): String {
        if (text.isBlank()) return text.trim()
        var out = normalizePersianLetters(text)
        if (!cleanedByOnline) {
            if (options.dropFillers) {
                out = dropFillers(out)
            }
            if (options.spokenPunctuation) {
                out = applySpokenPunctuation(out)
            }
            out = fixPersianHamza(out)
            if (options.halfSpaces) {
                out = applyHalfSpaces(out)
            }
            out = normalizePunctuation(out)
            out = LocalWordListReplacer.apply(out, wordList)
        }
        return normalizeDigits(out, options.digits).trim()
    }

    /** Arabic ي/ك -> Persian ی/ک only when the text contains Persian letters; pure Arabic stays untouched. */
    internal fun normalizePersianLetters(text: String): String {
        if (text.none { it in PERSIAN_TELLTALE }) return text
        return text.replace('ي', 'ی').replace('ك', 'ک')
    }

    internal fun dropFillers(text: String): String = mapLines(text) { line ->
        val out = ArrayList<String>()
        var capitalizeNext = false
        for (token in line.split(' ')) {
            if (token.isEmpty()) continue
            val word = bare(token)
            if (word.isNotEmpty() && word.lowercase() in FILLERS) {
                val endsSentence = token.lastOrNull() in SENTENCE_END_MARKS
                if (endsSentence && out.isNotEmpty() && out.last().lastOrNull() !in SENTENCE_END_MARKS) {
                    val mark = token.last()
                    out[out.lastIndex] = out.last().trimEnd(',', '،') + mark
                }
                val startsUpper = word.first().isUpperCase()
                if (startsUpper && (out.isEmpty() || out.last().lastOrNull() in ENGLISH_SENTENCE_END)) {
                    capitalizeNext = true
                }
                continue
            }
            out.add(if (capitalizeNext) capitalize(token).also { capitalizeNext = false } else token)
        }
        out.joinToString(" ")
    }

    internal fun applySpokenPunctuation(text: String): String = mapLines(text) { line ->
        val tokens = line.split(' ')
        val out = StringBuilder(line.length)
        var i = 0
        var capitalizeNext = false
        while (i < tokens.size) {
            val hit = SPOKEN_MARKS.firstOrNull { (phraseWords, _) ->
                if (i + phraseWords.size > tokens.size) return@firstOrNull false
                val matches = phraseWords.indices.all { k ->
                    bare(tokens[i + k]).lowercase() == phraseWords[k]
                }
                if (!matches) return@firstOrNull false
                // Guard phrases like "a new line of products".
                val prevBare = if (i > 0) bare(tokens[i - 1]).lowercase() else ""
                prevBare !in DETERMINERS_BEFORE_PHRASE
            }
            if (hit != null) {
                val (phraseWords, mark) = hit
                while (out.isNotEmpty() && (
                        out.last() == ' ' || out.last() == ',' || out.last() == '،' ||
                            (mark.first() in SENTENCE_END_MARKS && out.last() == '.')
                    )
                ) {
                    out.deleteCharAt(out.length - 1)
                }
                out.append(mark)
                i += phraseWords.size
                capitalizeNext = mark.any { it == '\n' || it == '?' || it == '!' || it == '.' }
                continue
            }
            val token = tokens[i]
            if (token.isNotEmpty()) {
                if (out.isNotEmpty() && out.last() != '\n') out.append(' ')
                out.append(if (capitalizeNext) capitalize(token).also { capitalizeNext = false } else token)
            }
            i++
        }
        out.toString()
    }

    internal fun fixPersianHamza(text: String): String = mapLines(text) { line ->
        line.split(' ').joinToString(" ") { token ->
            val word = bare(token)
            val zwnjIdx = word.indexOf(ZWNJ)
            val stem = if (zwnjIdx >= 0) word.substring(0, zwnjIdx) else word
            val rest = if (zwnjIdx >= 0) word.substring(zwnjIdx) else ""
            val fixed = HAMZA_MAP[stem]
            if (fixed != null) token.replaceFirst(word, fixed + rest) else token
        }
    }

    internal fun applyHalfSpaces(text: String): String {
        if (text.none(::isPersianLetter)) return text
        return mapLines(text) { line ->
            val out = StringBuilder(line.length)
            for (raw in line.split(' ')) {
                if (raw.isEmpty()) continue
                val token = splitJoinedToken(raw)
                val lastSpace = out.lastIndexOf(' ')
                val last = if (lastSpace >= 0) out.substring(lastSpace + 1) else out.toString()
                val word = bare(token)
                val startsClean = token.firstOrNull()?.let(::isPersianLetter) == true
                val joinPrefix = (last == "می" || last == "نمی") && startsClean && word.length > 1
                val joinSuffix = word in SUFFIXES &&
                    startsClean &&
                    last.lastOrNull()?.let(::isPersianLetter) == true &&
                    last.length > 1 &&
                    !last.endsWith(ZWNJ) &&
                    bare(last) !in NOT_BEFORE_SUFFIX
                if (joinPrefix || joinSuffix) {
                    out.append(ZWNJ)
                } else if (out.isNotEmpty()) {
                    out.append(' ')
                }
                out.append(token)
            }
            out.toString()
        }
    }

    private fun splitJoinedToken(token: String): String {
        val word = bare(token)
        if (ZWNJ in word || word.firstOrNull()?.let(::isPersianLetter) != true) return token
        TWO_WORD_FIXES[word]?.let { replacement ->
            return token.replaceFirst(word, replacement)
        }
        for (prefix in MI_PREFIXES) {
            if (word.startsWith(prefix) && word !in MI_EXCEPTIONS) {
                val rest = word.removePrefix(prefix)
                if (isKnownVerbRest(rest)) {
                    return token.replaceFirst(word, "$prefix$ZWNJ$rest")
                }
            }
        }
        for (suffix in HA_SUFFIXES) {
            if (word.endsWith(suffix)) {
                val stem = word.removeSuffix(suffix)
                if (stem.length >= 3 && stem !in WHOLE_WORDS && stem.lastOrNull() !in NON_JOINING_ENDINGS) {
                    return token.replaceFirst(word, "$stem$ZWNJ$suffix")
                }
            }
        }
        return token
    }

    private fun isKnownVerbRest(rest: String): Boolean = VERB_STEMS.any { stem ->
        if (!rest.startsWith(stem)) return@any false
        val ending = rest.removePrefix(stem)
        ending in VERB_PERSONS && rest.length >= if (ending.isEmpty()) 3 else 2
    }

    internal fun normalizePunctuation(text: String): String {
        val out = StringBuilder(text.length)
        for (i in text.indices) {
            val c = text[i]
            if (c in PUNCTUATION_MARKS) {
                val next = text.getOrNull(i + 1)
                val ends = next == null || next.isWhitespace() || next == '!' || next == '?' || next == '؟'
                if (ends) {
                    while (out.isNotEmpty() && out.last() == ' ') {
                        out.deleteCharAt(out.length - 1)
                    }
                }
                val prevAlnum = out.lastOrNull { it.isLetterOrDigit() }
                val mapped = when {
                    c == ',' && ends && prevAlnum != null && isPersianLetter(prevAlnum) -> '،'
                    c == ';' && ends && prevAlnum != null && isPersianLetter(prevAlnum) -> '؛'
                    c == '?' && ends && prevAlnum != null && isPersianLetter(prevAlnum) -> '؟'
                    else -> c
                }
                out.append(mapped)
            } else if (!(c == ' ' && (out.endsWith(' ') || out.endsWith('\n')))) {
                out.append(c)
            }
        }
        return out.toString()
    }

    internal fun normalizeDigits(text: String, style: DigitStyle): String = when (style) {
        DigitStyle.Auto -> text
        DigitStyle.Latin -> buildString(text.length) {
            for (c in text) {
                append(
                    when (c) {
                        in '۰'..'۹' -> ('0'.code + (c.code - '۰'.code)).toChar()
                        in '٠'..'٩' -> ('0'.code + (c.code - '٠'.code)).toChar()
                        '٫' -> '.'
                        '٬' -> ','
                        '٪' -> '%'
                        else -> c
                    },
                )
            }
        }
        DigitStyle.Persian -> {
            val out = StringBuilder(text.length)
            var start = 0
            while (start < text.length) {
                var end = start
                while (end < text.length && text[end] != ' ' && text[end] != '\n') end++
                val token = text.substring(start, end)
                val hasLatin = token.any { it in 'a'..'z' || it in 'A'..'Z' }
                if (hasLatin) {
                    out.append(token)
                } else {
                    for (c in token) {
                        out.append(if (c in '0'..'9') ('۰'.code + (c.code - '0'.code)).toChar() else c)
                    }
                }
                if (end < text.length) {
                    out.append(text[end])
                    start = end + 1
                } else {
                    break
                }
            }
            out.toString()
        }
    }

    private fun isPersianLetter(c: Char): Boolean =
        (c in '\u0600'..'\u06FF' || c == ZWNJ) &&
            c !in "،؛؟٪۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩"

    private fun bare(token: String): String = token.trim { c ->
        !c.isLetterOrDigit() && c != ZWNJ && c !in '\u064B'..'\u0652'
    }

    private fun capitalize(s: String): String =
        if (s.isEmpty()) s else s.first().uppercase() + s.substring(1)

    private fun mapLines(text: String, transform: (String) -> String): String =
        text.split('\n').joinToString("\n", transform = transform)

    private val PERSIAN_TELLTALE = setOf('پ', 'چ', 'ژ', 'گ', 'ی', 'ک')
    private val SENTENCE_END_MARKS = setOf('.', '?', '!', '؟')
    private val ENGLISH_SENTENCE_END = setOf('.', '?', '!')
    private val PUNCTUATION_MARKS = setOf(',', ';', '?', '!', '.', '،', '؛', '؟')

    private val FILLERS = setOf(
        "um", "uh", "umm", "uhh", "uhm", "erm", "hmm", "mhm",
        "اوم", "اومم", "اِ", "اِم", "اممم", "امم", "ممم",
    )

    private val DETERMINERS_BEFORE_PHRASE = setOf(
        "a", "an", "the", "this", "that", "each", "every",
        "یه", "یک", "این", "اون", "هر",
    )

    private val SPOKEN_MARKS: List<Pair<List<String>, String>> = listOf(
        listOf("new", "paragraph") to "\n\n",
        listOf("new", "line") to "\n",
        listOf("newline") to "\n",
        listOf("question", "mark") to "?",
        listOf("exclamation", "mark") to "!",
        listOf("exclamation", "point") to "!",
        listOf("full", "stop") to ".",
        listOf("پاراگراف", "جدید") to "\n\n",
        listOf("نقطه", "سر", "خط") to ".\n",
        listOf("خط", "جدید") to "\n",
        listOf("علامت", "سوال") to "؟",
        listOf("علامت", "سؤال") to "؟",
        listOf("علامت", "تعجب") to "!",
        listOf("نقطه", "ویرگول") to "؛",
        listOf("ویرگول") to "،",
    )

    private val HAMZA_MAP = mapOf(
        "رییس" to "رئیس",
        "ارایه" to "ارائه",
        "مسایل" to "مسائل",
        "جزییات" to "جزئیات",
        "جزیی" to "جزئی",
        "علایم" to "علائم",
        "قایل" to "قائل",
        "مسوول" to "مسئول",
        "مسوولیت" to "مسئولیت",
        "مسوولان" to "مسئولان",
        "مسوولین" to "مسئولین",
        "مطمین" to "مطمئن",
        "اسراییل" to "اسرائیل",
        "اسراییلی" to "اسرائیلی",
        "سویدی" to "سوئدی",
        "سوییس" to "سوئیس",
        "سوییسی" to "سوئیسی",
        "پروتیین" to "پروتئین",
        "تیاتر" to "تئاتر",
        "ژوییه" to "ژوئیه",
        "ژوین" to "ژوئن",
        "کاکایو" to "کاکائو",
        "ناپلیون" to "ناپلئون",
        "هیات" to "هیئت",
        "امریکا" to "آمریکا",
        "امریکایی" to "آمریکایی",
    )

    private val SUFFIXES = setOf(
        "ها", "های", "هایی", "هام", "هات", "هاش", "هاشون", "هامون", "هاتون",
        "هایم", "هایت", "هایش", "هایمان", "هایتان", "هایشان",
        "تر", "ترین", "تری", "ترها",
    )

    private val HA_SUFFIXES = SUFFIXES.filter { it.startsWith("ها") }.sortedByDescending { it.length }

    private val NOT_BEFORE_SUFFIX = setOf(
        "یا", "از", "به", "در", "با", "تا", "که", "را", "نه", "هم",
        "بر", "بی", "اگر", "اما", "ولی", "چون", "پس", "نیز",
    )

    private val WHOLE_WORDS = setOf(
        "آن", "این", "تن", "انت", "منت", "اشت", "مبت", "من", "ملت", "مشت", "الت", "ابت",
    )

    private val NON_JOINING_ENDINGS = setOf('ا', 'آ', 'د', 'ذ', 'ر', 'ز', 'ژ', 'و')

    private val MI_PREFIXES = listOf("نمی", "می")
    private val MI_EXCEPTIONS = setOf("میان", "میدان", "میدانی", "میران")

    private val TWO_WORD_FIXES = mapOf(
        "هیچکدام" to "هیچ${ZWNJ}کدام",
        "هیچکس" to "هیچ${ZWNJ}کس",
        "هیچگاه" to "هیچ${ZWNJ}گاه",
        "هیچوقت" to "هیچ${ZWNJ}وقت",
        "هیچیک" to "هیچ${ZWNJ}یک",
        "هیچگونه" to "هیچ${ZWNJ}گونه",
        "آنطور" to "آن${ZWNJ}طور",
        "اینطور" to "این${ZWNJ}طور",
        "همانطور" to "همان${ZWNJ}طور",
        "همینطور" to "همین${ZWNJ}طور",
        "آنگونه" to "آن${ZWNJ}گونه",
        "اینگونه" to "این${ZWNJ}گونه",
        "بخصوص" to "به${ZWNJ}خصوص",
        "بویژه" to "به${ZWNJ}ویژه",
        "بطور" to "به${ZWNJ}طور",
        "بصورت" to "به${ZWNJ}صورت",
        "بعنوان" to "به${ZWNJ}عنوان",
        "بدلیل" to "به${ZWNJ}دلیل",
        "بعلت" to "به${ZWNJ}علت",
        "بوسیله" to "به${ZWNJ}وسیله",
        "بخاطر" to "به${ZWNJ}خاطر",
        "بنظر" to "به${ZWNJ}نظر",
        "بدنبال" to "به${ZWNJ}دنبال",
        "بدست" to "به${ZWNJ}دست",
        "بعلاوه" to "به${ZWNJ}علاوه",
        "باقیمانده" to "باقی${ZWNJ}مانده",
        "وبسایت" to "وب${ZWNJ}سایت",
        "وبسایتها" to "وب${ZWNJ}سایت${ZWNJ}ها",
        "توافقنامه" to "توافق${ZWNJ}نامه",
        "موافقتنامه" to "موافقت${ZWNJ}نامه",
        "مهمترین" to "مهم${ZWNJ}ترین",
        "علاقمند" to "علاقه${ZWNJ}مند",
        "علاقمندان" to "علاقه${ZWNJ}مندان",
        "درحالیکه" to "در حالی که",
        "درصورتیکه" to "در صورتی که",
        "هنگامیکه" to "هنگامی که",
        "زمانیکه" to "زمانی که",
        "وقتیکه" to "وقتی که",
        "بطوریکه" to "به${ZWNJ}طوری که",
    )

    private val VERB_STEMS = listOf(
        "کن", "کرد", "شو", "شد", "گیر", "گرفت", "ده", "داد", "رو", "رفت",
        "آی", "آمد", "آور", "آورد", "بر", "برد", "گرد", "گشت", "گوی", "گفت",
        "خواه", "خواست", "خوا", "توان", "توانست", "تون", "تونست", "دان", "دانست",
        "دون", "دونست", "دار", "داشت", "گذار", "گذاشت", "گذر", "گذشت", "بین", "دید",
        "شنو", "شنید", "نویس", "نوشت", "خوان", "خواند", "خون", "خوند", "خور", "خورد",
        "زن", "زد", "کش", "کشید", "رس", "رسید", "رسان", "رساند", "ساز", "ساخت",
        "یاب", "یافت", "مان", "ماند", "مون", "موند", "باش", "بود", "پرداز", "پرداخت",
        "پذیر", "پذیرفت", "فهم", "فهمید", "ترس", "ترسید", "پرس", "پرسید", "فروش", "فروخت",
        "خر", "خرید", "خواب", "خوابید", "نشین", "نشست", "ایست", "ایستاد", "افت", "افتاد",
        "انداز", "انداخت", "شناس", "شناخت", "آموز", "آموخت", "پوش", "پوشید", "پیوند", "پیوست",
        "گریز", "گریخت", "سوز", "سوخت", "دوز", "دوخت", "ریز", "ریخت", "بند", "بست",
        "شکن", "شکست", "فرست", "فرستاد", "کوش", "کوشید", "جنگ", "جنگید", "چرخ", "چرخید",
        "لرز", "لرزید", "پر", "پرید", "گنج", "گنجید", "طلب", "طلبید", "نام", "نامید",
        "بخش", "بخشید", "کار", "کاشت", "گ", "ش", "ر", "د",
    )

    private val VERB_PERSONS = setOf(
        "", "م", "ی", "د", "یم", "ید", "ند", "ه", "ن", "ین", "اد", "ان", "ام", "ایم", "اید", "اند",
    )
}
