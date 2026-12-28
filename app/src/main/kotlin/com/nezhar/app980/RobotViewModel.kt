package com.nezhar.app980

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nezhar.app980.robot.Command
import com.nezhar.app980.robot.FoundRobot
import com.nezhar.app980.robot.Pairing
import com.nezhar.app980.robot.RobotConnection
import com.nezhar.app980.robot.RobotState
import com.nezhar.app980.robot.RoomPayload
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface Link {
    data object Connecting : Link
    data object Connected : Link
    data class Failed(val reason: String) : Link
}

enum class PairingStep { IDLE, SEARCHING, FETCHING_PASSWORD, CONNECTING }

class RobotViewModel(application: Application) : AndroidViewModel(application) {
    private val store = RobotStore(application)
    val robot = store.robot
    val rooms = store.rooms

    private val mutableLink = MutableStateFlow<Link>(Link.Connecting)
    val link: StateFlow<Link> = mutableLink

    private val mutableState = MutableStateFlow(RobotState())
    val state: StateFlow<RobotState> = mutableState

    private val mutableStep = MutableStateFlow(PairingStep.IDLE)
    val step: StateFlow<PairingStep> = mutableStep

    private val mutableFound = MutableStateFlow<List<FoundRobot>>(emptyList())
    val found: StateFlow<List<FoundRobot>> = mutableFound

    private val mutableMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = mutableMessages

    @Volatile private var connection: RobotConnection? = null

    /** Holds the robot's only local connection until cancelled, reconnecting when it drops. */
    suspend fun stayConnected() {
        robot.collectLatest { robot ->
            mutableState.value = RobotState()
            mutableLink.value = Link.Connecting
            while (robot != null) {
                try {
                    listenTo(robot)
                } catch (e: IOException) {
                    mutableLink.value = Link.Failed(e.describe())
                }
                delay(RECONNECT_MS)
            }
        }
    }

    private suspend fun listenTo(robot: Robot) = withContext(Dispatchers.IO) {
        val opened = RobotConnection.open(robot.host, robot.blid, robot.password, robot.fingerprint)
        try {
            ensureActive()
            connection = opened
            mutableLink.value = Link.Connected
            // Reading blocks, so cancellation has to close the socket.
            val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    opened.close()
                }
            }
            opened.listen { mutableState.value = it }
            closer.cancel()
        } finally {
            connection = null
            opened.close()
        }
    }

    fun send(command: Command) = perform { it.send(command) }

    fun clean(room: Room) = perform { it.cleanRooms(room.payload.withCurrentMap(state.value)) }

    private fun perform(action: (RobotConnection) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                action(connection ?: throw IOException("Not connected"))
            } catch (e: IOException) {
                mutableMessages.emit(e.describe())
            }
        }
    }

    fun addRoom(name: String, payload: RoomPayload) = store.addRoom(name, payload)

    fun removeRoom(room: Room) = store.removeRoom(room)

    fun forgetRobot() = store.forget()

    fun search() = pair(PairingStep.SEARCHING) {
        mutableFound.value = Pairing.discover()
        if (mutableFound.value.isEmpty()) {
            mutableMessages.emit("No robot found. Check that the phone is on the same Wi-Fi, or enter the IP address.")
        }
    }

    fun fetchPassword(host: String, onPassword: (String) -> Unit) = pair(PairingStep.FETCHING_PASSWORD) {
        val password = Pairing.fetchPassword(host)
        withContext(Dispatchers.Main) { onPassword(password) }
    }

    fun connect(host: String, blid: String, password: String) = pair(PairingStep.CONNECTING) {
        val fingerprint = RobotConnection.open(host, blid, password, fingerprint = null).use { it.fingerprint }
        store.save(Robot(host, blid, password, fingerprint))
    }

    private fun pair(step: PairingStep, block: suspend () -> Unit) {
        if (mutableStep.value != PairingStep.IDLE) return
        mutableStep.value = step
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: IOException) {
                mutableMessages.emit(e.describe())
            } finally {
                mutableStep.value = PairingStep.IDLE
            }
        }
    }

    private fun IOException.describe(): String = when (this) {
        is java.net.ConnectException, is java.net.NoRouteToHostException, is java.net.SocketTimeoutException ->
            "Can't reach the robot. It accepts one local connection, so close other apps or rest980."
        else -> message ?: "Connection failed"
    }

    private companion object {
        const val RECONNECT_MS = 5_000L
    }
}
