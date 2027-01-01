package com.aroet.ikroguard.util

/**
 * Pure (Android-free) domain matching helpers so the rules can be unit-tested on the JVM.
 * All functions expect an already sanitized, lower-case domain.
 */
object DomainMatcher {

    /** Exact hostname match, used for narrow built-in exceptions. */
    fun isExactInSet(domain: String, set: Set<String>): Boolean = domain in set

    /** Matches [domain] or any of its parent domains (never a bare TLD) against [set]. */
    fun isInSet(domain: String, set: Set<String>): Boolean {
        if (set.isEmpty() || domain.isEmpty()) return false
        var candidate = domain
        while (true) {
            if (set.contains(candidate)) return true
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
            if (candidate.indexOf('.') < 0) return false
        }
    }

    // Long, unambiguous brand/keyword fragments that can safely match anywhere inside a label.
    private val adultSubstringKeywords = arrayOf(
        "pornhub", "phncdn", "xvideo", "xhamster", "xnxx", "redtube", "youporn",
        "chaturbate", "stripchat", "bongacam", "brazzers", "hentai", "nsfw", "erotic",
        "adultfriend", "faphouse", "fapcat", "javhd", "missav", "spankbang", "eporner",
        "youjizz", "thumbzilla", "hqporner", "myfreecams", "onlyfans", "fansly",
        "naughtyamerica", "realitykings", "bangbros", "mofosex", "drtuber", "tnaflix",
        "vpornv", "porndig", "porntrex", "pornmd", "supjav", "javmost", "javlibrary",
        "javbus", "javdb", "sukebei", "fetlife"
    )

    // Short words: only matched as a whole label or when separated by a hyphen,
    // so "scams.org" or "fuqua.duke.edu" are NOT blocked.
    private val adultWholeWordKeywords = arrayOf(
        "porn", "porno", "sex", "xxx", "adult", "nude", "erotica", "camgirl", "playboy",
        "pussy", "milf", "taboo", "fetish", "beeg", "cam4", "cams", "fuq", "txxx", "jable"
    )

    private val adultTlds = arrayOf(".xxx", ".adult", ".porn", ".sex")

    private val adSubstringKeywords = arrayOf(
        "doubleclick", "googlesyndication", "googleadservices", "popads", "popcash",
        "clickadu", "adcash", "adsterra", "hilltopads", "ad-maven", "propellerads",
        "juicyads", "exoclick", "exosrv", "trafficjunky", "trafficfactory",
        "shorte", "adfly", "mgid", "revcontent", "taboola",
        "outbrain", "criteo", "vidoomy", "playwire", "seedtag", "linkvertise", "gplinks"
    )

    private val adWholeWordKeywords = arrayOf("ouo", "clck")

    private fun matchesWholeWord(label: String, word: String): Boolean {
        return label == word || label.startsWith("$word-") || label.endsWith("-$word")
    }

    fun matchesAdultKeywords(domain: String): Boolean {
        for (tld in adultTlds) {
            if (domain.endsWith(tld)) return true
        }
        val labels = domain.split('.')
        for (label in labels) {
            if (label.isEmpty()) continue
            for (kw in adultSubstringKeywords) {
                if (label.contains(kw)) return true
            }
            for (word in adultWholeWordKeywords) {
                if (matchesWholeWord(label, word)) return true
            }
        }
        return false
    }

    fun matchesAdKeywords(domain: String): Boolean {
        val labels = domain.split('.')
        for (label in labels) {
            if (label.isEmpty()) continue
            for (kw in adSubstringKeywords) {
                if (label.contains(kw)) return true
            }
            for (word in adWholeWordKeywords) {
                if (matchesWholeWord(label, word)) return true
            }
        }
        return false
    }
}
