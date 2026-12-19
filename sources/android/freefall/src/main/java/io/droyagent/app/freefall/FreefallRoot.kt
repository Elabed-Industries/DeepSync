package io.droyagent.app.freefall

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.droyagent.app.freefall.core.Disclosure
import io.droyagent.app.freefall.ui.FreefallViewModel
import io.droyagent.app.freefall.ui.screens.HistoryScreen
import io.droyagent.app.freefall.ui.screens.HomeScreen
import io.droyagent.app.freefall.ui.screens.OnboardingScreen
import io.droyagent.app.freefall.ui.screens.SettingsScreen
import io.droyagent.app.freefall.ui.theme.FreefallTheme
import io.droyagent.app.freefall.ui.theme.FreefallThemeTokens
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object HistoryRoute

@Serializable
data object SettingsRoute

private data class NavTab<T : Any>(
    val route: T,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
)

@Composable
fun FreefallRoot(
    modifier: Modifier = Modifier,
    embedded: Boolean = false,
    onExit: (() -> Unit)? = null,
    language: String? = null,
    vm: FreefallViewModel = viewModel(),
) {
    val context = LocalContext.current
    remember(context, language) { FreefallLocale.initialize(context, language) }
    FreefallTheme {
        FreefallRootContent(modifier = modifier, embedded = embedded, onExit = onExit, vm = vm)
    }
}

@Composable
private fun FreefallRootContent(
    modifier: Modifier,
    embedded: Boolean,
    onExit: (() -> Unit)?,
    vm: FreefallViewModel,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val c = FreefallThemeTokens.colors
    val lifecycleOwner = LocalLifecycleOwner.current

    // Auto-lock all protected scopes whenever the app leaves the foreground
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> vm.lockAllProtectedScopes()
                Lifecycle.Event.ON_RESUME -> vm.refreshBiometricStatus()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearSnackbar()
    }

    if (!state.settings.onboarded) {
        if (embedded && onExit != null) {
            Column(modifier = modifier.fillMaxSize()) {
                TextButton(onClick = onExit, modifier = Modifier.padding(8.dp)) {
                    Text("Droy")
                }
                OnboardingScreen(state = state, viewModel = vm, modifier = Modifier.weight(1f))
            }
        } else {
            OnboardingScreen(state = state, viewModel = vm, modifier = modifier)
        }
        return
    }

    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentDest = backStack?.destination

    val tabs = remember(FreefallLocale.active()) {
        listOf(
            NavTab(HomeRoute, FreefallLocale.text("主页", "Home"), Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
            NavTab(HistoryRoute, FreefallLocale.text("历史", "History"), Icons.Rounded.History, Icons.Outlined.History, "nav_history"),
            NavTab(SettingsRoute, FreefallLocale.text("设置", "Settings"), Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings"),
        )
    }

    fun navigateTab(route: Any) {
        navController.navigate(route) {
            popUpTo(HomeRoute) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useRail = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (embedded && onExit != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onExit) { Text("Droy") }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = c.surface) {
                        tabs.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                modifier = Modifier.testTag(tab.tag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = c.canopyDeep,
                                    selectedTextColor = c.canopyDeep,
                                    indicatorColor = c.canopySoft,
                                    unselectedIconColor = c.ink2,
                                    unselectedTextColor = c.ink2,
                                ),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(containerColor = c.surface) {
                        tabs.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                modifier = Modifier.testTag(tab.tag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(navController = navController, startDestination = HomeRoute) {
                        composable<HomeRoute> {
                            HomeScreen(
                                state = state,
                                viewModel = vm,
                                onOpenSettings = { navigateTab(SettingsRoute) },
                                onOpenHistory = { navigateTab(HistoryRoute) },
                            )
                        }
                        composable<HistoryRoute> {
                            HistoryScreen(
                                state = state,
                                viewModel = vm,
                                onReplayDone = { navigateTab(HomeRoute) },
                            )
                        }
                        composable<SettingsRoute> {
                            SettingsScreen(
                                state = state,
                                viewModel = vm,
                            )
                        }
                    }
                }
            }
        }
    }

    // Explicit disclosure consent gate whenever a new recipient would receive data
    state.pendingDisclosure?.let { recipients ->
        val newOnes = state.consent.unaccepted(recipients)
        AlertDialog(
            onDismissRequest = vm::dismissDisclosure,
            title = { Text(FreefallLocale.text("发送数据前", "Before sending data")) },
            text = {
                Text(
                    buildString {
                        append(Disclosure.firstRun(recipients, state.settings.voiceStaysLocal, state.settings.memoryEnabled))
                        Disclosure.newRecipientsLine(newOnes)?.let {
                            append("\n\n")
                            append(it)
                        }
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = { vm.acceptDisclosure(recipients) },
                    colors = ButtonDefaults.buttonColors(containerColor = c.canopy),
                ) {
                    Text(FreefallLocale.text("我理解", "I understand"))
                }
            },
            dismissButton = {
                TextButton(onClick = vm::dismissDisclosure) {
                    Text(FreefallLocale.text("取消", "Cancel"))
                }
            },
        )
    }
}
