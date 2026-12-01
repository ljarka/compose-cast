package io.composecast.server.admin

import java.net.InetAddress

/**
 * Resolves the address used by the login limiter without trusting client-supplied forwarding headers.
 *
 * Forwarding headers are considered only when the socket peer belongs to an explicitly configured
 * trusted proxy CIDR. The chain is walked from right to left, peeling trusted proxies until the
 * first untrusted address is reached.
 */
internal class ClientIpResolver(trustedProxyCidrs: Set<String> = emptySet()) {
    private val trustedNetworks = trustedProxyCidrs.map(IpNetwork::parse)

    fun resolve(remoteAddress: String, forwardedFor: String?): String {
        val remote = parseIp(remoteAddress) ?: return remoteAddress.ifBlank { "unknown" }
        if (trustedNetworks.none { it.contains(remote) }) return remote.hostAddress

        var client = remote
        val forwarded = forwardedFor.orEmpty().split(',').mapNotNull(::parseIp)
        for (candidate in forwarded.asReversed()) {
            if (trustedNetworks.none { it.contains(client) }) break
            client = candidate
        }
        return client.hostAddress
    }

    private data class IpNetwork(val address: ByteArray, val prefixLength: Int) {
        fun contains(candidate: InetAddress): Boolean {
            val bytes = candidate.address
            if (bytes.size != address.size) return false

            val fullBytes = prefixLength / 8
            for (index in 0 until fullBytes) {
                if (bytes[index] != address[index]) return false
            }
            val remainingBits = prefixLength % 8
            if (remainingBits == 0) return true

            val mask = 0xFF shl (8 - remainingBits)
            return (bytes[fullBytes].toInt() and mask) == (address[fullBytes].toInt() and mask)
        }

        companion object {
            fun parse(cidr: String): IpNetwork {
                val parts = cidr.trim().split('/')
                require(parts.size in 1..2) { "Invalid trusted proxy CIDR: $cidr" }
                val address = requireNotNull(parseIp(parts[0])) { "Invalid trusted proxy IP address: $cidr" }
                val maxPrefix = address.address.size * 8
                val prefixLength = if (parts.size == 2) {
                    requireNotNull(parts[1].toIntOrNull()) { "Invalid trusted proxy prefix length: $cidr" }
                } else {
                    maxPrefix
                }
                require(prefixLength in 0..maxPrefix) { "Invalid trusted proxy prefix length: $cidr" }
                return IpNetwork(address.address, prefixLength)
            }
        }
    }

    private companion object {
        fun parseIp(value: String): InetAddress? {
            val candidate = value.trim().removeSurrounding("[", "]")
            if (candidate.isEmpty()) return null
            return if (':' in candidate) {
                if (candidate.any { it !in "0123456789abcdefABCDEF:." }) return null
                runCatching { InetAddress.getByName(candidate) }.getOrNull()
            } else {
                val octets = candidate.split('.')
                if (octets.size != 4) return null
                val bytes = octets.map { it.toIntOrNull()?.takeIf { octet -> octet in 0..255 } ?: return null }
                runCatching { InetAddress.getByAddress(bytes.map(Int::toByte).toByteArray()) }.getOrNull()
            }
        }
    }
}
