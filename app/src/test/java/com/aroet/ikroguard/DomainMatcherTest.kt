package com.aroet.ikroguard

import com.aroet.ikroguard.data.model.DnsProvider
import com.aroet.ikroguard.util.DomainMatcher
import com.aroet.ikroguard.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainMatcherTest {

    @Test
    fun parentDomainsMatchButBareTldDoesNot() {
        val set = setOf("example.com", "com")
        assertTrue(DomainMatcher.isInSet("example.com", set))
        assertTrue(DomainMatcher.isInSet("cdn.static.example.com", set))
        assertFalse(DomainMatcher.isInSet("other.com", set))
        assertFalse(DomainMatcher.isInSet("example.org", set))
    }

    @Test
    fun adultKeywordsBlockKnownBrands() {
        assertTrue(DomainMatcher.matchesAdultKeywords("pornhub.com"))
        assertTrue(DomainMatcher.matchesAdultKeywords("cdn.xvideos-cdn.com"))
        assertTrue(DomainMatcher.matchesAdultKeywords("something.xxx"))
        assertTrue(DomainMatcher.matchesAdultKeywords("free-sex.example.org"))
        assertTrue(DomainMatcher.matchesAdultKeywords("cams.com"))
    }

    @Test
    fun adultKeywordsDoNotBlockInnocentSites() {
        assertFalse(DomainMatcher.matchesAdultKeywords("sussex.gov.uk"))
        assertFalse(DomainMatcher.matchesAdultKeywords("essex.ac.uk"))
        assertFalse(DomainMatcher.matchesAdultKeywords("massexpenses.com"))
        assertFalse(DomainMatcher.matchesAdultKeywords("fuqua.duke.edu"))
        assertFalse(DomainMatcher.matchesAdultKeywords("scams.org"))
        assertFalse(DomainMatcher.matchesAdultKeywords("wikipedia.org"))
    }

    @Test
    fun adKeywordMatching() {
        assertTrue(DomainMatcher.matchesAdKeywords("pagead2.googlesyndication.com"))
        assertTrue(DomainMatcher.matchesAdKeywords("ad.doubleclick.net"))
        assertTrue(DomainMatcher.matchesAdKeywords("ouo.io"))
        assertFalse(DomainMatcher.matchesAdKeywords("bet365.com"))
        assertFalse(DomainMatcher.matchesAdKeywords("youou.example.com"))
        assertFalse(DomainMatcher.matchesAdKeywords("github.com"))
    }

    @Test
    fun dnsProviderChainStartsWithSelectionAndHasNoDuplicates() {
        val chain = DnsProvider.GOOGLE.upstreamChain()
        assertEquals("8.8.8.8", chain.first())
        assertEquals(chain.size, chain.distinct().size)
        assertEquals(DnsProvider.ADGUARD_FAMILY, DnsProvider.fromId("unknown"))
        assertEquals(DnsProvider.QUAD9, DnsProvider.fromId("quad9"))
    }

    @Test
    fun formattersProduceCompactText() {
        assertEquals("950", Formatters.compactCount(950))
        assertEquals("1.2K", Formatters.compactCount(1_240))
        assertEquals("3K", Formatters.compactCount(3_000))
        assertEquals("3.4M", Formatters.compactCount(3_400_000))
        assertEquals("02:05", Formatters.duration(125))
        assertEquals("1:02:05", Formatters.duration(3725))
    }
    @Test
    fun adultFilterMatchesExpandedKnownAdultDomainsAndTheirSubdomains() {
        val adultDomains = setOf("pornhub.com", "xvideos.com", "onlyfans.com", "chaturbate.com")
        assertTrue(DomainMatcher.isInSet("www.pornhub.com", adultDomains))
        assertTrue(DomainMatcher.isInSet("static.xvideos.com", adultDomains))
        assertTrue(DomainMatcher.isInSet("api.onlyfans.com", adultDomains))
        assertTrue(DomainMatcher.isInSet("cdn.chaturbate.com", adultDomains))
        assertFalse(DomainMatcher.isInSet("example.com", adultDomains))
    }

    @Test
    fun adultMatcherAvoidsCommonBenignSubstringFalsePositives() {
        assertFalse(DomainMatcher.matchesAdultKeywords("sussex.gov.uk"))
        assertFalse(DomainMatcher.matchesAdultKeywords("adultlearning.org"))
        assertFalse(DomainMatcher.matchesAdultKeywords("essex.ac.uk"))
    }

    @Test
    fun exactWhitelistDoesNotAllowEverySubdomain() {
        val whitelist = setOf("amazon.com", "play.google.com")
        assertTrue(DomainMatcher.isExactInSet("amazon.com", whitelist))
        assertTrue(DomainMatcher.isExactInSet("play.google.com", whitelist))
        assertFalse(DomainMatcher.isExactInSet("mads.amazon.com", whitelist))
        assertFalse(DomainMatcher.isExactInSet("ads.play.google.com", whitelist))
    }

    @Test
    fun cleanBrowsingFamilyUsesOnlyFamilyResolvers() {
        val chain = DnsProvider.CLEANBROWSING_FAMILY.upstreamChain()
        assertEquals(listOf("185.228.168.168", "185.228.169.168"), chain.take(2))
        assertTrue(chain.contains("1.1.1.3"))
        assertTrue(chain.contains("94.140.14.15"))
        assertFalse(chain.contains("8.8.8.8"))
        assertFalse(chain.contains("1.1.1.1"))
    }

}
