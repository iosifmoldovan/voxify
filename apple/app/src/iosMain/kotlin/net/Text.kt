package java.text

import java.util.Date
import java.util.Locale
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatterStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSString
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localizedStandardCompare

/** Puts words in the order of a dictionary. */
class Collator private constructor() : Comparator<String> {
    @Suppress("CAST_NEVER_SUCCEEDS") override fun compare(a: String, b: String): Int = (a as NSString).localizedStandardCompare(b).toInt()
    companion object { @Suppress("UNUSED_PARAMETER") fun getInstance(locale: Locale) = Collator() }
}

class DateFormat private constructor(private val made: NSDateFormatter) {
    fun format(date: Date): String = made.stringFromDate(NSDate.dateWithTimeIntervalSince1970(date.time / 1000.0))
    companion object {
        const val MEDIUM = 2; const val SHORT = 3
        private fun style(n: Int): NSDateFormatterStyle = if (n == MEDIUM) NSDateFormatterMediumStyle else NSDateFormatterShortStyle
        fun getDateTimeInstance(day: Int, hour: Int, locale: Locale) = DateFormat(NSDateFormatter().apply { dateStyle = style(day); timeStyle = style(hour); this.locale = NSLocale(localeIdentifier = locale.toLanguageTag()) })
    }
}
