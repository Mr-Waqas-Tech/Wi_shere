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

class LocalAuthRepository(context: Context) {

    private val appContext = context.applicationContext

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
        val createdAt: Long
    )

    val activeUsernameFlow: Flow<String?> = appContext.localAuthDataStore.data
        .map { prefs -> prefs[Keys.ACTIVE_USERNAME]?.takeIf { it.isNotBlank() } }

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

        val hashed = PasswordHasher.hashPasscode(rawPassword.toCharArray())
        accounts.add(
            StoredAccount(
                username = username,
                saltBase64 = hashed.saltBase64,
                hashBase64 = hashed.hashBase64,
                iterations = hashed.iterations,
                createdAt = System.currentTimeMillis()
            )
        )
        val serialized = serializeAccounts(accounts)
        appContext.localAuthDataStore.edit { editPrefs ->
            editPrefs[Keys.ACCOUNTS_JSON] = serialized
            editPrefs[Keys.ACTIVE_USERNAME] = username
            editPrefs[Keys.FAILED_ATTEMPTS] = 0
            editPrefs[Keys.LOCKED_UNTIL_MS] = 0L
        }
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

        val accounts = parseAccounts(prefs[Keys.ACCOUNTS_JSON])
        val match = accounts.firstOrNull { it.username.equals(username, ignoreCase = true) }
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
            return@withContext Result.failure(
                IllegalArgumentException("Invalid username or password")
            )
        }

        appContext.localAuthDataStore.edit { editPrefs ->
            editPrefs[Keys.ACTIVE_USERNAME] = match.username
            editPrefs[Keys.FAILED_ATTEMPTS] = 0
            editPrefs[Keys.LOCKED_UNTIL_MS] = 0L
        }
        Result.success(match.username)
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
                    val created = obj.optLong("createdAt", 0L)
                    if (uname.isNotBlank() && salt.isNotBlank() && hash.isNotBlank()) {
                        add(StoredAccount(uname, salt, hash, iter, created))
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
                    put("createdAt", acc.createdAt)
                }
            )
        }
        return array.toString()
    }
}
