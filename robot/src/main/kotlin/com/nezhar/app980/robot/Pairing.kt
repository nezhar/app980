package com.nezhar.app980.robot

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.EOFException
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

data class FoundRobot(val ip: String, val blid: String, val name: String)

class PasswordUnavailableException :
    IOException("The robot did not send its password. Hold HOME until it plays a tone, then try again.")

object Pairing {
    private const val BROADCAST = "255.255.255.255"
    private const val DISCOVERY_PORT = 5678
    private const val TIMEOUT_MS = 10_000

    /** Asks every robot on the network to identify itself and collects answers for [durationMs]. */
    fun discover(durationMs: Int = 4_000): List<FoundRobot> = search(durationMs, BROADCAST) { false }

    /** Finds the current address of a known robot, or null if it doesn't answer. */
    fun locate(blid: String, durationMs: Int = 3_000, target: String = BROADCAST): String? {
        fun matches(robot: FoundRobot) = robot.blid.equals(blid, ignoreCase = true)
        return search(durationMs, target, ::matches).firstOrNull(::matches)?.ip
    }

    private fun search(durationMs: Int, target: String, stopAt: (FoundRobot) -> Boolean): List<FoundRobot> {
        val found = LinkedHashMap<String, FoundRobot>()
        DatagramSocket(null).use { socket ->
            socket.reuseAddress = true
            socket.broadcast = true
            socket.bind(InetSocketAddress(DISCOVERY_PORT))
            val hello = "irobotmcs".toByteArray()
            socket.send(DatagramPacket(hello, hello.size, InetAddress.getByName(target), DISCOVERY_PORT))

            val end = System.nanoTime() + durationMs * 1_000_000L
            val buffer = ByteArray(4096)
            while (true) {
                val left = ((end - System.nanoTime()) / 1_000_000).toInt()
                if (left <= 0) break
                socket.soTimeout = left
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    break
                }
                val robot = parseAnswer(String(buffer, 0, packet.length)) ?: continue
                found[robot.blid] = robot
                if (stopAt(robot)) break
            }
        }
        return found.values.toList()
    }

    internal fun parseAnswer(text: String): FoundRobot? {
        val json = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
        val host = json.string("hostname") ?: return null
        val ip = json.string("ip") ?: return null
        val prefix = host.substringBefore('-')
        val blid = json.string("robotid") ?: host.substringAfter('-', "")
        if (prefix !in setOf("Roomba", "iRobot") || blid.isEmpty()) return null
        return FoundRobot(ip, blid, json.string("robotname") ?: "Roomba")
    }

    /** Works only right after HOME was held on the docked robot. Newer firmware may refuse it. */
    fun fetchPassword(host: String, port: Int = ROBOT_PORT): String {
        RobotTls.open(host, port, pinned = null, timeoutMs = TIMEOUT_MS).socket.use { socket ->
            socket.outputStream.write(REQUEST)
            socket.outputStream.flush()
            val packet = try {
                Mqtt.read(socket.inputStream)
            } catch (_: EOFException) {
                throw PasswordUnavailableException()
            } catch (_: SocketTimeoutException) {
                throw PasswordUnavailableException()
            }
            // The answer repeats the 5 byte magic, followed by the password.
            if (packet.type != 0xF || packet.body.size <= MAGIC_SIZE) throw PasswordUnavailableException()
            return packet.body.decodeToString(MAGIC_SIZE).trimEnd('\u0000')
        }
    }

    private const val MAGIC_SIZE = 5
    private val REQUEST = byteArrayOf(
        0xF0.toByte(), 0x05, 0xEF.toByte(), 0xCC.toByte(), 0x3B, 0x29, 0x00,
    )
}
