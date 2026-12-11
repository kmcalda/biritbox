package com.biritbox.tv.util

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkAddress {
    /**
     * Best-effort LAN IPv4 for the QR code. On an Android TV emulator this is
     * usually 10.0.2.15; on the Mi Stick it is the Wi-Fi/Ethernet address.
     */
    private data class Candidate(
        val interfaceName: String,
        val address: String,
        val preferred: Boolean,
    )

    fun lanIp(): String {
        val candidates = runCatching {
            NetworkInterface.getNetworkInterfaces()
                .toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { nif ->
                    nif.inetAddresses.toList().mapNotNull { address ->
                        if (address is Inet4Address && address.isSiteLocalAddress) {
                            val host = address.hostAddress ?: return@mapNotNull null
                            Candidate(
                                interfaceName = nif.name,
                                address = host,
                                preferred = nif.name.startsWith("wlan") || nif.name.startsWith("eth"),
                            )
                        } else {
                            null
                        }
                    }
                }
        }.getOrDefault(emptyList())

        return candidates
            .sortedWith(compareByDescending<Candidate> { it.preferred }.thenBy { it.interfaceName })
            .firstOrNull()
            ?.address
            ?: "127.0.0.1"
    }
}
