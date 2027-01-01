package com.aroet.ikroguard

import com.aroet.ikroguard.data.vpn.DnsPacketParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardedResponseTest {

    private fun sampleQuery(): ByteArray {
        val name = byteArrayOf(
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(),
            'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00
        )
        val dns = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0x01, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0) +
            name + byteArrayOf(0x00, 0x01, 0x00, 0x01)
        val udpLen = 8 + dns.size
        val total = 20 + udpLen
        val header = byteArrayOf(
            0x45, 0x00, (total shr 8).toByte(), total.toByte(),
            0x12, 0x34, 0x00, 0x00,
            64, 17, 0x00, 0x00,
            10, 0, 0, 1,
            10, 200.toByte(), 1, 1
        )
        val udp = byteArrayOf(
            0xC0.toByte(), 0x00, 0x00, 0x35,
            (udpLen shr 8).toByte(), udpLen.toByte(), 0x00, 0x00
        )
        return header + udp + dns
    }

    @Test
    fun forwardedIpv4ResponseSwapsAddressesAndPorts() {
        val packet = sampleQuery()
        val query = DnsPacketParser.parseUdpDnsQuery(packet, packet.size)
        assertNotNull(query)
        query!!

        val answer = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0x81.toByte(), 0x80.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)
        val response = DnsPacketParser.createForwardedDnsResponse(query, answer, 0, answer.size)

        assertEquals(20 + 8 + answer.size, response.size)
        // source = original destination (10.200.1.1), destination = original source (10.0.0.1)
        assertEquals(10, response[12].toInt())
        assertEquals(200, response[13].toInt() and 0xFF)
        assertEquals(1, response[15].toInt())
        assertEquals(10, response[16].toInt())
        assertEquals(0, response[17].toInt())
        assertEquals(1, response[19].toInt())
        // source port 53, destination port 0xC000
        assertEquals(0x00, response[20].toInt())
        assertEquals(0x35, response[21].toInt())
        assertEquals(0xC0, response[22].toInt() and 0xFF)
        // payload copied verbatim
        assertEquals(0xAA, response[28].toInt() and 0xFF)

        // A valid IPv4 header checksums to 0xFFFF when summed including the checksum field
        var sum = 0
        for (i in 0 until 20 step 2) {
            sum += ((response[i].toInt() and 0xFF) shl 8) or (response[i + 1].toInt() and 0xFF)
        }
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        assertTrue(sum == 0xFFFF)
    }
}
