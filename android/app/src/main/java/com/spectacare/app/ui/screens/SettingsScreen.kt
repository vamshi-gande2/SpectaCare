package com.spectacare.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.spectacare.app.data.local.UserSettingsEntity
import com.spectacare.app.domain.FamilyAlertPolicy
import com.spectacare.app.domain.ReminderPolicy
import com.spectacare.app.usage.InstalledAppInfo

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettingsEntity,
    installedApps: List<InstalledAppInfo>,
    hasUsageAccessPermission: Boolean,
    onIntervalSelected: (Int) -> Unit,
    onCooldownSelected: (Int) -> Unit,
    onSoundToggled: (Boolean) -> Unit,
    onAppMonitorToggled: (Boolean) -> Unit,
    onToggleMonitoredApp: (String) -> Unit,
    onOpenUsageAccessSettings: () -> Unit,
    onSaveFamilySettings: (Boolean, String, String, Int, String, Boolean) -> Unit,
    onTestFamilyAlert: () -> Unit,
    modifier: Modifier = Modifier
) {
    val intervalOptions = listOf(15, 30, 45, 60, 120)
    val cooldownOptions = listOf(5, 10, 15, 30)
    val thresholdOptions = listOf(2, 3, 5)

    val selectedPackages = remember(settings.monitoredAppPackagesCsv) {
        ReminderPolicy.parseMonitoredPackages(settings.monitoredAppPackagesCsv)
    }

    var appSearchQuery by remember { mutableStateOf("") }
    val filteredApps = remember(installedApps, appSearchQuery) {
        val query = appSearchQuery.trim().lowercase()
        val matches = if (query.isEmpty()) {
            installedApps
        } else {
            installedApps.filter {
                it.label.lowercase().contains(query) || it.packageName.lowercase().contains(query)
            }
        }
        matches.take(16)
    }

    var familyEnabled by remember { mutableStateOf(settings.familyAlertEnabled) }
    var familyName by remember { mutableStateOf(settings.familyMemberName) }
    var familyContact by remember { mutableStateOf(settings.familyContactInfo) }
    var missedThreshold by remember { mutableIntStateOf(settings.missedThreshold) }
    var familyRelayUrl by remember { mutableStateOf(settings.familyRelayUrl) }
    var companionMode by remember { mutableStateOf(settings.familyCompanionMode) }

    LaunchedEffect(settings) {
        familyEnabled = settings.familyAlertEnabled
        familyName = settings.familyMemberName
        familyContact = settings.familyContactInfo
        missedThreshold = settings.missedThreshold
        familyRelayUrl = settings.familyRelayUrl
        companionMode = settings.familyCompanionMode
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Reminder Interval", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Android WorkManager enforces a minimum 15-minute background repeat interval to preserve battery.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    intervalOptions.forEach { minutes ->
                        FilterChip(
                            selected = settings.intervalMinutes == minutes,
                            onClick = { onIntervalSelected(minutes) },
                            label = { Text("${minutes}m") }
                        )
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Cooldown Period", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Prevents duplicate reminders within this window.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cooldownOptions.forEach { minutes ->
                        FilterChip(
                            selected = settings.cooldownMinutes == minutes,
                            onClick = { onCooldownSelected(minutes) },
                            label = { Text("${minutes}m") }
                        )
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Notification Sound", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Turn off for silent visual reminders only.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.soundEnabled,
                    onCheckedChange = onSoundToggled
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Selected Phone Apps", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Note when selected apps are used during reminder checks (uses UsageStatsManager).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.appMonitorEnabled,
                        onCheckedChange = onAppMonitorToggled
                    )
                }

                if (!hasUsageAccessPermission) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenUsageAccessSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Grant Usage Access in Android Settings")
                    }
                }

                if (installedApps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = appSearchQuery,
                        onValueChange = { appSearchQuery = it },
                        label = { Text("Filter installed apps") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        filteredApps.forEach { app ->
                            FilterChip(
                                selected = app.packageName in selectedPackages,
                                onClick = { onToggleMonitoredApp(app.packageName) },
                                label = { Text(app.label) }
                            )
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Family Alert (FCM Topics)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Optionally alert a paired family device after repeated missed reminders (60m cooldown).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = familyEnabled,
                        onCheckedChange = { familyEnabled = it }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = familyName,
                    onValueChange = { familyName = it },
                    label = { Text("Family Member Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = familyContact,
                    onValueChange = { familyContact = it },
                    label = { Text("Shared Family Pair Code (e.g. home-care)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val previewTopic = FamilyAlertPolicy.sanitizeTopicName(familyContact)
                if (previewTopic.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "FCM Topic: $previewTopic",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = familyRelayUrl,
                    onValueChange = { familyRelayUrl = it },
                    label = { Text("Optional HTTPS FCM Relay URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Family Receiver Mode", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Subscribe this device to receive alerts for the Pair Code above.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = companionMode,
                        onCheckedChange = { companionMode = it }
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Alert after consecutive missed reminders:",
                    style = MaterialTheme.typography.labelMedium
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    thresholdOptions.forEach { count ->
                        FilterChip(
                            selected = missedThreshold == count,
                            onClick = { missedThreshold = count },
                            label = { Text("$count missed") }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        onSaveFamilySettings(
                            familyEnabled,
                            familyName,
                            familyContact,
                            missedThreshold,
                            familyRelayUrl,
                            companionMode
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Family Settings")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onTestFamilyAlert,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test Family Alert")
                }
            }
        }
    }
}
