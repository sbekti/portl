package com.bekti.portl.diag

import android.net.Network
import androidx.annotation.StringRes
import com.bekti.portl.R
import com.bekti.portl.data.Transport
import com.bekti.portl.vpn.preferredDnsServer
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A way to reach the tunnel server: the transport, its resolver, and whether to use the network's DNS. */
data class Route(val transport: Transport, val resolver: String, val networkDns: Boolean = false)

sealed interface ProbeResult {
    /** [server] names the network DNS server that answered, when the route uses one. */
    data class Reached(val millis: Long, val server: String? = null) : ProbeResult

    data class Failed(@StringRes val reason: Int) : ProbeResult
}

private const val TIMEOUT_MILLIS = 5_000

/**
 * Sends one probe query for a random name under [domain] over [route], with sockets bound to
 * [network], and reports whether the reply came from the dnstt server.
 */
internal suspend fun probe(
    route: Route,
    domain: String,
    network: Network,
    networkDnsServers: List<java.net.InetAddress>
): ProbeResult = withContext(Dispatchers.IO) {
    val name = probeName(domain)
    val id = Random.nextInt(0x10000)
    val query = txtQuery(id, name)
    val started = System.nanoTime()
    fun elapsed() = (System.nanoTime() - started) / 1_000_000
    try {
        when (route.transport) {
            Transport.Udp -> {
                // Only the first network DNS server, the one the service uses, so a result applies to it.
                val target = if (route.networkDns) {
                    preferredDnsServer(networkDnsServers)?.let { InetSocketAddress(it, 53) }
                } else {
                    val uri = URI("dns://${route.resolver}")
                    network.getAllByName(uri.host).firstOrNull()?.let { InetSocketAddress(it, uri.port) }
                } ?: return@withContext ProbeResult.Failed(R.string.error_no_network_dns)
                val reply = udpExchange(network, target, query, id, name)
                    ?: return@withContext ProbeResult.Failed(R.string.diag_blocked)
                result(reply, elapsed(), target.address.hostAddress?.substringBefore('%')?.takeIf { route.networkDns })
            }

            Transport.Dot -> result(classify(dotExchange(network, route.resolver, query), id, name), elapsed())

            Transport.Doh -> result(classify(dohExchange(network, route.resolver, query), id, name), elapsed())
        }
    } catch (_: SocketTimeoutException) {
        ProbeResult.Failed(R.string.diag_blocked)
    } catch (_: IOException) {
        ProbeResult.Failed(
            if (route.transport ==
                Transport.Udp
            ) {
                R.string.diag_blocked
            } else {
                R.string.diag_secure_blocked
            }
        )
    }
}

private fun result(reply: Reply, millis: Long, server: String? = null): ProbeResult = when (reply) {
    Reply.Reached -> ProbeResult.Reached(millis, server)
    Reply.Faked -> ProbeResult.Failed(R.string.diag_faked)
    Reply.NotReached, Reply.Invalid -> ProbeResult.Failed(R.string.diag_not_reached)
}

/** Sends the query twice, each with half the timeout to answer. Returns null when nothing valid arrives. */
private fun udpExchange(network: Network, target: InetSocketAddress, query: ByteArray, id: Int, name: String): Reply? =
    DatagramSocket().use { socket ->
        network.bindSocket(socket)
        val buffer = ByteArray(1500)
        repeat(2) {
            socket.send(DatagramPacket(query, query.size, target))
            val deadline = System.nanoTime() + TIMEOUT_MILLIS / 2 * 1_000_000L
            while (true) {
                val left = (deadline - System.nanoTime()) / 1_000_000
                if (left <= 0) break
                socket.soTimeout = left.toInt().coerceAtLeast(1)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    break
                }
                val reply = classify(buffer.copyOf(packet.length), id, name)
                if (reply != Reply.Invalid) return reply
            }
        }
        return null
    }

/** DNS over TLS (RFC 7858): the query with a two-byte length prefix, over a verified TLS connection. */
private fun dotExchange(network: Network, resolver: String, query: ByteArray): ByteArray {
    val uri = URI("dns://$resolver")
    val host = uri.host
    val port = if (uri.port == -1) 853 else uri.port
    network.socketFactory.createSocket().use { raw ->
        raw.connect(InetSocketAddress(network.getByName(host), port), TIMEOUT_MILLIS)
        raw.soTimeout = TIMEOUT_MILLIS
        (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true).use { socket ->
            socket as SSLSocket
            socket.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, socket.session)) {
                throw SSLPeerUnverifiedException(host)
            }
            val output = socket.getOutputStream()
            output.write(byteArrayOf((query.size shr 8).toByte(), query.size.toByte()) + query)
            output.flush()
            val input = DataInputStream(socket.getInputStream())
            val reply = ByteArray(input.readUnsignedShort())
            input.readFully(reply)
            return reply
        }
    }
}

/** DNS over HTTPS (RFC 8484): a POST of the query as application/dns-message. */
private fun dohExchange(network: Network, resolver: String, query: ByteArray): ByteArray {
    val connection = network.openConnection(URL(resolver)) as HttpsURLConnection
    try {
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/dns-message")
        connection.setRequestProperty("Accept", "application/dns-message")
        connection.outputStream.use { it.write(query) }
        if (connection.responseCode != HttpsURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
        return connection.inputStream.use { it.readBytes() }
    } finally {
        connection.disconnect()
    }
}
