package dev.echodesktop.core.lyrics.voice

/**
 * What [Phonemes] knows of each language: its most common words in songs, the letters that give it away, and how it is spelled.
 *
 * A spelling is a list of letters, with what must come before and after them, and their sounds. `^` and `$` are the ends
 * of the word, `V` a vowel, `C` a consonant, `[abc]` one of these letters. An accent without a rule is read as its letter.
 */
internal object Spellings {
    val COMMON: Map<SungLanguage, Set<String>> = mapOf(
        SungLanguage.English to
            "the and you to it my me that of in for your is on be we this with all so what when just don know love but are was got can like oh yeah now i'm it's " +
            "don't not no do go she he they have if from get never one there been will see at out up how",
        SungLanguage.French to
            "le la les de des du et je tu il elle on nous vous un une est pas que qui dans pour mon ma mes ton ta tes sur ne se ce moi toi mais comme plus si au " +
            "avec sans tout j'ai c'est qu'on me te son sa ses cette quand même tous être fait suis veux sais",
        SungLanguage.German to
            "der die das und ich du nicht ist ein eine wir es zu mir dich mich den so auf was mit von für wenn im noch nur bin hab kein sie auch doch wie dir dein " +
            "mein uns sind war wird mehr immer nie aus dem bist kann schon hier",
        SungLanguage.Italian to
            "il di che non mi ti sono per una un è la e ma se io tu con come più lo della questo cosa mio tutto anche solo sei ho gli nel c'è le si al quando " +
            "perché quello mia tua senza sempre chi ci da in del poi",
        SungLanguage.Spanish to
            "el la los que de y no en mi tu te me un una es por con lo se yo si para como quiero más ya cuando del las su al amor pero estoy eres nada todo porque " +
            "hay soy nunca siempre qué sin tengo voy donde vida",
        SungLanguage.Dutch to
            "de het een en ik je jij niet is dat van in voor met op zijn maar mij me wat als er aan ook nog naar door om we wij ze zij hij was heb hebt heeft ben " +
            "bent deze dit die zo nu dan al niks nooit altijd jou jouw mijn geen wel kan wil weet bij uit over toe waar hoe alles meer weer want hier daar zonder",
        SungLanguage.Portuguese to
            "o a os as que de e não eu você um uma em do da no na meu minha é se por com pra para mais quando nos só vai tem foi como mas tudo ela ele seu sua sem " +
            "te me ao isso está ser estou nem onde já quem muito nada também dos das sou são vou esse essa amor coração",
        SungLanguage.Catalan to
            "el la els les que de i no en amb un una és per tu jo mi com si més quan del al vull tot però ets em et ens us meu teva teu meva res molt sempre mai " +
            "soc sóc hi ha aquest aquesta dins nit quin perquè on fins cap tots sense ja tan són nosaltres vas",
        SungLanguage.Romanian to
            "și si în in de la nu că ca să sa eu tu mă ma te un o cu pe ce e este mai când cand am ai are din pentru dar tot doar fără fara mea meu ta tău tau sunt " +
            "noi voi iar cum unde prin parte dor asta ne le lor îmi imi îți iti nimic niciodată al",
        SungLanguage.Swedish to
            "och jag det är som en på i att du för inte med den ett vi av mig dig han hon om men när så har kan ska vill vad bara där här alla allt min mitt din " +
            "ditt ingen aldrig till från nu var vår igen över under utan skulle hade mot finns hela",
        SungLanguage.Danish to
            "og jeg det er som en på i at du for ikke med den et vi af mig dig han hun om men når så har kan skal vil hvad bare der her alle alt min mit din dit " +
            "ingen aldrig til fra nu var vores igen over under uden ville havde mod findes hele hvor hvis nogen kun os være",
        SungLanguage.Norwegian to
            "og jeg det er som en på i at du for ikke med den et vi av meg deg han hun om men når så har kan skal vil hva bare der her alle alt min mitt din ditt " +
            "ingen aldri til fra nå var vår igjen over under uten ville hadde mot finnes hele hvor hvis noen bare oss være ei seg",
        SungLanguage.Polish to
            "i w nie na to się z że jak do mnie ty ja co jest mi ci a o po tak już gdy ale bo czy za od tylko dla mam być był mój moja twój twoja nas był gdzie " +
            "kiedy bez wszystko jestem jesteś by też niech nigdy zawsze tu tam ten ta te ze cię ciebie sobie nic może ktoś wiem chcę",
    ).mapValues { it.value.split(' ').toSet() }

    val ACCENTS: Map<SungLanguage, String> = mapOf(
        SungLanguage.French to "çêèàùœ",
        SungLanguage.German to "äöüß",
        SungLanguage.Italian to "òì",
        SungLanguage.Spanish to "ñ¿¡íóá",
        SungLanguage.Dutch to "ĳ",
        SungLanguage.Portuguese to "ãõçâê",
        SungLanguage.Catalan to "·",
        SungLanguage.Romanian to "ăâîșțşţ",
        SungLanguage.Swedish to "åäö",
        SungLanguage.Danish to "æøå",
        SungLanguage.Norwegian to "æøå",
        SungLanguage.Polish to "ąęłżźśćń",
        SungLanguage.Other to "čšžřěůőűğışđċħŋ",
    )

    val RULES: Map<SungLanguage, String> = mapOf(
        SungLanguage.English to """
            a=æ; (a)$=ə; ^(a)$=eɪ; (a)Ce=eɪ; (a)Ci=eɪ; ai=eɪ; ay=eɪ; ar=ɑːɹ; (ar)e=ɛ ɹ; air=ɛ ɹ; al=ɔː l; (all)=ɔː l; (al)k=ɔː; au=ɔː; aw=ɔː; (a)ste=eɪ; (a)nge=eɪ; w(a)=ɑː; w(ar)=ɔː ɹ
            e=ɛ; (e)$=; C(es)$=z; ^C(e)$=iː; (e)Ce$=iː; ee=iː; ea=iː; (ea)d=ɛ; (ea)th=ɛ; ear=ɪ ɹ; eer=ɪ ɹ; ei=eɪ; eigh=eɪ; er=ɚ; eu=uː; ew=uː; ey=i; (ed)$=d; t(ed)$=ɪ d; d(ed)$=ɪ d; (e)n$=ə; (e)l$=ə; (e)'=
            i=ɪ; ^(i)$=aɪ; ^(i)'=aɪ; (i)Ce=aɪ; (i)Ces=aɪ; igh=aɪ; (i)nd=aɪ; (i)ld=aɪ; ie=iː; ^C(ie)$=aɪ; ir=ɜː; (i)ng=ɪ; ire=aɪ ɚ
            o=ɑː; (o)$=oʊ; (o)Ce=oʊ; (o)ld=oʊ; (o)ll=oʊ; (o)st=oʊ; oa=oʊ; oe=oʊ; oh=oʊ; oi=ɔ ɪ; oy=ɔ ɪ; oo=uː; (oo)k=ʊ; (oo)d=ʊ; or=ɔː ɹ; w(or)=ɜː; ou=aʊ; (ou)gh=ɔː; (ould)=ʊ d; ow=oʊ; (ow)n=aʊ; ^C(ow)$=aʊ; (o)ng=ɔ; (o)m$=ʌ; (o)n$=ə; (o)ther=ʌ; (ous)$=ə s; our=ɔː ɹ; (o)ve=ʌ
            u=ʌ; (u)Ce=uː; ue=uː; ui=uː; ur=ɜː; (u)$=uː; (u)ll=ʊ; (ture)$=tʃ ɚ; y=i; ^(y)=j; ^C(y)$=aɪ; ^CC(y)$=aɪ; (y)Ce=aɪ; ye=aɪ
            b=b; bb=b; m(b)$=; c=k; cc=k; (c)[eiy]=s; ch=tʃ; tch=tʃ; ck=k; d=d; dd=ɾ; (dge)=dʒ; f=f; ff=f; g=ɡ; gg=ɡ; (g)e=dʒ; ^(g)e=ɡ; gh=; ^(gh)=ɡ; (ght)=t; ^(gn)=n; h=h; j=dʒ; k=k; ^(kn)=n; l=l; ll=l; m=m; mm=m
            n=n; nn=n; ng=ŋ; (n)k=ŋ; (n')$=n; p=p; pp=p; ph=f; qu=k w; q=k; r=ɹ; rr=ɹ; s=s; ss=s; V(s)V=z; V(s)$=z; [bdglmnrvw](s)$=z; sh=ʃ; (sion)$=ʒ ə n; (ssion)$=ʃ ə n; t=t; tt=ɾ; th=θ; V(th)e=ð; ^(th)[aeio]=ð; (tion)$=ʃ ə n; v=v; w=w; wh=w; ^(wr)=ɹ; x=k s; z=z; zz=z; (le)$=ə l
        """,
        SungLanguage.French to """
            a=a; à=a; â=a; ai=ɛ; aî=ɛ; aie=ɛ; (ai)$=ɛ; (aient)$=ɛ; (ais)$=ɛ; (ait)$=ɛ; ail=a j; aille=a j; aill=a j; au=o; eau=o; eaux=o; aux=o; ay=ɛ j
            (an)C=ɑ̃; (an)$=ɑ̃; (am)[pb]=ɑ̃; (en)C=ɑ̃; (en)$=ɑ̃; (em)[pb]=ɑ̃; i(en)=ɛ̃; i(en)$=ɛ̃; i(ens)$=ɛ̃; (ent)$=ɑ̃; (ain)=ɛ̃; (aim)$=ɛ̃; (ein)C=ɛ̃; (ein)$=ɛ̃; (in)C=ɛ̃; (in)$=ɛ̃; (im)[pb]=ɛ̃; (un)$=ɛ̃; (un)C=ɛ̃; (on)C=ɔ̃; (on)$=ɔ̃; (om)[pb]=ɔ̃; oin=w ɛ̃; (ym)[pb]=ɛ̃
            e=ə; é=e; è=ɛ; ê=ɛ; ë=ɛ; (e)$=; C(es)$=; (ent)$=ɑ̃; ^C(es)$=e; ^C(e)$=ə; (er)$=e; (ez)$=e; (et)$=ɛ; ^(et)$=e; ^(es)=ɛ s; ^(est)$=ɛ; (e)CC=ɛ; (e)C$=ɛ; ei=ɛ; eu=ə; œu=ə; œ=ə; eill=ɛ j; eil=ɛ j; euil=ə j; ée=e; ées=e; és=e
            i=i; î=i; ï=i; (i)V=j; ill=i j; (ille)$=i j; ie=i; (ies)$=i; o=ɔ; ô=o; (o)$=o; (os)$=o; (ot)$=o; oh=o; ou=u; où=u; oû=u; (ou)[ei]=w; oi=w a; oî=w a; oy=w a j; u=y; ù=y; û=y; (u)i=y; y=i; (y)V=j
            b=b; bb=b; (c)[eiéèêy]=s; ç=s; ch=ʃ; c=k; cc=k; (cc)[eé]=k s; ck=k; d=d; (d)$=; (ds)$=; f=f; ff=f; (g)[eiéèêy]=ʒ; (ge)[ao]=ʒ; (gu)[eiéèê]=ɡ; gn=ɲ; g=ɡ; (g)$=; h=; j=ʒ; k=k; l=l; ll=l; m=m; mm=m; n=n; nn=n
            p=p; pp=p; ph=f; (p)$=; (ps)$=; qu=k; q=k; r=ʁ; rr=ʁ; V(s)V=z; s=s; ss=s; (s)$=; sc=s k; (sc)[ei]=s; t=t; tt=t; (t)$=; (ts)$=; th=t; (ti)on=s j; v=v; w=w; x=k s; (x)$=; z=z; (z)$=
        """,
        SungLanguage.German to """
            a=a; aa=ɑː; ah=ɑː; (a)CV=ɑː; ä=ɛ; äh=ɛ; äu=ɔ ɪ; e=ɛ; ee=eː; eh=eː; (e)CV=eː; (e)$=ə; (e)n$=ə; (e)m$=ə; (e)s$=ə; (e)t$=ə; (e)l$=ə; (er)$=ɜ; (e)st$=ə; ^g(e)C=ə; ^b(e)C=ə
            ^(e)s$=ɛ; ^d(e)n$=eː; ^d(e)m$=eː; ei=aɪ; ai=aɪ; ey=aɪ; eu=ɔ ɪ; i=ɪ; ie=iː; ih=iː; (i)CV=iː; o=ɔ; oo=oː; oh=oː; (o)CV=oː; (o)$=oː; ö=?; öh=?; u=ʊ; uh=uː; (u)CV=uː; (u)$=uː; ü=y; üh=y; y=y; au=aʊ
            b=b; bb=b; (b)$=p; a(ch)=x; o(ch)=x; u(ch)=x; ch=ç; chs=k s; ck=k; c=k; d=d; dd=d; (d)$=t; dt=t; f=f; ff=f; g=ɡ; gg=ɡ; (g)$=k; i(g)$=ç; h=h; V(h)=; j=j; k=k; kk=k; l=l; ll=l; m=m; mm=m
            n=n; nn=n; ng=ŋ; (n)k=ŋ; p=p; pp=p; pf=p f; ph=f; qu=k v; r=r; rr=r; rh=r; V(r)$=ɾ; V(r)C=ɾ; (s)V=z; s=s; ss=s; ß=s; V(ss)=s; sch=ʃ; ^(s)t=ʃ; ^(s)p=ʃ; t=t; tt=t; th=t; tsch=tʃ; tz=ts; v=f; w=v; x=k s; z=ts; zz=ts
        """,
        SungLanguage.Italian to """
            a=a; à=a; e=e; è=ɛ; é=e; i=i; ì=i; o=o; ò=ɔ; u=u; ù=u; (i)V=j; (u)V=w; ai=aɪ; au=aʊ; ei=eɪ
            b=b; bb=b; (ci)[aou]=tʃ; (cci)[aou]=tʃ; (cc)[ei]=tʃ; (c)[eiìè]=tʃ; ch=k; cch=k; cc=k; c=k; d=d; dd=d; f=f; ff=f
            (gi)[aou]=dʒ; (ggi)[aou]=dʒ; (gg)[ei]=dʒ; (g)[ei]=dʒ; gh=ɡ; (gli)V=l; (gl)i=l; gn=ɲ; g=ɡ; gg=ɡ; h=; j=j; k=k; l=l; ll=l; m=m; mm=m
            n=n; nn=n; p=p; pp=p; q=k; qu=k w; cqu=k w; r=r; rr=r; (sci)[aou]=ʃ; (sc)[ei]=ʃ; V(s)V=z; s=s; ss=ss; t=t; tt=tː; v=v; vv=v; w=w; x=k s; y=i; z=ts; zz=ts
        """,
        SungLanguage.Spanish to """
            a=a; á=a; e=e; é=e; i=i; í=i; o=o; ó=o; u=u; ú=u; ü=w; ai=aɪ; ay=aɪ; au=aʊ; ei=eɪ; ey=eɪ
            (i)V=j; (u)V=w; (y)=ʝ; (y)$=i; ^(y)$=i; ^(b)=b; m(b)=b; b=β; ^(v)=b; n(v)=b; v=β
            ch=tʃ; (c)[eiéí]=θ; c=k; ^(d)=d; n(d)=d; l(d)=d; d=ð; f=f; (g)[eiéí]=x; (gu)[eiéí]=ɡ; ^(g)=ɡ; n(g)=ɡ; g=ɣ
            h=; j=x; k=k; ll=ʝ; l=l; m=m; n=n; ñ=ɲ; p=p; (qu)[eiéí]=k; q=k; rr=r; ^(r)=r; r=ɾ; s=s; sh=ʃ; t=t; w=w; x=k s; z=θ
        """,
        SungLanguage.Dutch to """
            a=a; aa=ɑː; ah=ɑː; (a)CV=ɑː; aai=ɑː j; aau=aʊ; au=aʊ; auw=aʊ; á=a; e=ɛ; ee=eː; eh=eː; (e)CV=eː; (e)$=ə; (ee)$=eː; (e)n$=ə; (e)r$=ə; (e)l$=ə; (e)t$=ə; (e)m$=ə; (e)nd$=ə; (e)rs$=ə; (e)ns$=ə; ^(e)n$=ɛ; ^g(e)C=ə; ^b(e)C=ə; ^v(e)r=ə
            ^(en)$=ɛ n; ^(er)$=ə r; ^C(e)t$=ɛ; ^h(e)t$=ə; ^C(e)n$=ɛ; ^C(e)m$=ɛ; ^C(e)l$=ɛ; é=eː; è=ɛ; ë=ə; eu=ə; eeuw=eː w; ei=eɪ; i=ɪ; ie=iː; (i)CV=iː; ieu=iː w; ieuw=iː w; ij=eɪ; l(ij)k=ə; (ig)$=ə x; (ige)$=ə ɣ ə; (isch)$=iː s; ï=iː
            o=ɔ; oo=oː; oh=oː; (o)CV=oː; (o)$=oː; oe=uː; oei=uː j; ooi=oː j; ou=aʊ; ouw=aʊ; ö=ə; u=ʌ; uu=y; (u)CV=y; (u)$=y; uw=y w; ui=aʊ; ü=y; y=i
            b=b; (b)$=p; c=k; (c)[ei]=s; ch=x; ck=k; d=d; (d)$=t; dt=t; f=f; g=ɣ; (g)$=x; ng=ŋ; (n)k=ŋ; h=h; j=j; (je)$=j ə; k=k; l=l; m=m; n=n; p=p; ph=f; qu=k w; q=k; r=r; s=s; sch=s x; (sch)$=s; sj=ʃ; sh=ʃ; t=t; tj=tʃ; (tie)$=t s iː; th=t; v=v; w=v; x=k s; z=z
        """,
        SungLanguage.Portuguese to """
            a=a; á=a; à=a; â=ɐ; ã=ɑ̃; (a)$=ɐ; (as)$=ɐ s; (an)C=ɑ̃; (am)[pb]=ɑ̃; (am)$=ɐ ʊ; ai=aɪ; au=aʊ; ao=aʊ; ão=ɑ̃ ʊ; ãe=ɑ̃ ɪ; õe=ɔ̃ ɪ; õ=ɔ̃; e=e; é=ɛ; ê=e; (e)$=i; (es)$=i s; ^C(e)$=i; (em)$=eɪ; ém=eɪ; (ens)$=eɪ s; (en)C=ɛ̃; (em)[pb]=ɛ̃; ei=eɪ; eu=e ʊ
            i=i; í=i; (i)V=j; (in)C=i n; (im)$=i; o=o; ó=ɔ; ô=o; (o)$=u; (os)$=u s; ^(o)$=u; ou=oʊ; oi=ɔ ɪ; (on)C=ɔ̃; (om)$=ɔ̃; (om)[pb]=ɔ̃; u=u; ú=u; (um)$=u; (u)V=w; ü=w; y=i
            b=b; c=k; (c)[eiéêí]=s; ç=s; ch=ʃ; d=d; (d)[ií]=dʒ; (de)$=dʒ i; (des)$=dʒ i s; f=f; g=ɡ; (g)[eiéêí]=ʒ; (gu)[eiéêí]=ɡ; h=; j=ʒ; k=k; l=l; V(l)$=ʊ; V(l)C=ʊ; (lh)=l j; m=m; n=n; (nh)=ɲ; p=p; (qu)[eiéêí]=k; qu=k w; q=k
            r=ɾ; ^(r)=h; rr=h; s=s; ss=s; V(s)V=z; (sc)[ei]=s; t=t; (t)[ií]=tʃ; (te)$=tʃ i; (tes)$=tʃ i s; v=v; w=w; x=ʃ; ^e(x)V=z; z=z; (z)$=s
        """,
        SungLanguage.Catalan to """
            a=a; à=a; (a)$=ə; (es)$=ə s; (e)$=ə; (en)$=ə n; (as)$=ə s; ^C(es)$=ə s; e=ɛ; é=e; è=ɛ; i=i; í=i; ï=i; (i)V=j; o=o; ó=o; ò=ɔ; u=u; ú=u; ü=w; (u)V=w; ai=aɪ; ei=eɪ; au=aʊ; y=i
            b=b; c=k; (c)[eiéèí]=s; ç=s; d=d; f=f; g=ɡ; (g)[eiéèí]=ʒ; (gu)[eiéèí]=ɡ; (ig)$=tʃ; h=; j=ʒ; k=k; l=l; ll=ʝ; m=m; n=n; ny=ɲ; p=p; (qu)[eiéèí]=k; qu=k w; q=k; r=ɾ; ^(r)=r; rr=r; (r)$=; s=s; ss=s; V(s)V=z; t=t; tx=tʃ; tj=dʒ; tg=dʒ; v=b; w=w; x=ʃ; (ix)=ʃ; z=z
        """,
        SungLanguage.Romanian to """
            a=a; ă=ə; â=ɪ; î=ɪ; e=e; i=i; (i)V=j; C(i)$=; o=o; u=u; (u)V=w; ea=j a; oa=w a; ai=aɪ; ei=eɪ; au=aʊ; ^C(i)$=i; y=i
            b=b; c=k; (c)[ei]=tʃ; (ci)[aou]=tʃ; (ci)$=tʃ; ch=k; d=d; f=f; g=ɡ; (g)[ei]=dʒ; (gi)[aou]=dʒ; (gi)$=dʒ; gh=ɡ; h=h; j=ʒ; k=k; l=l; m=m; n=n; p=p; q=k; r=r; s=s; ș=ʃ; ş=ʃ; t=t; ț=ts; ţ=ts; v=v; w=v; x=k s; z=z
        """,
        SungLanguage.Swedish to """
            a=a; (a)CV=ɑː; (a)$=a; å=oː; ä=ɛ; ö=ə; e=ɛ; ee=eː; (e)CV=eː; (e)$=ə; (e)r$=ə; (e)n$=ə; (e)t$=ə; (e)l$=ə; é=eː; i=ɪ; (i)CV=iː; (i)$=iː; o=ɔ; (o)CV=uː; (o)$=uː; u=ʊ; (u)CV=uː; (u)$=uː; y=y; au=aʊ; ej=eɪ
            ^(och)$=ɔ; ^(jag)$=j ɑː; ^(är)$=ɛ; ^(det)$=d eː; ^(de)$=d ɔ m; ^(dem)$=d ɔ m; ^(mig)$=m eɪ; ^(dig)$=d eɪ; ^(sig)$=s eɪ; ^(någon)$=n oː n
            b=b; c=k; (c)[ei]=s; ck=k; ch=ʃ; d=d; ^(dj)=j; f=f; g=ɡ; ^(g)[eiäöy]=j; gj=j; ng=ŋ; (gn)=ŋ n; (n)k=ŋ; h=h; ^(hj)=j; j=j; k=k; ^(k)[eiäöy]=ʃ; kj=ʃ; l=l; ^(lj)=j; m=m; n=n; p=p; q=k; r=r; rs=ʃ; s=s; sj=ʃ; skj=ʃ; stj=ʃ; ^(sk)[eiäöy]=ʃ; sch=ʃ; t=t; tj=ʃ; (tion)$=ʃ uː n; v=v; w=v; x=k s; z=s
        """,
        SungLanguage.Danish to """
            a=a; (a)CV=æ; å=ɔ; æ=ɛ; ø=ə; e=ɛ; (e)CV=eː; (e)$=ə; (er)$=ɐ; (e)n$=ə; (et)$=ə ð; (e)l$=ə; é=eː; i=i; o=o; (o)C$=ɔ; u=u; y=y; au=aʊ; ej=aɪ; eg=aɪ; øj=ɔ ɪ; øg=ɔ ɪ; av=aʊ; af=a
            ^(jeg)$=j aɪ; ^(og)$=ɔ; ^(det)$=d eː; ^(de)$=d iː; ^(er)$=ɛ; ^(mig)$=m aɪ; ^(dig)$=d aɪ; ^(sig)$=s aɪ; ^(men)$=m ɛ n; ^(den)$=d ɛ n; ^(ikke)$=e ɡ ə
            b=b; c=k; (c)[ei]=s; ch=ʃ; ck=ɡ; d=d; V(d)$=ð; V(d)e=ð; nd=n; ld=l; f=f; g=ɡ; V(g)$=; V(g)e=; ng=ŋ; (n)k=ŋ; h=h; ^(hv)=v; ^(hj)=j; j=j; k=k; kk=ɡ; l=l; m=m; n=n; p=p; pp=b; q=k; r=ʁ; V(r)$=ɐ; V(r)C=ɐ; s=s; sj=ʃ; t=t; tt=d; v=v; V(v)$=ʊ; V(v)C=ʊ; w=v; x=k s; z=s
        """,
        SungLanguage.Norwegian to """
            a=a; (a)CV=ɑː; å=oː; æ=æ; ø=ə; e=ɛ; ee=eː; (e)CV=eː; (e)$=ə; (e)r$=ə; (e)n$=ə; (et)$=ə; (e)l$=ə; é=eː; i=ɪ; (i)CV=iː; (i)$=iː; o=ɔ; (o)CV=uː; (o)$=uː; u=ʊ; (u)CV=uː; (u)$=uː; y=y; au=aʊ; ei=eɪ; eg=eɪ; øy=ɔ ɪ
            ^(og)$=ɔ; ^(jeg)$=j eɪ; ^(det)$=d eː; ^(de)$=d iː; ^(er)$=æ r; ^(meg)$=m eɪ; ^(deg)$=d eɪ; ^(seg)$=s eɪ; ^(den)$=d ɛ n; ^(men)$=m ɛ n; (ig)$=i; (lig)$=l i
            b=b; c=k; (c)[ei]=s; ck=k; d=d; r(d)$=; l(d)$=; n(d)$=; f=f; g=ɡ; ^(g)[iy]=j; gj=j; ng=ŋ; (gn)=ŋ n; (n)k=ŋ; h=h; ^(hv)=v; ^(hj)=j; j=j; k=k; ^(k)[iy]=ç; kj=ç; l=l; m=m; n=n; p=p; q=k; r=r; rs=ʃ; s=s; sj=ʃ; skj=ʃ; ^(sk)[iy]=ʃ; t=t; tj=ç; v=v; w=v; x=k s; z=s
        """,
        SungLanguage.Polish to """
            a=a; ą=ɔ̃; e=ɛ; ę=ɛ̃; (ę)$=ɛ; i=i; (i)V=j; o=ɔ; ó=u; u=u; y=ɪ; é=e
            b=b; (b)$=p; c=ts; ch=x; cz=tʃ; ć=tʃ; ci=tʃ i; (ci)V=tʃ; d=d; (d)$=t; dz=d z; dź=dʒ; dż=dʒ; dzi=dʒ i; (dzi)V=dʒ; f=f; g=ɡ; (g)$=k; h=x; j=j; k=k; l=l; ł=w; m=m; n=n; ń=ɲ; ni=ɲ i; (ni)V=ɲ; p=p; q=k; r=r; rz=ʒ; [pktc](rz)=ʃ
            s=s; ś=ʃ; si=ʃ i; (si)V=ʃ; sz=ʃ; t=t; v=v; w=v; (w)$=f; x=k s; z=z; (z)$=s; ź=ʒ; ż=ʒ; (ż)$=ʃ; zi=ʒ i; (zi)V=ʒ
        """,
        SungLanguage.Other to """
            a=a; ä=æ; â=a; e=e; ě=j e; ë=ə; ə=æ; i=i; ı=ɪ; (i)V=j; o=o; ö=ə; ő=ə; ø=ə; å=ɔ; u=u; ü=y; ű=y; ů=u; y=i; ai=aɪ; au=aʊ; ei=eɪ
            b=b; c=k; č=tʃ; ć=tʃ; ç=tʃ; ch=tʃ; d=d; đ=dʒ; dž=dʒ; f=f; g=ɡ; ğ=; h=h; j=j; k=k; l=l; ł=w; m=m; n=n; ň=ɲ; ñ=ɲ; ng=ŋ; p=p; q=k; r=r; ř=ʒ; s=s; š=ʃ; ş=ʃ; ś=ʃ; sh=ʃ; sz=ʃ; t=t; ts=ts; th=t; v=v; w=w; x=k s; z=z; ž=ʒ; ż=ʒ; ź=ʒ
        """,
    )

    /** Words whose spelling says little, and that songs are full of. */
    val ENGLISH_WORDS: Map<String, List<String>> = (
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
