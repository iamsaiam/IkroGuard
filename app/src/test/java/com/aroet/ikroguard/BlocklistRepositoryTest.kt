package com.aroet.ikroguard

import com.aroet.ikroguard.util.BlocklistEntryParser
import com.aroet.ikroguard.util.VpnUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocklistRepositoryTest {

    @Test
    fun testDomainSanitization() {
        assertEquals("example.com", VpnUtils.sanitizeDomain("example.com."))
        assertEquals("example.com", VpnUtils.sanitizeDomain("https://www.example.com/path"))
        assertEquals("pornhub.com", VpnUtils.sanitizeDomain("  PORNHUB.COM.  "))
        assertEquals("test.org", VpnUtils.sanitizeDomain("http://test.org:8080/index.html"))
    }

    @Test
    fun testIsValidDomain() {
        assertTrue(VpnUtils.isValidDomain("example.com"))
        assertTrue(VpnUtils.isValidDomain("sub.domain.co.uk"))
        assertTrue(VpnUtils.isValidDomain("pornhub.com."))
        assertFalse(VpnUtils.isValidDomain("invalid_domain"))
        assertFalse(VpnUtils.isValidDomain(""))
    }

    @Test
    fun testCleanDomainsNotBlockedBySubstrings() {
        val sussex = VpnUtils.sanitizeDomain("sussex.gov.uk")
        val massexpenses = VpnUtils.sanitizeDomain("massexpenses.com")

        assertEquals("sussex.gov.uk", sussex)
        assertEquals("massexpenses.com", massexpenses)
    }
    @Test
    fun blocklistParserAcceptsHostnamesAndHostsFileRows() {
        assertEquals("example.com", BlocklistEntryParser.parse("example.com"))
        assertEquals("example.com", BlocklistEntryParser.parse("*.example.com"))
        assertEquals("example.xn--p1ai", BlocklistEntryParser.parse("example.xn--p1ai"))
        assertEquals("ads.example.com", BlocklistEntryParser.parse("0.0.0.0 ads.example.com # ad server"))
        assertEquals("ads.example.com", BlocklistEntryParser.parse("127.0.0.1 ads.example.com"))
    }

    @Test
    fun blocklistParserRejectsUrlPathsInsteadOfBlockingWholeHost() {
        assertEquals(null, BlocklistEntryParser.parse("connect.facebook.net/en_US/fbevents.js"))
        assertEquals(null, BlocklistEntryParser.parse("graph.facebook.com/v12.0/dialog/oauth"))
        assertEquals(null, BlocklistEntryParser.parse("bit.ly/ads"))
        assertEquals(null, BlocklistEntryParser.parse("https://example.com/ads.js"))
        assertEquals(null, BlocklistEntryParser.parse("not_a_valid_domain"))
    }

    @Test
    fun blocklistParserAcceptsPlainDomainFeedsAndSubdomainWildcards() {
        val adult = BlocklistEntryParser.parse("example-adult.test")
        val wildcard = BlocklistEntryParser.parse("*.tracker.example.test")
        assertEquals("example-adult.test", adult)
        assertEquals("tracker.example.test", wildcard)
        assertTrue(com.aroet.ikroguard.util.DomainMatcher.isInSet("cdn.tracker.example.test", setOf(wildcard!!)))
    }

    @Test
    fun blocklistParserRejectsAdblockRuleSyntaxAndIpOnlyRows() {
        assertEquals(null, BlocklistEntryParser.parse("||ads.example.com^"))
        assertEquals(null, BlocklistEntryParser.parse("0.0.0.0"))
        assertEquals(null, BlocklistEntryParser.parse("example.com/path"))
    }

}
