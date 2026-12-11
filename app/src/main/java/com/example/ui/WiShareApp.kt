package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.data.cloud.CloudAccountRepository
import com.example.ui.admin.AdminViewModel
import com.example.ui.auth.signOutUser
import com.example.ui.localization.EnglishStrings
import com.example.ui.localization.LocalAppStrings
import com.example.ui.localization.UrduStrings
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.AdminDashboardScreen
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeTextScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.WiShareTheme
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

sealed class WiShareRoute(val route: String) {
    data object Home : WiShareRoute("home_text")
    data object Devices : WiShareRoute("devices")
    data object History : WiShareRoute("history")
    data object Settings : WiShareRoute("settings")
    data object About : WiShareRoute("about")
    data object Admin : WiShareRoute("admin_dashboard")
}

private data class DrawerMenuItem(
    val route: WiShareRoute,
    val label: String,
    val icon: ImageVector,
    val testTag: String,
    val badgeCount: Int? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WiShareAuthenticatedShell(
    currentUserId: String,
    currentUserEmail: String
) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val wiShareViewModel: WiShareViewModel = viewModel(
        key = "wishare_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                WiShareViewModel(
                    appContext = app,
                    cloudRepo = CloudAccountRepository(db),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val adminViewModel: AdminViewModel = viewModel(
        key = "admin_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                AdminViewModel(
                    cloudRepo = CloudAccountRepository(db),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val settings by wiShareViewModel.settings.collectAsStateWithLifecycle()
    val devices by wiShareViewModel.discoveredDevices.collectAsStateWithLifecycle()
    val onlineCount = remember(devices) { devices.count { it.isOnline } }

    val isUrdu = settings.languageCode == "ur"
    val appStrings = if (isUrdu) UrduStrings else EnglishStrings
    val layoutDir = if (isUrdu) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalAppStrings provides appStrings,
        LocalLayoutDirection provides layoutDir
    ) {
        WiShareTheme(darkTheme = settings.isDarkTheme, isUrdu = isUrdu) {
            val navController = rememberNavController()
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route ?: WiShareRoute.Home.route

            val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            val snackbarHostState = remember { SnackbarHostState() }

            LaunchedEffect(wiShareViewModel) {
                wiShareViewModel.snackbarEvents.collect { msg ->
                    snackbarHostState.showSnackbar(msg)
                }
            }

            val menuItems = buildList {
                add(DrawerMenuItem(WiShareRoute.Home, appStrings.navHome, Icons.Filled.EditNote, "drawer_home"))
                add(DrawerMenuItem(WiShareRoute.Devices, appStrings.navDevices, Icons.Filled.Devices, "drawer_devices", onlineCount))
                add(DrawerMenuItem(WiShareRoute.History, appStrings.navHistory, Icons.Filled.History, "drawer_history"))
                add(DrawerMenuItem(WiShareRoute.Settings, appStrings.navSettings, Icons.Filled.Settings, "drawer_settings"))
                add(DrawerMenuItem(WiShareRoute.About, appStrings.navAbout, Icons.Filled.Info, "drawer_about"))
                if (wiShareViewModel.isOwnerAdmin) {
                    add(DrawerMenuItem(WiShareRoute.Admin, appStrings.navAdmin, Icons.Filled.AdminPanelSettings, "drawer_admin"))
                }
            }

            val screenTitle = when (currentRoute) {
                WiShareRoute.Home.route -> appStrings.appName
                WiShareRoute.Devices.route -> appStrings.navDevices
                WiShareRoute.History.route -> appStrings.navHistory
                WiShareRoute.Settings.route -> appStrings.navSettings
                WiShareRoute.About.route -> appStrings.navAbout
                WiShareRoute.Admin.route -> appStrings.navAdmin
                else -> appStrings.appName
            }

            val navigateTo: (WiShareRoute) -> Unit = { target ->
                scope.launch { drawerState.close() }
                navController.navigate(target.route) {
                    popUpTo(WiShareRoute.Home.route) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }

            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_wishare_icon),
                                    contentDescription = appStrings.appName,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(14.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Column {
                                    Text(
                                        text = appStrings.appName,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = settings.customDeviceName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            Text(
                                text = currentUserEmail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider()
                        Spacer(Modifier.height(8.dp))

                        menuItems.forEach { item ->
                            NavigationDrawerItem(
                                label = { Text(item.label) },
                                icon = { Icon(item.icon, contentDescription = null) },
                                badge = item.badgeCount?.let { count ->
                                    {
                                        Badge { Text(count.toString()) }
                                    }
                                },
                                selected = currentRoute == item.route.route,
                                onClick = { navigateTo(item.route) },
                                modifier = Modifier
                                    .padding(horizontal = 12.dp, vertical = 2.dp)
                                    .testTag(item.testTag)
                            )
                        }

                        Spacer(Modifier.weight(1f))
                        HorizontalDivider()
                        NavigationDrawerItem(
                            label = { Text(appStrings.signOut) },
                            icon = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                signOutUser(credentialManager, scope)
                            },
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("drawer_sign_out")
                        )
                    }
                }
            ) {
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = screenTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            navigationIcon = {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_drawer_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Menu,
                                        contentDescription = "Open navigation menu"
                                    )
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = { wiShareViewModel.setDarkTheme(!settings.isDarkTheme) },
                                    modifier = Modifier.testTag("topbar_theme_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (settings.isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                        contentDescription = appStrings.darkThemeLabel
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            )
                        )
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = WiShareRoute.Home.route,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        composable(WiShareRoute.Home.route) {
                            HomeTextScreen(
                                viewModel = wiShareViewModel,
                                onNavigateToDevices = { navigateTo(WiShareRoute.Devices) }
                            )
                        }
                        composable(WiShareRoute.Devices.route) {
                            BackHandler { navigateTo(WiShareRoute.Home) }
                            DevicesScreen(
                                viewModel = wiShareViewModel,
                                onDeviceSelectedForShare = { navigateTo(WiShareRoute.Home) }
                            )
                        }
                        composable(WiShareRoute.History.route) {
                            BackHandler { navigateTo(WiShareRoute.Home) }
                            HistoryScreen(
                                viewModel = wiShareViewModel,
                                onLoadedIntoEditor = { navigateTo(WiShareRoute.Home) }
                            )
                        }
                        composable(WiShareRoute.Settings.route) {
                            BackHandler { navigateTo(WiShareRoute.Home) }
                            SettingsScreen(
                                viewModel = wiShareViewModel,
                                userEmail = currentUserEmail,
                                onSignOutClicked = { signOutUser(credentialManager, scope) }
                            )
                        }
                        composable(WiShareRoute.About.route) {
                            BackHandler { navigateTo(WiShareRoute.Home) }
                            AboutScreen()
                        }
                        composable(WiShareRoute.Admin.route) {
                            BackHandler { navigateTo(WiShareRoute.Home) }
                            AdminDashboardScreen(
                                adminViewModel = adminViewModel,
                                currentUserId = currentUserId
                            )
                        }
                    }
                }
            }
        }
    }
}
