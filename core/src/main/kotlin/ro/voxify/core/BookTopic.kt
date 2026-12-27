package ro.voxify.core

import java.text.Normalizer
import kotlin.math.ln

/** What a book is about, judged on the phone from its title and from the words it uses. */
enum class BookTopic(
    val ro: String, val en: String,
    /** Beginnings of words, without diacritics, that say much ("+") or a little about the topic. */
    roWords: String, enWords: String,
) {
    FAITH(
        "Credință și teologie", "Faith and theology",
        "+dumnezeu +isus +iisus +hristos +cristos +evanghel +biseric +rugaciun +biblic +biblia +mantuir +apostol +teolog +sfant +psalm +pacat +credinc credint har botez predic pastor cruce inviere scriptur profet preot domnul",
        "+god +jesus +christ +gospel +church +prayer +bibl +salvation +apostl +theolog +holy +psalm +sin +sins faith grace baptis sermon pastor cross resurrection scriptur prophet priest lord",
    ),
    CHILDREN(
        "Pentru copii", "For children",
        "+zana +zmeu +zmeul +balaur +pitic +iepuras +ursulet +feti-frumos +povestioar imparat printes copii basm vulp",
        "+fairy +fairies +bunny +teddy +witch +giant +goblin +nursery prince princess rabbit kitten little wolf bear",
    ),
    HISTORY(
        "Istorie", "History",
        "+razboi +secol +imperi +voievod +domnitor +revoluti +dinasti +armat +tratat +regat +otoman +sovietic +comunis istori batali rege politic national european trup stat",
        "+war +century +empire +revolution +dynast +army +treaty +kingdom +ottoman +soviet +roman +colon histor battl king politic nation europe troop state",
    ),
    BIOGRAPHY(
        "Biografii și memorii", "Biographies and memoirs",
        "+biografi +autobiografi +memorii +amintiri +m-am nascut +cariera nascut copilari parintii familia studii",
        "+biograph +autobiograph +memoir +was born +career born childhood parents family studied",
    ),
    GROWTH(
        "Dezvoltare personală", "Personal growth",
        "+obicei +motivati +obiectiv +succes +gandur +emoti +incredere +psiholog +mindset +productiv +stres +anxiet comportament minte schimba relati creier atentie disciplin",
        "+habit +motivat +goal +success +mindset +emotion +confidence +psycholog +productiv +stress +anxiet behavior behaviour mind change relationship brain attention disciplin",
    ),
    BUSINESS(
        "Afaceri și bani", "Business and money",
        "+afacer +client +profit +investiti +investitor +antreprenor +marketing +vanzar +companie +companii +firma +actiuni piata bani buget manager produs strategi credit",
        "+business +customer +profit +invest +entrepreneur +marketing +sales +company +companies +startup +stock market money budget manager product strateg credit",
    ),
    TECH(
        "Tehnologie", "Technology",
        "+software +program +algoritm +calculator +server +aplicati +internet +cod +baza de date +javascript +python +java +api date retea sistem utilizator functi digital",
        "+software +program +algorithm +computer +server +application +internet +code +database +javascript +python +java +api data network system user function digital",
    ),
    HEALTH(
        "Sănătate", "Health",
        "+sanatat +aliment +vitamin +boal +tratament +medic +pacient +calori +diet +proteine +slabi corp organism exercitii sange somn inim",
        "+health +nutrition +vitamin +disease +treatment +medic +patient +calori +diet +protein +weight body exercise blood sleep heart",
    ),
    SCIENCE(
        "Știință și natură", "Science and nature",
        "+stiint +experiment +atom +energi +celul +evoluti +planet +univers +fizic +chimi +biolog +cuantic +molecul teori specii temperatur masur cercet natur gravit",
        "+scien +experiment +atom +energy +cell +evolution +planet +universe +physic +chemi +biolog +quantum +molecul theor species temperature measur research natur gravit",
    ),
    PHILOSOPHY(
        "Filosofie", "Philosophy",
        "+filosof +filozof +ratiune +metafizic +etic +virtut +existent +platon +aristotel +kant +nietzsche +stoic adevar fiint esent moral constiint concept",
        "+philosoph +reason +metaphysic +ethic +virtue +existence +plato +aristotle +kant +nietzsche +stoic truth being essence moral conscious concept",
    ),
    POETRY("Poezie", "Poetry", "+poezi +poem +versuri", "+poem +poet +verse"),
    FICTION("Romane și povestiri", "Novels and stories", "+roman +nuvel +povestir", "+novel +tales +stories");

    private class Stem(val text: String, val weight: Double)
    private fun stems(words: String): List<Stem> {
        // "+was born" and "+baza de date" are more than one word.
        val out = ArrayList<Stem>()
        val light = words.substringAfterLast('+').split(' ').drop(1)
        words.split('+').filter { it.isNotBlank() }.forEachIndexed { i, w -> if (i < words.count { it == '+' } - 1) out += Stem(w.trim(), 1.0) else out += Stem(w.trim().split(' ').first(), 1.0) }
        light.filter { it.isNotEmpty() }.forEach { out += Stem(it, 0.35) }
        return out
    }
    private val byLang = mapOf(Lang.RO to stems(roWords), Lang.EN to stems(enWords))

    companion object {
        private const val PART = 25_000
        /** Below this a book says too little about any topic, and is left for the reader to place. */
        private const val ENOUGH = 5.0
        private val saidRo = setOf("zise", "spuse", "intreba", "raspunse", "striga", "sopti", "zice", "zicea", "murmura", "exclama", "ofta")
        private val saidEn = setOf("said", "asked", "replied", "cried", "whispered", "answered", "exclaimed", "shouted", "murmured", "sighed")

        fun of(content: BookContent): BookTopic? {
            if (content.bible != null) return FAITH
            val title = plain("${content.title} ${content.chapters.take(40).joinToString(" ") { it.title }}")
            val name = plain(content.title)
            val blocks = content.chapters.flatMap { it.blocks }.filter { it.kind == BlockKind.PARAGRAPH && it.text.isNotBlank() }
            val sample = sample(blocks)
            val text = plain(sample)
            val words = text.count { it == ' ' }.coerceAtLeast(1)
            val per = 10_000.0 / words.coerceAtLeast(400)
            val scores = entries.associateWith { topic ->
                topic.byLang.getValue(content.lang).sumOf { stem ->
                    val n = count(text, stem.text)
                    // A word that comes back all the time says more, but not ten times more.
                    stem.weight * (ln(1 + n * per / 3) + (if (count(title, stem.text) > 0) 1.5 else 0.0) + (if (count(name, stem.text) > 0) 4.0 else 0.0))
                }
            }.toMutableMap()
            // Stories are told by how they are written, not by what they are about.
            val said = (if (content.lang == Lang.RO) saidRo else saidEn).sumOf { countWord(text, it) } * per
            val spoken = blocks.count { it.text.trimStart().firstOrNull()?.let { c -> c in "–—„“\"" } == true || it.text.startsWith("- ") }.toDouble() / blocks.size.coerceAtLeast(1)
            // In the Bible too everybody says something.
            val devout = FAITH.byLang.getValue(content.lang).filter { it.weight == 1.0 }.sumOf { count(text, it.text) } * per > 70
            if ((said > 6 || spoken > 0.12) && !devout) scores[FICTION] = scores.getValue(FICTION) + ln(1 + said) * 2.2 + spoken.coerceAtMost(0.5) * 14
            val lines = blocks.count { it.text.length in 8..60 && it.text.last() !in ".:" || it.text.count { c -> c == '\n' } > 2 }.toDouble() / blocks.size.coerceAtLeast(1)
            if (blocks.size > 30 && lines > 0.6 && spoken < 0.1) scores[POETRY] = scores.getValue(POETRY) + 9
            val (best, most) = scores.maxBy { it.value }
            return best.takeIf { most >= ENOUGH }
        }

        /** The beginning, the middle and the end, because the first pages are often a foreword. */
        private fun sample(blocks: List<Block>): String {
            val total = blocks.sumOf { it.text.length }
            if (total <= PART * 3) return blocks.joinToString(" ") { it.text }
            val out = StringBuilder()
            var at = 0
            for (b in blocks) {
                val part = at.toLong() * 3 / total
                if (at - part * total / 3 < PART) out.append(b.text).append(' ')
                at += b.text.length
            }
            return out.toString()
        }

        private val marks = Regex("\\p{M}+")
        private val others = Regex("[^\\p{L}\\d-]+")
        private fun plain(s: String) = " " + Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "").replace(others, " ") + " "
        /** Words of [text] that begin with [stem]. */
        private fun count(text: String, stem: String): Int = occurrences(text, " $stem")
        private fun countWord(text: String, word: String): Int = occurrences(text, " $word ")
        private fun occurrences(text: String, what: String): Int {
            var n = 0
            var at = text.indexOf(what)
            while (at >= 0) { n++; at = text.indexOf(what, at + what.length - 1) }
            return n
        }
    }
}
