package com.wytness.timestamp

import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** An OpenTimestamps receipt: a tree of simple steps from our hash to a Bitcoin block. */
class Node(val msg: ByteArray) {
    val attestations = mutableListOf<Attestation>()
    val steps = mutableListOf<Pair<Op, Node>>()
}

sealed interface Attestation
data class Pending(val url: String) : Attestation
data class Bitcoin(val height: Long) : Attestation

class Op(val tag: Int, val arg: ByteArray = ByteArray(0)) {
    fun apply(m: ByteArray): ByteArray = when (tag) {
        APPEND -> m + arg
        PREPEND -> arg + m
        SHA256 -> sha256(m)
        else -> throw IllegalArgumentException("unknown step")
    }
    companion object { const val APPEND = 0xf0; const val PREPEND = 0xf1; const val SHA256 = 0x08 }
}

internal fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

object Receipt {
    private val MAGIC = byteArrayOf(0) + "OpenTimestamps".toByteArray() + byteArrayOf(0, 0) + "Proof".toByteArray() +
        byteArrayOf(0, 0xbf.toByte(), 0x89.toByte(), 0xe2.toByte(), 0xe8.toByte(), 0x84.toByte(), 0xe8.toByte(), 0x92.toByte(), 0x94.toByte(), 1)
    private val BITCOIN = byteArrayOf(0x05, 0x88.toByte(), 0x96.toByte(), 0x0d, 0x73, 0xd7.toByte(), 0x19, 0x01)
    private val PENDING = byteArrayOf(0x83.toByte(), 0xdf.toByte(), 0xe3.toByte(), 0x0d, 0x2e, 0xf9.toByte(), 0x0c, 0x8e.toByte())

    fun write(root: Node): ByteArray = ByteArrayOutputStream().apply {
        write(MAGIC); write(Op.SHA256); write(root.msg); writeNode(root)
    }.toByteArray()

    fun read(bytes: ByteArray): Node = Reader(bytes).run {
        require(take(MAGIC.size).contentEquals(MAGIC)) { "not a receipt" }
        require(byte() == Op.SHA256) { "unsupported hash" }
        node(take(32), 0).also { require(done()) { "extra bytes" } }
    }

    /** What a calendar server returns: a tree starting from the message we sent it. */
    fun readTree(bytes: ByteArray, msg: ByteArray): Node = Reader(bytes).run { node(msg, 0).also { require(done()) { "extra bytes" } } }

    fun attestations(n: Node): List<Pair<Node, Attestation>> = n.attestations.map { n to it } + n.steps.flatMap { attestations(it.second) }
    fun isConfirmed(n: Node) = attestations(n).any { it.second is Bitcoin }

    private fun ByteArrayOutputStream.varint(v: Long) { var n = v; while (n > 127) { write(((n and 127) or 128).toInt()); n = n shr 7 }; write(n.toInt()) }
    private fun ByteArrayOutputStream.varbytes(b: ByteArray) { varint(b.size.toLong()); write(b) }
    private fun ByteArrayOutputStream.writeNode(n: Node) {
        val total = n.attestations.size + n.steps.size
        require(total > 0) { "empty receipt" }
        var i = 0
        for (a in n.attestations) {
            if (++i < total) write(0xff)
            write(0)
            val body = ByteArrayOutputStream()
            when (a) {
                is Pending -> { write(PENDING); body.varbytes(a.url.toByteArray()) }
                is Bitcoin -> { write(BITCOIN); body.varint(a.height) }
            }
            varbytes(body.toByteArray())
        }
        for ((op, next) in n.steps) {
            if (++i < total) write(0xff)
            write(op.tag)
            if (op.tag != Op.SHA256) varbytes(op.arg)
            writeNode(next)
        }
    }

    private class Reader(val b: ByteArray) {
        var i = 0; var count = 0
        fun done() = i == b.size
        fun byte(): Int { require(i < b.size) { "cut short" }; return b[i++].toInt() and 255 }
        fun take(n: Int): ByteArray { require(n >= 0 && i + n <= b.size) { "cut short" }; i += n; return b.copyOfRange(i - n, i) }
        fun varint(): Long { var r = 0L; var s = 0; while (true) { val x = byte(); r = r or ((x and 127).toLong() shl s); if (x < 128) return r; s += 7; require(s < 56) { "bad number" } } }
        fun varbytes(max: Int): ByteArray { val n = varint(); require(n <= max) { "too long" }; return take(n.toInt()) }

        fun node(msg: ByteArray, depth: Int): Node {
            require(depth < 512) { "too deep" }
            val n = Node(msg)
            while (true) {
                require(++count < 5000) { "too complex" }
                var tag = byte()
                val more = tag == 0xff
                if (more) tag = byte()
                if (tag == 0) {
                    val kind = take(8); val body = Reader(varbytes(8192))
                    when {
                        kind.contentEquals(BITCOIN) -> n.attestations += Bitcoin(body.varint())
                        kind.contentEquals(PENDING) -> n.attestations += Pending(String(body.varbytes(1000)))
                        // Other chains' attestations are dropped; we only rely on Bitcoin.
                    }
                } else {
                    val op = if (tag == Op.SHA256) Op(tag) else { require(tag == Op.APPEND || tag == Op.PREPEND) { "unknown step" }; Op(tag, varbytes(4096)) }
                    n.steps += op to node(op.apply(msg), depth + 1)
                }
                if (!more) return n
            }
        }
    }
}
