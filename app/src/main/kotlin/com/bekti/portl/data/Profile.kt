package com.bekti.portl.data

import java.util.UUID
import kotlinx.serialization.Serializable

/** One DNS tunnel server. */
@Serializable
data class Profile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Server",
    val domain: String = "",
    val publicKey: String = "",
    val transport: Transport = Transport.Udp,
    val resolver: String = Transport.Udp.defaultResolver,
    /** For UDP, use the current network's DNS server instead of [resolver]. */
    val useNetworkDns: Boolean = false
) {
    /** Logs and crash reports must not print the capability or the resolver. */
    override fun toString(): String = "Profile(id=$id, name=$name, transport=$transport)"
}

/** True when the tunnel resolves through the network's DNS server; only UDP can. */
val Profile.usesNetworkDns: Boolean get() = useNetworkDns && transport == Transport.Udp

@Serializable
enum class Transport { Udp, Dot, Doh }

/** Which apps use the VPN. */
@Serializable
data class Routing(val mode: Mode = Mode.All, val packages: Set<String> = emptySet()) {
    @Serializable
    enum class Mode { All, Only, Except }
}

val Transport.defaultResolver: String
    get() = when (this) {
        Transport.Udp -> "1.1.1.1:53"
        Transport.Dot -> "one.one.one.one:853"
        Transport.Doh -> "https://cloudflare-dns.com/dns-query"
    }
