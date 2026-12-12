package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.cloud.AuditLog
import com.example.data.cloud.SecurityLog
import com.example.data.cloud.UiState
import com.example.data.cloud.UserAccount
import com.example.ui.admin.AdminGateState
import com.example.ui.admin.AdminViewModel
import com.example.ui.localization.LocalAppStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusWarning
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun AdminDashboardScreen(
    adminViewModel: AdminViewModel,
    currentUserId: String,
    onHidden: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val gateState by adminViewModel.gateState.collectAsStateWithLifecycle()
    val authError by adminViewModel.authError.collectAsStateWithLifecycle()
    val isBusy by adminViewModel.isBusy.collectAsStateWithLifecycle()
    val lockoutSeconds by adminViewModel.lockoutSecondsRemaining.collectAsStateWithLifecycle()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        when (gateState) {
            AdminGateState.Checking -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            AdminGateState.Unauthorized -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.widthIn(max = 420.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Block,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(54.dp)
                        )
                        Text(strings.adminRestrictedTitle, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = strings.adminRestrictedDesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            AdminGateState.NeedsSetup -> {
                AdminSetupForm(
                    title = strings.adminSetupTitle,
                    usernameLabel = strings.adminUsernameLabel,
                    passcodeLabel = strings.adminPasswordLabel,
                    submitLabel = strings.adminCreateAction,
                    isCloudAuthenticated = adminViewModel.isCloudAuthenticated,
                    error = authError,
                    isBusy = isBusy,
                    onSubmit = { user, pass, confirm ->
                        adminViewModel.setupAdminCredentials(user, pass, confirm)
                    }
                )
            }

            AdminGateState.Locked -> {
                AdminUnlockForm(
                    title = strings.adminLockedTitle,
                    usernameLabel = strings.adminUsernameLabel,
                    passcodeLabel = strings.adminPasswordLabel,
                    submitLabel = strings.adminUnlockAction,
                    error = authError,
                    lockoutSeconds = lockoutSeconds,
                    onUnlock = { user, pass ->
                        adminViewModel.unlockAdminDashboard(user, pass)
                    }
                )
            }

            AdminGateState.Unlocked -> {
                AdminUnlockedContent(
                    adminViewModel = adminViewModel,
                    currentUserId = currentUserId,
                    onHidden = onHidden
                )
            }
        }
    }
}

@Composable
private fun AdminSetupForm(
    title: String,
    usernameLabel: String,
    passcodeLabel: String,
    submitLabel: String,
    isCloudAuthenticated: Boolean,
    error: String?,
    isBusy: Boolean,
    onSubmit: (String, String, String) -> Unit
) {
    var username by remember { mutableStateOf("") }
    var passcode by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = if (isCloudAuthenticated) {
                        "Set your private owner username and passcode. Credentials are protected with salted PBKDF2-HMAC-SHA256 hashing and never stored in plain text."
                    } else {
                        "Claim your local Admin Panel by choosing an owner username and passcode for this device. Protected with salted PBKDF2-HMAC-SHA256 hashing."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(usernameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_setup_username")
                )
                OutlinedTextField(
                    value = passcode,
                    onValueChange = { passcode = it },
                    label = { Text(passcodeLabel) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_setup_passcode")
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = { Text("Confirm Passcode") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_setup_confirm")
                )
                if (!error.isNullOrBlank()) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = { onSubmit(username, passcode, confirm) },
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("admin_setup_submit")
                ) {
                    if (isBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text(submitLabel)
                }
            }
        }
    }
}

@Composable
private fun AdminUnlockForm(
    title: String,
    usernameLabel: String,
    passcodeLabel: String,
    submitLabel: String,
    error: String?,
    lockoutSeconds: Int,
    onUnlock: (String, String) -> Unit
) {
    var username by remember { mutableStateOf("") }
    var passcode by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(usernameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_login_username")
                )
                OutlinedTextField(
                    value = passcode,
                    onValueChange = { passcode = it },
                    label = { Text(passcodeLabel) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_login_passcode")
                )
                if (!error.isNullOrBlank()) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = { onUnlock(username, passcode) },
                    enabled = lockoutSeconds == 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("admin_unlock_button")
                ) {
                    Icon(Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (lockoutSeconds > 0) "Locked (${lockoutSeconds}s)" else submitLabel)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminUnlockedContent(
    adminViewModel: AdminViewModel,
    currentUserId: String,
    onHidden: () -> Unit
) {
    val usersState by adminViewModel.usersState.collectAsStateWithLifecycle()
    val auditState by adminViewModel.auditLogsState.collectAsStateWithLifecycle()
    val securityState by adminViewModel.securityLogsState.collectAsStateWithLifecycle()
    val localSharesCount by adminViewModel.localSharesCount.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Overview", "Users", "Logins", "Security")

    val users = (usersState as? UiState.Success)?.data.orEmpty()
    val audits = (auditState as? UiState.Success)?.data.orEmpty()
    val securityLogs = (securityState as? UiState.Success)?.data.orEmpty()

    Column(
        modifier = Modifier
            .widthIn(max = 760.dp)
            .fillMaxSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Filled.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (adminViewModel.isCloudAuthenticated) {
                            "Cloud Owner Mode · Private local Wi-Fi messages are never stored or exposed here."
                        } else {
                            "Local Admin Mode · Private shared messages are never exposed here."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedButton(onClick = { adminViewModel.lockDashboard() }) {
                    Icon(Icons.Filled.Lock, contentDescription = "Lock dashboard", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Lock")
                }
                if (!adminViewModel.isCloudAuthenticated) {
                    androidx.compose.material3.IconButton(
                        onClick = {
                            adminViewModel.hideLocalAdminPanel()
                            onHidden()
                        },
                        modifier = Modifier.testTag("hide_local_admin_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VisibilityOff,
                            contentDescription = "Hide Admin Panel from drawer"
                        )
                    }
                }
            }
        }

        PrimaryTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label, maxLines = 1) }
                )
            }
        }

        when (selectedTab) {
            0 -> AdminOverviewTab(
                users = users,
                audits = audits,
                securityLogs = securityLogs,
                localSharesOverride = if (adminViewModel.isCloudAuthenticated) null else localSharesCount
            )
            1 -> AdminUsersTab(usersState = usersState, currentUserId = currentUserId, onToggleStatus = { adminViewModel.toggleUserStatus(it) })
            2 -> AdminAuditsTab(auditState = auditState)
            3 -> AdminSecurityTab(securityState = securityState)
        }
    }
}

@Composable
private fun AdminOverviewTab(
    users: List<UserAccount>,
    audits: List<AuditLog>,
    securityLogs: List<SecurityLog>,
    localSharesOverride: Int? = null
) {
    val totalUsers = users.size
    val activeUsers = users.count { it.accountStatus == "active" }
    val totalLogins = users.sumOf { it.totalLoginsCount }
    val totalLocalShares = localSharesOverride?.toLong() ?: users.sumOf { it.totalSharesCount }
    val failedAlerts = securityLogs.count {
        it.eventType in setOf(
            "FAILED_ADMIN_LOGIN",
            "RATE_LIMIT_TRIGGERED",
            "LOCAL_LOGIN_FAILED",
            "SUSPENDED_LOGIN_BLOCKED"
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard("Registered Users", totalUsers.toString(), Modifier.weight(1f))
                KpiCard("Active Accounts", activeUsers.toString(), Modifier.weight(1f))
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard("Total Logins", totalLogins.toString(), Modifier.weight(1f))
                KpiCard("Local Shares (Count)", totalLocalShares.toString(), Modifier.weight(1f))
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard("Audit Events", audits.size.toString(), Modifier.weight(1f))
                KpiCard("Security Alerts", failedAlerts.toString(), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.border(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
            MaterialTheme.shapes.medium
        )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AdminUsersTab(
    usersState: UiState<List<UserAccount>>,
    currentUserId: String,
    onToggleStatus: (UserAccount) -> Unit
) {
    when (usersState) {
        UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is UiState.Error -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(usersState.message) }
        is UiState.Success -> {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(usersState.data, key = { it.userId }) { user ->
                    val isSuspended = user.accountStatus == "suspended"
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("${user.displayName} (${user.role})", style = MaterialTheme.typography.titleSmall)
                                Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "Device: ${user.deviceName} · Logins: ${user.totalLoginsCount} · Shares: ${user.totalSharesCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Status: ${user.accountStatus.uppercase()} · Last login: ${formatTimestamp(user.lastLoginAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSuspended) StatusError else StatusOnline
                                )
                            }
                            if (user.userId != currentUserId) {
                                OutlinedButton(onClick = { onToggleStatus(user) }) {
                                    Text(if (isSuspended) "Activate" else "Suspend")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminAuditsTab(auditState: UiState<List<AuditLog>>) {
    when (auditState) {
        UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is UiState.Error -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(auditState.message) }
        is UiState.Success -> {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(auditState.data, key = { it.id.ifBlank { it.hashCode().toString() } }) { log ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${log.eventType} · ${log.userEmail}", style = MaterialTheme.typography.labelMedium)
                                Text(log.details, style = MaterialTheme.typography.bodySmall)
                                Text("${log.deviceModel} · ${formatTimestamp(log.createdAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminSecurityTab(securityState: UiState<List<SecurityLog>>) {
    when (securityState) {
        UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is UiState.Error -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(securityState.message) }
        is UiState.Success -> {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(securityState.data, key = { it.id.ifBlank { it.hashCode().toString() } }) { log ->
                    val tint = when (log.severity) {
                        "HIGH" -> StatusError
                        "MEDIUM" -> StatusWarning
                        else -> MaterialTheme.colorScheme.secondary
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("[${log.severity}] ${log.eventType}", style = MaterialTheme.typography.labelMedium, color = tint)
                                Text(log.details, style = MaterialTheme.typography.bodySmall)
                                Text("${log.userEmail} · ${formatTimestamp(log.createdAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimestamp(ts: Timestamp?): String {
    if (ts == null) return "Pending"
    return SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()).format(ts.toDate())
}
