package com.nezhar.app980

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nezhar.app980.robot.Activity
import com.nezhar.app980.robot.Command
import com.nezhar.app980.robot.RobotState
import com.nezhar.app980.robot.RoomPayload

@Composable
fun RobotScreen(model: RobotViewModel, modifier: Modifier = Modifier) {
    val link by model.link.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    val rooms by model.rooms.collectAsStateWithLifecycle()
    val connected = link == Link.Connected
    var forgetting by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(state.name ?: "Roomba", style = MaterialTheme.typography.headlineMedium)
        StatusCard(link, state)
        Controls(state.activity, connected, model::send)
        Rooms(
            rooms = rooms,
            candidate = remember(state.lastCommand) { RoomPayload.from(state.lastCommand) },
            enabled = connected,
            onClean = model::clean,
            onAdd = model::addRoom,
            onRemove = model::removeRoom,
        )
        TextButton(onClick = { forgetting = true }) { Text("Forget this robot") }
    }

    if (forgetting) {
        ConfirmDialog(
            text = "Forget this robot and its saved rooms?",
            action = "Forget",
            onConfirm = model::forgetRobot,
            onDismiss = { forgetting = false },
        )
    }
}

@Composable
private fun StatusCard(link: Link, state: RobotState) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when (link) {
                Link.Connecting -> Text("Connecting…", style = MaterialTheme.typography.headlineSmall)
                is Link.Failed -> {
                    Text("Offline", style = MaterialTheme.typography.headlineSmall)
                    Text(link.reason)
                }
                Link.Connected -> {
                    Text(state.activity.label(), style = MaterialTheme.typography.headlineSmall)
                    state.battery?.let { Text("Battery $it%") }
                    state.minutes?.let { Text("Running for $it min") }
                    if (state.binMissing) Text("Bin is missing", color = MaterialTheme.colorScheme.error)
                    if (state.binFull) Text("Bin is full", color = MaterialTheme.colorScheme.error)
                    if (state.error != 0) Text("Robot error ${state.error}", color = MaterialTheme.colorScheme.error)
                    if (state.notReady != 0) Text("Not ready to clean (code ${state.notReady})")
                }
            }
        }
    }
}

private fun Activity.label() = when (this) {
    Activity.UNKNOWN -> "Connected"
    Activity.CHARGING -> "On the dock"
    Activity.CLEANING -> "Cleaning"
    Activity.PAUSED -> "Paused"
    Activity.IDLE -> "Stopped"
    Activity.RETURNING -> "Returning to dock"
    Activity.EMPTYING -> "Emptying bin"
    Activity.STUCK -> "Stuck"
}

@Composable
private fun Controls(activity: Activity, enabled: Boolean, onCommand: (Command) -> Unit) {
    val (label, command) = when (activity) {
        Activity.CLEANING, Activity.RETURNING -> "Pause" to Command.PAUSE
        Activity.PAUSED, Activity.STUCK -> "Resume" to Command.RESUME
        else -> "Clean" to Command.START
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { onCommand(command) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        ) {
            Text(label, style = MaterialTheme.typography.titleLarge)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Dock" to Command.DOCK, "Stop" to Command.STOP, "Find" to Command.FIND).forEach { (text, action) ->
                FilledTonalButton(
                    onClick = { onCommand(action) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(text)
                }
            }
        }
    }
}

@Composable
private fun Rooms(
    rooms: List<Room>,
    candidate: RoomPayload?,
    enabled: Boolean,
    onClean: (Room) -> Unit,
    onAdd: (String, RoomPayload) -> Unit,
    onRemove: (Room) -> Unit,
) {
    var adding by remember { mutableStateOf<RoomPayload?>(null) }
    var removing by remember { mutableStateOf<Room?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Rooms", style = MaterialTheme.typography.titleLarge)
        rooms.forEach { room ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(room.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = { removing = room }) { Text("Remove") }
                Button(onClick = { onClean(room) }, enabled = enabled) { Text("Clean room") }
            }
        }
        if (candidate != null) {
            OutlinedButton(onClick = { adding = candidate }) { Text("Save last cleaned room") }
        } else {
            Text("To add a room, clean it once from the iRobot app, then come back here to save it.")
        }
    }

    adding?.let { payload ->
        var name by remember { mutableStateOf(payload.suggestedName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text(if (payload.regionCount == 1) "Save room" else "Save ${payload.regionCount} rooms") },
            text = {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onAdd(name.trim(), payload)
                        adding = null
                    },
                    enabled = name.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { adding = null }) { Text("Cancel") } },
        )
    }
    removing?.let { room ->
        ConfirmDialog("Remove ${room.name}?", "Remove room", { onRemove(room) }, { removing = null })
    }
}

@Composable
private fun ConfirmDialog(text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
