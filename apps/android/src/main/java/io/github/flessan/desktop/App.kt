package io.github.flessan.desktop

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController

private const val HOME = "home"
private const val REPOSITORIES = "repositories"
private const val CLONE = "clone"
private const val CREATE = "create"
private const val ACCOUNTS = "accounts"
private const val PREFERENCES = "preferences"
private const val ABOUT = "about"

@Composable
fun FlessanApp(
    viewModel: AppViewModel,
    state: UiState,
    onRequestNotifications: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route?.substringBefore('?') ?: HOME
    val context = LocalContext.current
    val exported by viewModel.exportedPreferences.collectAsState()

    LaunchedEffect(exported) {
        val json = exported ?: return@LaunchedEffect
        try {
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_TEXT, json)
                putExtra(Intent.EXTRA_SUBJECT, "flessan/desktop non-sensitive preferences")
            }
            context.startActivity(Intent.createChooser(share, "Export preferences"))
        } catch (_: Exception) {
            // The export remains available in the system share sheet on devices with one.
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val expanded = maxWidth >= 840.dp
        val medium = maxWidth >= 600.dp
        Scaffold(
            bottomBar = {
                if (!medium) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = route == HOME || route == REPOSITORIES,
                            onClick = { navController.navigateTop(HOME) },
                            icon = { Icon(painterResource(R.drawable.ic_nav_repositories), contentDescription = "Repositories", modifier = Modifier.testTag("nav-icon-repositories")) },
                            label = { Text("Repos") },
                        )
                        NavigationBarItem(
                            selected = route == ACCOUNTS,
                            onClick = { navController.navigateTop(ACCOUNTS) },
                            icon = { Icon(painterResource(R.drawable.ic_nav_github), contentDescription = "GitHub accounts", modifier = Modifier.testTag("nav-icon-github")) },
                            label = { Text("GitHub") },
                        )
                        NavigationBarItem(
                            selected = route == PREFERENCES,
                            onClick = { navController.navigateTop(PREFERENCES) },
                            icon = { Icon(painterResource(R.drawable.ic_nav_settings), contentDescription = "Settings", modifier = Modifier.testTag("nav-icon-settings")) },
                            label = { Text("Settings") },
                        )
                    }
                }
            },
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { padding ->
            Row(modifier = Modifier.padding(padding).fillMaxSize()) {
                if (medium) {
                    NavigationRail {
                        NavigationRailItem(
                            selected = route == HOME || route == REPOSITORIES,
                            onClick = { navController.navigateTop(HOME) },
                            icon = { Icon(painterResource(R.drawable.ic_nav_repositories), contentDescription = "Repositories", modifier = Modifier.testTag("nav-icon-repositories")) },
                            label = { Text("Repos") },
                        )
                        NavigationRailItem(
                            selected = route == ACCOUNTS,
                            onClick = { navController.navigateTop(ACCOUNTS) },
                            icon = { Icon(painterResource(R.drawable.ic_nav_github), contentDescription = "GitHub accounts", modifier = Modifier.testTag("nav-icon-github")) },
                            label = { Text("GitHub") },
                        )
                        NavigationRailItem(
                            selected = route == PREFERENCES,
                            onClick = { navController.navigateTop(PREFERENCES) },
                            icon = { Icon(painterResource(R.drawable.ic_nav_settings), contentDescription = "Settings", modifier = Modifier.testTag("nav-icon-settings")) },
                            label = { Text("Settings") },
                        )
                        NavigationRailItem(
                            selected = route == ABOUT,
                            onClick = { navController.navigateTop(ABOUT) },
                            icon = { Icon(painterResource(R.drawable.ic_nav_about), contentDescription = "About", modifier = Modifier.testTag("nav-icon-about")) },
                            label = { Text("About") },
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = HOME,
                        enterTransition = {
                            if (state.preferences.reducedMotion) EnterTransition.None else fadeIn(tween(120))
                        },
                        exitTransition = {
                            if (state.preferences.reducedMotion) ExitTransition.None else fadeOut(tween(120))
                        },
                    ) {
                        composable(HOME) {
                            HomeScreen(
                                viewModel = viewModel,
                                state = state,
                                expanded = expanded,
                                onRepositories = { navController.navigate(REPOSITORIES) },
                                onClone = { navController.navigate(CLONE) },
                                onCreate = { navController.navigate(CREATE) },
                                onSelect = { repository ->
                                    viewModel.selectRepository(repository)
                                    navController.navigate("repository/changes")
                                },
                                onAccounts = { navController.navigate(ACCOUNTS) },
                                onPreferences = { navController.navigate(PREFERENCES) },
                                onAbout = { navController.navigate(ABOUT) },
                            )
                        }
                        composable(REPOSITORIES) {
                            RepositoriesScreen(
                                viewModel = viewModel,
                                state = state,
                                onBack = { navController.popBackStack() },
                                onClone = { navController.navigate(CLONE) },
                                onCreate = { navController.navigate(CREATE) },
                                onSelect = { repository ->
                                    viewModel.selectRepository(repository)
                                    navController.navigate("repository/changes")
                                },
                            )
                        }
                        composable(CLONE) {
                            CloneScreen(
                                viewModel = viewModel,
                                state = state,
                                initialUrl = "",
                                onCloned = { navController.navigate("repository/changes") },
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable("clone/{url}") { entry ->
                            CloneScreen(
                                viewModel = viewModel,
                                state = state,
                                initialUrl = entry.arguments?.getString("url").orEmpty(),
                                onCloned = { navController.navigate("repository/changes") },
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable(CREATE) {
                            CreateScreen(
                                viewModel = viewModel,
                                state = state,
                                defaultDirectory = viewModel.defaultCloneDirectory(),
                                onCreated = { navController.navigate("repository/changes") },
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable("repository/{tab}") { entry ->
                            val tab = entry.arguments?.getString("tab") ?: "changes"
                            RepositoryScreen(
                                viewModel = viewModel,
                                state = state,
                                tab = tab,
                                expanded = expanded,
                                onTab = { navController.navigate("repository/$it") },
                                onDiff = { file, staged ->
                                    navController.navigate("diff/${Uri.encode(file)}/$staged")
                                },
                                onCommitDiff = { file, sha ->
                                    navController.navigate("commitDiff/${Uri.encode(file)}/${Uri.encode(sha)}")
                                },
                                onPullRequests = { navController.navigate("repository/pullRequests") },
                                onRepositories = { navController.navigate(REPOSITORIES) },
                            )
                        }
                        composable("diff/{file}/{staged}") { entry ->
                            DiffScreen(
                                viewModel = viewModel,
                                state = state,
                                file = entry.arguments?.getString("file").orEmpty(),
                                staged = entry.arguments?.getString("staged")?.toBoolean() ?: false,
                                sha = null,
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable("commitDiff/{file}/{sha}") { entry ->
                            DiffScreen(
                                viewModel = viewModel,
                                state = state,
                                file = entry.arguments?.getString("file").orEmpty(),
                                staged = false,
                                sha = entry.arguments?.getString("sha"),
                                onBack = { navController.popBackStack() },
                            )
                        }
                        composable(ACCOUNTS) {
                            AccountsScreen(
                                viewModel = viewModel,
                                state = state,
                                onClone = { url -> navController.navigate("clone/${Uri.encode(url)}") },
                            )
                        }
                        composable(PREFERENCES) {
                            PreferencesScreen(
                                viewModel = viewModel,
                                state = state,
                                onRequestNotifications = onRequestNotifications,
                            )
                        }
                        composable(ABOUT) { AboutScreen(state) }
                    }
                }
            }
        }
        CelebrationOverlay(
            trigger = state.celebrations,
            enabled = state.preferences.celebrationAnimations,
        )
    }
}

private fun androidx.navigation.NavController.navigateTop(route: String) {
    navigate(route) {
        popUpTo(HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
