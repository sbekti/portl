package com.bekti.portl.diag

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsMessageTest {
    private val name = "abcdefgh234567abcdefgh2345.t.example.com"

    /** A reply to [name]'s TXT question; each answer points back to the question name. */
    private fun reply(
        id: Int = ID,
        rcode: Int = 0,
        answers: List<Pair<Int, ByteArray>> = emptyList(),
        question: String = name
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(value: Int) = out.write(byteArrayOf((value shr 8).toByte(), value.toByte()))
        u16(id)
        u16(0x8180 or rcode)
        u16(1)
        u16(answers.size)
        u16(0)
        u16(0)
        question.split('.').forEach {
            out.write(it.length)
            out.write(it.toByteArray())
        }
        out.write(0)
        u16(16)
        u16(1)
        answers.forEach { (type, data) ->
            u16(0xc00c)
            u16(type)
            u16(1)
            out.write(ByteBuffer.allocate(4).putInt(60).array())
            u16(data.size)
            out.write(data)
        }
        return out.toByteArray()
    }

    private val emptyTxt = 16 to byteArrayOf(0)

    @Test
    fun `a TXT answer for the name means the server answered`() {
        assertEquals(Reply.Reached, classify(reply(answers = listOf(emptyTxt)), ID, name))
    }

    @Test
    fun `the name matches without regard to case`() {
        assertEquals(Reply.Reached, classify(reply(answers = listOf(emptyTxt), question = name.uppercase()), ID, name))
    }

    @Test
    fun `NXDOMAIN SERVFAIL and empty answers mean the server was not reached`() {
        assertEquals(Reply.NotReached, classify(reply(rcode = 3), ID, name))
        assertEquals(Reply.NotReached, classify(reply(rcode = 2), ID, name))
        assertEquals(Reply.NotReached, classify(reply(), ID, name))
    }

    @Test
    fun `an address answer or a refusal means the network interferes`() {
        assertEquals(Reply.Faked, classify(reply(answers = listOf(1 to byteArrayOf(10, 0, 0, 1))), ID, name))
        assertEquals(Reply.Faked, classify(reply(rcode = 5), ID, name))
    }

    @Test
    fun `a wrong ID or a truncated reply is ignored`() {
        assertEquals(Reply.Invalid, classify(reply(id = ID + 1, answers = listOf(emptyTxt)), ID, name))
        assertEquals(Reply.Invalid, classify(reply(answers = listOf(emptyTxt)).copyOf(20), ID, name))
        assertEquals(Reply.Invalid, classify(ByteArray(5), ID, name))
    }

    @Test
    fun `the query asks for TXT with EDNS at 1232 bytes`() {
        val query = ByteBuffer.wrap(txtQuery(0x1234, "x.t.example.com"))
        assertEquals(0x1234, query.short.toInt() and 0xffff)
        assertEquals(0x0100, query.short.toInt())
        assertEquals(1, query.short.toInt())
        assertEquals(0, query.short.toInt())
        assertEquals(0, query.short.toInt())
        assertEquals(1, query.short.toInt())
        query.position(12 + "x.t.example.com".length + 2)
        assertEquals(16, query.short.toInt())
        assertEquals(1, query.short.toInt())
        assertEquals(0, query.get().toInt())
        assertEquals(41, query.short.toInt())
        assertEquals(1232, query.short.toInt())
    }

    @Test
    fun `probe names are one random base32 label under the domain`() {
        val probe = probeName("t.example.com", Random(1))
        assertTrue(probe, Regex("[a-z2-7]{26}\\.t\\.example\\.com").matches(probe))
        assertTrue(probeName("t.example.com", Random(2)) != probe)
    }

    private companion object {
        const val ID = 0x4242
    }
}
