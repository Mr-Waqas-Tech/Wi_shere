package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.cloud.PasswordHasher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.localAuthDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "wishare_local_auth"
)

data class LocalUserAccountInfo(
    val username: String,
    val status: String,
    val createdAt: Long,
    val lastLoginAt: Long,
    val loginCount: Int
)

class LocalAuthRepository(context: Context) {

    private val appContext = context.applicationContext
    private val adminRepo by lazy { LocalAdminRepository(appContext) }

    private object Keys {
        val ACCOUNTS_JSON = stringPreferencesKey("accounts_json")
        val ACTIVE_USERNAME = stringPreferencesKey("active_username")
        val FAILED_ATTEMPTS = intPreferencesKey("failed_attempts")
        val LOCKED_UNTIL_MS = longPreferencesKey("locked_until_ms")
    }

    private data class StoredAccount(
        val username: String,
        val saltBase64: String,
        val hashBase64: String,
        val iterations: Int,
        val status: String,
        val createdAt: Long,
        val lastLoginAt: Long,
        val loginCount: Int
    )

    val activeUsernameFlow: Flow<String?> = appContext.localAuthDataStore.data
        .map { prefs -> prefs[Keys.ACTIVE_USERNAME]?.takeIf { it.isNotBlank() } }

    val accountsFlow: Flow<List<LocalUserAccountInfo>> = appContext.localAuthDataStore.data
        .map { prefs ->
            parseAccounts(prefs[Keys.ACCOUNTS_JSON]).map {
                LocalUserAccountInfo(
                    username = it.username,
                    status = it.status,
                    createdAt = it.createdAt,
                    lastLoginAt = it.lastLoginAt,
                    loginCount = it.loginCount
                )
            }.sortedByDescending { it.lastLoginAt }
        }

    suspend fun register(rawUsername: String, rawPassword: String): Result<String> = withContext(Dispatchers.Default) {
        val username = rawUsername.trim()
        if (!username.matches(Regex("^[a-zA-Z0-9._-]{3,32}$"))) {
            return@withContext Result.failure(
                IllegalArgumentException("Username must be 3–32 characters (letters, numbers, ., _, -)")
            )
        }
        if (rawPassword.length < 6 || rawPassword.length > 64) {
            return@withContext Result.failure(
                IllegalArgumentException("Password must be 6 to 64 characters")
            )
        }

        val prefs = appContext.localAuthDataStore.data.first()
        val accounts = parseAccounts(prefs[Keys.ACCOUNTS_JSON]).toMutableList()
        if (accounts.any { it.username.equals(username, ignoreCase = true) }) {
            return@withContext Result.failure(
                IllegalArgumentException("Username already exists. Please switch to Login.")
            )
        }

        val now = System.currentTimeMillis()
        val hashed = PasswordHasher.hashPasscode(rawPassword.toCharArray())
        accounts.add(
            StoredAccount(
                username = username,
                saltBase64 = hashed.saltBase64,
                hashBase64 = hashed.hashBase64,
                iterations = hashed.iterations,
                status = "active",
                createdAt = now,
                lastLoginAt = now,
                loginCount = 1
            )
        )
        val serialized = serializeAccounts(accounts)
        appContext.localAuthDataStore.edit { editPrefs ->
            editPrefs[Keys.ACCOUNTS_JSON] = serialized
            editPrefs[Keys.ACTIVE_USERNAME] = username
            editPrefs[Keys.FAILED_ATTEMPTS] = 0
            editPrefs[Keys.LOCKED_UNTIL_MS] = 0L
        }
        adminRepo.appendLog(
            eventType = "LOCAL_REGISTER",
            severity = "LOW",
            details = "Registered local account '$username'",
            actor = username
        )
        Result.success(username)
    }

    suspend fun login(rawUsername: String, rawPassword: String): Result<String> = withContext(Dispatchers.Default) {
        val username = rawUsername.trim()
        if (username.isBlank() || rawPassword.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter both username and password")
            )
        }

        val prefs = appContext.localAuthDataStore.data.first()
        val now = System.currentTimeMillis()
        val lockedUntil = prefs[Keys.LOCKED_UNTIL_MS] ?: 0L
        if (now < lockedUntil) {
            val waitSec = ((lockedUntil - now) / 1000L).coerceAtLeast(1L)
            return@withContext Result.failure(
                IllegalStateException("Too many attempts. Try again in ${waitSec}s.")
            )
        }

        val accounts = parseAccounts(prefs[Keys.ACCOUNTS_JSON]).toMutableList()
        val idx = accounts.indexOfFirst { it.username.equals(username, ignoreCase = true) }
        val match = if (idx >= 0) accounts[idx] else null
        val verified = match != null && PasswordHasher.verifyPasscode(
            passcode = rawPassword.toCharArray(),
            saltBase64 = match.saltBase64,
            expectedHashBase64 = match.hashBase64,
            iterations = match.iterations
        )

        if (!verified || match == null) {
            val nextFailed = (prefs[Keys.FAILED_ATTEMPTS] ?: 0) + 1
            appContext.localAuthDataStore.edit { editPrefs ->
                editPrefs[Keys.FAILED_ATTEMPTS] = nextFailed
                if (nextFailed >= 5) {
                    editPrefs[Keys.LOCKED_UNTIL_MS] = now + 30_000L
                    editPrefs[Keys.FAILED_ATTEMPTS] = 0
                }
            }
            adminRepo.appendLog(
                eventType = if (nextFailed >= 5) "RATE_LIMIT_TRIGGERED" else "LOCAL_LOGIN_FAILED",
                severity = if (nextFailed >= 3) "HIGH" else "MEDIUM",
                details = "Failed local login attempt #$nextFailed for '${username.take(24)}'",
                actor = username.ifBlank { "unknown" }
            )
            return@withContext Result.failure(
                IllegalArgumentException("Invalid username or password")
            )
        }

        if (match.status == "suspended") {
            adminRepo.appendLog(
                eventType = "SUSPENDED_LOGIN_BLOCKED",
                severity = "HIGH",
                details = "Blocked suspended local account '${match.username}'",
                actor = match.username
            )
            return@withContext Result.failure(
                IllegalStateException("This local account has been suspended by the admin.")
            )
        }

        accounts[idx] = match.copy(
            lastLoginAt = now,
            loginCount = match.loginCount + 1
        )
        val serialized = serializeAccounts(accounts)
        appContext.localAuthDataStore.edit { editPrefs ->
            editPrefs[Keys.ACCOUNTS_JSON] = serialized
            editPrefs[Keys.ACTIVE_USERNAME] = match.username
            editPrefs[Keys.FAILED_ATTEMPTS] = 0
            editPrefs[Keys.LOCKED_UNTIL_MS] = 0L
        }
        adminRepo.appendLog(
            eventType = "LOGIN_SUCCESS",
            severity = "LOW",
            details = "Authenticated locally as '${match.username}'",
            actor = match.username
        )
        Result.success(match.username)
    }

    suspend fun setAccountStatus(username: String, newStatus: String) {
        if (newStatus != "active" && newStatus != "suspended") return
        val prefs = appContext.localAuthDataStore.data.first()
        val accounts = parseAccounts(prefs[Keys.ACCOUNTS_JSON]).toMutableList()
        val idx = accounts.indexOfFirst { it.username.equals(username, ignoreCase = true) }
        if (idx < 0) return
        accounts[idx] = accounts[idx].copy(status = newStatus)
        val serialized = serializeAccounts(accounts)
        appContext.localAuthDataStore.edit { editPrefs ->
            editPrefs[Keys.ACCOUNTS_JSON] = serialized
        }
        adminRepo.appendLog(
            eventType = "ACCOUNT_STATUS_CHANGED",
            severity = if (newStatus == "suspended") "MEDIUM" else "LOW",
            details = "Admin set local account '${accounts[idx].username}' to ${newStatus.uppercase()}",
            actor = "owner"
        )
    }

    suspend fun logout() {
        appContext.localAuthDataStore.edit { editPrefs ->
            editPrefs.remove(Keys.ACTIVE_USERNAME)
        }
    }

    private fun parseAccounts(raw: String?): List<StoredAccount> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val uname = obj.optString("username")
                    val salt = obj.optString("saltBase64")
                    val hash = obj.optString("hashBase64")
                    val iter = obj.optInt("iterations", PasswordHasher.DEFAULT_ITERATIONS)
                    val status = obj.optString("status", "active").ifBlank { "active" }
                    val created = obj.optLong("createdAt", 0L)
                    val lastLogin = obj.optLong("lastLoginAt", created)
                    val count = obj.optInt("loginCount", 1)
                    if (uname.isNotBlank() && salt.isNotBlank() && hash.isNotBlank()) {
                        add(StoredAccount(uname, salt, hash, iter, status, created, lastLogin, count))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeAccounts(accounts: List<StoredAccount>): String {
        val array = JSONArray()
        for (acc in accounts) {
            array.put(
                JSONObject().apply {
                    put("username", acc.username)
                    put("saltBase64", acc.saltBase64)
                    put("hashBase64", acc.hashBase64)
                    put("iterations", acc.iterations)
                    put("status", acc.status)
                    put("createdAt", acc.createdAt)
                    put("lastLoginAt", acc.lastLoginAt)
                    put("loginCount", acc.loginCount)
                }
            )
        }
        return array.toString()
    }
}
