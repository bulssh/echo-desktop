package dev.echodesktop.core.playback

import dev.echodesktop.core.playback.mix.TrackFeatures

/** An advert announced by a station; [lengthMs] when it says how long it lasts. */
data class AdSign(val lengthMs: Long? = null) {
    companion object {
        /** Fields of the advertising servers, in the texts sent between the pieces of sound. */
        private val FLAG = Regex("\\badw_ad\\s*=\\s*['\"]?true|\\binsertionType\\s*=\\s*['\"]?(pre|mid|post)roll|\\bsong_spot=\\\\?\"T\\\\?\"|\\bADWTAG_\\d", RegexOption.IGNORE_CASE)
        private val LENGTH_MS = Regex("\\bdurationMilliseconds\\s*=\\s*['\"]?(\\d{3,7})\\b", RegexOption.IGNORE_CASE)
        private val LENGTH = Regex("\\blength=\\\\?\"(\\d{1,2}):(\\d{2}):(\\d{2})\\\\?\"")
        private val TITLE = Regex("StreamTitle='(.*?)';(?=\\s*(\\w+=|$))", RegexOption.DOT_MATCHES_ALL)
        private val CODES = Regex("^(ad\\|.*|advert: .*|targetspot\\b.*|(AIS\\d+|adswizz)\\b.*\\d{5,}.*)$", RegexOption.IGNORE_CASE)

        /** The whole of the text, or what comes before the name of the station ("Werbung in …"). */
        private val WORDS = setOf(
            "ad", "ads", "advert", "adverts", "advertisement", "advertisements", "advertising", "adbreak", "ad break", "commercial", "commercials", "commercial break",
            "spot block", "stop set", "stopset", "pub", "pubs", "publicite", "publicites", "page de pub", "page de publicite", "ecran pub", "ecran publicitaire", "coupure pub",
            "werbung", "werbeblock", "publicidad", "pubblicita", "reclame", "publicidade", "reklama", "reklame", "reklam",
        )
        private val LINKS = setOf("in", "im", "bei", "auf", "on", "at", "sur", "en", "su", "op", "no", "na", "pa")

        private fun isAdText(text: String): Boolean {
            if (CODES.matches(text.trim())) return true
            val words = TrackFeatures.normalize(text)
            if (words in WORDS) return true
            val all = words.split(' ')
            return (1 until all.size).any { all[it] in LINKS && all.take(it).joinToString(" ") in WORDS }
        }

        /** What [block], sent as is by the station (`StreamTitle='…';StreamUrl='…';…`), says of an advert; null for anything else. */
        fun inBlock(block: String): AdSign? {
            if (!FLAG.containsMatchIn(block) && !isAdText(titleOf(block))) return null
            val ms = LENGTH_MS.find(block)?.groupValues?.get(1)?.toLong()
                ?: LENGTH.find(block)?.destructured?.let { (h, m, s) -> ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 }
            return AdSign(ms?.takeIf { it in 1_000..MAX_MS })
        }

        /** The same for a title alone. */
        fun inTitle(title: String): AdSign? = inBlock("StreamTitle='$title';")

        fun titleOf(block: String): String = TITLE.find(block)?.groupValues?.get(1).orEmpty()

        /** No advert of a station is believed to last longer. */
        const val MAX_MS = 6 * 60_000L

        // The players only read the title of these texts, and give it at the moment when its sound is heard: the sign
        // travels inside the title, from the relay of the stream to the controller.
        private val MARK = Regex("^\\[\\[echo-ad:(\\d+):(\\d+)]]")

        /** [count] tells two adverts of the same length apart. */
        fun mark(sign: AdSign, count: Int) = "[[echo-ad:$count:${sign.lengthMs ?: 0}]]"

        /** The sign hidden in a title by [mark], or said by the title itself. */
        fun of(title: String): AdSign? = MARK.find(title)?.let { AdSign(it.groupValues[2].toLongOrNull()?.takeIf { ms -> ms > 0 }) } ?: inTitle(title)
    }
}
