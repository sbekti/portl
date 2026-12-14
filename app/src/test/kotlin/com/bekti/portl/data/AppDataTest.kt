package com.bekti.portl.data

import androidx.datastore.core.CorruptionException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AppDataTest {
    private val data = AppData(
        server =
            Profile(
                id = "one",
                name = "Home",
                domain = "t.example.com",
                publicKey = "0123456789abcdef".repeat(4)
            ),
        routing = Routing(Routing.Mode.Except, setOf("com.android.chrome", "org.mozilla.firefox"))
    )

    @Test
    fun `round trip keeps server and routing`() = runBlocking {
        val bytes = ByteArrayOutputStream().also { AppDataSerializer.writeTo(data, it) }.toByteArray()
        assertEquals(data, AppDataSerializer.readFrom(ByteArrayInputStream(bytes)))
    }

    @Test
    fun `legacy profiles and routing are reset`() = runBlocking {
        val bytes = """{"profiles":[{"name":"Old"}],"routing":{"mode":"Only"}}""".encodeToByteArray()
        assertEquals(AppData(), AppDataSerializer.readFrom(ByteArrayInputStream(bytes)))
    }

    @Test(expected = CorruptionException::class)
    fun `newer versions are refused`() {
        val bytes = """{"version":${AppData.VERSION + 1}}""".encodeToByteArray()
        runBlocking { AppDataSerializer.readFrom(ByteArrayInputStream(bytes)) }
    }

    @Test
    fun `saved servers without network DNS load with it off`() = runBlocking {
        val bytes = ByteArrayOutputStream().also { AppDataSerializer.writeTo(data, it) }.toString()
            .replace(Regex(",?\\s*\"useNetworkDns\":\\s*(true|false)"), "")
            .toByteArray()
        check(!String(bytes).contains("useNetworkDns"))
        assertEquals(false, AppDataSerializer.readFrom(ByteArrayInputStream(bytes)).server?.useNetworkDns)
    }
}
