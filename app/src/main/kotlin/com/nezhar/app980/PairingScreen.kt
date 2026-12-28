package com.nezhar.app980

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PairingScreen(model: RobotViewModel, modifier: Modifier = Modifier) {
    val step by model.step.collectAsStateWithLifecycle()
    val found by model.found.collectAsStateWithLifecycle()
    var host by rememberSaveable { mutableStateOf("") }
    var blid by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // not saved to disk by the system
    val idle = step == PairingStep.IDLE

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Pair your Roomba", style = MaterialTheme.typography.headlineMedium)
        Text("The phone and the robot must be on the same Wi-Fi.")

        OutlinedButton(onClick = model::search, enabled = idle, modifier = Modifier.fillMaxWidth()) {
            Text(if (step == PairingStep.SEARCHING) "Searching…" else "Find robots")
        }
        found.forEach { robot ->
            OutlinedCard(
                onClick = {
                    host = robot.ip
                    blid = robot.blid
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(robot.name, style = MaterialTheme.typography.titleMedium)
                    Text(robot.ip, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        OutlinedTextField(
            value = host,
            onValueChange = { host = it.trim() },
            label = { Text("IP address") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = blid,
            onValueChange = { blid = it.trim() },
            label = { Text("BLID") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it.trim() },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            "No password? With the robot on its dock, hold HOME for about 2 seconds until it plays a tone, " +
                "then get the password. Some firmware doesn't allow this.",
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(
            onClick = { model.fetchPassword(host) { password = it } },
            enabled = idle && host.isNotEmpty(),
        ) {
            Text(if (step == PairingStep.FETCHING_PASSWORD) "Waiting for robot…" else "Get password from robot")
        }
        Button(
            onClick = { model.connect(host, blid, password) },
            enabled = idle && host.isNotEmpty() && blid.isNotEmpty() && password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (step == PairingStep.CONNECTING) "Connecting…" else "Connect")
        }
    }
}
