package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.network.NotificationHelper
import com.example.ui.WiShareViewModel
import com.example.ui.auth.BiometricHelper
import com.example.ui.localization.LocalAppStrings

@Composable
fun SettingsScreen(
    viewModel: WiShareViewModel,
    userEmail: String,
    onSignOutClicked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var deviceNameDraft by remember { mutableStateOf(settings.customDeviceName) }
    LaunchedEffect(settings.customDeviceName) {
        deviceNameDraft = settings.customDeviceName
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setNotificationsEnabled(granted)
        if (!granted) {
            viewModel.emitMessage("Notification permission denied")
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Appearance & Language
            SettingsSectionCard(title = strings.appearanceSection) {
                SettingsToggleRow(
                    icon = Icons.Filled.DarkMode,
                    title = strings.darkThemeLabel,
                    subtitle = strings.darkThemeDesc,
                    checked = settings.isDarkTheme,
                    onCheckedChange = { viewModel.setDarkTheme(it) },
                    testTag = "theme_toggle_switch"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(strings.languageLabel, style = MaterialTheme.typography.titleSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.languageCode == "en",
                            onClick = { viewModel.setLanguageCode("en") },
                            label = { Text(strings.languageEnglish) },
                            modifier = Modifier.testTag("lang_en_chip")
                        )
                        FilterChip(
                            selected = settings.languageCode == "ur",
                            onClick = { viewModel.setLanguageCode("ur") },
                            label = { Text(strings.languageUrdu) },
                            modifier = Modifier.testTag("lang_ur_chip")
                        )
                    }
                }
            }

            // 2. Device Identity
            SettingsSectionCard(title = strings.deviceIdentitySection) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = deviceNameDraft,
                        onValueChange = { deviceNameDraft = it.take(48) },
                        label = { Text(strings.customDeviceNameLabel) },
                        leadingIcon = { Icon(Icons.Filled.Devices, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("device_name_input")
                    )
                    Button(
                        onClick = { viewModel.setCustomDeviceName(deviceNameDraft) },
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("save_device_name_button")
                    ) {
                        Text(strings.saveNameAction)
                    }
                }
            }

            // 3. Editor & Notifications
            SettingsSectionCard(title = strings.editorPreferencesSection) {
                SettingsToggleRow(
                    icon = Icons.Filled.Tune,
                    title = strings.advancedEditorLabel,
                    subtitle = strings.advancedEditorDesc,
                    checked = settings.advancedEditorMode,
                    onCheckedChange = { viewModel.setAdvancedEditorMode(it) },
                    testTag = "advanced_editor_switch"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Filled.NotificationsActive,
                    title = strings.notificationsLabel,
                    subtitle = strings.notificationsDesc,
                    checked = settings.notificationsEnabled,
                    onCheckedChange = { enable ->
                        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !NotificationHelper.hasNotificationPermission(context)
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.setNotificationsEnabled(enable)
                        }
                    },
                    testTag = "notifications_switch"
                )
            }

            // 4. Connection & Privacy
            SettingsSectionCard(title = strings.connectionPrivacySection) {
                SettingsToggleRow(
                    icon = Icons.Filled.Sync,
                    title = strings.liveUpdatesLabel,
                    subtitle = strings.liveUpdatesDesc,
                    checked = settings.liveTextUpdatesEnabled,
                    onCheckedChange = { viewModel.setLiveTextUpdates(it) },
                    testTag = "live_updates_switch"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Filled.Devices,
                    title = strings.autoReconnectLabel,
                    subtitle = strings.autoReconnectDesc,
                    checked = settings.autoReconnectEnabled,
                    onCheckedChange = { viewModel.setAutoReconnect(it) },
                    testTag = "auto_reconnect_switch"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Filled.Security,
                    title = strings.autoSaveReceivedLabel,
                    subtitle = strings.autoSaveReceivedDesc,
                    checked = settings.autoSaveReceived,
                    onCheckedChange = { viewModel.setAutoSaveReceived(it) },
                    testTag = "auto_save_received_switch"
                )
            }

            // 5. Security & Fingerprint Lock
            SettingsSectionCard(title = strings.securitySection) {
                SettingsToggleRow(
                    icon = Icons.Filled.Fingerprint,
                    title = strings.biometricLockLabel,
                    subtitle = strings.biometricLockDesc,
                    checked = settings.biometricLockEnabled,
                    onCheckedChange = { wantEnabled ->
                        BiometricHelper.authenticate(
                            context = context,
                            title = if (wantEnabled) "Enable App Lock" else "Disable App Lock",
                            subtitle = "Confirm with your fingerprint or phone lock",
                            onSuccess = {
                                viewModel.setBiometricLockEnabled(wantEnabled)
                                viewModel.emitMessage(
                                    if (wantEnabled) "Fingerprint lock enabled" else "Fingerprint lock disabled"
                                )
                            },
                            onError = { err ->
                                viewModel.emitMessage(err)
                            }
                        )
                    },
                    testTag = "biometric_lock_switch"
                )
            }

            // 6. Account & Sign Out
            SettingsSectionCard(title = "Account") {
                Text(
                    text = userEmail.ifBlank { "Signed in with Google" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onSignOutClicked,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.signOut)
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                MaterialTheme.shapes.large
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
