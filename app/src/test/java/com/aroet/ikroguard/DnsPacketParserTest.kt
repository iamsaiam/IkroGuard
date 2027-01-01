package com.aroet.ikroguard

import com.aroet.ikroguard.data.vpn.DnsPacketParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class DnsPacketParserTest {

    @Test
    fun testParseUdpDnsQueryIpv4() {
        val packet = byteArrayOf(
            0x45.toByte(), 0x00, 0x00, 0x39,
            0x12.toByte(), 0x34, 0x00, 0x00,
            64, 17, 0x00, 0x00,
            10, 0, 0, 1,
            10, 200.toByte(), 1, 1,
            0xC0.toByte(), 0x00, 0x00, 0x35,
            0x00, 0x25, 0x00, 0x00,
            0xAA.toByte(), 0xBB.toByte(),
            0x01, 0x00,
            0x00, 0x01,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00,
            0x00, 0x01,
            0x00, 0x01
        )

        val query = DnsPacketParser.parseUdpDnsQuery(packet, packet.size)

        assertNotNull(query)
        assertEquals(4, query?.ipVersion)
        assertEquals(20, query?.ipHeaderLen)
        assertEquals(0xAABB, query?.transactionId)
        assertEquals("example.com", query?.qName)
        assertEquals(1, query?.qType)
    }

    @Test
    fun testFragmentedIpPacketRejected() {
        val fragPacket = byteArrayOf(
            0x45.toByte(), 0x00, 0x00, 0x39,
            0x12.toByte(), 0x34, 0x20.toByte(), 0x00,
            64, 17, 0x00, 0x00,
            10, 0, 0, 1,
            10, 200.toByte(), 1, 1,
            0xC0.toByte(), 0x00, 0x00, 0x35,
            0x00, 0x25, 0x00, 0x00,
            0xAA.toByte(), 0xBB.toByte(),
            0x01, 0x00,
            0x00, 0x01,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00,
            0x00, 0x01,
            0x00, 0x01
        )

        val query = DnsPacketParser.parseUdpDnsQuery(fragPacket, fragPacket.size)
        assertNull(query)
    }

    @Test
    fun testCreateSinkholeDnsResponseIpv4() {
        val rawBuffer = byteArrayOf(
            0x45.toByte(), 0x00, 0x00, 0x39, 0x12, 0x34, 0x00, 0x00, 64, 17, 0x00, 0x00, 10, 0, 0, 1, 10, 200.toByte(), 1, 1,
            0xC0.toByte(), 0x00, 0x00, 0x35, 0x00, 0x25, 0x00, 0x00,
            0xAA.toByte(), 0xBB.toByte(), 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00, 0x00, 0x01, 0x00, 0x01
        )

        val mockQuery = DnsPacketParser.ParsedDnsQuery(
            ipVersion = 4,
            ipHeaderLen = 20,
            srcIp = byteArrayOf(10, 0, 0, 1),
            dstIp = byteArrayOf(10, 200.toByte(), 1, 1),
            srcPort = 49152,
            dstPort = 53,
            transactionId = 0xAABB,
            qName = "example.com",
            qType = 1, // Type A
            qClass = 1,
            questionStart = 40,
            questionLen = 17,
            rawBuffer = rawBuffer,
            packetLength = rawBuffer.size
        )

        val response = DnsPacketParser.createSinkholeDnsResponse(mockQuery)

        assertNotNull(response)
        assertTrue(response.size > rawBuffer.size)
        assertEquals(0xAA.toByte(), response[28])
        assertEquals(0xBB.toByte(), response[29])
        assertEquals(0x81.toByte(), response[30])
        assertEquals(0x80.toByte(), response[31])
    }

    @Test
    fun testCreateServfailDnsResponse() {
        val rawBuffer = byteArrayOf(
            0x45.toByte(), 0x00, 0x00, 0x39, 0x12, 0x34, 0x00, 0x00, 64, 17, 0x00, 0x00, 10, 0, 0, 1, 10, 200.toByte(), 1, 1,
            0xC0.toByte(), 0x00, 0x00, 0x35, 0x00, 0x25, 0x00, 0x00,
            0xAA.toByte(), 0xBB.toByte(), 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00, 0x00, 0x01, 0x00, 0x01
        )

        val mockQuery = DnsPacketParser.ParsedDnsQuery(
            ipVersion = 4,
            ipHeaderLen = 20,
            srcIp = byteArrayOf(10, 0, 0, 1),
            dstIp = byteArrayOf(10, 200.toByte(), 1, 1),
            srcPort = 49152,
            dstPort = 53,
            transactionId = 0xAABB,
            qName = "example.com",
            qType = 1,
            qClass = 1,
            questionStart = 40,
            questionLen = 17,
            rawBuffer = rawBuffer,
            packetLength = rawBuffer.size
        )

        val servfailResponse = DnsPacketParser.createServfailDnsResponse(mockQuery)
        assertNotNull(servfailResponse)
        // Verify Flags = 0x8182 (SERVFAIL RCODE = 2)
        assertEquals(0x81.toByte(), servfailResponse[30])
        assertEquals(0x82.toByte(), servfailResponse[31])
    }

    @Test
    fun testCreateSafeSearchDnsResponse() {
        val rawBuffer = byteArrayOf(
            0x45.toByte(), 0x00, 0x00, 0x39, 0x12, 0x34, 0x00, 0x00, 64, 17, 0x00, 0x00, 10, 0, 0, 1, 10, 200.toByte(), 1, 1,
            0xC0.toByte(), 0x00, 0x00, 0x35, 0x00, 0x25, 0x00, 0x00,
            0xAA.toByte(), 0xBB.toByte(), 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x06, 'g'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 'g'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00, 0x00, 0x01, 0x00, 0x01
        )

        val mockQuery = DnsPacketParser.ParsedDnsQuery(
            ipVersion = 4,
            ipHeaderLen = 20,
            srcIp = byteArrayOf(10, 0, 0, 1),
            dstIp = byteArrayOf(10, 200.toByte(), 1, 1),
            srcPort = 49152,
            dstPort = 53,
            transactionId = 0xAABB,
            qName = "google.com",
            qType = 1,
            qClass = 1,
            questionStart = 40,
            questionLen = 16,
            rawBuffer = rawBuffer,
            packetLength = rawBuffer.size
        )

        val safeResponse = DnsPacketParser.createSafeSearchDnsResponse(mockQuery, "216.239.38.120")
        assertNotNull(safeResponse)
        assertTrue(safeResponse.size > rawBuffer.size)
    }

    @Test
    fun testMalformedPacketReturnsNull() {
        val garbage = byteArrayOf(0x00, 0x01, 0x02, 0x03)
        val query = DnsPacketParser.parseUdpDnsQuery(garbage, garbage.size)
        assertNull(query)
    }
    @Test
    fun parsesIpv4WithOptionsAndUsesActualUdpOffset() {
        val dns = dnsQuery("example.com", 1)
        val packet = ByteArray(24 + 8 + dns.size)
        packet[0] = 0x46
        packet[2] = (packet.size ushr 8).toByte()
        packet[3] = packet.size.toByte()
        packet[8] = 64
        packet[9] = 17
        packet[12] = 10
        packet[15] = 1
        packet[16] = 10
        packet[17] = 200.toByte()
        packet[18] = 1
        packet[19] = 1
        packet[24] = 0xC0.toByte()
        packet[25] = 0x00
        packet[26] = 0
        packet[27] = 53
        val udpLength = 8 + dns.size
        packet[28] = (udpLength ushr 8).toByte()
        packet[29] = udpLength.toByte()
        System.arraycopy(dns, 0, packet, 32, dns.size)

        val parsed = DnsPacketParser.parseUdpDnsQuery(packet, packet.size)
        assertNotNull(parsed)
        assertEquals(20, parsed?.ipHeaderLen) // normalized response header
        assertEquals(24, parsed?.udpOffset)
        assertEquals("example.com", parsed?.qName)
        val response = DnsPacketParser.createSinkholeDnsResponse(parsed!!)
        assertEquals(0x45.toByte(), response[0])
        assertEquals(17, response[9].toInt() and 0xFF) // IP protocol is UDP
    }

    @Test
    fun parsesIpv6DestinationOptionsHeader() {
        val dns = dnsQuery("example.com", 28)
        val udpLength = 8 + dns.size
        val payloadLength = 8 + udpLength
        val packet = ByteArray(40 + payloadLength)
        packet[0] = 0x60
        packet[4] = (payloadLength ushr 8).toByte()
        packet[5] = payloadLength.toByte()
        packet[6] = 60 // Destination Options
        packet[7] = 64
        for (i in 0 until 16) {
            packet[8 + i] = (i + 1).toByte()
            packet[24 + i] = (i + 17).toByte()
        }
        packet[40] = 17 // UDP follows extension header
        packet[41] = 0 // 8-byte extension header
        packet[48] = 0xC0.toByte()
        packet[49] = 0x00
        packet[50] = 0
        packet[51] = 53
        packet[52] = (udpLength ushr 8).toByte()
        packet[53] = udpLength.toByte()
        packet[54] = 0x12
        packet[55] = 0x34 // IPv6 UDP checksum must be non-zero
        System.arraycopy(dns, 0, packet, 56, dns.size)

        val parsed = DnsPacketParser.parseUdpDnsQuery(packet, packet.size)
        assertNotNull(parsed)
        assertEquals(6, parsed?.ipVersion)
        assertEquals(40, parsed?.ipHeaderLen)
        assertEquals(48, parsed?.udpOffset)
        assertEquals("example.com", parsed?.qName)
    }

    @Test
    fun rejectsIpv6FragmentHeader() {
        val packet = ByteArray(40 + 8 + 8 + 12)
        packet[0] = 0x60
        packet[4] = 0
        packet[5] = 28
        packet[6] = 44 // Fragment header
        packet[40] = 17
        packet[41] = 0
        assertNull(DnsPacketParser.parseUdpDnsQuery(packet, packet.size))
    }

    @Test
    fun rejectsUdpLengthThatExceedsIpPayload() {
        val packet = ipv4PacketWithDns(dnsQuery("example.com", 1))
        packet[24] = 0x01
        packet[25] = 0x00 // UDP length 256, larger than the IPv4 payload
        assertNull(DnsPacketParser.parseUdpDnsQuery(packet, packet.size))
    }

    @Test
    fun validatesUpstreamResponseAgainstOriginalQuestion() {
        val raw = ipv4PacketWithDns(dnsQuery("example.com", 1))
        val query = DnsPacketParser.parseUdpDnsQuery(raw, raw.size)!!
        val good = dnsResponse("example.com", 1, query.transactionId)
        val wrongQuestion = dnsResponse("other.com", 1, query.transactionId)
        assertTrue(DnsPacketParser.isMatchingDnsResponse(query, good, good.size))
        assertFalse(DnsPacketParser.isMatchingDnsResponse(query, wrongQuestion, wrongQuestion.size))
    }

    @Test
    fun matchesUpstreamResponsePreservingWwwPrefix() {
        val raw = ipv4PacketWithDns(dnsQuery("www.example.com", 1))
        val query = DnsPacketParser.parseUdpDnsQuery(raw, raw.size)!!
        assertEquals("example.com", query.qName)
        assertEquals("www.example.com", query.rawQName)

        val good = dnsResponse("www.example.com", 1, query.transactionId)
        val stripped = dnsResponse("example.com", 1, query.transactionId)
        assertTrue(DnsPacketParser.isMatchingDnsResponse(query, good, good.size))
        assertFalse(DnsPacketParser.isMatchingDnsResponse(query, stripped, stripped.size))
    }

    @Test
    fun buildsTcpRstAckForIpv4Syn() {
        val syn = ByteArray(40)
        syn[0] = 0x45
        syn[2] = 0
        syn[3] = 40
        syn[8] = 64
        syn[9] = 6 // TCP
        syn[12] = 10; syn[13] = 200.toByte(); syn[14] = 1; syn[15] = 1
        syn[16] = 10; syn[17] = 200.toByte(); syn[18] = 1; syn[19] = 2
        // srcPort = 49152, dstPort = 853
        syn[20] = 0xC0.toByte(); syn[21] = 0x00
        syn[22] = 0x03; syn[23] = 0x55
        // seq = 100
        syn[24] = 0; syn[25] = 0; syn[26] = 0; syn[27] = 100
        // data offset = 5 (20 bytes), flags = SYN (0x02)
        syn[32] = 0x50
        syn[33] = 0x02

        val rst = DnsPacketParser.createTcpRstForSyn(syn, syn.size)
        assertNotNull(rst)
        rst!!
        assertEquals(40, rst.size)
        assertEquals(6, rst[9].toInt() and 0xFF)
        assertEquals(2, rst[15].toInt() and 0xFF) // src = 10.200.1.2
        assertEquals(1, rst[19].toInt() and 0xFF) // dst = 10.200.1.1
        assertEquals(0x03, rst[20].toInt() and 0xFF) // srcPort = 853
        assertEquals(0x55, rst[21].toInt() and 0xFF)
        assertEquals(0xC0, rst[22].toInt() and 0xFF) // dstPort = 49152
        assertEquals(101, rst[31].toInt() and 0xFF) // ack = seq + 1
        assertEquals(0x14, rst[33].toInt() and 0xFF) // RST + ACK

        // Non-SYN packet should be ignored
        syn[33] = 0x10 // ACK only
        assertNull(DnsPacketParser.createTcpRstForSyn(syn, syn.size))
    }

    @Test
    fun buildsTcpRstAckForIpv6Syn() {
        val syn = ByteArray(60)
        syn[0] = 0x60
        syn[4] = 0; syn[5] = 20 // TCP payload length
        syn[6] = 6 // TCP
        syn[7] = 64
        // src = fd00::1, dst = fd00::2
        syn[8] = 0xFD.toByte(); syn[23] = 1
        syn[24] = 0xFD.toByte(); syn[39] = 2
        // srcPort = 40000, dstPort = 853
        syn[40] = 0x9C.toByte(); syn[41] = 0x40
        syn[42] = 0x03; syn[43] = 0x55
        // seq = 42
        syn[47] = 42
        // data offset = 5, flags = SYN
        syn[52] = 0x50
        syn[53] = 0x02

        val rst = DnsPacketParser.createTcpRstForSyn(syn, syn.size)
        assertNotNull(rst)
        rst!!
        assertEquals(60, rst.size)
        assertEquals(6, rst[6].toInt() and 0xFF)
        assertEquals(2, rst[23].toInt() and 0xFF) // src = fd00::2
        assertEquals(1, rst[39].toInt() and 0xFF) // dst = fd00::1
        assertEquals(43, rst[51].toInt() and 0xFF) // ack = 43
        assertEquals(0x14, rst[53].toInt() and 0xFF) // RST + ACK
    }

    private fun dnsQuery(domain: String, qType: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val data = java.io.DataOutputStream(out)
        data.writeShort(0xAABB)
        data.writeShort(0x0100)
        data.writeShort(1)
        data.writeShort(0)
        data.writeShort(0)
        data.writeShort(0)
        domain.split('.').forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            data.writeByte(bytes.size)
            data.write(bytes)
        }
        data.writeByte(0)
        data.writeShort(qType)
        data.writeShort(1)
        return out.toByteArray()
    }

    private fun dnsResponse(domain: String, qType: Int, transactionId: Int): ByteArray {
        val query = dnsQuery(domain, qType)
        query[0] = (transactionId ushr 8).toByte()
        query[1] = transactionId.toByte()
        query[2] = 0x81.toByte()
        query[3] = 0x80.toByte()
        return query
    }

    private fun ipv4PacketWithDns(dns: ByteArray): ByteArray {
        val udpLength = 8 + dns.size
        val totalLength = 20 + udpLength
        val packet = ByteArray(totalLength)
        packet[0] = 0x45
        packet[2] = (totalLength ushr 8).toByte()
        packet[3] = totalLength.toByte()
        packet[8] = 64
        packet[9] = 17
        packet[12] = 10
        packet[15] = 1
        packet[16] = 10
        packet[17] = 200.toByte()
        packet[18] = 1
        packet[19] = 1
        packet[20] = 0xC0.toByte()
        packet[21] = 0
        packet[22] = 0
        packet[23] = 53
        packet[24] = (udpLength ushr 8).toByte()
        packet[25] = udpLength.toByte()
        System.arraycopy(dns, 0, packet, 28, dns.size)
        return packet
    }

}
