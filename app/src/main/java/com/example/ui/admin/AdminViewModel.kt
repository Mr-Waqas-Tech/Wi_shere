package com.example.ui.admin

import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.AdminConfig
import com.example.data.cloud.AuditLog
import com.example.data.cloud.CloudAccountRepository
import com.example.data.cloud.PasswordHasher
import com.example.data.cloud.SecurityLog
import com.example.data.cloud.UiState
import com.example.data.cloud.UserAccount
import com.example.data.local.LocalAdminCredentials
import com.example.data.local.LocalAdminRepository
import com.example.data.local.LocalAuthRepository
import com.example.data.local.SettingsRepository
import com.example.data.local.WiShareDatabase
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Date

sealed interface AdminGateState {
    data object Checking : AdminGateState
    data object Unauthorized : AdminGateState
    data object NeedsSetup : AdminGateState
    data object Locked : AdminGateState
    data object Unlocked : AdminGateState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AdminViewModel(
    appContext: Context,
    private val cloudRepo: CloudAccountRepository?,
    private val currentUserId: String,
    val isCloudAuthenticated: Boolean,
    private val localAuthRepo: LocalAuthRepository,
    private val localAdminRepo: LocalAdminRepository
) : ViewModel() {

    private val context = appContext.applicationContext
    private val settingsRepo = SettingsRepository(context)
    private val dao = WiShareDatabase.getInstance(context).wiShareDao()

    val isOwnerAdminFlow: StateFlow<Boolean> = if (isCloudAuthenticated) {
        MutableStateFlow(cloudRepo?.isVerifiedOwnerAdmin() == true)
    } else {
        localAdminRepo.ownerEnabledUserIdFlow
            .map { enabledId -> enabledId != null && enabledId == currentUserId }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    }

    val isOwnerAdmin: Boolean
        get() = isOwnerAdminFlow.value

    private val _gateState = MutableStateFlow<AdminGateState>(AdminGateState.Checking)
    val gateState: StateFlow<AdminGateState> = _gateState.asStateFlow()

    private val _cloudAdminConfig = MutableStateFlow<AdminConfig?>(null)
    private val _localAdminCreds = MutableStateFlow<LocalAdminCredentials?>(null)

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private var failedAttempts = 0
    private val _lockoutSecondsRemaining = MutableStateFlow(0)
    val lockoutSecondsRemaining: StateFlow<Int> = _lockoutSecondsRemaining.asStateFlow()
    private var lockoutJob: Job? = null

    val localSharesCount: StateFlow<Int> = if (!isCloudAuthenticated) {
        dao.observeAllHistory()
            .map { entries -> entries.count { it.direction == "SENT" || it.direction == "RECEIVED" } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)
    } else {
        MutableStateFlow(0)
    }

    val usersState: StateFlow<UiState<List<UserAccount>>> = isOwnerAdminFlow.flatMapLatest { allowed ->
        when {
            !allowed -> flowOf(UiState.Error("Owner access required"))
            isCloudAuthenticated && cloudRepo != null -> {
                cloudRepo.observeAllUsers(currentUserId)
                    .map<List<UserAccount>, UiState<List<UserAccount>>> { UiState.Success(it) }
                    .catch { error -> emit(UiState.Error(unwrapError(error, "Failed to load users"))) }
            }
            else -> {
                combine(
                    localAuthRepo.accountsFlow,
                    _localAdminCreds,
                    settingsRepo.settingsFlow
                ) { accounts, adminCreds, settings ->
                    val mapped = accounts.map { acc ->
                        val localId = "local_${acc.username.lowercase()}"
                        val isAdminUser = (adminCreds?.username?.equals(acc.username, ignoreCase = true) == true) ||
                            localId == currentUserId
                        UserAccount(
                            id = localId,
                            userId = localId,
                            displayName = acc.username,
                            email = "Local · ${acc.username}",
                            role = if (isAdminUser) "admin" else "user",
                            accountStatus = acc.status,
                            deviceName = settings.customDeviceName.ifBlank { Build.MODEL ?: "Android" },
                            totalSharesCount = 0L,
                            totalLoginsCount = acc.loginCount.toLong(),
                            createdAt = Timestamp(Date(acc.createdAt)),
                            lastLoginAt = Timestamp(Date(acc.lastLoginAt)),
                            updatedAt = Timestamp(Date(acc.lastLoginAt))
                        )
                    }
                    UiState.Success(mapped) as UiState<List<UserAccount>>
                }.catch { error ->
                    emit(UiState.Error(error.localizedMessage ?: "Failed to load local accounts"))
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val auditLogsState: StateFlow<UiState<List<AuditLog>>> = isOwnerAdminFlow.flatMapLatest { allowed ->
        when {
            !allowed -> flowOf(UiState.Error("Owner access required"))
            isCloudAuthenticated && cloudRepo != null -> {
                cloudRepo.observeAllAuditLogs(currentUserId)
                    .map<List<AuditLog>, UiState<List<AuditLog>>> { UiState.Success(it) }
                    .catch { error -> emit(UiState.Error(unwrapError(error, "Failed to load audit logs"))) }
            }
            else -> {
                localAdminRepo.logsFlow
                    .map<List<com.example.data.local.LocalAdminLogEntry>, UiState<List<AuditLog>>> { entries ->
                        val auditEvents = entries.filter {
                            it.eventType in setOf(
                                "LOGIN_SUCCESS",
                                "LOCAL_REGISTER",
                                "ADMIN_UNLOCK_SUCCESS",
                                "ADMIN_PASSCODE_CONFIGURED",
                                "ACCOUNT_STATUS_CHANGED",
                                "OWNER_LOCAL_ACCESS_GRANTED"
                            )
                        }.map { entry ->
                            AuditLog(
                                id = entry.id,
                                userId = "local_${entry.actor.lowercase()}",
                                userEmail = entry.actor,
                                eventType = entry.eventType,
                                details = entry.details,
                                deviceModel = entry.deviceModel,
                                createdAt = Timestamp(Date(entry.timestamp))
                            )
                        }
                        UiState.Success(auditEvents)
                    }
                    .catch { error ->
                        emit(UiState.Error(error.localizedMessage ?: "Failed to load local audit logs"))
                    }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val securityLogsState: StateFlow<UiState<List<SecurityLog>>> = isOwnerAdminFlow.flatMapLatest { allowed ->
        when {
            !allowed -> flowOf(UiState.Error("Owner access required"))
            isCloudAuthenticated && cloudRepo != null -> {
                cloudRepo.observeAllSecurityLogs(currentUserId)
                    .map<List<SecurityLog>, UiState<List<SecurityLog>>> { UiState.Success(it) }
                    .catch { error -> emit(UiState.Error(unwrapError(error, "Failed to load security logs"))) }
            }
            else -> {
                localAdminRepo.logsFlow
                    .map<List<com.example.data.local.LocalAdminLogEntry>, UiState<List<SecurityLog>>> { entries ->
                        val secEvents = entries.filter {
                            it.eventType in setOf(
                                "FAILED_ADMIN_LOGIN",
                                "RATE_LIMIT_TRIGGERED",
                                "LOCAL_LOGIN_FAILED",
                                "SUSPENDED_LOGIN_BLOCKED",
                                "SUSPICIOUS_ACCESS_ATTEMPT",
                                "ACCOUNT_STATUS_CHANGED",
                                "ADMIN_PASSCODE_CONFIGURED"
                            )
                        }.map { entry ->
                            SecurityLog(
                                id = entry.id,
                                userId = "local_${entry.actor.lowercase()}",
                                userEmail = entry.actor,
                                eventType = entry.eventType,
                                severity = entry.severity,
                                details = entry.details,
                                createdAt = Timestamp(Date(entry.timestamp))
                            )
                        }
                        UiState.Success(secEvents)
                    }
                    .catch { error ->
                        emit(UiState.Error(error.localizedMessage ?: "Failed to load local security logs"))
                    }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    init {
        viewModelScope.launch {
            isOwnerAdminFlow.collect { allowed ->
                if (!allowed) {
                    _gateState.value = AdminGateState.Unauthorized
                    if (isCloudAuthenticated) {
                        cloudRepo?.logSecurityEvent(
                            eventType = "SUSPICIOUS_ACCESS_ATTEMPT",
                            severity = "HIGH",
                            details = "Non-owner user attempted to open private Admin Dashboard"
                        )
                    }
                } else {
                    loadAdminGateConfig()
                }
            }
        }
    }

    private suspend fun loadAdminGateConfig() {
        _gateState.value = AdminGateState.Checking
        if (isCloudAuthenticated && cloudRepo != null) {
            val result = cloudRepo.getAdminConfig()
            result.onSuccess { config ->
                _cloudAdminConfig.value = config
                _gateState.value = if (config == null) AdminGateState.NeedsSetup else AdminGateState.Locked
            }.onFailure { err ->
                _authError.value = err.localizedMessage ?: "Could not load admin configuration"
                _gateState.value = AdminGateState.NeedsSetup
            }
        } else {
            val creds = localAdminRepo.getAdminCredentials()
            _localAdminCreds.value = creds
            _gateState.value = if (creds == null) AdminGateState.NeedsSetup else AdminGateState.Locked
        }
    }

    fun setupAdminCredentials(username: String, passcode: String, confirmPasscode: String) {
        if (!isOwnerAdmin) return
        val cleanUser = username.trim()
        if (cleanUser.length < 3) {
            _authError.value = "Username must be at least 3 characters"
            return
        }
        if (passcode.length < 6) {
            _authError.value = "Passcode must be at least 6 characters"
            return
        }
        if (passcode != confirmPasscode) {
            _authError.value = "Passcodes do not match"
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _authError.value = null
            val hashed = PasswordHasher.hashPasscode(passcode.toCharArray())
            if (isCloudAuthenticated && cloudRepo != null) {
                val res = cloudRepo.saveAdminCredentials(cleanUser, hashed)
                _isBusy.value = false
                res.onSuccess { saved ->
                    _cloudAdminConfig.value = saved
                    _gateState.value = AdminGateState.Unlocked
                }.onFailure { err ->
                    _authError.value = err.localizedMessage ?: "Failed to save admin credentials"
                }
            } else {
                val saved = localAdminRepo.saveAdminCredentials(cleanUser, hashed)
                _isBusy.value = false
                _localAdminCreds.value = saved
                _gateState.value = AdminGateState.Unlocked
            }
        }
    }

    fun unlockAdminDashboard(username: String, passcode: String) {
        if (!isOwnerAdmin) return
        if (_lockoutSecondsRemaining.value > 0) {
            _authError.value = "Too many attempts. Wait ${_lockoutSecondsRemaining.value}s"
            return
        }
        val cleanUser = username.trim()

        val (expectedUser, salt, hash, iterations) = if (isCloudAuthenticated) {
            val config = _cloudAdminConfig.value ?: run {
                _gateState.value = AdminGateState.NeedsSetup
                return
            }
            Quad(config.adminUsername, config.passcodeSaltBase64, config.passcodeHashBase64, config.iterations.toInt())
        } else {
            val creds = _localAdminCreds.value ?: run {
                _gateState.value = AdminGateState.NeedsSetup
                return
            }
            Quad(creds.username, creds.saltBase64, creds.hashBase64, creds.iterations)
        }

        val validUser = cleanUser.equals(expectedUser, ignoreCase = false)
        val validPass = PasswordHasher.verifyPasscode(
            passcode = passcode.toCharArray(),
            saltBase64 = salt,
            expectedHashBase64 = hash,
            iterations = iterations
        )
        if (validUser && validPass) {
            failedAttempts = 0
            _authError.value = null
            _gateState.value = AdminGateState.Unlocked
            viewModelScope.launch {
                if (isCloudAuthenticated) {
                    cloudRepo?.logAuditEvent(
                        eventType = "ADMIN_UNLOCK_SUCCESS",
                        details = "Owner unlocked Private Admin Dashboard"
                    )
                } else {
                    localAdminRepo.appendLog(
                        eventType = "ADMIN_UNLOCK_SUCCESS",
                        severity = "LOW",
                        details = "Owner unlocked Local Admin Dashboard",
                        actor = expectedUser
                    )
                }
            }
        } else {
            failedAttempts++
            val attemptNum = failedAttempts
            viewModelScope.launch {
                if (isCloudAuthenticated) {
                    cloudRepo?.logSecurityEvent(
                        eventType = "FAILED_ADMIN_LOGIN",
                        severity = if (attemptNum >= 3) "HIGH" else "MEDIUM",
                        details = "Failed admin dashboard login attempt #$attemptNum (username entered: ${cleanUser.take(24)})"
                    )
                } else {
                    localAdminRepo.appendLog(
                        eventType = "FAILED_ADMIN_LOGIN",
                        severity = if (attemptNum >= 3) "HIGH" else "MEDIUM",
                        details = "Failed local admin login attempt #$attemptNum (username entered: ${cleanUser.take(24)})",
                        actor = cleanUser.ifBlank { "unknown" }
                    )
                }
            }
            if (failedAttempts >= 5) {
                startRateLimitCooldown()
                _authError.value = "Rate limit triggered. Locked for 60 seconds."
            } else {
                _authError.value = "Invalid admin credentials (${5 - failedAttempts} attempts remaining)"
            }
        }
    }

    fun lockDashboard() {
        val hasCreds = if (isCloudAuthenticated) _cloudAdminConfig.value != null else _localAdminCreds.value != null
        if (isOwnerAdmin && hasCreds) {
            _gateState.value = AdminGateState.Locked
            _authError.value = null
        }
    }

    fun hideLocalAdminPanel() {
        if (isCloudAuthenticated) return
        viewModelScope.launch {
            localAdminRepo.setOwnerEnabledUserId(null)
            _gateState.value = AdminGateState.Unauthorized
            _authError.value = null
        }
    }

    fun toggleUserStatus(user: UserAccount) {
        if (!isOwnerAdmin || user.userId == currentUserId) return
        val nextStatus = if (user.accountStatus == "active") "suspended" else "active"
        viewModelScope.launch {
            if (isCloudAuthenticated) {
                cloudRepo?.updateUserAccountStatus(user.userId, nextStatus)
            } else {
                localAuthRepo.setAccountStatus(user.displayName, nextStatus)
            }
        }
    }

    private fun startRateLimitCooldown() {
        lockoutJob?.cancel()
        viewModelScope.launch {
            if (isCloudAuthenticated) {
                cloudRepo?.logSecurityEvent(
                    eventType = "RATE_LIMIT_TRIGGERED",
                    severity = "HIGH",
                    details = "Admin login rate limit triggered after 5 failed attempts"
                )
            } else {
                localAdminRepo.appendLog(
                    eventType = "RATE_LIMIT_TRIGGERED",
                    severity = "HIGH",
                    details = "Local admin login rate limit triggered after 5 failed attempts",
                    actor = "owner"
                )
            }
        }
        lockoutJob = viewModelScope.launch {
            var remaining = 60
            while (remaining > 0) {
                _lockoutSecondsRemaining.value = remaining
                delay(1000L)
                remaining--
            }
            _lockoutSecondsRemaining.value = 0
            failedAttempts = 0
            _authError.value = null
        }
    }

    private fun unwrapError(error: Throwable, fallback: String): String {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        return (firestoreError ?: error).message ?: fallback
    }

    private data class Quad(
        val user: String,
        val salt: String,
        val hash: String,
        val iterations: Int
    )
}
