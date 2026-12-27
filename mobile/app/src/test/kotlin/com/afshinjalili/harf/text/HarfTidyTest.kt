package com.afshinjalili.harf.text

import com.afshinjalili.harf.wordlist.WordListEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class HarfTidyTest {
    private fun tidy(s: String, options: TidyOptions = TidyOptions(), words: List<WordListEntry> = emptyList()) =
        HarfTidy.tidy(s, options, words, cleanedByOnline = false)

    @Test
    fun `inserts Persian half-spaces without mangling exceptions`() {
        assertEquals("می‌خوام کتاب‌ها رو بخونم", tidy("می خوام کتاب ها رو بخونم"))
        assertEquals("نمی‌دونم کدوم بزرگ تره یا بزرگ‌تر.", tidy("نمی دونم کدوم بزرگ تره یا بزرگ تر."))
        assertEquals("کاری می‌تواند خشک یا تر باشد.", tidy("کاری می‌تواند خشک یا تر باشد."))
        assertEquals("تست‌ها، ها", tidy("تست ها، ها"))
        assertEquals("فایل config ها", tidy("فایل config ها"))
        assertEquals("می‌گردد و نمی‌شود، می‌شه می‌رم می‌گه.", tidy("میگردد و نمیشود، میشه میرم میگه."))
        assertEquals("ساختمان‌های بلند، تعرفه‌ها", tidy("ساختمانهای بلند، تعرفهها"))
        assertEquals("هیچ‌کدام، در حالی که به‌خصوص", tidy("هیچکدام، درحالیکه بخصوص"))
        assertEquals("کشورهای همسایه", tidy("کشورهای همسایه"))
        for (unchanged in listOf(
            "میان میدان میز میوه میلیون میل میراث میهن میانگین میزان میخ",
            "آنها اینها تنها تنهایی انتهای منتها اشتها نهایی بهای",
        )) {
            assertEquals(unchanged, tidy(unchanged))
        }
    }

    @Test
    fun `fixes common Persian hamza spellings`() {
        assertEquals(
            "رئیس، مسائل و جزئیات را ارائه داد.",
            tidy("رییس، مسایل و جزییات را ارایه داد."),
        )
        assertEquals("رئیس‌جمهور", tidy("رییس‌جمهور"))
        assertEquals("وسایل", tidy("وسایل"))
    }

    @Test
    fun `removes hesitation fillers and preserves capitalization and end marks`() {
        assertEquals("I think we should go.", tidy("Um, I think uh, we should go."))
        assertEquals("Hello", tidy("Uh, hello"))
        assertEquals("hello.", tidy("hello um."))
        assertEquals("the album is done", tidy("the album is done"))
        assertEquals("من می‌رم", tidy("اوم من می رم"))
    }

    @Test
    fun `applies spoken punctuation in English and Persian without breaking ordinary phrases`() {
        assertEquals("first item\nSecond item", tidy("first item new line second item"))
        assertEquals("are you there? Yes", tidy("are you there question mark yes"))
        assertEquals("سلام\nخوبی؟", tidy("سلام خط جدید خوبی علامت سوال"))
        assertEquals("we launched a new line of shoes", tidy("we launched a new line of shoes"))
        assertEquals("line one\nline two?", tidy("line one\nline two question mark"))
        assertEquals("line one\n\nSecond line", tidy("line one\nnew line second line"))
    }

    @Test
    fun `normalizes script-matching punctuation and Arabic yeh kaf only in Persian text`() {
        assertEquals("سلام، خوبی؟", tidy("سلام, خوبی?"))
        assertEquals("Hello, world!", tidy("Hello , world !"))
        assertEquals("open .env and ../main.rs", tidy("open .env and ../main.rs"))
        assertEquals("کتاب من ی", tidy("كتاب من ی"))
        assertEquals("كتابي", tidy("كتابي"))
    }

    @Test
    fun `converts digits according to preference while keeping Latin identifiers intact`() {
        assertEquals(
            "ساعت 12:30 و 50%",
            HarfTidy.normalizeDigits("ساعت ۱۲:۳۰ و ۵۰٪", DigitStyle.Latin),
        )
        assertEquals(
            "ساعت ۱۲ نسخه v2 و h264",
            HarfTidy.normalizeDigits("ساعت 12 نسخه v2 و h264", DigitStyle.Persian),
        )
        assertEquals("12", HarfTidy.normalizeDigits("12", DigitStyle.Auto))
    }

    @Test
    fun `online cleaned output only applies letter normalization and digits`() {
        val opts = TidyOptions(digits = DigitStyle.Latin)
        assertEquals("Um 12 new line", HarfTidy.tidy("Um ۱۲ new line", opts, emptyList(), cleanedByOnline = true))
    }

    @Test
    fun `respects disabled tidy toggles`() {
        val opts = TidyOptions(halfSpaces = false, dropFillers = false, spokenPunctuation = false)
        assertEquals("um می خوام new line", tidy("um می خوام new line", opts))
    }
}
