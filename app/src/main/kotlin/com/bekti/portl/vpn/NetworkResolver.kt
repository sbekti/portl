package com.bekti.portl.vpn

import java.net.Inet4Address
import java.net.InetAddress

/** The network DNS server Portl uses: the first IPv4 one, else the first of any family. */
internal fun preferredDnsServer(servers: List<InetAddress>): InetAddress? =
    servers.firstOrNull { it is Inet4Address } ?: servers.firstOrNull()

/** The UDP resolver for dnstt from a network's DNS servers; an IPv6 server keeps its scope. */
internal fun networkResolver(servers: List<InetAddress>): String? = preferredDnsServer(servers)?.let {
    if (it is Inet4Address) "${it.hostAddress}:53" else "[${it.hostAddress}]:53"
}
