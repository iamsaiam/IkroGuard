package com.aroet.ikroguard.data.vpn

import com.aroet.ikroguard.util.VpnUtils
import java.net.InetAddress
import java.nio.ByteBuffer

object DnsPacketParser {

    private const val IPV4_HEADER_MIN_LEN = 20
    private const val UDP_HEADER_LEN = 8
    private const val DNS_HEADER_LEN = 12
    private const val PROTOCOL_TCP = 6
    private const val PROTOCOL_UDP = 17
    private const val AH_PROTOCOL = 51
    private const val FRAGMENT_HEADER = 44

    data class ParsedDnsQuery(
        val ipVersion: Int, // 4 or 6
        val ipHeaderLen: Int,
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val transactionId: Int,
        val qName: String,
        val qType: Int,     // 1 = A, 28 = AAAA, etc.
        val qClass: Int,
        val questionStart: Int,
        val questionLen: Int,
        val rawBuffer: ByteArray,
        val packetLength: Int,
        /** Actual UDP offset in the captured packet (may follow IPv4 options / IPv6 extensions). */
        val udpOffset: Int = ipHeaderLen,
        /** Original wire QNAME (before stripping www.) for strict upstream response validation. */
        val rawQName: String = qName
    )

    fun parseUdpDnsQuery(packet: ByteArray, length: Int): ParsedDnsQuery? {
        if (length < IPV4_HEADER_MIN_LEN + UDP_HEADER_LEN + DNS_HEADER_LEN || length > packet.size) return null

        val buffer = ByteBuffer.wrap(packet, 0, length)
        val firstByte = buffer.get(0).toInt() and 0xFF
        val ipVersion = firstByte ushr 4
        val responseHeaderLen: Int
        val udpOffset: Int
        val ipEnd: Int
        val srcIp: ByteArray
        val dstIp: ByteArray

        when (ipVersion) {
            4 -> {
                val ihl = firstByte and 0x0F
                if (ihl < 5) return null
                val headerLen = ihl * 4
                if (length < headerLen + UDP_HEADER_LEN + DNS_HEADER_LEN) return null

                val totalLength = buffer.getShort(2).toInt() and 0xFFFF
                if (totalLength < headerLen + UDP_HEADER_LEN + DNS_HEADER_LEN || totalLength > length) return null

                // Any fragment (including a first fragment with MF set) is rejected because
                // this implementation intentionally does not perform IP reassembly.
                val fragmentFlags = buffer.getShort(6).toInt() and 0xFFFF
                if ((fragmentFlags and 0x3FFF) != 0) return null
                if ((buffer.get(9).toInt() and 0xFF) != PROTOCOL_UDP) return null

                srcIp = ByteArray(4)
                dstIp = ByteArray(4)
                buffer.position(12)
                buffer.get(srcIp)
                buffer.get(dstIp)

                responseHeaderLen = IPV4_HEADER_MIN_LEN // Responses are rebuilt without optional headers.
                udpOffset = headerLen
                ipEnd = totalLength
            }

            6 -> {
                val baseHeaderLen = 40
                if (length < baseHeaderLen + UDP_HEADER_LEN + DNS_HEADER_LEN) return null
                val payloadLength = buffer.getShort(4).toInt() and 0xFFFF
                // IPv6 jumbograms (payload length = 0) are not supported by this DNS tunnel.
                if (payloadLength < UDP_HEADER_LEN + DNS_HEADER_LEN || baseHeaderLen + payloadLength > length) return null

                srcIp = ByteArray(16)
                dstIp = ByteArray(16)
                buffer.position(8)
                buffer.get(srcIp)
                buffer.get(dstIp)

                val parsed = findIpv6UdpOffset(buffer, baseHeaderLen, baseHeaderLen + payloadLength) ?: return null
                udpOffset = parsed.first
                ipEnd = baseHeaderLen + payloadLength
                responseHeaderLen = baseHeaderLen // Responses use a fresh IPv6 base header.
            }

            else -> return null
        }

        if (udpOffset + UDP_HEADER_LEN + DNS_HEADER_LEN > ipEnd) return null
        buffer.position(udpOffset)
        val srcPort = buffer.short.toInt() and 0xFFFF
        val dstPort = buffer.short.toInt() and 0xFFFF
        // The TUN reader receives outbound requests. Do not treat packets sourced from port 53
        // as new client queries.
        if (dstPort != 53) return null

        val udpLen = buffer.short.toInt() and 0xFFFF
        val udpChecksum = buffer.short.toInt() and 0xFFFF
        if (ipVersion == 6 && udpChecksum == 0) return null
        if (udpLen < UDP_HEADER_LEN + DNS_HEADER_LEN || udpOffset + udpLen > ipEnd) return null

        val dnsStart = udpOffset + UDP_HEADER_LEN
        val dnsEnd = udpOffset + udpLen
        buffer.position(dnsStart)
        val transactionId = buffer.short.toInt() and 0xFFFF
        val flags = buffer.short.toInt() and 0xFFFF
        if ((flags and 0x8000) != 0) return null // response, not query
        if (((flags ushr 11) and 0x0F) != 0) return null // only standard QUERY opcode

        val questionCount = buffer.short.toInt() and 0xFFFF
        if (questionCount != 1) return null
        buffer.position(dnsStart + DNS_HEADER_LEN)

        val decodedName = decodeDnsName(packet, dnsStart + DNS_HEADER_LEN, dnsEnd, allowCompression = false) ?: return null
        val questionEnd = decodedName.first + 4
        if (questionEnd > dnsEnd) return null

        buffer.position(decodedName.first)
        val qType = buffer.short.toInt() and 0xFFFF
        val qClass = buffer.short.toInt() and 0xFFFF
        val questionStart = dnsStart + DNS_HEADER_LEN
        val questionLen = questionEnd - questionStart
        val sanitizedQName = VpnUtils.sanitizeDomain(decodedName.second)
        if (sanitizedQName.isBlank() || sanitizedQName.length > 253) return null

        return ParsedDnsQuery(
            ipVersion = ipVersion,
            ipHeaderLen = responseHeaderLen,
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            transactionId = transactionId,
            qName = sanitizedQName,
            qType = qType,
            qClass = qClass,
            questionStart = questionStart,
            questionLen = questionLen,
            rawBuffer = packet,
            packetLength = length,
            udpOffset = udpOffset,
            rawQName = decodedName.second
        )
    }

    /** Walk supported IPv6 extension headers and return the transport offset. Fragmented packets,
     * ESP, No-Next-Header and unknown extension chains are deliberately rejected. */
    private fun findIpv6UdpOffset(buffer: ByteBuffer, baseOffset: Int, packetEnd: Int): Pair<Int, Int>? =
        findIpv6TransportOffset(buffer, baseOffset, packetEnd, PROTOCOL_UDP)

    private fun findIpv6TransportOffset(
        buffer: ByteBuffer,
        baseOffset: Int,
        packetEnd: Int,
        targetProtocol: Int
    ): Pair<Int, Int>? {
        var nextHeader = buffer.get(6).toInt() and 0xFF
        var offset = baseOffset
        var traversed = 0

        while (nextHeader != targetProtocol) {
            if (++traversed > 8) return null
            if (offset + 2 > packetEnd) return null
            val followingHeader = buffer.get(offset).toInt() and 0xFF
            val headerLengthField = buffer.get(offset + 1).toInt() and 0xFF
            val headerLength = when (nextHeader) {
                0, 43, 60, 135, 139, 140 -> (headerLengthField + 1) * 8 // options / routing
                AH_PROTOCOL -> (headerLengthField + 2) * 4
                FRAGMENT_HEADER -> return null // no fragment reassembly
                else -> return null
            }
            if (headerLength < 8 || offset + headerLength > packetEnd) return null
            offset += headerLength
            nextHeader = followingHeader
        }
        return Pair(offset, nextHeader)
    }

    /** Decode a DNS QNAME, including safe compression-pointer traversal. Returns the byte offset
     * immediately after the encoded name in the original question and its expanded hostname. */
    private fun decodeDnsName(
        packet: ByteArray,
        start: Int,
        messageEnd: Int,
        allowCompression: Boolean = true
    ): Pair<Int, String>? {
        if (start < 0 || start >= messageEnd) return null
        val labels = ArrayList<String>()
        val visited = HashSet<Int>()
        var cursor = start
        var consumedEnd = -1
        var expandedLength = 0
        var jumps = 0

        while (true) {
            if (cursor < 0 || cursor >= messageEnd) return null
            val labelLength = packet[cursor].toInt() and 0xFF
            if (labelLength == 0) {
                if (consumedEnd == -1) consumedEnd = cursor + 1
                break
            }

            if ((labelLength and 0xC0) == 0xC0) {
                if (!allowCompression || cursor + 1 >= messageEnd) return null
                val pointer = ((labelLength and 0x3F) shl 8) or (packet[cursor + 1].toInt() and 0xFF)
                val dnsMessageStart = start - DNS_HEADER_LEN
                val pointerAddress = dnsMessageStart + pointer
                if (pointer < DNS_HEADER_LEN || pointerAddress >= cursor || pointerAddress >= messageEnd) return null
                if (consumedEnd == -1) consumedEnd = cursor + 2
                cursor = pointerAddress
                if (!visited.add(cursor) || ++jumps > 16) return null
                continue
            }

            if ((labelLength and 0xC0) != 0 || labelLength > 63 || cursor + 1 + labelLength > messageEnd) return null
            val labelBytes = packet.copyOfRange(cursor + 1, cursor + 1 + labelLength)
            if (labelBytes.any { (it.toInt() and 0xFF) !in 0x21..0x7E || it.toInt().toChar() == '.' }) return null
            val label = String(labelBytes, Charsets.US_ASCII).lowercase(java.util.Locale.ROOT)
            expandedLength += label.length + if (labels.isEmpty()) 0 else 1
            if (expandedLength > 253) return null
            labels.add(label)
            cursor += labelLength + 1
        }

        if (labels.isEmpty()) return null
        return Pair(consumedEnd, labels.joinToString("."))
    }

    /** Checks that an upstream DNS response belongs to the exact outstanding question. */
    fun isMatchingDnsResponse(query: ParsedDnsQuery, dnsPacket: ByteArray, length: Int): Boolean {
        if (length < DNS_HEADER_LEN || length > dnsPacket.size) return false
        val buffer = ByteBuffer.wrap(dnsPacket, 0, length)
        if ((buffer.getShort(0).toInt() and 0xFFFF) != query.transactionId) return false
        val flags = buffer.getShort(2).toInt() and 0xFFFF
        if ((flags and 0x8000) == 0 || ((flags ushr 11) and 0x0F) != 0) return false
        if ((buffer.getShort(4).toInt() and 0xFFFF) != 1) return false
        val decoded = decodeDnsName(dnsPacket, DNS_HEADER_LEN, length) ?: return false
        if (decoded.first + 4 > length) return false
        buffer.position(decoded.first)
        val responseType = buffer.short.toInt() and 0xFFFF
        val responseClass = buffer.short.toInt() and 0xFFFF
        return decoded.second.equals(query.rawQName, ignoreCase = true) &&
            responseType == query.qType && responseClass == query.qClass
    }

    /**
     * Builds a binary UDP DNS Response packet returning 0.0.0.0 (A), :: (AAAA),
     * or NXDOMAIN (RCODE = 3) for unsupported query types.
     */
    fun createSinkholeDnsResponse(query: ParsedDnsQuery): ByteArray {
        val isTypeA = (query.qType == 1)
        val isTypeAAAA = (query.qType == 28)

        val answerRecordLen = when {
            isTypeA -> 16    // Pointer (2) + Type (2) + Class (2) + TTL (4) + RdLen (2) + 0.0.0.0 (4) = 16
            isTypeAAAA -> 28 // Pointer (2) + Type (2) + Class (2) + TTL (4) + RdLen (2) + :: (16) = 28
            else -> 0        // NXDOMAIN (No answer section)
        }

        val dnsPayloadLen = DNS_HEADER_LEN + query.questionLen + answerRecordLen
        val totalUdpLen = UDP_HEADER_LEN + dnsPayloadLen
        val totalPacketLen = query.ipHeaderLen + totalUdpLen

        val responseBytes = ByteArray(totalPacketLen)
        val buffer = ByteBuffer.wrap(responseBytes)

        // 1. IP Header Construction
        if (query.ipVersion == 4) {
            buffer.put(0x45.toByte()) // IPv4, IHL = 5
            buffer.put(0x00.toByte()) // TOS
            buffer.putShort(totalPacketLen.toShort())
            buffer.putShort(0x1234.toShort()) // ID
            buffer.putShort(0x0000.toShort()) // Flags
            buffer.put(64.toByte()) // TTL
            buffer.put(PROTOCOL_UDP.toByte())
            buffer.putShort(0x0000.toShort()) // Checksum placeholder
            buffer.put(query.dstIp) // Swap Src <-> Dst
            buffer.put(query.srcIp)

            val ipChecksum = calculateChecksum(responseBytes, 0, query.ipHeaderLen)
            buffer.putShort(10, ipChecksum)
        } else {
            // IPv6 Header
            buffer.put(0x60.toByte())
            buffer.put(0x00.toByte())
            buffer.putShort(0x0000.toShort())
            buffer.putShort(totalUdpLen.toShort())
            buffer.put(PROTOCOL_UDP.toByte()) // Next Header = UDP
            buffer.put(64.toByte()) // Hop Limit
            buffer.put(query.dstIp) // Swap Src <-> Dst
            buffer.put(query.srcIp)
        }

        // 2. UDP Header Construction
        val udpStart = query.ipHeaderLen
        buffer.position(udpStart)
        buffer.putShort(query.dstPort.toShort()) // Source port = 53
        buffer.putShort(query.srcPort.toShort()) // Dest port
        buffer.putShort(totalUdpLen.toShort())
        buffer.putShort(0x0000.toShort()) // UDP Checksum placeholder

        // 3. DNS Header Construction
        val dnsStart = udpStart + UDP_HEADER_LEN
        buffer.position(dnsStart)

        buffer.putShort(query.transactionId.toShort())

        if (isTypeA || isTypeAAAA) {
            buffer.putShort(0x8180.toInt().toShort()) // Flags: Standard response, No error
            buffer.putShort(1.toShort()) // Questions = 1
            buffer.putShort(1.toShort()) // Answer RRs = 1
        } else {
            buffer.putShort(0x8183.toInt().toShort()) // Flags: Standard response, NXDOMAIN (RCODE 3)
            buffer.putShort(1.toShort()) // Questions = 1
            buffer.putShort(0.toShort()) // Answer RRs = 0
        }

        buffer.putShort(0.toShort()) // Authority RRs = 0
        buffer.putShort(0.toShort()) // Additional RRs = 0 (Clean EDNS strip)

        // Copy ONLY the parsed Question section
        val questionStartInResponse = dnsStart + DNS_HEADER_LEN
        System.arraycopy(query.rawBuffer, query.questionStart, responseBytes, questionStartInResponse, query.questionLen)

        // Append Answer Section if A or AAAA
        if (isTypeA || isTypeAAAA) {
            val answerStart = questionStartInResponse + query.questionLen
            buffer.position(answerStart)

            // Name pointer to question qname (0xC00C)
            buffer.putShort(0xC00C.toShort())

            if (isTypeAAAA) {
                // AAAA Record (IPv6) -> :: (16 zeros)
                buffer.putShort(28.toShort()) // Type AAAA
                buffer.putShort(1.toShort())  // Class IN
                buffer.putInt(300)            // TTL 300s
                buffer.putShort(16.toShort()) // Data length = 16 bytes
                buffer.put(ByteArray(16))     // :: sinkhole IP
            } else {
                // A Record (IPv4) -> 0.0.0.0
                buffer.putShort(1.toShort())  // Type A
                buffer.putShort(1.toShort())  // Class IN
                buffer.putInt(300)            // TTL 300s
                buffer.putShort(4.toShort())  // Data length = 4 bytes
                buffer.put(byteArrayOf(0, 0, 0, 0)) // 0.0.0.0 sinkhole IP
            }
        }

        // Calculate IPv6 UDP Checksum if IPv6
        if (query.ipVersion == 6) {
            val udpChecksum = calculateIpv6UdpChecksum(
                srcIp = query.dstIp,
                dstIp = query.srcIp,
                udpLen = totalUdpLen,
                udpPayload = responseBytes,
                udpOffset = udpStart
            )
            buffer.putShort(udpStart + 6, udpChecksum)
        }

        return responseBytes
    }

    /**
     * Builds a binary UDP DNS Response packet returning SERVFAIL (RCODE = 2)
     * when upstream resolution fails or times out.
     */
    fun createServfailDnsResponse(query: ParsedDnsQuery): ByteArray {
        val dnsPayloadLen = DNS_HEADER_LEN + query.questionLen
        val totalUdpLen = UDP_HEADER_LEN + dnsPayloadLen
        val totalPacketLen = query.ipHeaderLen + totalUdpLen

        val responseBytes = ByteArray(totalPacketLen)
        val buffer = ByteBuffer.wrap(responseBytes)

        // 1. IP Header
        if (query.ipVersion == 4) {
            buffer.put(0x45.toByte())
            buffer.put(0x00.toByte())
            buffer.putShort(totalPacketLen.toShort())
            buffer.putShort(0x1234.toShort())
            buffer.putShort(0x0000.toShort())
            buffer.put(64.toByte())
            buffer.put(PROTOCOL_UDP.toByte())
            buffer.putShort(0x0000.toShort())
            buffer.put(query.dstIp)
            buffer.put(query.srcIp)

            val ipChecksum = calculateChecksum(responseBytes, 0, query.ipHeaderLen)
            buffer.putShort(10, ipChecksum)
        } else {
            buffer.put(0x60.toByte())
            buffer.put(0x00.toByte())
            buffer.putShort(0x0000.toShort())
            buffer.putShort(totalUdpLen.toShort())
            buffer.put(PROTOCOL_UDP.toByte())
            buffer.put(64.toByte())
            buffer.put(query.dstIp)
            buffer.put(query.srcIp)
        }

        // 2. UDP Header
        val udpStart = query.ipHeaderLen
        buffer.position(udpStart)
        buffer.putShort(query.dstPort.toShort())
        buffer.putShort(query.srcPort.toShort())
        buffer.putShort(totalUdpLen.toShort())
        buffer.putShort(0x0000.toShort())

        // 3. DNS Header
        val dnsStart = udpStart + UDP_HEADER_LEN
        buffer.position(dnsStart)

        buffer.putShort(query.transactionId.toShort())
        buffer.putShort(0x8182.toInt().toShort()) // Flags: Standard response, SERVFAIL (RCODE = 2)
        buffer.putShort(1.toShort()) // Questions = 1
        buffer.putShort(0.toShort()) // Answer RRs = 0
        buffer.putShort(0.toShort()) // Authority RRs = 0
        buffer.putShort(0.toShort()) // Additional RRs = 0

        // Copy ONLY the Question Section
        val questionStartInResponse = dnsStart + DNS_HEADER_LEN
        System.arraycopy(query.rawBuffer, query.questionStart, responseBytes, questionStartInResponse, query.questionLen)

        if (query.ipVersion == 6) {
            val udpChecksum = calculateIpv6UdpChecksum(
                srcIp = query.dstIp,
                dstIp = query.srcIp,
                udpLen = totalUdpLen,
                udpPayload = responseBytes,
                udpOffset = udpStart
            )
            buffer.putShort(udpStart + 6, udpChecksum)
        }

        return responseBytes
    }

    /**
     * Builds a binary UDP DNS Response packet returning the target SafeSearch IP address.
     */
    fun createSafeSearchDnsResponse(query: ParsedDnsQuery, safeSearchIp: String): ByteArray {
        val targetIpBytes = try {
            InetAddress.getByName(safeSearchIp).address
        } catch (e: Exception) {
            if (query.qType == 28) {
                InetAddress.getByName("2001:4860:4802:32::78").address
            } else {
                byteArrayOf(216.toByte(), 239.toByte(), 38.toByte(), 120.toByte())
            }
        }

        val isTypeA = (query.qType == 1 && targetIpBytes.size == 4)
        val isTypeAAAA = (query.qType == 28 && targetIpBytes.size == 16)

        val answerRecordLen = when {
            isTypeAAAA -> 28
            isTypeA -> 16
            else -> 0 // Return NODATA / RCODE 0 if query type doesn't match address type
        }

        val dnsPayloadLen = DNS_HEADER_LEN + query.questionLen + answerRecordLen
        val totalUdpLen = UDP_HEADER_LEN + dnsPayloadLen
        val totalPacketLen = query.ipHeaderLen + totalUdpLen

        val responseBytes = ByteArray(totalPacketLen)
        val buffer = ByteBuffer.wrap(responseBytes)

        // 1. IP Header
        if (query.ipVersion == 4) {
            buffer.put(0x45.toByte())
            buffer.put(0x00.toByte())
            buffer.putShort(totalPacketLen.toShort())
            buffer.putShort(0x1234.toShort())
            buffer.putShort(0x0000.toShort())
            buffer.put(64.toByte())
            buffer.put(PROTOCOL_UDP.toByte())
            buffer.putShort(0x0000.toShort())
            buffer.put(query.dstIp)
            buffer.put(query.srcIp)

            val ipChecksum = calculateChecksum(responseBytes, 0, query.ipHeaderLen)
            buffer.putShort(10, ipChecksum)
        } else {
            buffer.put(0x60.toByte())
            buffer.put(0x00.toByte())
            buffer.putShort(0x0000.toShort())
            buffer.putShort(totalUdpLen.toShort())
            buffer.put(PROTOCOL_UDP.toByte())
            buffer.put(64.toByte())
            buffer.put(query.dstIp)
            buffer.put(query.srcIp)
        }

        // 2. UDP Header
        val udpStart = query.ipHeaderLen
        buffer.position(udpStart)
        buffer.putShort(query.dstPort.toShort())
        buffer.putShort(query.srcPort.toShort())
        buffer.putShort(totalUdpLen.toShort())
        buffer.putShort(0x0000.toShort())

        // 3. DNS Header
        val dnsStart = udpStart + UDP_HEADER_LEN
        buffer.position(dnsStart)

        buffer.putShort(query.transactionId.toShort())
        buffer.putShort(0x8180.toInt().toShort()) // Flags: Standard response, NOERROR
        buffer.putShort(1.toShort()) // Questions = 1
        buffer.putShort((if (answerRecordLen > 0) 1 else 0).toShort()) // Answer RRs
        buffer.putShort(0.toShort())
        buffer.putShort(0.toShort())

        val questionStartInResponse = dnsStart + DNS_HEADER_LEN
        System.arraycopy(query.rawBuffer, query.questionStart, responseBytes, questionStartInResponse, query.questionLen)

        if (answerRecordLen > 0) {
            val answerStart = questionStartInResponse + query.questionLen
            buffer.position(answerStart)
            buffer.putShort(0xC00C.toShort()) // Pointer to Question QNAME

            if (isTypeAAAA) {
                buffer.putShort(28.toShort()) // AAAA
                buffer.putShort(1.toShort())  // IN
                buffer.putInt(300)
                buffer.putShort(16.toShort())
                buffer.put(targetIpBytes)
            } else {
                buffer.putShort(1.toShort())  // A
                buffer.putShort(1.toShort())  // IN
                buffer.putInt(300)
                buffer.putShort(4.toShort())
                buffer.put(targetIpBytes)
            }
        }

        if (query.ipVersion == 6) {
            val udpChecksum = calculateIpv6UdpChecksum(
                srcIp = query.dstIp,
                dstIp = query.srcIp,
                udpLen = totalUdpLen,
                udpPayload = responseBytes,
                udpOffset = udpStart
            )
            buffer.putShort(udpStart + 6, udpChecksum)
        }

        return responseBytes
    }

    /**
     * Wraps an upstream DNS answer (raw DNS payload) into an IP/UDP packet that looks like it was
     * sent by the resolver the app originally queried, ready to be written back to the TUN device.
     */
    fun createForwardedDnsResponse(
        query: ParsedDnsQuery,
        dnsBuffer: ByteArray,
        dnsOffset: Int,
        dnsLen: Int
    ): ByteArray {
        val totalUdpLen = UDP_HEADER_LEN + dnsLen
        val totalPacketLen = query.ipHeaderLen + totalUdpLen

        val packet = ByteArray(totalPacketLen)
        val buffer = ByteBuffer.wrap(packet)

        if (query.ipVersion == 4) {
            buffer.put(0x45.toByte())
            buffer.put(0x00.toByte())
            buffer.putShort(totalPacketLen.toShort())
            buffer.putShort(0x1234.toShort())
            buffer.putShort(0x0000.toShort())
            buffer.put(64.toByte())
            buffer.put(PROTOCOL_UDP.toByte())
            buffer.putShort(0x0000.toShort())
            buffer.put(query.dstIp)
            buffer.put(query.srcIp)
            buffer.putShort(10, calculateChecksum(packet, 0, query.ipHeaderLen))
        } else {
            buffer.put(0x60.toByte())
            buffer.put(0x00.toByte())
            buffer.putShort(0x0000.toShort())
            buffer.putShort(totalUdpLen.toShort())
            buffer.put(PROTOCOL_UDP.toByte())
            buffer.put(64.toByte())
            buffer.put(query.dstIp)
            buffer.put(query.srcIp)
        }

        val udpStart = query.ipHeaderLen
        buffer.position(udpStart)
        buffer.putShort(query.dstPort.toShort())
        buffer.putShort(query.srcPort.toShort())
        buffer.putShort(totalUdpLen.toShort())
        buffer.putShort(0x0000.toShort())

        System.arraycopy(dnsBuffer, dnsOffset, packet, udpStart + UDP_HEADER_LEN, dnsLen)

        if (query.ipVersion == 6) {
            val udpChecksum = calculateIpv6UdpChecksum(
                srcIp = query.dstIp,
                dstIp = query.srcIp,
                udpLen = totalUdpLen,
                udpPayload = packet,
                udpOffset = udpStart
            )
            buffer.putShort(udpStart + 6, udpChecksum)
        }
        return packet
    }

    private fun calculateIpv6UdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        udpLen: Int,
        udpPayload: ByteArray,
        udpOffset: Int
    ): Short {
        var sum = 0L

        // Pseudo-Header: Src Address (16 bytes)
        for (i in 0 until 16 step 2) {
            val word = ((srcIp[i].toInt() and 0xFF) shl 8) or (srcIp[i + 1].toInt() and 0xFF)
            sum += word
        }
        // Pseudo-Header: Dst Address (16 bytes)
        for (i in 0 until 16 step 2) {
            val word = ((dstIp[i].toInt() and 0xFF) shl 8) or (dstIp[i + 1].toInt() and 0xFF)
            sum += word
        }
        // Pseudo-Header: Upper-Layer Packet Length (32-bit uint in pseudo header)
        sum += udpLen
        // Pseudo-Header: Next Header (17 for UDP)
        sum += PROTOCOL_UDP

        // UDP Header & Payload
        var i = udpOffset
        while (i < udpOffset + udpLen - 1) {
            val word = ((udpPayload[i].toInt() and 0xFF) shl 8) or (udpPayload[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < udpOffset + udpLen) {
            sum += (udpPayload[i].toInt() and 0xFF) shl 8
        }

        while ((sum shr 16) > 0) {
            sum = (sum and 0xFFFF) + (sum shr 16)
        }

        val checksum = sum.inv().toShort()
        return if (checksum == 0.toShort()) 0xFFFF.toShort() else checksum
    }

    private fun calculateChecksum(buf: ByteArray, offset: Int, length: Int): Short {
        var sum = 0
        var i = offset
        while (i < offset + length - 1) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < offset + length) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum shr 16) > 0) {
            sum = (sum and 0xFFFF) + (sum shr 16)
        }
        return sum.inv().toShort()
    }

    /**
     * Builds an immediate TCP RST+ACK packet when the kernel/clients send a TCP SYN to the
     * virtual DNS endpoint (for example Android Private DNS opportunistic DoT probes on port 853).
     * Returning RST prevents multi-second SYN retransmission stalls before UDP fallback.
     */
    fun createTcpRstForSyn(packet: ByteArray, length: Int): ByteArray? {
        if (length < IPV4_HEADER_MIN_LEN + 20 || length > packet.size) return null
        val buffer = ByteBuffer.wrap(packet, 0, length)
        val ipVersion = (buffer.get(0).toInt() and 0xFF) ushr 4

        val srcIp: ByteArray
        val dstIp: ByteArray
        val tcpOffset: Int
        val ipEnd: Int
        val responseIpHeaderLen: Int

        when (ipVersion) {
            4 -> {
                val ihl = buffer.get(0).toInt() and 0x0F
                if (ihl < 5) return null
                val headerLen = ihl * 4
                if (length < headerLen + 20) return null
                val totalLength = buffer.getShort(2).toInt() and 0xFFFF
                if (totalLength < headerLen + 20 || totalLength > length) return null
                val fragmentFlags = buffer.getShort(6).toInt() and 0xFFFF
                if ((fragmentFlags and 0x3FFF) != 0) return null
                if ((buffer.get(9).toInt() and 0xFF) != PROTOCOL_TCP) return null

                srcIp = ByteArray(4)
                dstIp = ByteArray(4)
                buffer.position(12)
                buffer.get(srcIp)
                buffer.get(dstIp)
                tcpOffset = headerLen
                ipEnd = totalLength
                responseIpHeaderLen = IPV4_HEADER_MIN_LEN
            }
            6 -> {
                val baseHeaderLen = 40
                if (length < baseHeaderLen + 20) return null
                val payloadLength = buffer.getShort(4).toInt() and 0xFFFF
                if (payloadLength < 20 || baseHeaderLen + payloadLength > length) return null

                srcIp = ByteArray(16)
                dstIp = ByteArray(16)
                buffer.position(8)
                buffer.get(srcIp)
                buffer.get(dstIp)

                val parsed = findIpv6TransportOffset(buffer, baseHeaderLen, baseHeaderLen + payloadLength, PROTOCOL_TCP)
                    ?: return null
                tcpOffset = parsed.first
                ipEnd = baseHeaderLen + payloadLength
                responseIpHeaderLen = baseHeaderLen
            }
            else -> return null
        }

        if (tcpOffset + 20 > ipEnd) return null
        buffer.position(tcpOffset)
        val srcPort = buffer.short.toInt() and 0xFFFF
        val dstPort = buffer.short.toInt() and 0xFFFF
        val seqNum = buffer.int
        buffer.int // ackNum
        val offsetAndFlags = buffer.short.toInt() and 0xFFFF
        val dataOffsetBytes = ((offsetAndFlags ushr 12) and 0x0F) * 4
        if (dataOffsetBytes < 20 || tcpOffset + dataOffsetBytes > ipEnd) return null
        val tcpFlags = offsetAndFlags and 0x3F
        // Reply only to pure SYN (SYN=1, ACK=0, RST=0)
        if ((tcpFlags and 0x16) != 0x02) return null

        val tcpLen = 20
        val totalPacketLen = responseIpHeaderLen + tcpLen
        val response = ByteArray(totalPacketLen)
        val out = ByteBuffer.wrap(response)

        if (ipVersion == 4) {
            out.put(0x45.toByte())
            out.put(0x00.toByte())
            out.putShort(totalPacketLen.toShort())
            out.putShort(0x1234.toShort())
            out.putShort(0x0000.toShort())
            out.put(64.toByte())
            out.put(PROTOCOL_TCP.toByte())
            out.putShort(0x0000.toShort())
            out.put(dstIp)
            out.put(srcIp)
            out.putShort(10, calculateChecksum(response, 0, responseIpHeaderLen))
        } else {
            out.put(0x60.toByte())
            out.put(0x00.toByte())
            out.putShort(0x0000.toShort())
            out.putShort(tcpLen.toShort())
            out.put(PROTOCOL_TCP.toByte())
            out.put(64.toByte())
            out.put(dstIp)
            out.put(srcIp)
        }

        val tcpStart = responseIpHeaderLen
        out.position(tcpStart)
        out.putShort(dstPort.toShort())
        out.putShort(srcPort.toShort())
        out.putInt(0)
        out.putInt(seqNum + 1)
        out.putShort(((5 shl 12) or 0x14).toShort()) // Data offset = 5 (20 bytes), RST + ACK
        out.putShort(0.toShort())
        out.putShort(0.toShort())
        out.putShort(0.toShort())

        val tcpChecksum = calculateTcpChecksum(
            srcIp = dstIp,
            dstIp = srcIp,
            packet = response,
            transportOffset = tcpStart
        )
        out.putShort(tcpStart + 16, tcpChecksum)
        return response
    }

    private fun calculateTcpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        packet: ByteArray,
        transportOffset: Int
    ): Short {
        val transportLen = packet.size - transportOffset
        var sum = 0L
        for (i in srcIp.indices step 2) {
            sum += ((srcIp[i].toInt() and 0xFF) shl 8) or (srcIp[i + 1].toInt() and 0xFF)
        }
        for (i in dstIp.indices step 2) {
            sum += ((dstIp[i].toInt() and 0xFF) shl 8) or (dstIp[i + 1].toInt() and 0xFF)
        }
        sum += transportLen
        sum += PROTOCOL_TCP

        var i = transportOffset
        while (i < transportOffset + transportLen - 1) {
            sum += ((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < transportOffset + transportLen) {
            sum += (packet[i].toInt() and 0xFF) shl 8
        }

        while ((sum shr 16) > 0) {
            sum = (sum and 0xFFFF) + (sum shr 16)
        }
        return sum.inv().toShort()
    }
}
