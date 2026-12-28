package com.nezhar.app980

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.nezhar.app980.robot.RoomPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Robot(val host: String, val blid: String, val password: String, val fingerprint: String)

data class Room(val id: String, val name: String, val payload: RoomPayload)

/** Remembers the paired robot and saved rooms on this device. */
class RobotStore(context: Context) {
    private val prefs = context.getSharedPreferences("robot", Context.MODE_PRIVATE)

    private val mutableRobot = MutableStateFlow(loadRobot())
    val robot: StateFlow<Robot?> = mutableRobot

    private val mutableRooms = MutableStateFlow(loadRooms())
    val rooms: StateFlow<List<Room>> = mutableRooms

    fun save(robot: Robot) {
        prefs.edit {
            putString("host", robot.host)
            putString("blid", robot.blid)
            putString("password", encrypt(robot.password))
            putString("fingerprint", robot.fingerprint)
        }
        mutableRobot.value = robot
    }

    /** The router gave the robot a new address. */
    fun moveTo(host: String) {
        val moved = robot.value?.copy(host = host) ?: return
        prefs.edit { putString("host", host) }
        mutableRobot.value = moved
    }

    fun forget() {
        prefs.edit { clear() }
        mutableRobot.value = null
        mutableRooms.value = emptyList()
    }

    fun addRoom(name: String, payload: RoomPayload) =
        saveRooms(rooms.value + Room(UUID.randomUUID().toString(), name, payload))

    fun removeRoom(room: Room) = saveRooms(rooms.value.filter { it.id != room.id })

    private fun loadRobot(): Robot? {
        return try {
            Robot(
                host = prefs.getString("host", null) ?: return null,
                blid = prefs.getString("blid", null) ?: return null,
                password = decrypt(prefs.getString("password", null) ?: return null),
                fingerprint = prefs.getString("fingerprint", null) ?: return null,
            )
        } catch (_: GeneralSecurityException) {
            null // the key is gone, so the robot has to be paired again
        }
    }

    private fun loadRooms(): List<Room> = try {
        (Json.parseToJsonElement(prefs.getString("rooms", null) ?: "[]") as JsonArray).mapNotNull {
            val room = it.jsonObject
            Room(
                id = room.getValue("id").jsonPrimitive.content,
                name = room.getValue("name").jsonPrimitive.content,
                payload = RoomPayload.from(room.getValue("payload").jsonObject) ?: return@mapNotNull null,
            )
        }
    } catch (_: RuntimeException) {
        emptyList()
    }

    private fun saveRooms(rooms: List<Room>) {
        val json = JsonArray(
            rooms.map {
                JsonObject(
                    mapOf("id" to JsonPrimitive(it.id), "name" to JsonPrimitive(it.name), "payload" to it.payload.json),
                )
            },
        )
        prefs.edit { putString("rooms", json.toString()) }
        mutableRooms.value = rooms
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_NAME, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            KEY_NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(text: String): String {
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        return cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).decodeToString()
    }

    private companion object {
        const val KEY_NAME = "robot-password"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
