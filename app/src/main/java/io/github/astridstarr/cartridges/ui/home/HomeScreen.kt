// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.home

import androidx.compose.foundation.interaction.MutableInteractionSource
import io.github.astridstarr.cartridges.ui.theme.pressScale
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.ui.components.CenteredStatusState
import io.github.astridstarr.cartridges.ui.components.GameCoverImage
import io.github.astridstarr.cartridges.ui.components.HomeSkeleton
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.ui.components.asString
import io.github.astridstarr.cartridges.ui.theme.LocalAppHaptics
import io.github.astridstarr.cartridges.data.remote.IgdbImageUrls
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.HomeDiscoveryFeed
import io.github.astridstarr.cartridges.domain.model.HomeGameRef
import io.github.astridstarr.cartridges.domain.model.HomeSection
import java.time.Instant
import java.time.ZoneOffset

@Composable
fun HomeRoute(
    repository: LibraryRepository,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
    onExpandSection: (HomeSection) -> Unit,
    scrollToTopTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(repository)
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val messageEvent by viewModel.messageEvent.collectAsStateWithLifecycle()

    HomeScreen(
        state = state,
        messageEvent = messageEvent,
        onMessageShown = viewModel::consumeMessage,
        onOpenSettings = onOpenSettings,
        onRefresh = viewModel::refresh,
        onOpenGame = onOpenGame,
        onExpandSection = onExpandSection,
        scrollToTopTrigger = scrollToTopTrigger,
        modifier = modifier
    )
}

/**
 * Displays the Home discovery feed as horizontal cover-art carousels for
 * Trending, Top Rated, and Most Anticipated with pull-to-refresh and direct
 * tap-to-open detail navigation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    messageEvent: Pair<Long, UiText>?,
    onMessageShown: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onOpenGame: (String) -> Unit,
    onExpandSection: (HomeSection) -> Unit,
    scrollToTopTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val haptics = LocalAppHaptics.current
    val listState = rememberLazyListState()
    var lastHandledTrigger by rememberSaveable { mutableIntStateOf(scrollToTopTrigger) }
    val messageText = messageEvent?.second?.asString()

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > lastHandledTrigger) {
            lastHandledTrigger = scrollToTopTrigger
            if (listState.firstVisibleItemIndex != 0 ||
                listState.firstVisibleItemScrollOffset != 0
            ) {
                listState.animateScrollToItem(0)
            }
            scrollBehavior.state.contentOffset = 0f
        }
    }

    LaunchedEffect(messageEvent?.first) {
        if (messageText != null) {
            try {
                snackbarHostState.showSnackbar(messageText)
            } finally {
                onMessageShown()
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text(stringResource(R.string.home_title)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.settings_title)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val homePhase = when {
                state.isLoading && state.feed == null -> 0
                state.feed == null || state.feed.isEmpty -> 1
                else -> 2
            }
            Crossfade(
                targetState = homePhase,
                animationSpec = tween(240, easing = EmphasizedDecelerateEasing),
                label = "home_phase_crossfade"
            ) { phase ->
                when (phase) {
                    0 -> HomeLoadingState()
                    1 -> HomeErrorState(
                        message = state.errorMessage?.asString()
                            ?: stringResource(R.string.home_error_body),
                        onRetry = onRefresh
                    )
                    else -> state.feed?.let { feed ->
                        PullToRefreshBox(
                            isRefreshing = state.isRefreshing,
                            onRefresh = {
                                haptics.click()
                                onRefresh()
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            HomeFeed(
                                feed = feed,
                                listState = listState,
                                onOpenGame = onOpenGame,
                                onExpandSection = onExpandSection,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeFeed(
    feed: HomeDiscoveryFeed,
    listState: LazyListState,
    onOpenGame: (String) -> Unit,
    onExpandSection: (HomeSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalAppHaptics.current
    val sections = remember(feed) {
        listOf(
            Triple(HomeSection.TRENDING, R.string.home_section_trending, feed.trending),
            Triple(HomeSection.TOP_RATED, R.string.home_section_top_rated, feed.topRated),
            Triple(
                HomeSection.MOST_ANTICIPATED,
                R.string.home_section_most_anticipated,
                feed.mostAnticipated
            )
        ).filter { it.third.isNotEmpty() }
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        items(
            items = sections,
            key = { (section, _, _) -> section.name }
        ) { (section, titleRes, games) ->
            HomeCarouselSection(
                title = stringResource(titleRes),
                games = games,
                onOpenGame = onOpenGame,
                onSeeAll = {
                    haptics.click()
                    onExpandSection(section)
                }
            )
        }
    }
}

@Composable
private fun HomeCarouselSection(
    title: String,
    games: List<HomeGameRef>,
    onOpenGame: (String) -> Unit,
    onSeeAll: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSeeAll)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.home_see_all),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(
                items = games,
                key = { it.id }
            ) { ref ->
                HomeCoverCard(
                    ref = ref,
                    onOpen = { onOpenGame(Game.igdbUnifiedId(ref.id)) }
                )
            }
        }
    }
}

@Composable
private fun HomeCoverCard(
    ref: HomeGameRef,
    onOpen: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    ElevatedCard(
        onClick = onOpen,
        interactionSource = interactionSource,
        modifier = Modifier
            .width(140.dp)
            .pressScale(interactionSource),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column {
            GameCoverImage(
                coverUrl = ref.coverImageId?.let { IgdbImageUrls.coverUrl(it) },
                contentDescription = stringResource(
                    R.string.home_cover_description,
                    ref.name
                ),
                placeholderIconSize = 32.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(188.dp)
            )
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = ref.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                ref.firstReleaseDateEpochSec?.let { epoch ->
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = Instant.ofEpochSecond(epoch)
                            .atZone(ZoneOffset.UTC)
                            .year.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeLoadingState() {
    HomeSkeleton()
}

@Composable
private fun HomeErrorState(
    message: String,
    onRetry: () -> Unit
) {
    CenteredStatusState(
        icon = {
            Icon(
                imageVector = Icons.Filled.VideogameAsset,
                contentDescription = null,
                modifier = Modifier.size(40.dp)
            )
        },
        title = stringResource(R.string.home_error_title),
        body = message,
        isError = true,
        action = {
            Button(onClick = onRetry) {
                Text(stringResource(R.string.home_retry))
            }
        }
    )
}
