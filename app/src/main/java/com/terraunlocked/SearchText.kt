package com.terraunlocked

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Text comparison for search: scripts, accents, alternative spellings and typing mistakes. */
internal object SearchText {
    private val cyrillic=mapOf(
        'а' to "a",'б' to "b",'в' to "v",'г' to "g",'д' to "d",'ђ' to "dj",'е' to "e",'ё' to "e",'ж' to "z",'з' to "z",
        'и' to "i",'і' to "i",'й' to "j",'ј' to "j",'к' to "k",'л' to "l",'љ' to "lj",'м' to "m",'н' to "n",'њ' to "nj",
        'о' to "o",'п' to "p",'р' to "r",'с' to "s",'т' to "t",'ћ' to "c",'у' to "u",'ф' to "f",'х' to "h",'ц' to "c",
        'ч' to "c",'џ' to "dz",'ш' to "s",'щ' to "sc",'ъ' to "",'ы' to "y",'ь' to "",'э' to "e",'ю' to "ju",'я' to "ja")
    private val latin=mapOf('đ' to "dj",'ß' to "ss",'æ' to "ae",'œ' to "oe",'ø' to "o",'ł' to "l",'ı' to "i",'ð' to "d",'þ' to "th")
    private val arabic=mapOf('أ' to 'ا','إ' to 'ا','آ' to 'ا','ة' to 'ه','ى' to 'ي')
    /** Words that say little about a place on their own. */
    private val weak=setOf("the","al","el","of","and","de","la","le","ul","ulica","street","st","road","rd")

    /** Lower case without accents, with Cyrillic as Latin and the usual Arabic letter variants merged. */
    fun normalize(raw:String):String {
        val out=StringBuilder(raw.length)
        for(c in Normalizer.normalize(raw.lowercase(java.util.Locale.ROOT).map {latin[it] ?: it.toString()}.joinToString(""),
            Normalizer.Form.NFC)) {
            val mapped=cyrillic[c]
            when {
                mapped!=null -> out.append(mapped)
                c in arabic -> out.append(arabic[c])
                c=='\'' || c=='’' || c=='`' -> Unit
                c.isLetterOrDigit() -> Normalizer.normalize(c.toString(),Normalizer.Form.NFD).forEach {
                    if(Character.getType(it)!=Character.NON_SPACING_MARK.toInt())out.append(it)
                }
                Character.getType(c)==Character.NON_SPACING_MARK.toInt() -> Unit
                else -> out.append(' ')
            }
        }
        return out.toString().trim().replace(Regex(" +")," ")
    }

    fun tokens(raw:String):List<String> = normalize(raw).split(' ').filter {it.isNotEmpty()}

    /** Edits needed between two words, counting a swap of neighbours as one. Stops above [limit]. */
    fun distance(a:String,b:String,limit:Int=2):Int {
        if(a==b)return 0
        if(abs(a.length-b.length)>limit)return limit+1
        var before=IntArray(b.length+1)
        var previous=IntArray(b.length+1) {it}
        for(i in 1..a.length) {
            val row=IntArray(b.length+1)
            row[0]=i
            var best=i
            for(j in 1..b.length) {
                val cost=if(a[i-1]==b[j-1])0 else 1
                row[j]=min(min(row[j-1]+1,previous[j]+1),previous[j-1]+cost)
                if(i>1 && j>1 && a[i-1]==b[j-2] && a[i-2]==b[j-1])row[j]=min(row[j],before[j-2]+1)
                best=min(best,row[j])
            }
            if(best>limit)return limit+1
            before=previous
            previous=row
        }
        return previous[b.length]
    }

    fun allowedTypos(length:Int)=when {length<4->0;length<8->1;else->2}

    /** 0-1 for one typed word against one word of a name. The last typed word may be unfinished. */
    fun word(typed:String,name:String,unfinished:Boolean):Float {
        if(typed==name)return 1f
        if(name.startsWith(typed) && (unfinished || typed.length>=4))return .9f
        val allowed=allowedTypos(typed.length)
        if(allowed==0)return 0f
        val edits=distance(typed,name,allowed)
        if(edits<=allowed)return .84f-.14f*edits
        if(unfinished && name.length>typed.length && typed.length>=5 &&
            distance(typed,name.take(typed.length),1)<=1)return .62f
        return 0f
    }

    /**
     * How well [query] describes a place, 0-1. Words may match the name or, for less, the address.
     * An exact name wins over a longer name that only contains the words.
     */
    fun score(query:List<String>,title:String,address:String=""):Float {
        if(query.isEmpty())return 0f
        val name=tokens(title)
        if(name.isEmpty())return 0f
        val context=tokens(address)
        var total=0f
        var weights=0f
        var used=0
        query.forEachIndexed {i,typed->
            val last=i==query.lastIndex
            val weight=if(typed in weak)0.25f else 1f
            val inName=name.maxOf {word(typed,it,last)}
            val inContext=if(context.isEmpty())0f else context.maxOf {word(typed,it,last)}*.85f
            if(inName>=.6f && inName>=inContext)used++
            total+=max(inName,inContext)*weight
            weights+=weight
        }
        // "burjkhalifa" and "Burj Khalifa" are the same words.
        val joined=if(query.joinToString("")==name.joinToString(""))1f else 0f
        val coverage=max(total/weights,joined)
        val completeness=max(min(1f,used/name.size.toFloat()),joined)
        return coverage*(.82f+.18f*completeness)
    }

    /** Replaces mistyped words by the closest word of [vocabulary]; null when there is nothing to correct. */
    fun correct(query:List<String>,vocabulary:Set<String>):String? {
        var changed=false
        val words=query.map {typed->
            if(typed in vocabulary || typed.length<4 || typed.any(Char::isDigit))return@map typed
            val allowed=allowedTypos(typed.length)
            val best=vocabulary.asSequence().filter {abs(it.length-typed.length)<=allowed}
                .map {it to distance(typed,it,allowed)}.filter {it.second<=allowed}.minByOrNull {it.second}
            if(best==null)typed else {changed=true;best.first}
        }
        return if(changed)words.joinToString(" ") else null
    }

    /** Serbian Latin to Cyrillic. Many streets are mapped only in the local script. */
    fun serbianCyrillic(raw:String):String? {
        val pairs=listOf("lj" to "љ","nj" to "њ","dž" to "џ","dj" to "ђ")
        val single=mapOf('a' to 'а','b' to 'б','v' to 'в','g' to 'г','d' to 'д','đ' to 'ђ','e' to 'е','ž' to 'ж','z' to 'з',
            'i' to 'и','j' to 'ј','k' to 'к','l' to 'л','m' to 'м','n' to 'н','o' to 'о','p' to 'п','r' to 'р','s' to 'с',
            't' to 'т','ć' to 'ћ','u' to 'у','f' to 'ф','h' to 'х','c' to 'ц','č' to 'ч','š' to 'ш')
        val text=raw.trim().lowercase(java.util.Locale.ROOT)
        if(text.none {it in single})return null
        val out=StringBuilder()
        var i=0
        while(i<text.length) {
            val pair=pairs.firstOrNull {text.startsWith(it.first,i)}
            if(pair!=null){out.append(pair.second);i+=2;continue}
            val c=text[i++]
            if(c.isLetter())out.append(single[c] ?: return null) else out.append(c)
        }
        return out.toString()
    }
}
