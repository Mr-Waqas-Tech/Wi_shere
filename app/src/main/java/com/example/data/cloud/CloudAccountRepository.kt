package com.example.data.cloud

import android.content.Context
import android.os.Build
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CloudAccountRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        const val OWNER_ADMIN_EMAIL = "soomrowaqas949@gmail.com"
    }

    fun isVerifiedOwnerAdmin(): Boolean {
        val user = auth.currentUser ?: return false
        return user.email.equals(OWNER_ADMIN_EMAIL, ignoreCase = true)
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun ensureUserProfileOnLogin(deviceName: String): Result<UserAccount> {
        var docPath = "users/unknown"
        return try {
            val user = auth.currentUser ?: error("Not authenticated")
            val uid = user.uid
            docPath = "users/$uid"
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()

            val safeDisplayName = (user.displayName ?: "WiShare User").trim().ifBlank { "WiShare User" }.take(60)
            val safeEmail = (user.email ?: "user@wishare.local").trim().ifBlank { "user@wishare.local" }.take(120)
            val safeDeviceName = deviceName.trim().ifBlank { Build.MODEL ?: "Android" }.take(50)
            val safeModel = (Build.MODEL ?: "Android").trim().ifBlank { "Android" }.take(80)

            if (!snapshot.exists()) {
                val initialRole = if (safeEmail.equals(OWNER_ADMIN_EMAIL, ignoreCase = true)) "admin" else "user"
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeDisplayName,
                    "email" to safeEmail,
                    "role" to initialRole,
                    "accountStatus" to "active",
                    "deviceName" to safeDeviceName,
                    "totalSharesCount" to 0L,
                    "totalLoginsCount" to 1L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "lastLoginAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "displayName" to safeDisplayName,
                        "deviceName" to safeDeviceName,
                        "totalLoginsCount" to FieldValue.increment(1L),
                        "lastLoginAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // Record login event in immutable audit log (no private message content)
            logAuditEvent(
                eventType = "LOGIN_SUCCESS",
                details = "Authenticated via Google Sign-In on $safeDeviceName",
                deviceModel = safeModel
            )

            val fresh = docRef.get().await().toObject(
                UserAccount::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: UserAccount(
                id = uid,
                userId = uid,
                displayName = safeDisplayName,
                email = safeEmail,
                deviceName = safeDeviceName
            )
            Result.success(fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProfileDeviceName(deviceName: String): Result<Unit> {
        var docPath = "users/unknown"
        return try {
            val uid = requireUserId()
            docPath = "users/$uid"
            val safeName = deviceName.trim().ifBlank { "WiShare Device" }.take(50)
            db.collection("users").document(uid).update(
                mapOf(
                    "deviceName" to safeName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            logAuditEvent(
                eventType = "PROFILE_UPDATED",
                details = "Updated local device label to $safeName",
                deviceModel = (Build.MODEL ?: "Android").take(80)
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Increments ONLY the anonymized aggregate counter of local Wi-Fi shares.
     * Local message contents are NEVER uploaded to Firestore.
     */
    suspend fun recordLocalShareMetric(): Result<Unit> {
        var docPath = "users/unknown"
        return try {
            val uid = requireUserId()
            docPath = "users/$uid"
            db.collection("users").document(uid).update(
                mapOf(
                    "totalSharesCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeCurrentUserProfile(userId: String): Flow<UserAccount?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserAccount::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    unwrapFirestoreFlowError(error, OperationType.GET, path, userId)
                }
        )
    }

    fun observeAllUsers(currentUserId: String): Flow<List<UserAccount>> = flow {
        val path = "users"
        emitAll(
            db.collection("users")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        UserAccount::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastLoginAt ?: it.createdAt }
                }
                .catch { error ->
                    unwrapFirestoreFlowError(error, OperationType.LIST, path, currentUserId)
                }
        )
    }

    suspend fun updateUserAccountStatus(targetUserId: String, newStatus: String): Result<Unit> {
        val docPath = "users/$targetUserId"
        return try {
            requireUserId()
            require(newStatus == "active" || newStatus == "suspended") { "Invalid status" }
            db.collection("users").document(targetUserId).update(
                mapOf(
                    "accountStatus" to newStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            logAuditEvent(
                eventType = "ACCOUNT_STATUS_CHANGED",
                details = "Admin updated user $targetUserId status to $newStatus",
                deviceModel = (Build.MODEL ?: "Android").take(80)
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeAllAuditLogs(currentUserId: String): Flow<List<AuditLog>> = flow {
        val path = "auditLogs"
        emitAll(
            db.collection("auditLogs")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AuditLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt }
                }
                .catch { error ->
                    unwrapFirestoreFlowError(error, OperationType.LIST, path, currentUserId)
                }
        )
    }

    fun observeAllSecurityLogs(currentUserId: String): Flow<List<SecurityLog>> = flow {
        val path = "securityLogs"
        emitAll(
            db.collection("securityLogs")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SecurityLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt }
                }
                .catch { error ->
                    unwrapFirestoreFlowError(error, OperationType.LIST, path, currentUserId)
                }
        )
    }

    suspend fun logAuditEvent(
        eventType: String,
        details: String,
        deviceModel: String = Build.MODEL ?: "Android"
    ): Result<Unit> {
        var docPath = "auditLogs"
        return try {
            val user = auth.currentUser ?: error("Not authenticated")
            val docRef = db.collection("auditLogs").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to user.uid,
                "userEmail" to (user.email ?: "user@wishare.local").take(120),
                "eventType" to eventType,
                "details" to details.trim().ifBlank { eventType }.take(240),
                "deviceModel" to deviceModel.trim().ifBlank { "Android" }.take(80),
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun logSecurityEvent(
        eventType: String,
        severity: String,
        details: String
    ): Result<Unit> {
        var docPath = "securityLogs"
        return try {
            val user = auth.currentUser ?: error("Not authenticated")
            val docRef = db.collection("securityLogs").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to user.uid,
                "userEmail" to (user.email ?: "user@wishare.local").take(120),
                "eventType" to eventType,
                "severity" to severity,
                "details" to details.trim().ifBlank { eventType }.take(240),
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun getAdminConfig(): Result<AdminConfig?> {
        val docPath = "adminConfig/security"
        return try {
            requireUserId()
            val snapshot = db.collection("adminConfig").document("security").get().await()
            val config = if (snapshot.exists()) {
                snapshot.toObject(
                    AdminConfig::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else null
            Result.success(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveAdminCredentials(
        username: String,
        hashedSecret: PasswordHasher.HashedSecret
    ): Result<AdminConfig> {
        val docPath = "adminConfig/security"
        return try {
            val uid = requireUserId()
            val cleanUser = username.trim()
            require(cleanUser.length in 3..60) { "Admin username must be 3 to 60 characters." }

            val docRef = db.collection("adminConfig").document("security")
            val existingSnap = docRef.get().await()
            if (!existingSnap.exists()) {
                val createPayload = mapOf(
                    "ownerUserId" to uid,
                    "adminUsername" to cleanUser,
                    "passcodeSaltBase64" to hashedSecret.saltBase64,
                    "passcodeHashBase64" to hashedSecret.hashBase64,
                    "iterations" to hashedSecret.iterations.toLong(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            } else {
                docRef.update(
                    mapOf(
                        "adminUsername" to cleanUser,
                        "passcodeSaltBase64" to hashedSecret.saltBase64,
                        "passcodeHashBase64" to hashedSecret.hashBase64,
                        "iterations" to hashedSecret.iterations.toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            logSecurityEvent(
                eventType = "ADMIN_PASSCODE_CONFIGURED",
                severity = "LOW",
                details = "Owner configured salted PBKDF2 admin credentials for $cleanUser"
            )
            val saved = docRef.get().await().toObject(
                AdminConfig::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: AdminConfig(
                id = "security",
                ownerUserId = uid,
                adminUsername = cleanUser,
                passcodeSaltBase64 = hashedSecret.saltBase64,
                passcodeHashBase64 = hashedSecret.hashBase64,
                iterations = hashedSecret.iterations.toLong()
            )
            Result.success(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    private fun unwrapFirestoreFlowError(
        error: Throwable,
        operationType: OperationType,
        path: String,
        scopedUid: String
    ): Nothing {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == scopedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }
}
