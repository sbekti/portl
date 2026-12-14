package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsttLifecycleTest {
    @Test fun `SOCKS greeting accepts no-authentication reply`() = withClient { client, listener ->
        val worker = Executors.newSingleThreadExecutor()
        try {
            val reply = worker.submit<Boolean> { client.awaitSocks(5_000) }
            listener.accept().use { socket ->
                socket.soTimeout = 5_000
                val greeting = ByteArray(3)
                java.io.DataInputStream(socket.getInputStream()).readFully(greeting)
                assertArrayEquals(byteArrayOf(5, 1, 0), greeting)
                socket.getOutputStream().write(byteArrayOf(5, 0))
            }
            assertTrue(reply.get(5, TimeUnit.SECONDS))
        } finally {
            worker.shutdownNow()
        }
    }

    @Test fun `kill unblocks a pending handshake and terminates child`() = withClient { client, listener ->
        val worker = Executors.newSingleThreadExecutor()
        try {
            val reply = worker.submit<Boolean> { client.awaitSocks(30_000) }
            listener.accept().use {
                client.kill()
                assertFalse(reply.get(2, TimeUnit.SECONDS))
                assertFalse(client.isRunning)
            }
        } finally {
            worker.shutdownNow()
        }
    }

    @Test fun `unsupported SOCKS authentication is rejected`() = withClient { client, listener ->
        val worker = Executors.newSingleThreadExecutor()
        try {
            val reply = worker.submit<Boolean> { client.awaitSocks(5_000) }
            listener.accept().use { socket ->
                socket.soTimeout = 5_000
                val greeting = ByteArray(3)
                java.io.DataInputStream(socket.getInputStream()).readFully(greeting)
                assertArrayEquals(byteArrayOf(5, 1, 0), greeting)
                socket.getOutputStream().write(byteArrayOf(5, 2))
            }
            assertFalse(reply.get(5, TimeUnit.SECONDS))
        } finally {
            worker.shutdownNow()
        }
    }

    @Test fun `stop racing probe creation cannot leave a blocked handshake`() {
        repeat(20) {
            withClient { client, _ ->
                val worker = Executors.newSingleThreadExecutor()
                try {
                    val reply = worker.submit<Boolean> { client.awaitSocks(30_000) }
                    client.kill()
                    assertFalse(reply.get(2, TimeUnit.SECONDS))
                } finally {
                    worker.shutdownNow()
                }
            }
        }
    }

    @Test fun `retry delays cap without overflow`() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 16000L, 30000L, 30000L), (0..6).map(::retryDelayMillis))
        assertEquals(30000L, retryDelayMillis(Int.MAX_VALUE))
    }

    private fun withClient(test: (DnsttClient, ServerSocket) -> Unit) {
        val executable = File.createTempFile("dnstt-test", ".sh")
        executable.writeText("#!/bin/sh\nexec sleep 30\n")
        check(executable.setExecutable(true))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 5_000
            val client = DnsttClient(executable, Profile(), listener.localPort)
            try {
                client.start(scope)
                test(client, listener)
            } finally {
                client.stop()
                scope.cancel()
                executable.delete()
            }
        }
    }
}
