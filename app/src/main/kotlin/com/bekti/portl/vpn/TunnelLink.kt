package com.bekti.portl.vpn

/** The live tunnel's local SOCKS port, for diagnostics in the same process. Null when not connected. */
object TunnelLink {
    @Volatile
    var socksPort: Int? = null
        internal set
}
