// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import io.github.astridstarr.cartridges.ui.theme.pressScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import io.github.astridstarr.cartridges.ui.theme.EmphasizedAccelerateEasing
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.ui.components.CenteredStatusState
import io.github.astridstarr.cartridges.ui.components.GameCoverImage
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.MetadataSource
import io.github.astridstarr.cartridges.domain.model.SearchSort

@Composable
fun SearchRoute(
    repository: LibraryRepository,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: SearchViewModel = viewModel(
        factory = SearchViewModel.factory(repository)
    )
    val state by viewModel.uiState.collectAsState()
    val messageEvent by viewModel.messageEvent.collectAsState()

    SearchScreen(
        state = state,
        messageEvent = messageEvent,
        onQueryChange = viewModel::onQueryChange,
        onSortChange = viewModel::onSortChange,
        onClearQuery = viewModel::clearQuery,
        onRetry = viewModel::retry,
        onAddToLibrary = viewModel::addToLibrary,
        onMessageShown = viewModel::consumeMessage,
        onOpenSettings = onOpenSettings,
        onOpenGame = onOpenGame,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    messageEvent: Pair<Long, String>?,
    onQueryChange: (String) -> Unit,
    onSortChange: (SearchSort) -> Unit,
    onClearQuery: () -> Unit,
    onRetry: () -> Unit,
    onAddToLibrary: (Game) -> Unit,
    onMessageShown: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    LaunchedEffect(messageEvent?.first) {
        if (messageEvent != null) {
            try {
                snackbarHostState.showSnackbar(messageEvent.second)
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
                title = { Text(stringResource(R.string.search_title)) },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            SearchField(
                query = state.query,
                isSearching = state.isSearching,
                onQueryChange = onQueryChange,
                onClearQuery = onClearQuery,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            SearchSortRow(
                selectedSort = state.sort,
                onSortChange = onSortChange
            )

            AnimatedVisibility(
                visible = state.source != null,
                enter = fadeIn(tween(200, easing = EmphasizedDecelerateEasing)) +
                    expandVertically(tween(240, easing = EmphasizedDecelerateEasing)),
                exit = fadeOut(tween(120, easing = EmphasizedAccelerateEasing)) +
                    shrinkVertically(tween(180, easing = EmphasizedAccelerateEasing))
            ) {
                state.source?.let { source ->
                    TierIndicator(
                        source = source,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val searchPhase = when {
                    state.showInitialPrompt -> 0
                    state.isSearching -> 1
                    state.errorMessage != null -> 2
                    state.showNoResults -> 3
                    else -> 4
                }
                Crossfade(
                    targetState = searchPhase,
                    animationSpec = tween(220, easing = EmphasizedDecelerateEasing),
                    label = "search_phase_crossfade"
                ) { phase ->
                    when (phase) {
                        0 -> SearchInitialPrompt()
                        1 -> SearchLoadingState()
                        2 -> SearchErrorState(
                            message = state.errorMessage.orEmpty(),
                            onRetry = onRetry
                        )
                        3 -> SearchNoResultsState(query = state.lastSearchedQuery)
                        else -> SearchResultsList(
                            results = state.results,
                            isSaved = state::isSaved,
                            isAdding = state::isAdding,
                            onAddToLibrary = onAddToLibrary,
                            onOpenGame = onOpenGame
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        shape = RoundedCornerShape(28.dp),
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null
            )
        },
        trailingIcon = when {
            query.isNotEmpty() -> {
                {
                    IconButton(onClick = onClearQuery) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.search_clear)
                        )
                    }
                }
            }

            isSearching -> {
                {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                }
            }

            else -> null
        }
    )
}


@Composable
private fun SearchSortRow(
    selectedSort: SearchSort,
    onSortChange: (SearchSort) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = SearchSort.entries,
            key = { it.name }
        ) { sort ->
            FilterChip(
                selected = selectedSort == sort,
                onClick = { onSortChange(sort) },
                label = { Text(sort.displayName) }
            )
        }
    }
}

@Composable
private fun TierIndicator(
    source: MetadataSource,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Cloud,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(
                    R.string.search_tier_indicator,
                    source.displayName
                ),
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun SearchResultsList(
    results: List<Game>,
    isSaved: (String) -> Boolean,
    isAdding: (String) -> Boolean,
    onAddToLibrary: (Game) -> Unit,
    onOpenGame: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(
            items = results,
            key = { it.id }
        ) { game ->
            SearchResultCard(
                game = game,
                isSaved = isSaved(game.id),
                isAdding = isAdding(game.id),
                onOpen = { onOpenGame(game.id) },
                onAddToLibrary = { onAddToLibrary(game) },
                modifier = Modifier.animateItem()
            )
        }
    }
}

@Composable
private fun SearchResultCard(
    game: Game,
    isSaved: Boolean,
    isAdding: Boolean,
    onOpen: () -> Unit,
    onAddToLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedCard(
        onClick = onOpen,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interactionSource),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            SearchCover(
                game = game,
                modifier = Modifier
                    .width(64.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = searchMetaLine(game)
                if (meta.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                QuickAddButton(
                    game = game,
                    isSaved = isSaved,
                    isAdding = isAdding,
                    onAddToLibrary = onAddToLibrary
                )
            }
        }
    }
}

@Composable
private fun QuickAddButton(
    game: Game,
    isSaved: Boolean,
    isAdding: Boolean,
    onAddToLibrary: () -> Unit
) {
    when {
        isSaved -> {
            FilledTonalButton(
                onClick = {},
                enabled = false,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.search_in_library))
            }
        }

        isAdding -> {
            FilledTonalButton(
                onClick = {},
                enabled = false,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.search_adding))
            }
        }

        else -> {
            FilledTonalButton(
                onClick = onAddToLibrary,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(
                        R.string.search_add_game_description,
                        game.title
                    ),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.search_add_to_library))
            }
        }
    }
}

@Composable
private fun SearchCover(
    game: Game,
    modifier: Modifier = Modifier
) {
    GameCoverImage(
        coverUrl = game.coverUrl,
        contentDescription = stringResource(
            R.string.search_cover_description,
            game.title
        ),
        modifier = modifier
    )
}

@Composable
private fun SearchLoadingState() {
    CenteredStatusState(
        icon = {
            CircularProgressIndicator(modifier = Modifier.size(36.dp))
        },
        title = stringResource(R.string.search_loading_title),
        body = stringResource(R.string.search_loading_body)
    )
}

@Composable
private fun SearchInitialPrompt() {
    CenteredStatusState(
        icon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(40.dp)
            )
        },
        title = stringResource(R.string.search_prompt_title),
        body = stringResource(R.string.search_prompt_body)
    )
}

@Composable
private fun SearchNoResultsState(query: String) {
    CenteredStatusState(
        icon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(40.dp)
            )
        },
        title = stringResource(R.string.search_no_results_title),
        body = stringResource(R.string.search_no_results_body, query)
    )
}

@Composable
private fun SearchErrorState(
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
        title = stringResource(R.string.search_error_title),
        body = message,
        action = {
            Button(onClick = onRetry) {
                Text(stringResource(R.string.search_retry))
            }
        }
    )
}

private fun searchMetaLine(game: Game): String = buildList {
    game.releaseYear?.let { add(it.toString()) }
    game.genres.firstOrNull()?.let { add(it) }
    game.developers.firstOrNull()?.let { add(it) }
    game.platforms.firstOrNull()?.let { add(it) }
}.joinToString(" · ")
