package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import com.bekti.portl.data.Transport
import com.bekti.portl.diag.Logger
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The dnstt-client arguments. The last one is the local listener, not the proxy. */
internal fun dnsttArguments(profile: Profile, port: Int): List<String> = buildList {
    when (profile.transport) {
        Transport.Udp -> {
            add("-udp")
            add(profile.resolver)
        }

        Transport.Dot -> {
            add("-dot")
            add(profile.resolver)
        }

        Transport.Doh -> {
            add("-doh")
            add(profile.resolver)
        }
    }
    add("-pubkey")
    add(profile.publicKey)
    add(profile.domain)
    add("127.0.0.1:$port")
}

/** Removes the profile's secrets from a dnstt output line before it reaches the log. */
internal fun redact(line: String, profile: Profile): String {
    var text = line
    if (profile.publicKey.isNotBlank()) text = text.replace(profile.publicKey, "<key>", ignoreCase = true)
    if (profile.domain.isNotBlank()) text = text.replace(profile.domain, "<domain>", ignoreCase = true)
    if (profile.resolver.isNotBlank()) {
        text = text.replace(profile.resolver, "<resolver>")
        resolverHost(profile.resolver)?.let { host -> text = text.replace(host, "<resolver>", ignoreCase = true) }
    }
    return text
}

/** The host part of a resolver, so output that prints only the host is redacted too. */
private fun resolverHost(resolver: String): String? {
    val host = runCatching { java.net.URI(resolver).host }.getOrNull()
        ?.removeSurrounding("[", "]")
        ?.takeIf { it.isNotBlank() }
    if (host != null) return host
    return if (resolver.startsWith("[")) {
        resolver.substringAfter('[', "").substringBefore(']').takeIf { it.isNotBlank() }
    } else {
        resolver.substringBefore(':').takeIf { it.isNotBlank() }
    }
}

/**
 * One dnstt-client process. It forwards its local TCP listener through the DNS tunnel to the
 * server's SOCKS5 proxy. The app UID is excluded from the VPN, and this child inherits it.
 */
class DnsttClient(private val binary: File, private val profile: Profile, val port: Int) {
    private val log = Logger("dnstt")
    private val lifecycle = Any()
    private var stopped = false

    @Volatile
    private var process: Process? = null
    private var reader: Job? = null

    @Volatile private var probe: Socket? = null

    val isRunning: Boolean get() = process?.isAlive == true

    /** Starts the process and a reader that copies its merged output to the log. */
    fun start(scope: CoroutineScope) {
        check(process == null) { "dnstt already started" }
        log.info("starting client over ${profile.transport.name}")
        val started = ProcessBuilder(listOf(binary.path) + dnsttArguments(profile, port))
            .redirectErrorStream(true)
            .start()
        synchronized(lifecycle) {
            if (stopped) {
                started.destroyForcibly()
                return
            }
            process = started
        }
        reader = scope.launch(Dispatchers.IO) {
            runCatching {
                started.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line -> log.info(redact(line, profile)) }
                }
            }.onFailure { if (process === started && started.isAlive) log.warn("reading output failed", it) }
        }
    }

    /**
     * Waits until dnstt accepts a TCP connection on its local port. Returns false if it exits
     * first or the deadline passes; [isRunning] tells the two apart.
     */
    fun awaitListening(timeoutMillis: Long): Boolean {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000
        while (System.nanoTime() < deadline) {
            if (!isRunning) return false
            if (canConnect()) return true
            Thread.sleep(100)
        }
        return false
    }

    /**
     * Sends the SOCKS5 greeting through the tunnel and expects `05 00`. A single greeting per
     * attempt: retrying would open many tunnel streams.
     */
    fun awaitSocks(timeoutMillis: Int): Boolean {
        if (!isRunning) return false
        val socket = Socket()
        synchronized(lifecycle) {
            if (stopped || !isRunning) {
                socket.close()
                return false
            }
            probe = socket
        }
        return try {
            socksGreeting(socket, port, timeoutMillis)
        } finally {
            synchronized(lifecycle) { if (probe === socket) probe = null }
            try {
                socket.close()
            } catch (_: IOException) {
                // Nothing left to release.
            }
        }
    }

    /** Blocks until the process exits, or returns null if it was already stopped. */
    fun awaitExit(): Int? = process?.waitFor()

    /** Kills the process and waits up to 2 s. Call off the main thread. */
    fun stop() {
        val running = takeProcess() ?: return
        running.destroy()
        try {
            if (!running.waitFor(2, TimeUnit.SECONDS)) running.destroyForcibly()
        } catch (_: InterruptedException) {
            running.destroyForcibly()
            Thread.currentThread().interrupt()
        }
    }

    /** Kills the process and unblocks any handshake without waiting on the main thread. */
    fun kill() {
        takeProcess()?.destroyForcibly()
    }

    private fun takeProcess(): Process? = synchronized(lifecycle) {
        stopped = true
        try {
            probe?.close()
        } catch (_: IOException) {
            // The other side may already have closed the socket.
        }
        probe = null
        reader?.cancel()
        reader = null
        process.also { process = null }
    }

    private fun canConnect(): Boolean {
        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress(LOOPBACK, port), 200)
            true
        } catch (_: IOException) {
            false
        } finally {
            try {
                socket.close()
            } catch (_: IOException) {
                // Nothing left to release.
            }
        }
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
    }
}

/**
 * Connects [socket] to the local dnstt port and sends the SOCKS5 greeting through the tunnel,
 * expecting `05 00`. One greeting is one tunnel stream.
 */
internal fun socksGreeting(socket: Socket, port: Int, timeoutMillis: Int): Boolean = try {
    socket.connect(InetSocketAddress("127.0.0.1", port), 5_000)
    socket.soTimeout = timeoutMillis
    val output = socket.getOutputStream()
    output.write(byteArrayOf(0x05, 0x01, 0x00))
    output.flush()
    val reply = ByteArray(2)
    readFully(socket.getInputStream(), reply) && reply[0] == 0x05.toByte() && reply[1] == 0x00.toByte()
} catch (_: IOException) {
    false
}

private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
    var read = 0
    while (read < buffer.size) {
        val count = input.read(buffer, read, buffer.size - read)
        if (count < 0) return false
        read += count
    }
    return true
}
