package dev.echodesktop.core.lyrics.voice

import java.text.Normalizer

/** Languages whose spelling can be turned into sounds: those that the sound model has heard. */
enum class SungLanguage { English, French, German, Italian, Spanish }

/**
 * Sounds of a word, from its spelling. Rough on purpose: the voice only has to be recognised well enough to
 * place words that are already known, in the right order and between two known moments.
 */
object Phonemes {
    /** The sounds of the model, in its order; a word boundary comes after them, then any other sound, then silence. */
    private val ALL = (
        "a aɪ aʊ b d dʒ e ee eɪ eː f h i iː j k l m n o oʊ oː p r s ss t ts tʃ tː u uː v w x y z æ ç ð ŋ ɐ ɑː ɑːɹ ɑ̃ " +
            "ɔ ɔː ɔ̃ ə ɚ ɛ ɛ̃ ɜ ɜː ɡ ɣ ɪ ɲ ɹ ɾ ʁ ʃ ʊ ʊɹ ʌ ʒ ʝ β θ"
        ).split(' ')
    private val ID = ALL.withIndex().associate { (i, name) -> name to i }

    const val SPACE = 69
    const val OTHER = 70
    const val SILENCE = 71
    const val CLASSES = 72

    /** Language of [lines], from their most common words and accents; null when the text is not in Latin letters. */
    fun language(lines: List<String>): SungLanguage? {
        val text = lines.joinToString("\n").lowercase()
        val letters = text.count { it.isLetter() }
        if (letters == 0 || text.count { it.isLetter() && Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN } < letters * 0.7) return null
        val words = WORD.findAll(text).map { it.value }.toList()
        val score = SungLanguage.entries.associateWith { language ->
            val common = COMMON.getValue(language)
            words.count { it in common } + text.count { it in ACCENTS.getValue(language) } * 0.5
        }
        return score.maxBy { it.value }.takeIf { it.value > 0 }?.key ?: SungLanguage.English
    }

    /** Whether [lines] are written in one of these languages, rather than in another one spelled with Latin letters. */
    fun isWrittenIn(lines: List<String>): Boolean {
        val language = language(lines) ?: return false
        val words = WORD.findAll(lines.joinToString("\n").lowercase()).map { it.value }.toList()
        return words.count { it in COMMON.getValue(language) } >= words.size * COMMON_SHARE
    }

    /** Sounds of [word] as numbers of the model; empty for signs alone. */
    fun of(word: String, language: SungLanguage): IntArray {
        val clean = Normalizer.normalize(word, Normalizer.Form.NFC).lowercase().replace('’', '\'').filter { it.isLetter() || it == '\'' }.trim('\'')
        if (clean.isEmpty()) return if (word.any { it.isDigit() }) IntArray(2 * word.count { it.isDigit() }) { OTHER } else IntArray(0)
        val known = if (language == SungLanguage.English) ENGLISH_WORDS[clean] else null
        val sounds = known ?: spelled(clean, RULES.getValue(language))
        return if (sounds.isEmpty()) intArrayOf(OTHER) else IntArray(sounds.size) { ID[sounds[it]] ?: OTHER }
    }

    /**
     * Letters, with what must come before and after them, and their sounds. `^` and `$` are the ends of the
     * word, `V` a vowel, `C` a consonant, `[abc]` one of these letters.
     */
    private class Rule(val before: String, val letters: String, val after: String, val sounds: List<String>)

    private fun rules(text: String): Map<Char, List<Rule>> = text.trim().split(Regex("\\s*[;\\n]\\s*")).filter { it.isNotBlank() }.map { line ->
        val (left, right) = line.split('=', limit = 2)
        val open = left.indexOf('(')
        val close = left.indexOf(')')
        val bare = open < 0
        Rule(
            if (bare) "" else left.substring(0, open).trim(), if (bare) left.trim() else left.substring(open + 1, close),
            if (bare) "" else left.substring(close + 1).trim(), right.trim().split(' ').filter { it.isNotEmpty() },
        )
    }.groupBy { it.letters.first() }.mapValues { (_, all) ->
        // The longest first, then those that ask for the most around them.
        all.sortedByDescending { it.letters.length * 10 + it.before.length + it.after.length }
    }

    private fun spelled(word: String, rules: Map<Char, List<Rule>>): List<String> {
        val out = mutableListOf<String>()
        var at = 0
        while (at < word.length) {
            val rule = rules[word[at]]?.firstOrNull { word.startsWith(it.letters, at) && after(word, at + it.letters.length, it.after) && before(word, at, it.before) }
            if (rule == null) {
                // An accent that the language does not have: the letter under it.
                val plain = Normalizer.normalize(word[at].toString(), Normalizer.Form.NFD).first()
                if (plain != word[at]) rules[plain]?.lastOrNull { it.before.isEmpty() && it.after.isEmpty() && it.letters.length == 1 }?.let { out += it.sounds }
                at++
            } else {
                out += rule.sounds
                at += rule.letters.length
            }
        }
        return out.filterIndexed { i, sound -> i == 0 || sound != out[i - 1] }
    }

    private fun after(word: String, from: Int, pattern: String): Boolean {
        var at = from
        for (item in items(pattern)) {
            if (!matches(word.getOrNull(at), item)) return false
            at++
        }
        return true
    }

    private fun before(word: String, to: Int, pattern: String): Boolean {
        var at = to - 1
        for (item in items(pattern).asReversed()) {
            if (!matches(word.getOrNull(at), item)) return false
            at--
        }
        return true
    }

    private fun items(pattern: String): List<String> = if (pattern.isEmpty()) emptyList() else ITEM.findAll(pattern).map { it.value }.toList()

    private fun matches(letter: Char?, item: String): Boolean = when (item) {
        "^", "$" -> letter == null || letter == '\''
        "V" -> letter != null && letter in VOWELS
        "C" -> letter != null && letter.isLetter() && letter !in VOWELS
        else -> if (item.startsWith("[")) letter != null && item.indexOf(letter) in 1 until item.length - 1 else letter == item[0]
    }

    private val ITEM = Regex("""\[[^]]*]|.""")
    private val WORD = Regex("""\p{L}+""")
    private const val COMMON_SHARE = 0.18
    private const val VOWELS = "aeiouyàâäáéèêëíîïìóôöòúùûüœæ"

    private val COMMON = mapOf(
        SungLanguage.English to "the and you to it my me that of in for your is on be we this with all so what when just don know love but are was got can like oh yeah now",
        SungLanguage.French to "le la les de des du et je tu il elle on nous vous un une est pas que qui dans pour mon ma mes ton ta tes sur ne se ce moi toi mais comme plus si au avec sans tout",
        SungLanguage.German to "der die das und ich du nicht ist ein eine wir es zu mir dich mich den so auf was mit von für wenn im noch nur bin hab kein sie auch doch wie",
        SungLanguage.Italian to "il di che non mi ti sono per una un è la e ma se io tu con come più lo della questo cosa mio tutto anche solo sei ho gli nel",
        SungLanguage.Spanish to "el la los que de y no en mi tu te me un una es por con lo se yo si para como quiero más ya cuando del las su al amor pero",
    ).mapValues { it.value.split(' ').toSet() }

    private val ACCENTS = mapOf(
        SungLanguage.English to "", SungLanguage.French to "çêèàùœ", SungLanguage.German to "äöüß",
        SungLanguage.Italian to "òì", SungLanguage.Spanish to "ñ¿¡íóá",
    )

    private val RULES: Map<SungLanguage, Map<Char, List<Rule>>> = mapOf(
        SungLanguage.Spanish to rules(
            """
            a=a; á=a; e=e; é=e; i=i; í=i; o=o; ó=o; u=u; ú=u; ü=w; ai=aɪ; ay=aɪ; au=aʊ; ei=eɪ; ey=eɪ
            (i)V=j; (u)V=w; (y)=ʝ; (y)$=i; ^(y)$=i; ^(b)=b; m(b)=b; b=β; ^(v)=b; n(v)=b; v=β
            ch=tʃ; (c)[eiéí]=θ; c=k; ^(d)=d; n(d)=d; l(d)=d; d=ð; f=f; (g)[eiéí]=x; (gu)[eiéí]=ɡ; ^(g)=ɡ; n(g)=ɡ; g=ɣ
            h=; j=x; k=k; ll=ʝ; l=l; m=m; n=n; ñ=ɲ; p=p; (qu)[eiéí]=k; q=k; rr=r; ^(r)=r; r=ɾ; s=s; sh=ʃ; t=t; w=w; x=k s; z=θ
            """,
        ),
        SungLanguage.Italian to rules(
            """
            a=a; à=a; e=e; è=ɛ; é=e; i=i; ì=i; o=o; ò=ɔ; u=u; ù=u; (i)V=j; (u)V=w; ai=aɪ; au=aʊ; ei=eɪ
            b=b; bb=b; (ci)[aou]=tʃ; (cci)[aou]=tʃ; (cc)[ei]=tʃ; (c)[eiìè]=tʃ; ch=k; cch=k; cc=k; c=k; d=d; dd=d; f=f; ff=f
            (gi)[aou]=dʒ; (ggi)[aou]=dʒ; (gg)[ei]=dʒ; (g)[ei]=dʒ; gh=ɡ; (gli)V=l; (gl)i=l; gn=ɲ; g=ɡ; gg=ɡ; h=; j=j; k=k; l=l; ll=l; m=m; mm=m
            n=n; nn=n; p=p; pp=p; q=k; qu=k w; cqu=k w; r=r; rr=r; (sci)[aou]=ʃ; (sc)[ei]=ʃ; V(s)V=z; s=s; ss=ss; t=t; tt=tː; v=v; vv=v; w=w; x=k s; y=i; z=ts; zz=ts
            """,
        ),
        SungLanguage.German to rules(
            """
            a=a; aa=ɑː; ah=ɑː; (a)CV=ɑː; ä=ɛ; äh=ɛ; äu=ɔ ɪ; e=ɛ; ee=eː; eh=eː; (e)CV=eː; (e)$=ə; (e)n$=ə; (e)m$=ə; (e)s$=ə; (e)t$=ə; (e)l$=ə; (er)$=ɜ; (e)st$=ə; ^g(e)C=ə; ^b(e)C=ə
            ^(e)s$=ɛ; ^d(e)n$=eː; ^d(e)m$=eː; ei=aɪ; ai=aɪ; ey=aɪ; eu=ɔ ɪ; i=ɪ; ie=iː; ih=iː; (i)CV=iː; o=ɔ; oo=oː; oh=oː; (o)CV=oː; (o)$=oː; ö=?; öh=?; u=ʊ; uh=uː; (u)CV=uː; (u)$=uː; ü=y; üh=y; y=y; au=aʊ
            b=b; bb=b; (b)$=p; a(ch)=x; o(ch)=x; u(ch)=x; ch=ç; chs=k s; ck=k; c=k; d=d; dd=d; (d)$=t; dt=t; f=f; ff=f; g=ɡ; gg=ɡ; (g)$=k; i(g)$=ç; h=h; V(h)=; j=j; k=k; kk=k; l=l; ll=l; m=m; mm=m
            n=n; nn=n; ng=ŋ; (n)k=ŋ; p=p; pp=p; pf=p f; ph=f; qu=k v; r=r; rr=r; rh=r; V(r)$=ɾ; V(r)C=ɾ; (s)V=z; s=s; ss=s; ß=s; V(ss)=s; sch=ʃ; ^(s)t=ʃ; ^(s)p=ʃ; t=t; tt=t; th=t; tsch=tʃ; tz=ts; v=f; w=v; x=k s; z=ts; zz=ts
            """,
        ),
        SungLanguage.French to rules(
            """
            a=a; à=a; â=a; ai=ɛ; aî=ɛ; aie=ɛ; (ai)$=ɛ; (aient)$=ɛ; (ais)$=ɛ; (ait)$=ɛ; ail=a j; aille=a j; aill=a j; au=o; eau=o; eaux=o; aux=o; ay=ɛ j
            (an)C=ɑ̃; (an)$=ɑ̃; (am)[pb]=ɑ̃; (en)C=ɑ̃; (en)$=ɑ̃; (em)[pb]=ɑ̃; i(en)=ɛ̃; i(en)$=ɛ̃; i(ens)$=ɛ̃; (ent)$=ɑ̃; (ain)=ɛ̃; (aim)$=ɛ̃; (ein)C=ɛ̃; (ein)$=ɛ̃; (in)C=ɛ̃; (in)$=ɛ̃; (im)[pb]=ɛ̃; (un)$=ɛ̃; (un)C=ɛ̃; (on)C=ɔ̃; (on)$=ɔ̃; (om)[pb]=ɔ̃; oin=w ɛ̃; (ym)[pb]=ɛ̃
            e=ə; é=e; è=ɛ; ê=ɛ; ë=ɛ; (e)$=; C(es)$=; (ent)$=ɑ̃; ^C(es)$=e; ^C(e)$=ə; (er)$=e; (ez)$=e; (et)$=ɛ; ^(et)$=e; ^(es)=ɛ s; ^(est)$=ɛ; (e)CC=ɛ; (e)C$=ɛ; ei=ɛ; eu=ə; œu=ə; œ=ə; eill=ɛ j; eil=ɛ j; euil=ə j; ée=e; ées=e; és=e
            i=i; î=i; ï=i; (i)V=j; ill=i j; (ille)$=i j; ie=i; (ies)$=i; o=ɔ; ô=o; (o)$=o; (os)$=o; (ot)$=o; oh=o; ou=u; où=u; oû=u; (ou)[ei]=w; oi=w a; oî=w a; oy=w a j; u=y; ù=y; û=y; (u)i=y; y=i; (y)V=j
            b=b; bb=b; (c)[eiéèêy]=s; ç=s; ch=ʃ; c=k; cc=k; (cc)[eé]=k s; ck=k; d=d; (d)$=; (ds)$=; f=f; ff=f; (g)[eiéèêy]=ʒ; (ge)[ao]=ʒ; (gu)[eiéèê]=ɡ; gn=ɲ; g=ɡ; (g)$=; h=; j=ʒ; k=k; l=l; ll=l; m=m; mm=m; n=n; nn=n
            p=p; pp=p; ph=f; (p)$=; (ps)$=; qu=k; q=k; r=ʁ; rr=ʁ; V(s)V=z; s=s; ss=s; (s)$=; sc=s k; (sc)[ei]=s; t=t; tt=t; (t)$=; (ts)$=; th=t; (ti)on=s j; v=v; w=w; x=k s; (x)$=; z=z; (z)$=
            """,
        ),
        SungLanguage.English to rules(
            """
            a=æ; (a)$=ə; ^(a)$=eɪ; (a)Ce=eɪ; (a)Ci=eɪ; ai=eɪ; ay=eɪ; ar=ɑːɹ; (ar)e=ɛ ɹ; air=ɛ ɹ; al=ɔː l; (all)=ɔː l; (al)k=ɔː; au=ɔː; aw=ɔː; (a)ste=eɪ; (a)nge=eɪ; w(a)=ɑː; w(ar)=ɔː ɹ
            e=ɛ; (e)$=; C(es)$=z; ^C(e)$=iː; (e)Ce$=iː; ee=iː; ea=iː; (ea)d=ɛ; (ea)th=ɛ; ear=ɪ ɹ; eer=ɪ ɹ; ei=eɪ; eigh=eɪ; er=ɚ; eu=uː; ew=uː; ey=i; (ed)$=d; t(ed)$=ɪ d; d(ed)$=ɪ d; (e)n$=ə; (e)l$=ə; (e)'=
            i=ɪ; ^(i)$=aɪ; ^(i)'=aɪ; (i)Ce=aɪ; (i)Ces=aɪ; igh=aɪ; (i)nd=aɪ; (i)ld=aɪ; ie=iː; ^C(ie)$=aɪ; ir=ɜː; (i)ng=ɪ; ire=aɪ ɚ
            o=ɑː; (o)$=oʊ; (o)Ce=oʊ; (o)ld=oʊ; (o)ll=oʊ; (o)st=oʊ; oa=oʊ; oe=oʊ; oh=oʊ; oi=ɔ ɪ; oy=ɔ ɪ; oo=uː; (oo)k=ʊ; (oo)d=ʊ; or=ɔː ɹ; w(or)=ɜː; ou=aʊ; (ou)gh=ɔː; (ould)=ʊ d; ow=oʊ; (ow)n=aʊ; ^C(ow)$=aʊ; (o)ng=ɔ; (o)m$=ʌ; (o)n$=ə; (o)ther=ʌ; (ous)$=ə s; our=ɔː ɹ; (o)ve=ʌ
            u=ʌ; (u)Ce=uː; ue=uː; ui=uː; ur=ɜː; (u)$=uː; (u)ll=ʊ; (ture)$=tʃ ɚ; y=i; ^(y)=j; ^C(y)$=aɪ; ^CC(y)$=aɪ; (y)Ce=aɪ; ye=aɪ
            b=b; bb=b; m(b)$=; c=k; cc=k; (c)[eiy]=s; ch=tʃ; tch=tʃ; ck=k; d=d; dd=ɾ; (dge)=dʒ; f=f; ff=f; g=ɡ; gg=ɡ; (g)e=dʒ; ^(g)e=ɡ; gh=; ^(gh)=ɡ; (ght)=t; ^(gn)=n; h=h; j=dʒ; k=k; ^(kn)=n; l=l; ll=l; m=m; mm=m
            n=n; nn=n; ng=ŋ; (n)k=ŋ; (n')$=n; p=p; pp=p; ph=f; qu=k w; q=k; r=ɹ; rr=ɹ; s=s; ss=s; V(s)V=z; V(s)$=z; [bdglmnrvw](s)$=z; sh=ʃ; (sion)$=ʒ ə n; (ssion)$=ʃ ə n; t=t; tt=ɾ; th=θ; V(th)e=ð; ^(th)[aeio]=ð; (tion)$=ʃ ə n; v=v; w=w; wh=w; ^(wr)=ɹ; x=k s; z=z; zz=z; (le)$=ə l
            """,
        ),
    )

    /** Words whose spelling says little, and that songs are full of. */
    private val ENGLISH_WORDS: Map<String, List<String>> = (
        "the=ð ə;to=t uː;of=ʌ v;you=j uː;your=j ʊɹ;you're=j ʊɹ;you'll=j uː l;you've=j uː v;you'd=j uː d;for=f ɔː ɹ;all=ɔː l;we=w iː;so=s oʊ;no=n oʊ;go=ɡ oʊ;do=d uː;who=h uː;" +
            "want=w ɔ n t;one=w ʌ n;once=w ʌ n s;come=k ʌ m;some=s ʌ m;gone=ɡ ɔ n;done=d ʌ n;give=ɡ ɪ v;live=l ɪ v;have=h æ v;love=l ʌ v;there=ð ɛ ɹ;their=ð ɛ ɹ;where=w ɛ ɹ;were=w ɜː;was=w ʌ z;" +
            "what=w ʌ t;are=ɑːɹ;gonna=ɡ ə n ə;wanna=w ɔ n ə;said=s ɛ d;says=s ɛ z;they=ð eɪ;put=p ʊ t;push=p ʊ ʃ;through=θ ɹ uː;though=ð oʊ;thought=θ ɔː t;enough=ɪ n ʌ f;any=ɛ n i;many=m ɛ n i;" +
            "been=b ɪ n;don't=d oʊ n t;won't=w oʊ n t;can't=k æ n t;ain't=eɪ n t;eyes=aɪ z;eye=aɪ;heart=h ɑːɹ t;world=w ɜː l d;people=p iː p ə l;again=ɐ ɡ ɛ n;away=ɐ w eɪ;about=ɐ b aʊ t;around=ɐ ɹ aʊ n d;" +
            "alone=ɐ l oʊ n;out=aʊ t;now=n aʊ;how=h aʊ;down=d aʊ n;know=n oʊ;show=ʃ oʊ;night=n aɪ t;right=ɹ aɪ t;light=l aɪ t;time=t aɪ m;i'm=aɪ m;i'll=aɪ l;i've=aɪ v;i'd=aɪ d;my=m aɪ;by=b aɪ;is=ɪ z;his=h ɪ z;" +
            "as=æ z;because=b ɪ k ʌ z;cause=k ʌ z;'cause=k ʌ z;only=oʊ n l i;over=oʊ v ɚ;never=n ɛ v ɚ;ever=ɛ v ɚ;every=ɛ v ɹ i;into=ɪ n t uː;both=b oʊ θ;two=t uː;would=w ʊ d;could=k ʊ d;should=ʃ ʊ d;" +
            "yeah=j ɛ h;baby=b eɪ b i;body=b ɑː ɾ i;head=h ɛ d;dead=d ɛ d;blood=b l ʌ d;girl=ɡ ɜː l;after=æ f t ɚ;water=w ɔː ɾ ɚ;mother=m ʌ ð ɚ;father=f ɑː ð ɚ;whole=h oʊ l;move=m uː v;lose=l uː z;" +
            "a=eɪ;nothing=n ʌ θ ɪ ŋ;something=s ʌ m θ ɪ ŋ;money=m ʌ n i;oh=oʊ;ooh=uː;ah=ɑː;la=l ɑː;whoa=w oʊ;from=f ɹ ʌ m;with=w ɪ ð;she=ʃ iː;he=h iː;me=m iː;be=b iː;this=ð ɪ s;feel=f iː l;real=ɹ iː l;old=oʊ l d"
        ).split(';').associate { it.substringBefore('=') to it.substringAfter('=').split(' ') }
}
