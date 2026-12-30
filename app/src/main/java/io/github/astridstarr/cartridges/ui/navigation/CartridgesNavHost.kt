// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.navigation

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideogameAsset
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.di.AppContainer
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.ui.browse.BrowseRoute
import io.github.astridstarr.cartridges.ui.detail.GameDetailRoute
import io.github.astridstarr.cartridges.ui.home.HomeRoute
import io.github.astridstarr.cartridges.ui.library.LibraryRoute
import io.github.astridstarr.cartridges.ui.search.SearchRoute
import io.github.astridstarr.cartridges.ui.settings.SettingsRoute
import io.github.astridstarr.cartridges.ui.theme.EmphasizedAccelerateEasing
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import io.github.astridstarr.cartridges.ui.theme.LocalAppHaptics
import io.github.astridstarr.cartridges.ui.theme.ProvideAppHaptics

/**
 * Top-level navigation destinations for Cartridges.
 */
sealed class CartridgesDestination(val route: String) {
    data object Main : CartridgesDestination("main")
    data object Settings : CartridgesDestination("settings")
    data object GameDetail : CartridgesDestination("game/{gameId}") {
        fun createRoute(gameId: String): String = "game/${Uri.encode(gameId)}"
        const val ARG_GAME_ID = "gameId"
    }
    data object Browse : CartridgesDestination(
        "browse?title={title}&section={section}&genre={genre}&platform={platform}&company={company}"
    ) {
        fun createRoute(
            title: String,
            section: HomeSection? = null,
            genre: String? = null,
            platform: String? = null,
            company: String? = null
        ): String = buildString {
            append("browse?title=").append(Uri.encode(title))
            if (section != null) {
                append("&section=").append(Uri.encode(section.apiValue))
            }
            if (genre != null) {
                append("&genre=").append(Uri.encode(genre))
            }
            if (platform != null) {
                append("&platform=").append(Uri.encode(platform))
            }
            if (company != null) {
                append("&company=").append(Uri.encode(company))
            }
        }

        const val ARG_TITLE = "title"
        const val ARG_SECTION = "section"
        const val ARG_GENRE = "genre"
        const val ARG_PLATFORM = "platform"
        const val ARG_COMPANY = "company"
    }
}

private enum class RootTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME(R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    SEARCH(R.string.nav_search, Icons.Filled.Search, Icons.Outlined.Search),
    LIBRARY(R.string.nav_library, Icons.Filled.VideogameAsset, Icons.Outlined.VideogameAsset)
}

private const val ENTER_MS = 280
private const val EXIT_MS = 220
private const val PREDICTIVE_MS = 280
private const val TAB_EXIT_FADE_MS = 90
private const val TAB_ENTER_FADE_MS = 200
private const val TAB_SLIDE_MS = 260

/**
 * Main navigation host for Cartridges using Material 3 Shared Axis Z
 * (smooth scale + fade) transitions with explicit seekable predictive-back
 * transitions for Android 13–15, plus Material 3 fade-through tab switching
 * inside the root bottom-navigation shell.
 */
@Composable
fun CartridgesApp(
    container: AppContainer,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    val openGameDetail = remember(navController) {
        { gameId: String ->
            navController.navigate(CartridgesDestination.GameDetail.createRoute(gameId))
        }
    }
    val openSettings = remember(navController) {
        {
            navController.navigate(CartridgesDestination.Settings.route) {
                launchSingleTop = true
            }
        }
    }
    val expandSection = remember(navController) {
        { section: HomeSection ->
            navController.navigate(
                CartridgesDestination.Browse.createRoute(
                    title = section.displayName,
                    section = section
                )
            ) {
                launchSingleTop = true
            }
        }
    }
    val openBrowseGenre = remember(navController) {
        { genre: String ->
            navController.navigate(
                CartridgesDestination.Browse.createRoute(title = genre, genre = genre)
            )
        }
    }
    val openBrowsePlatform = remember(navController) {
        { platform: String ->
            navController.navigate(
                CartridgesDestination.Browse.createRoute(title = platform, platform = platform)
            )
        }
    }
    val openBrowseCompany = remember(navController) {
        { company: String ->
            navController.navigate(
                CartridgesDestination.Browse.createRoute(title = company, company = company)
            )
        }
    }
    val onBack = remember(navController) {
        {
            navController.popBackStack()
            Unit
        }
    }
    val onSettingsSaved = remember(container) {
        {
            container.metadataOrchestrator.clearCachedClients()
            container.libraryRepository.clearCaches()
        }
    }
    val hapticsEnabled by container.preferences.hapticsEnabled.collectAsState(initial = true)

    ProvideAppHaptics(enabled = hapticsEnabled) {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            NavHost(
            navController = navController,
            startDestination = CartridgesDestination.Main.route,
            modifier = Modifier.fillMaxSize(),
            enterTransition = {
                fadeIn(
                    animationSpec = tween(ENTER_MS, easing = EmphasizedDecelerateEasing)
                ) + scaleIn(
                    animationSpec = tween(ENTER_MS, easing = EmphasizedDecelerateEasing),
                    initialScale = 0.94f
                )
            },
            exitTransition = {
                fadeOut(
                    animationSpec = tween(160, easing = EmphasizedAccelerateEasing)
                ) + scaleOut(
                    animationSpec = tween(ENTER_MS, easing = EmphasizedDecelerateEasing),
                    targetScale = 1.04f
                )
            },
            popEnterTransition = {
                fadeIn(
                    animationSpec = tween(ENTER_MS, easing = EmphasizedDecelerateEasing)
                ) + scaleIn(
                    animationSpec = tween(ENTER_MS, easing = EmphasizedDecelerateEasing),
                    initialScale = 0.96f
                )
            },
            popExitTransition = {
                fadeOut(
                    animationSpec = tween(EXIT_MS, easing = EmphasizedAccelerateEasing)
                ) + scaleOut(
                    animationSpec = tween(EXIT_MS, easing = EmphasizedAccelerateEasing),
                    targetScale = 0.90f
                )
            },
            predictivePopEnterTransition = {
                fadeIn(
                    animationSpec = tween(PREDICTIVE_MS, easing = LinearEasing)
                ) + scaleIn(
                    animationSpec = tween(PREDICTIVE_MS, easing = LinearEasing),
                    initialScale = 0.95f
                )
            },
            predictivePopExitTransition = { swipeEdge ->
                val pivotX = if (swipeEdge == 0) 0.72f else 0.28f
                fadeOut(
                    animationSpec = tween(PREDICTIVE_MS, easing = LinearEasing)
                ) + scaleOut(
                    animationSpec = tween(PREDICTIVE_MS, easing = LinearEasing),
                    targetScale = 0.86f,
                    transformOrigin = TransformOrigin(pivotX, 0.5f)
                )
            }
        ) {
            composable(route = CartridgesDestination.Main.route) {
                MainTabShell(
                    container = container,
                    onOpenSettings = openSettings,
                    onOpenGame = openGameDetail,
                    onExpandSection = expandSection
                )
            }
            composable(route = CartridgesDestination.Settings.route) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    SettingsRoute(
                        preferences = container.preferences,
                        backupManager = container.backupManager,
                        backupFileStore = container.backupFileStore,
                        onSettingsSaved = onSettingsSaved,
                        onBack = onBack,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            composable(
                route = CartridgesDestination.GameDetail.route,
                arguments = listOf(
                    navArgument(CartridgesDestination.GameDetail.ARG_GAME_ID) {
                        type = NavType.StringType
                    }
                )
            ) { backStackEntry ->
                val gameId = backStackEntry.arguments
                    ?.getString(CartridgesDestination.GameDetail.ARG_GAME_ID)
                    .orEmpty()
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    GameDetailRoute(
                        repository = container.libraryRepository,
                        gameId = gameId,
                        onBack = onBack,
                        onOpenGame = openGameDetail,
                        modifier = Modifier.fillMaxSize(),
                        preferences = container.preferences,
                        onOpenGenre = openBrowseGenre,
                        onOpenPlatform = openBrowsePlatform,
                        onOpenCompany = openBrowseCompany
                    )
                }
            }
            composable(
                route = CartridgesDestination.Browse.route,
                arguments = listOf(
                    navArgument(CartridgesDestination.Browse.ARG_TITLE) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument(CartridgesDestination.Browse.ARG_SECTION) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument(CartridgesDestination.Browse.ARG_GENRE) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument(CartridgesDestination.Browse.ARG_PLATFORM) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument(CartridgesDestination.Browse.ARG_COMPANY) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val args = backStackEntry.arguments
                val title = args
                    ?.getString(CartridgesDestination.Browse.ARG_TITLE)
                    ?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.browse_title)
                val section = HomeSection.fromApiValue(
                    args?.getString(CartridgesDestination.Browse.ARG_SECTION)
                )
                val filters = SearchFilters(
                    genreName = args?.getString(CartridgesDestination.Browse.ARG_GENRE),
                    platformName = args?.getString(CartridgesDestination.Browse.ARG_PLATFORM),
                    companyName = args?.getString(CartridgesDestination.Browse.ARG_COMPANY)
                ).normalized()
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    BrowseRoute(
                        repository = container.libraryRepository,
                        title = title,
                        section = section,
                        filters = filters,
                        onBack = onBack,
                        onOpenGame = openGameDetail,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}
}

@Composable
private fun MainTabShell(
    container: AppContainer,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
    onExpandSection: (HomeSection) -> Unit
) {
    var selectedTabName by rememberSaveable { mutableStateOf(RootTab.HOME.name) }
    val selectedTab = RootTab.entries.firstOrNull { it.name == selectedTabName } ?: RootTab.HOME
    val stateHolder = rememberSaveableStateHolder()
    val haptics = LocalAppHaptics.current
    var homeScrollToTop by rememberSaveable { mutableIntStateOf(0) }
    var searchScrollToTop by rememberSaveable { mutableIntStateOf(0) }
    var libraryScrollToTop by rememberSaveable { mutableIntStateOf(0) }

    BackHandler(enabled = selectedTab != RootTab.HOME) {
        selectedTabName = RootTab.HOME.name
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar {
                RootTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            haptics.click()
                            if (!selected) {
                                selectedTabName = tab.name
                            } else {
                                when (tab) {
                                    RootTab.HOME -> homeScrollToTop++
                                    RootTab.SEARCH -> searchScrollToTop++
                                    RootTab.LIBRARY -> libraryScrollToTop++
                                }
                            }
                        },
                        icon = {
                            AnimatedContent(
                                targetState = selected,
                                transitionSpec = {
                                    (fadeIn(tween(180)) + scaleIn(
                                        initialScale = 0.86f,
                                        animationSpec = tween(200, easing = EmphasizedDecelerateEasing)
                                    )).togetherWith(fadeOut(tween(100)))
                                },
                                label = "nav_icon_transition"
                            ) { isSelected ->
                                Icon(
                                    imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes)
                                )
                            }
                        },
                        label = { Text(stringResource(tab.labelRes)) }
                    )
                }
            }
        }
    ) { innerPadding ->
        val bottomPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding())
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottomPadding)
                .consumeWindowInsets(bottomPadding)
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    val enter = fadeIn(
                        animationSpec = tween(
                            durationMillis = TAB_ENTER_FADE_MS,
                            delayMillis = TAB_EXIT_FADE_MS,
                            easing = EmphasizedDecelerateEasing
                        )
                    ) + slideInHorizontally(
                        animationSpec = tween(TAB_SLIDE_MS, easing = EmphasizedDecelerateEasing)
                    ) { fullWidth -> (fullWidth * 0.04f * dir).toInt() }
                    val exit = fadeOut(
                        animationSpec = tween(
                            durationMillis = TAB_EXIT_FADE_MS,
                            easing = EmphasizedAccelerateEasing
                        )
                    ) + slideOutHorizontally(
                        animationSpec = tween(TAB_SLIDE_MS, easing = EmphasizedAccelerateEasing)
                    ) { fullWidth -> -(fullWidth * 0.04f * dir).toInt() }
                    enter.togetherWith(exit)
                },
                label = "root_tab_transition"
            ) { tab ->
                stateHolder.SaveableStateProvider(key = tab.name) {
                    when (tab) {
                        RootTab.HOME -> HomeRoute(
                            repository = container.libraryRepository,
                            onOpenSettings = onOpenSettings,
                            onOpenGame = onOpenGame,
                            onExpandSection = onExpandSection,
                            scrollToTopTrigger = homeScrollToTop,
                            modifier = Modifier.fillMaxSize()
                        )

                        RootTab.SEARCH -> SearchRoute(
                            repository = container.libraryRepository,
                            onOpenSettings = onOpenSettings,
                            onOpenGame = onOpenGame,
                            scrollToTopTrigger = searchScrollToTop,
                            modifier = Modifier.fillMaxSize(),
                            preferences = container.preferences
                        )

                        RootTab.LIBRARY -> LibraryRoute(
                            repository = container.libraryRepository,
                            onOpenSettings = onOpenSettings,
                            onOpenGame = onOpenGame,
                            scrollToTopTrigger = libraryScrollToTop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
