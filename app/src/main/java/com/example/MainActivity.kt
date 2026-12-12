package com.example

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.LocalAuthRepository
import com.example.ui.WiShareAuthenticatedShell
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.auth.authStateFlow
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.WiShareSplashScreen
import com.example.ui.theme.WiShareTheme
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WiShareRoot()
        }
    }
}

@Composable
private fun WiShareRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val localAuthRepo = remember(context) { LocalAuthRepository(context) }

    val isFirebaseReady = remember(context) {
        FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
    }

    val googleUser: FirebaseUser? by (
        if (isFirebaseReady) Firebase.auth.authStateFlow() else flowOf<FirebaseUser?>(null)
        ).collectAsStateWithLifecycle(
        initialValue = if (isFirebaseReady) Firebase.auth.currentUser else null
    )

    val localUsername: String? by localAuthRepo.activeUsernameFlow
        .collectAsStateWithLifecycle(initialValue = null)

    var showSplash by remember { mutableStateOf(true) }

    LaunchedEffect(isFirebaseReady) {
        val startedAt = System.currentTimeMillis()
        if (isFirebaseReady && Firebase.auth.currentUser == null) {
            val autoSignInDone = kotlinx.coroutines.CompletableDeferred<Unit>()
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { autoSignInDone.complete(Unit) },
                onUnauthenticated = { autoSignInDone.complete(Unit) },
                scope = scope
            )
            kotlinx.coroutines.withTimeoutOrNull(1300L) {
                autoSignInDone.await()
            }
        }
        val elapsed = System.currentTimeMillis() - startedAt
        if (elapsed < 900L) {
            delay(900L - elapsed)
        }
        showSplash = false
    }

    if (showSplash) {
        WiShareTheme(darkTheme = true) {
            WiShareSplashScreen()
        }
    } else {
        val cloudUser = googleUser
        val localUser = localUsername
        when {
            cloudUser != null -> {
                key("cloud_${cloudUser.uid}") {
                    WiShareAuthenticatedShell(
                        currentUserId = cloudUser.uid,
                        currentUserEmail = cloudUser.email.orEmpty(),
                        isCloudAuthenticated = true,
                        onLocalSignOut = { scope.launch { localAuthRepo.logout() } }
                    )
                }
            }

            !localUser.isNullOrBlank() -> {
                key("local_${localUser.lowercase()}") {
                    WiShareAuthenticatedShell(
                        currentUserId = "local_${localUser.lowercase()}",
                        currentUserEmail = "Local Account · $localUser",
                        isCloudAuthenticated = false,
                        onLocalSignOut = { scope.launch { localAuthRepo.logout() } }
                    )
                }
            }

            else -> {
                WiShareTheme(darkTheme = true) {
                    AuthScreen(
                        isFirebaseReady = isFirebaseReady,
                        localAuthRepo = localAuthRepo,
                        onAuthSuccess = {}
                    )
                }
            }
        }
    }
}
