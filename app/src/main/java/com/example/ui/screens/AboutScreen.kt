package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.localization.LocalAppStrings

@Composable
fun AboutScreen(
    isLocalMode: Boolean = false,
    isLocalAdminEnabled: Boolean = false,
    onVerifyOwnerEmail: (String, (Boolean, String?) -> Unit) -> Unit = { _, cb -> cb(false, null) },
    onAdminUnlockedNavigate: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    var versionTapCount by remember { mutableIntStateOf(0) }
    var lastTapMs by remember { mutableLongStateOf(0L) }
    var showOwnerDialog by remember { mutableStateOf(false) }
    var ownerEmailInput by remember { mutableStateOf("") }
    var ownerVerifyError by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Image(
                painter = painterResource(id = R.drawable.img_wishare_icon),
                contentDescription = strings.appName,
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(24.dp)),
                contentScale = ContentScale.Crop
            )
            Text(
                text = strings.appName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = strings.aboutVersion,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.clickable(
                    enabled = isLocalMode && !isLocalAdminEnabled,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    val now = System.currentTimeMillis()
                    if (now - lastTapMs > 3000L) {
                        versionTapCount = 1
                    } else {
                        versionTapCount++
                    }
                    lastTapMs = now
                    if (versionTapCount >= 7) {
                        versionTapCount = 0
                        ownerVerifyError = null
                        showOwnerDialog = true
                    }
                }
            )
            Text(
                text = strings.aboutArchitectureDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            AboutFeatureCard(
                icon = Icons.Filled.Wifi,
                title = "Local Wi-Fi & Hotspot First",
                description = "Peers discover each other automatically via Android NSD (_wishare._tcp) and transfer text, photos, videos, and files directly over TCP sockets without internet relays."
            )
            AboutFeatureCard(
                icon = Icons.Filled.QrCode2,
                title = "QR Pairing & Auto-Reconnect",
                description = "Scan a peer QR code or enter an IP address directly. Previously connected peers reconnect automatically when back on the same Wi-Fi."
            )
            AboutFeatureCard(
                icon = Icons.Filled.Lock,
                title = "Strict Privacy Boundary",
                description = "Your notes, photos, videos, and files stay only on your devices in local storage and are never sent to cloud analytics or the Admin Dashboard."
            )
        }
    }

    if (showOwnerDialog) {
        AlertDialog(
            onDismissRequest = {
                showOwnerDialog = false
                ownerVerifyError = null
            },
            title = { Text("Owner Verification") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter the registered app owner email to reveal the Local Admin Panel on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = ownerEmailInput,
                        onValueChange = { ownerEmailInput = it },
                        label = { Text("Owner Email") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("owner_verify_email_input")
                    )
                    if (!ownerVerifyError.isNullOrBlank()) {
                        Text(
                            text = ownerVerifyError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onVerifyOwnerEmail(ownerEmailInput) { ok, err ->
                            if (ok) {
                                showOwnerDialog = false
                                ownerEmailInput = ""
                                ownerVerifyError = null
                                onAdminUnlockedNavigate()
                            } else {
                                ownerVerifyError = err ?: "Verification failed"
                            }
                        }
                    },
                    modifier = Modifier.testTag("owner_verify_submit_button")
                ) {
                    Text("Verify")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showOwnerDialog = false
                        ownerVerifyError = null
                    }
                ) {
                    Text(strings.cancelAction)
                }
            }
        )
    }
}

@Composable
private fun AboutFeatureCard(
    icon: ImageVector,
    title: String,
    description: String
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
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 2.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
