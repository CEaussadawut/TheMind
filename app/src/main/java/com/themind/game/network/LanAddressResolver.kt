package com.themind.game.network

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Finds the IPv4 address friends on the same Wi-Fi / hotspot should use to reach this phone.
 *
 * Scoring prefers Wi-Fi (`wlan*`) and hotspot (`ap*`, `swlan*`, `softap*`) interfaces carrying
 * RFC1918 site-local addresses, and pushes cellular / VPN / virtual links to the bottom.
 * Falls back to [LOOPBACK] when the device is offline.
 */
object LanAddressResolver {

    const val LOOPBACK: String = "127.0.0.1"

    data class Candidate(
        val interfaceName: String,
        val address: String
    )

    /** Returns the best LAN IPv4 address of this device, or [LOOPBACK] if none is usable. */
    fun resolve(): String = pickBest(enumerateCandidates())

    /** Every up, non-loopback IPv4 address on this device. */
    fun enumerateCandidates(): List<Candidate> = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
        interfaces.toList()
            .filter { nif -> runCatching { nif.isUp && !nif.isLoopback }.getOrDefault(false) }
            .flatMap { nif ->
                nif.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isAnyLocalAddress }
                    .map { Candidate(nif.name.orEmpty(), it.hostAddress.orEmpty()) }
            }
            .filter { it.address.isNotEmpty() }
    }.getOrDefault(emptyList())

    /** Picks the highest scoring candidate (pure function, unit-tested). */
    fun pickBest(candidates: List<Candidate>): String =
        candidates
            .filter { score(it) > Int.MIN_VALUE }
            .maxByOrNull { score(it) }
            ?.address
            ?: LOOPBACK

    internal fun score(candidate: Candidate): Int {
        val octets = parseOctets(candidate.address) ?: return Int.MIN_VALUE
        if (octets[0] == 127 || octets.all { it == 0 }) return Int.MIN_VALUE
        // 169.254.x.x link-local addresses are unreachable for other devices.
        if (octets[0] == 169 && octets[1] == 254) return Int.MIN_VALUE

        val name = candidate.interfaceName.lowercase()
        var score = 0
        score += when {
            name.startsWith("wlan") -> 100
            name.startsWith("swlan") || name.startsWith("softap") || name.startsWith("ap") -> 90
            name.startsWith("wifi") || name.startsWith("wl") -> 85
            name.startsWith("eth") || name.startsWith("en") || name.startsWith("rndis") || name.startsWith("usb") -> 50
            CELLULAR_OR_VIRTUAL_PREFIXES.any { name.startsWith(it) } -> -100
            else -> 0
        }
        score += when {
            isRfc1918(octets) -> 40
            isCarrierGradeNat(octets) -> -20
            else -> 0
        }
        // Classic home-router / hotspot subnets get a small nudge over 10.x corporate VPN ranges.
        if (octets[0] == 192 && octets[1] == 168) score += 5
        return score
    }

    internal fun isRfc1918(octets: IntArray): Boolean =
        octets[0] == 10 ||
            (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 192 && octets[1] == 168)

    private fun isCarrierGradeNat(octets: IntArray): Boolean =
        octets[0] == 100 && octets[1] in 64..127

    private fun parseOctets(address: String): IntArray? {
        val parts = address.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val value = parts[i].toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }

    private val CELLULAR_OR_VIRTUAL_PREFIXES = listOf(
        "rmnet", "ccmni", "pdp", "ppp", "tun", "tap", "ipsec", "clat", "v4-", "dummy", "veth", "docker", "br-", "virbr", "p2p"
    )
}
