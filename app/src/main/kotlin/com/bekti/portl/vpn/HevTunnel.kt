package com.bekti.portl.vpn

/**
 * The hev-socks5-tunnel native library. Its JNI names are bound at build time to this
 * class by PKGNAME/CLSNAME in scripts/build-native; keep them and the R8 rule in sync.
 */
@Suppress("ktlint:standard:function-naming")
internal object HevTunnel {
    init {
        System.loadLibrary("hev-socks5-tunnel")
    }

    external fun TProxyStartService(configPath: String, fd: Int): Boolean

    external fun TProxyStopService(): Boolean

    external fun TProxyIsRunning(): Boolean

    external fun TProxyGetStats(): LongArray
}
