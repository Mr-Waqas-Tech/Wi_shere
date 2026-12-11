package com.example.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.AdminConfig
import com.example.data.cloud.AuditLog
import com.example.data.cloud.CloudAccountRepository
import com.example.data.cloud.PasswordHasher
import com.example.data.cloud.SecurityLog
import com.example.data.cloud.UiState
import com.example.data.cloud.UserAccount
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AdminGateState {
    data object Checking : AdminGateState
    data object Unauthorized : AdminGateState
    data object NeedsSetup : AdminGateState
    data object Locked : AdminGateState
    data object Unlocked : AdminGateState
}

class AdminViewModel(
    private val cloudRepo: CloudAccountRepository,
    private val currentUserId: String
) : ViewModel() {

    val isOwnerAdmin: Boolean = cloudRepo.isVerifiedOwnerAdmin()

    private val _gateState = MutableStateFlow<AdminGateState>(AdminGateState.Checking)
    val gateState: StateFlow<AdminGateState> = _gateState.asStateFlow()

    private val _adminConfig = MutableStateFlow<AdminConfig?>(null)
    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private var failedAttempts = 0
    private val _lockoutSecondsRemaining = MutableStateFlow(0)
    val lockoutSecondsRemaining: StateFlow<Int> = _lockoutSecondsRemaining.asStateFlow()
    private var lockoutJob: Job? = null

    val usersState: StateFlow<UiState<List<UserAccount>>> = if (isOwnerAdmin) {
        cloudRepo.observeAllUsers(currentUserId)
            .map<List<UserAccount>, UiState<List<UserAccount>>> { UiState.Success(it) }
            .catch { error -> emit(UiState.Error(unwrapError(error, "Failed to load users"))) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)
    } else {
        MutableStateFlow(UiState.Error("Owner access required"))
    }

    val auditLogsState: StateFlow<UiState<List<AuditLog>>> = if (isOwnerAdmin) {
        cloudRepo.observeAllAuditLogs(currentUserId)
            .map<List<AuditLog>, UiState<List<AuditLog>>> { UiState.Success(it) }
            .catch { error -> emit(UiState.Error(unwrapError(error, "Failed to load audit logs"))) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)
    } else {
        MutableStateFlow(UiState.Error("Owner access required"))
    }

    val securityLogsState: StateFlow<UiState<List<SecurityLog>>> = if (isOwnerAdmin) {
        cloudRepo.observeAllSecurityLogs(currentUserId)
            .map<List<SecurityLog>, UiState<List<SecurityLog>>> { UiState.Success(it) }
            .catch { error -> emit(UiState.Error(unwrapError(error, "Failed to load security logs"))) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)
    } else {
        MutableStateFlow(UiState.Error("Owner access required"))
    }

    init {
        checkOwnerAccessAndConfig()
    }

    private fun checkOwnerAccessAndConfig() {
        if (!isOwnerAdmin) {
            _gateState.value = AdminGateState.Unauthorized
            viewModelScope.launch {
                cloudRepo.logSecurityEvent(
                    eventType = "SUSPICIOUS_ACCESS_ATTEMPT",
                    severity = "HIGH",
                    details = "Non-owner user attempted to open private Admin Dashboard"
                )
            }
            return
        }
        viewModelScope.launch {
            _gateState.value = AdminGateState.Checking
            val result = cloudRepo.getAdminConfig()
            result.onSuccess { config ->
                _adminConfig.value = config
                _gateState.value = if (config == null) AdminGateState.NeedsSetup else AdminGateState.Locked
            }.onFailure { err ->
                _authError.value = err.localizedMessage ?: "Could not load admin configuration"
                _gateState.value = AdminGateState.NeedsSetup
            }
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
            val res = cloudRepo.saveAdminCredentials(cleanUser, hashed)
            _isBusy.value = false
            res.onSuccess { saved ->
                _adminConfig.value = saved
                _gateState.value = AdminGateState.Unlocked
            }.onFailure { err ->
                _authError.value = err.localizedMessage ?: "Failed to save admin credentials"
            }
        }
    }

    fun unlockAdminDashboard(username: String, passcode: String) {
        if (!isOwnerAdmin) return
        if (_lockoutSecondsRemaining.value > 0) {
            _authError.value = "Too many attempts. Wait ${_lockoutSecondsRemaining.value}s"
            return
        }
        val config = _adminConfig.value
        if (config == null) {
            _gateState.value = AdminGateState.NeedsSetup
            return
        }
        val cleanUser = username.trim()
        val validUser = cleanUser.equals(config.adminUsername, ignoreCase = false)
        val validPass = PasswordHasher.verifyPasscode(
            passcode = passcode.toCharArray(),
            saltBase64 = config.passcodeSaltBase64,
            expectedHashBase64 = config.passcodeHashBase64,
            iterations = config.iterations.toInt()
        )
        if (validUser && validPass) {
            failedAttempts = 0
            _authError.value = null
            _gateState.value = AdminGateState.Unlocked
            viewModelScope.launch {
                cloudRepo.logAuditEvent(
                    eventType = "ADMIN_UNLOCK_SUCCESS",
                    details = "Owner unlocked Private Admin Dashboard"
                )
            }
        } else {
            failedAttempts++
            viewModelScope.launch {
                cloudRepo.logSecurityEvent(
                    eventType = "FAILED_ADMIN_LOGIN",
                    severity = if (failedAttempts >= 3) "HIGH" else "MEDIUM",
                    details = "Failed admin dashboard login attempt #$failedAttempts (username entered: ${cleanUser.take(24)})"
                )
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
        if (isOwnerAdmin && _adminConfig.value != null) {
            _gateState.value = AdminGateState.Locked
            _authError.value = null
        }
    }

    fun toggleUserStatus(user: UserAccount) {
        if (!isOwnerAdmin || user.userId == currentUserId) return
        val nextStatus = if (user.accountStatus == "active") "suspended" else "active"
        viewModelScope.launch {
            cloudRepo.updateUserAccountStatus(user.userId, nextStatus)
        }
    }

    private fun startRateLimitCooldown() {
        lockoutJob?.cancel()
        viewModelScope.launch {
            cloudRepo.logSecurityEvent(
                eventType = "RATE_LIMIT_TRIGGERED",
                severity = "HIGH",
                details = "Admin login rate limit triggered after 5 failed attempts"
            )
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
}
