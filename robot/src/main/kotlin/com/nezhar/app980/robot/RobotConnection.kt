package com.nezhar.app980.robot

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.Closeable
import java.io.IOException
import kotlin.concurrent.thread

class LoginRejectedException : IOException("The robot rejected the BLID or password")

enum class Command(val wire: String) {
    START("start"), PAUSE("pause"), RESUME("resume"), STOP("stop"), DOCK("dock"), FIND("find"), EMPTY_BIN("evac")
}

/**
 * A live connection to one robot. All calls block, so use a background thread.
 * The robot accepts a single local client: close this as soon as it isn't needed.
 */
class RobotConnection private constructor(
    private val tls: RobotTls.Connection,
) : Closeable {
    private val input = tls.socket.inputStream.buffered()
    private val output = tls.socket.outputStream
    @Volatile private var closed = false

    val fingerprint: String get() = tls.fingerprint

    /** Reads until the connection ends. Returns after [close], throws if the connection is lost. */
    fun listen(onState: (RobotState) -> Unit) {
        var state = RobotState()
        val pinger = thread(isDaemon = true, name = "robot-ping") {
            try {
                while (!closed) {
                    Thread.sleep(KEEP_ALIVE_SECONDS * 500L)
                    send(Mqtt.pingreq)
                }
            } catch (_: InterruptedException) {
            } catch (_: IOException) {
            }
        }
        try {
            while (!closed) {
                val packet = Mqtt.read(input)
                if (packet.type != Mqtt.PUBLISH) continue
                val message = Mqtt.parsePublish(packet)
                message.packetId?.let { send(Mqtt.puback(it)) }
                val reported = parse(message.payload).obj("state").obj("reported") ?: continue
                state = state.merge(reported)
                onState(state)
            }
        } catch (e: IOException) {
            if (!closed) throw e
        } finally {
            pinger.interrupt()
        }
    }

    fun send(command: Command) = sendCommand(command, emptyMap())

    fun cleanRooms(payload: RoomPayload) = sendCommand(Command.START, payload.json)

    fun change(setting: Setting) = send(
        Mqtt.publish("delta", JsonObject(mapOf("state" to setting.wire)).toString().toByteArray()),
    )

    private fun sendCommand(command: Command, args: Map<String, JsonElement>) {
        val json = JsonObject(
            mapOf(
                "command" to JsonPrimitive(command.wire),
                "time" to JsonPrimitive(System.currentTimeMillis() / 1000),
                "initiator" to JsonPrimitive("localApp"),
            ) + args,
        )
        send(Mqtt.publish("cmd", json.toString().toByteArray()))
    }

    @Synchronized
    private fun send(bytes: ByteArray) {
        output.write(bytes)
        output.flush()
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            send(Mqtt.disconnect)
        } catch (_: IOException) {
        }
        tls.socket.close()
    }

    companion object {
        private const val KEEP_ALIVE_SECONDS = 30
        private const val TIMEOUT_MS = 10_000

        /** [fingerprint] is the pinned certificate, or null when pairing. */
        fun open(
            host: String,
            blid: String,
            password: String,
            fingerprint: String?,
            port: Int = ROBOT_PORT,
        ): RobotConnection {
            val connection = RobotConnection(RobotTls.open(host, port, fingerprint, TIMEOUT_MS))
            try {
                connection.send(Mqtt.connect(blid, blid, password, KEEP_ALIVE_SECONDS))
                val reply = Mqtt.read(connection.input)
                if (reply.type != Mqtt.CONNACK || reply.body.size < 2) throw IOException("Unexpected reply from robot")
                when (val code = reply.body[1].toInt()) {
                    0 -> Unit
                    4, 5 -> throw LoginRejectedException()
                    else -> throw IOException("Robot refused the connection (code $code)")
                }
                // Pings are answered, so silence for two intervals means the robot is gone.
                connection.tls.socket.soTimeout = KEEP_ALIVE_SECONDS * 2000
                return connection
            } catch (e: Exception) {
                connection.close()
                throw e
            }
        }

        private fun parse(payload: ByteArray): JsonObject? = try {
            Json.parseToJsonElement(payload.decodeToString()) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
