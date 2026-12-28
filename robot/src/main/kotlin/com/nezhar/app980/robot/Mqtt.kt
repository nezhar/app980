package com.nezhar.app980.robot

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The small part of MQTT 3.1.1 that the robot needs. */
internal object Mqtt {
    const val CONNACK = 2
    const val PUBLISH = 3

    /** Robot state messages are a few KB; anything much larger is not a robot. */
    private const val MAX_PACKET = 1 shl 20

    class Packet(val type: Int, val flags: Int, val body: ByteArray)

    class Publish(val topic: String, val packetId: Int?, val payload: ByteArray)

    fun connect(clientId: String, user: String, password: String, keepAliveSeconds: Int): ByteArray {
        val body = ByteArrayOutputStream()
        body.writeString("MQTT")
        body.write(4) // protocol level 3.1.1
        body.write(0xC0) // user name + password, persistent session
        body.writeShort(keepAliveSeconds)
        body.writeString(clientId)
        body.writeString(user)
        body.writeString(password)
        return packet(0x10, body.toByteArray())
    }

    fun publish(topic: String, payload: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        body.writeString(topic)
        body.write(payload)
        return packet(0x30, body.toByteArray())
    }

    fun puback(packetId: Int): ByteArray =
        packet(0x40, byteArrayOf((packetId shr 8).toByte(), packetId.toByte()))

    val pingreq: ByteArray = byteArrayOf(0xC0.toByte(), 0)
    val disconnect: ByteArray = byteArrayOf(0xE0.toByte(), 0)

    fun read(input: InputStream): Packet {
        val header = input.read()
        if (header < 0) throw EOFException("Robot closed the connection")
        var length = 0
        var shift = 0
        while (true) {
            val byte = input.read()
            if (byte < 0) throw EOFException("Robot closed the connection")
            length = length or ((byte and 0x7F) shl shift)
            if (byte and 0x80 == 0) break
            shift += 7
            if (shift > 21) throw IOException("Invalid MQTT packet length")
        }
        if (length > MAX_PACKET) throw IOException("MQTT packet too large")
        val body = ByteArray(length)
        DataInputStream(input).readFully(body)
        return Packet(header shr 4, header and 0x0F, body)
    }

    fun parsePublish(packet: Packet): Publish {
        val body = packet.body
        if (body.size < 2) throw IOException("Invalid MQTT publish")
        val topicEnd = 2 + body.short(0)
        val hasId = (packet.flags shr 1) and 0x03 > 0
        val payloadStart = if (hasId) topicEnd + 2 else topicEnd
        if (payloadStart > body.size) throw IOException("Invalid MQTT publish")
        return Publish(
            topic = String(body, 2, topicEnd - 2, Charsets.UTF_8),
            packetId = if (hasId) body.short(topicEnd) else null,
            payload = body.copyOfRange(payloadStart, body.size),
        )
    }

    private fun packet(header: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(body.size + 5)
        out.write(header)
        var length = body.size
        do {
            var byte = length and 0x7F
            length = length shr 7
            if (length > 0) byte = byte or 0x80
            out.write(byte)
        } while (length > 0)
        out.write(body)
        return out.toByteArray()
    }

    private fun OutputStream.writeShort(value: Int) {
        write(value shr 8)
        write(value and 0xFF)
    }

    private fun OutputStream.writeString(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeShort(bytes.size)
        write(bytes)
    }

    private fun ByteArray.short(index: Int): Int =
        ((this[index].toInt() and 0xFF) shl 8) or (this[index + 1].toInt() and 0xFF)
}
