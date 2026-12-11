package com.holyvideo.app.plugin

import com.holyvideo.app.cms.CmsDns
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Plugin host.fetch address shaping, aligned with common TUN FakeIP behaviour
 * but implemented independently for HolyVideo's plugin wire only.
 *
 * - Prefer IPv6 before IPv4 when both families are present.
 * - Drop unreachable FakeIP ULA AAAA used by popular TUN stacks
 *   (sing-box fc00::/18, Clash/Stash fdfe:dcba:9876::/48, Surge fd00:6152::/32).
 * - When any 198.18.0.0/15 FakeIP IPv4 is present, keep only those FakeIP IPv4
 *   addresses (same idea as the rustls prefer_fakeip shortcut).
 */
internal object PluginNetAddrs {
    fun shape(addresses: List<InetAddress>): List<InetAddress> {
        if (addresses.isEmpty()) return addresses
        val withoutFakeUla = addresses.filterNot { isFakeUlaIpv6(it) }
        val pool = withoutFakeUla.ifEmpty { addresses }
        val fakeV4 = pool.filter { CmsDns.isFakeIp(it) }
        val kept = if (fakeV4.isNotEmpty()) fakeV4 else pool
        return preferIpv6(kept)
    }

    fun preferIpv6(addresses: List<InetAddress>): List<InetAddress> {
        if (addresses.size < 2) return addresses
        val v6 = ArrayList<InetAddress>(addresses.size)
        val v4 = ArrayList<InetAddress>(addresses.size)
        for (address in addresses) {
            if (address is Inet4Address || isIpv4Mapped(address)) {
                v4 += address
            } else {
                v6 += address
            }
        }
        return v6 + v4
    }

    /**
     * TUN stacks synthesize AAAA in these ULA ranges that are not directly
     * routable; keeping them ahead of a working FakeIP IPv4 breaks connect.
     */
    fun isFakeUlaIpv6(address: InetAddress): Boolean {
        if (address !is Inet6Address) return false
        if (isIpv4Mapped(address)) return false
        val bytes = address.address
        if (bytes.size != 16) return false
        val s0 = ((bytes[0].toInt() and 0xff) shl 8) or (bytes[1].toInt() and 0xff)
        val s1 = ((bytes[2].toInt() and 0xff) shl 8) or (bytes[3].toInt() and 0xff)
        val s2 = ((bytes[4].toInt() and 0xff) shl 8) or (bytes[5].toInt() and 0xff)
        // sing-box FakeIP AAAA: fc00::/18  → first 18 bits 1111_1100_00
        if ((s0 and 0xffc0) == 0xfc00) return true
        // Clash / Stash FakeIP AAAA: fdfe:dcba:9876::/48
        if (s0 == 0xfdfe && s1 == 0xdcba && s2 == 0x9876) return true
        // Surge FakeIP AAAA: fd00:6152::/32
        if (s0 == 0xfd00 && s1 == 0x6152) return true
        return false
    }

    private fun isIpv4Mapped(address: InetAddress): Boolean {
        if (address !is Inet6Address) return false
        val text = address.hostAddress.orEmpty()
        return text.contains('.') || address.isIPv4CompatibleAddress
    }
}
