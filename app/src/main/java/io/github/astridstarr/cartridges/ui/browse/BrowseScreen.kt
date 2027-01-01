// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.browse

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.BrowseSort
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.HomeSection
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.ui.components.BrowseCardSkeleton
import io.github.astridstarr.cartridges.ui.components.BrowseGridSkeleton
import io.github.astridstarr.cartridges.ui.components.CenteredStatusState
import io.github.astridstarr.cartridges.ui.components.GameCoverImage
import io.github.astridstarr.cartridges.ui.components.asString
import io.github.astridstarr.cartridges.ui.components.localizedLabel
import io.github.astridstarr.cartridges.ui.components.rememberSkeletonShimmer
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import io.github.astridstarr.cartridges.ui.theme.LocalAppHaptics
import io.github.astridstarr.cartridges.ui.theme.MotionDuration
import io.github.astridstarr.cartridges.ui.theme.pressScale
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun BrowseRoute(
    repository: LibraryRepository,
    title: String,
    section: HomeSection?,
    filters: SearchFilters,
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: BrowseViewModel = viewModel(
        factory = BrowseViewModel.factory(
            repository = repository,
            title = title,
            section = section,
            filters = filters
        )
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    BrowseScreen(
        state = state,
        onBack = onBack,
        onOpenGame = onOpenGame,
        onSortChange = viewModel::onSortChange,
        onLoadMore = viewModel::loadNextPage,
        onRetry = viewModel::retry,
        onRefresh = viewModel::refresh,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    state: BrowseUiState,
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
    onSortChange: (BrowseSort) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val haptics = LocalAppHaptics.current

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        ),
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = {
                    Text(
                        text = state.section?.localizedLabel() ?: state.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.browse_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (state.section == null) {
                BrowseSortRow(
                    selectedSort = state.sort,
                    onSortChange = onSortChange
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val browsePhase = when {
                    state.isLoading && state.games.isEmpty() -> 0
                    state.errorMessage != null && state.games.isEmpty() -> 1
                    state.games.isEmpty() -> 2
                    else -> 3
                }
                Crossfade(
                    targetState = browsePhase,
                    animationSpec = tween(MotionDuration.MEDIUM, easing = EmphasizedDecelerateEasing),
                    label = "browse_phase_crossfade"
                ) { phase ->
                    when (phase) {
                        0 -> BrowseLoadingState()
                        1 -> BrowseErrorState(
                            message = state.errorMessage?.asString().orEmpty(),
                            onRetry = onRetry
                        )
                        2 -> BrowseEmptyState()
                        else -> PullToRefreshBox(
                            isRefreshing = state.isRefreshing,
                            onRefresh = {
                                haptics.click()
                                onRefresh()
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            BrowseGrid(
                                state = state,
                                onOpenGame = onOpenGame,
                                onLoadMore = onLoadMore
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseSortRow(
    selectedSort: BrowseSort,
    onSortChange: (BrowseSort) -> Unit
) {
    val haptics = LocalAppHaptics.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = BrowseSort.entries.toList(),
            key = { it.name }
        ) { sort ->
            FilterChip(
                selected = selectedSort == sort,
                onClick = {
                    haptics.click()
                    onSortChange(sort)
                },
                label = { Text(sort.localizedLabel()) }
            )
        }
    }
}

@Composable
private fun BrowseGrid(
    state: BrowseUiState,
    onOpenGame: (String) -> Unit,
    onLoadMore: () -> Unit
) {
    val gridState = rememberLazyGridState()
    val skeletonShimmer = if (state.isLoadingMore) rememberSkeletonShimmer() else null

    LaunchedEffect(
        gridState,
        state.hasMore,
        state.isLoadingMore,
        state.loadMoreError,
        state.games.size
    ) {
        snapshotFlow {
            val layout = gridState.layoutInfo
            val total = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            total to lastVisible
        }
            .distinctUntilChanged()
            .collect { (total, lastVisible) ->
                if (state.hasMore &&
                    !state.isLoadingMore &&
                    state.loadMoreError == null &&
                    total > 0 &&
                    lastVisible >= total - 7
                ) {
                    onLoadMore()
                }
            }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 112.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(
            items = state.games,
            key = { it.id }
        ) { game ->
            BrowseCoverCard(
                game = game,
                onOpen = { onOpenGame(game.id) }
            )
        }
        if (state.isLoadingMore) {
            val activeShimmer = requireNotNull(skeletonShimmer)
            items(
                count = 3,
                key = { "browse_skeleton_$it" }
            ) {
                BrowseCardSkeleton(shimmer = activeShimmer)
            }
        }
        if (state.loadMoreError != null && !state.isLoadingMore) {
            item(
                key = "browse_footer",
                span = { GridItemSpan(maxLineSpan) }
            ) {
                BrowseGridFooter(
                    errorMessage = state.loadMoreError?.asString().orEmpty(),
                    onRetry = onLoadMore
                )
            }
        }
    }
}

@Composable
private fun BrowseCoverCard(
    game: Game,
    onOpen: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    ElevatedCard(
        onClick = onOpen,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interactionSource),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column {
            GameCoverImage(
                coverUrl = game.coverUrl,
                contentDescription = stringResource(
                    R.string.browse_cover_description,
                    game.title
                ),
                placeholderIconSize = 32.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
            )
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                game.releaseYear?.let { year ->
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = year.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseGridFooter(
    errorMessage: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error
        )
        TextButton(onClick = onRetry) {
            Text(stringResource(R.string.browse_retry))
        }
    }
}

@Composable
private fun BrowseLoadingState() {
    BrowseGridSkeleton()
}

@Composable
private fun BrowseEmptyState() {
    CenteredStatusState(
        icon = {
            Icon(
                imageVector = Icons.Filled.VideogameAsset,
                contentDescription = null,
                modifier = Modifier.size(40.dp)
            )
        },
        title = stringResource(R.string.browse_empty_title),
        body = stringResource(R.string.browse_empty_body)
    )
}

@Composable
private fun BrowseErrorState(
    message: String,
    onRetry: () -> Unit
) {
    CenteredStatusState(
        icon = {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(40.dp)
            )
        },
        title = stringResource(R.string.browse_error_title),
        body = message,
        isError = true,
        action = {
            Button(onClick = onRetry) {
                Text(stringResource(R.string.browse_retry))
            }
        }
    )
}
