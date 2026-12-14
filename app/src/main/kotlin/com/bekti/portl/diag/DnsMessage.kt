package com.bekti.portl.diag

import java.io.ByteArrayOutputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import kotlin.random.Random

/** What a reply to a probe query says about the route it travelled. */
internal enum class Reply {
    /** A TXT answer for the random name: only the dnstt server makes those. */
    Reached,

    /** An address answer or a refusal: the network blocks or rewrites lookups. */
    Faked,

    /** A clean reply without the server's answer: the route does not reach the server. */
    NotReached,

    /** Not a reply to this query. */
    Invalid
}

private const val TYPE_A = 1
private const val TYPE_TXT = 16
private const val TYPE_AAAA = 28
private const val TYPE_OPT = 41
private const val RCODE_REFUSED = 5
private const val BASE32 = "abcdefghijklmnopqrstuvwxyz234567"

/** A random name under [domain], shaped like dnstt traffic so the server answers it, and never cached. */
internal fun probeName(domain: String, random: Random = Random.Default): String =
    String(CharArray(26) { BASE32[random.nextInt(BASE32.length)] }) + "." + domain

/** A recursive TXT query for [name] with EDNS(0) at 1232 bytes, as dnstt-client sends. */
internal fun txtQuery(id: Int, name: String): ByteArray {
    val out = ByteArrayOutputStream()
    fun u16(value: Int) = out.write(byteArrayOf((value shr 8).toByte(), value.toByte()))
    u16(id)
    u16(0x0100)
    u16(1)
    u16(0)
    u16(0)
    u16(1)
    name.trimEnd('.').split('.').forEach { label ->
        out.write(label.length)
        out.write(label.toByteArray(Charsets.US_ASCII))
    }
    out.write(0)
    u16(TYPE_TXT)
    u16(1)
    out.write(0)
    u16(TYPE_OPT)
    u16(1232)
    out.write(ByteArray(6))
    return out.toByteArray()
}

internal fun classify(reply: ByteArray, id: Int, name: String): Reply = try {
    val buffer = ByteBuffer.wrap(reply)
    val replyId = buffer.short.toInt() and 0xffff
    val flags = buffer.short.toInt() and 0xffff
    if (replyId != id || flags and 0x8000 == 0) {
        Reply.Invalid
    } else {
        val questions = buffer.short.toInt() and 0xffff
        val answers = buffer.short.toInt() and 0xffff
        buffer.position(12)
        repeat(questions) {
            readName(reply, buffer)
            buffer.position(buffer.position() + 4)
        }
        var reached = false
        var address = false
        repeat(answers) {
            val owner = readName(reply, buffer)
            val type = buffer.short.toInt() and 0xffff
            buffer.position(buffer.position() + 6)
            val length = buffer.short.toInt() and 0xffff
            if (length > buffer.remaining()) throw BufferUnderflowException()
            buffer.position(buffer.position() + length)
            if (type == TYPE_A || type == TYPE_AAAA) address = true
            if (type == TYPE_TXT && owner.equals(name.trimEnd('.'), ignoreCase = true)) reached = true
        }
        val rcode = flags and 0xf
        when {
            address || rcode == RCODE_REFUSED -> Reply.Faked
            rcode == 0 && reached -> Reply.Reached
            else -> Reply.NotReached
        }
    }
} catch (_: BufferUnderflowException) {
    Reply.Invalid
} catch (_: IllegalArgumentException) {
    Reply.Invalid
}

/** Reads a possibly compressed name at the buffer's position and leaves the buffer after it. */
private fun readName(message: ByteArray, buffer: ByteBuffer): String {
    val labels = mutableListOf<String>()
    var position = buffer.position()
    var jumped = false
    var jumps = 0
    while (true) {
        require(position < message.size)
        val length = message[position].toInt() and 0xff
        when {
            length == 0 -> {
                if (!jumped) buffer.position(position + 1)
                return labels.joinToString(".")
            }

            length and 0xc0 == 0xc0 -> {
                require(position + 1 < message.size && ++jumps < 16)
                if (!jumped) buffer.position(position + 2)
                jumped = true
                position = ((length and 0x3f) shl 8) or (message[position + 1].toInt() and 0xff)
            }

            else -> {
                require(position + 1 + length <= message.size)
                labels += String(message, position + 1, length, Charsets.US_ASCII)
                position += 1 + length
            }
        }
    }
}
