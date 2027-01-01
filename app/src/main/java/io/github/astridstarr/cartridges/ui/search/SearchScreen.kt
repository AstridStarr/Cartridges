// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.search

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import io.github.astridstarr.cartridges.ui.theme.pressScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.IgdbFilterCatalog
import io.github.astridstarr.cartridges.domain.model.SearchFilters
import io.github.astridstarr.cartridges.ui.components.AddToLibraryDialog
import io.github.astridstarr.cartridges.ui.components.CenteredStatusState
import io.github.astridstarr.cartridges.ui.components.GameCoverImage
import io.github.astridstarr.cartridges.ui.components.SearchResultCardSkeleton
import io.github.astridstarr.cartridges.ui.components.SearchResultsSkeleton
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.ui.components.asString
import io.github.astridstarr.cartridges.ui.components.localizedGenreFilterName
import io.github.astridstarr.cartridges.ui.components.localizedLabel
import io.github.astridstarr.cartridges.ui.components.rememberSkeletonShimmer
import io.github.astridstarr.cartridges.ui.theme.LocalAppHaptics
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.SearchSort
import kotlinx.coroutines.flow.distinctUntilChanged

private val IntSetSaver = listSaver<Set<Int>, Int>(
    save = { it.toList() },
    restore = { it.toSet() }
)

@Composable
fun SearchRoute(
    repository: LibraryRepository,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
    scrollToTopTrigger: Int = 0,
    modifier: Modifier = Modifier,
    preferences: AppPreferences? = null
) {
    val viewModel: SearchViewModel = viewModel(
        factory = SearchViewModel.factory(repository, preferences = preferences)
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val messageEvent by viewModel.messageEvent.collectAsStateWithLifecycle()
    val defaultAddStatus by viewModel.defaultAddStatus.collectAsStateWithLifecycle()

    SearchScreen(
        state = state,
        messageEvent = messageEvent,
        onQueryChange = viewModel::onQueryChange,
        onSortChange = viewModel::onSortChange,
        onClearQuery = viewModel::clearQuery,
        onRetry = viewModel::retry,
        onAddToLibrary = { game, status, makeDefault ->
            viewModel.addToLibrary(game, status, makeDefault)
        },
        defaultAddStatus = defaultAddStatus,
        onMessageShown = viewModel::consumeMessage,
        onFiltersChange = viewModel::onFiltersChange,
        onClearFilters = viewModel::clearFilters,
        onLoadMore = viewModel::loadNextPage,
        onOpenSettings = onOpenSettings,
        onOpenGame = onOpenGame,
        scrollToTopTrigger = scrollToTopTrigger,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    state: SearchUiState,
    messageEvent: Pair<Long, UiText>?,
    onQueryChange: (String) -> Unit,
    onSortChange: (SearchSort) -> Unit,
    onClearQuery: () -> Unit,
    onRetry: () -> Unit,
    onAddToLibrary: (Game, GameStatus, Boolean) -> Unit,
    defaultAddStatus: GameStatus? = null,
    onMessageShown: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
    onFiltersChange: (SearchFilters) -> Unit = {},
    onClearFilters: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    scrollToTopTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val haptics = LocalAppHaptics.current
    val listState = rememberLazyListState()
    var lastHandledTrigger by rememberSaveable { mutableIntStateOf(scrollToTopTrigger) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var pendingAddGameId by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingAddGame = pendingAddGameId?.let { id ->
        state.results.firstOrNull { it.id == id }
    }
    val messageText = messageEvent?.second?.asString()

    val onQuickAdd: (Game) -> Unit = { game ->
        val defaultStatus = defaultAddStatus
        if (defaultStatus != null) {
            haptics.confirm()
            onAddToLibrary(game, defaultStatus, false)
        } else {
            haptics.click()
            pendingAddGameId = game.id
        }
    }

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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchField(
                    query = state.query,
                    onQueryChange = onQueryChange,
                    onClearQuery = onClearQuery,
                    modifier = Modifier.weight(1f)
                )
                BadgedBox(
                    badge = {
                        if (!state.filters.isEmpty) {
                            Badge {
                                Text(state.filters.activeFilterCount.toString())
                            }
                        }
                    }
                ) {
                    if (!state.filters.isEmpty) {
                        FilledTonalIconButton(
                            onClick = {
                                haptics.click()
                                showFilters = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = stringResource(R.string.search_filters)
                            )
                        }
                    } else {
                        OutlinedIconButton(
                            onClick = {
                                haptics.click()
                                showFilters = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = stringResource(R.string.search_filters)
                            )
                        }
                    }
                }
            }
            SearchSortRow(
                selectedSort = state.sort,
                onSortChange = onSortChange
            )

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
                            message = state.errorMessage?.asString().orEmpty(),
                            onRetry = onRetry
                        )
                        3 -> SearchNoResultsState(
                            query = state.lastSearchedQuery,
                            hasActiveFilters = !state.filters.isEmpty,
                            onClearFilters = onClearFilters
                        )
                        else -> SearchResultsList(
                            listState = listState,
                            results = state.results,
                            isSaved = state::isSaved,
                            isAdding = state::isAdding,
                            onAddToLibrary = onQuickAdd,
                            onOpenGame = onOpenGame,
                            hasMore = state.hasMore,
                            isLoadingMore = state.isLoadingMore,
                            loadMoreError = state.loadMoreError,
                            onLoadMore = onLoadMore
                        )
                    }
                }
            }
        }
    }

    if (showFilters) {
        val filterSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilters = false },
            sheetState = filterSheetState
        ) {
            FilterBottomSheetContent(
                initialFilters = state.filters,
                onApply = { filters ->
                    showFilters = false
                    onFiltersChange(filters)
                }
            )
        }
    }

    pendingAddGame?.let { game ->
        AddToLibraryDialog(
            gameTitle = game.title,
            onConfirm = { status, makeDefault ->
                pendingAddGameId = null
                onAddToLibrary(game, status, makeDefault)
            },
            onDismiss = { pendingAddGameId = null }
        )
    }
}

@Composable
private fun SearchField(
    query: String,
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
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = onClearQuery) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.search_clear)
                    )
                }
            }
        } else {
            null
        }
    )
}


@Composable
private fun SearchSortRow(
    selectedSort: SearchSort,
    onSortChange: (SearchSort) -> Unit
) {
    val haptics = LocalAppHaptics.current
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
                onClick = {
                    haptics.click()
                    onSortChange(sort)
                },
                label = { Text(sort.localizedLabel()) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterBottomSheetContent(
    initialFilters: SearchFilters,
    onApply: (SearchFilters) -> Unit
) {
    val haptics = LocalAppHaptics.current
    val normalizedInitial = remember(initialFilters) { initialFilters.normalized() }
    var platformIds by rememberSaveable(normalizedInitial, stateSaver = IntSetSaver) {
        mutableStateOf(normalizedInitial.platformIds)
    }
    var genreIds by rememberSaveable(normalizedInitial, stateSaver = IntSetSaver) {
        mutableStateOf(normalizedInitial.genreIds)
    }
    var yearFromText by rememberSaveable(normalizedInitial) {
        mutableStateOf(normalizedInitial.yearFrom?.toString().orEmpty())
    }
    var yearToText by rememberSaveable(normalizedInitial) {
        mutableStateOf(normalizedInitial.yearTo?.toString().orEmpty())
    }
    var minRating by rememberSaveable(normalizedInitial) {
        mutableStateOf(normalizedInitial.minRating)
    }
    var namesCleared by rememberSaveable(normalizedInitial) { mutableStateOf(false) }

    val parsedFrom = yearFromText.toIntOrNull()
    val parsedTo = yearToText.toIntOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
    ) {
        Text(
            text = stringResource(R.string.search_filters),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 8.dp)
        )
        HorizontalDivider()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            FilterSection(title = stringResource(R.string.search_filter_platforms)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IgdbFilterCatalog.platforms.forEach { option ->
                        FilterChip(
                            selected = option.id in platformIds,
                            onClick = {
                                haptics.click()
                                platformIds = if (option.id in platformIds) {
                                    platformIds - option.id
                                } else {
                                    platformIds + option.id
                                }
                            },
                            label = { Text(option.name) }
                        )
                    }
                }
            }

            FilterSection(title = stringResource(R.string.search_filter_genres)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IgdbFilterCatalog.genres.forEach { option ->
                        FilterChip(
                            selected = option.id in genreIds,
                            onClick = {
                                haptics.click()
                                genreIds = if (option.id in genreIds) {
                                    genreIds - option.id
                                } else {
                                    genreIds + option.id
                                }
                            },
                            label = { Text(localizedGenreFilterName(option.id, option.name)) }
                        )
                    }
                }
            }

            FilterSection(title = stringResource(R.string.search_filter_release_period)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val periods = listOf(
                        Triple(
                            stringResource(R.string.search_filter_release_any),
                            null as Int?,
                            null as Int?
                        ),
                        Triple(
                            stringResource(R.string.search_filter_release_2020_plus),
                            2020,
                            null
                        ),
                        Triple(
                            stringResource(R.string.search_filter_release_2010_2019),
                            2010,
                            2019
                        ),
                        Triple(
                            stringResource(R.string.search_filter_release_2000_2009),
                            2000,
                            2009
                        ),
                        Triple(
                            stringResource(R.string.search_filter_release_pre_2000),
                            null,
                            1999
                        )
                    )
                    periods.forEach { (label, from, to) ->
                        FilterChip(
                            selected = parsedFrom == from && parsedTo == to,
                            onClick = {
                                haptics.click()
                                yearFromText = from?.toString().orEmpty()
                                yearToText = to?.toString().orEmpty()
                            },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = yearFromText,
                        onValueChange = { value ->
                            if (value.length <= 4 && value.all { it.isDigit() }) {
                                yearFromText = value
                            }
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(stringResource(R.string.search_filter_year_from)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = yearToText,
                        onValueChange = { value ->
                            if (value.length <= 4 && value.all { it.isDigit() }) {
                                yearToText = value
                            }
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(stringResource(R.string.search_filter_year_to)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            }

            FilterSection(title = stringResource(R.string.search_filter_min_rating)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val ratingOptions = listOf(
                        null to stringResource(R.string.search_filter_rating_any),
                        70 to "70+",
                        80 to "80+",
                        90 to "90+"
                    )
                    ratingOptions.forEach { (rating, label) ->
                        FilterChip(
                            selected = minRating == rating,
                            onClick = {
                                haptics.click()
                                minRating = rating
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    haptics.click()
                    platformIds = emptySet()
                    genreIds = emptySet()
                    yearFromText = ""
                    yearToText = ""
                    minRating = null
                    namesCleared = true
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.search_filter_reset))
            }
            Button(
                onClick = {
                    haptics.confirm()
                    onApply(
                        SearchFilters(
                            platformIds = platformIds,
                            genreIds = genreIds,
                            platformName = if (namesCleared) null else normalizedInitial.platformName,
                            genreName = if (namesCleared) null else normalizedInitial.genreName,
                            companyName = if (namesCleared) null else normalizedInitial.companyName,
                            yearFrom = yearFromText.toIntOrNull(),
                            yearTo = yearToText.toIntOrNull(),
                            minRating = minRating
                        ).normalized()
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.search_filter_apply))
            }
        }
    }
}

@Composable
private fun FilterSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        content()
    }
}

@Composable
private fun SearchResultsList(
    listState: LazyListState,
    results: List<Game>,
    isSaved: (String) -> Boolean,
    isAdding: (String) -> Boolean,
    onAddToLibrary: (Game) -> Unit,
    onOpenGame: (String) -> Unit,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: UiText?,
    onLoadMore: () -> Unit
) {
    LaunchedEffect(
        listState,
        results.size,
        hasMore,
        isLoadingMore,
        loadMoreError
    ) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            total to lastVisible
        }
            .distinctUntilChanged()
            .collect { (total, lastVisible) ->
                if (hasMore &&
                    !isLoadingMore &&
                    loadMoreError == null &&
                    total > 0 &&
                    lastVisible >= total - 5
                ) {
                    onLoadMore()
                }
            }
    }

    LazyColumn(
        state = listState,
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
        if (isLoadingMore || loadMoreError != null) {
            item(key = "search_load_more_footer") {
                SearchLoadMoreFooter(
                    isLoadingMore = isLoadingMore,
                    errorMessage = loadMoreError,
                    onRetry = onLoadMore
                )
            }
        }
    }
}

@Composable
private fun SearchLoadMoreFooter(
    isLoadingMore: Boolean,
    errorMessage: UiText?,
    onRetry: () -> Unit
) {
    val errorText = errorMessage?.asString()
    if (isLoadingMore) {
        val shimmer = rememberSkeletonShimmer()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(2) {
                SearchResultCardSkeleton(shimmer = shimmer)
            }
        }
    } else if (errorText != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.search_load_more_retry))
            }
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
    SearchResultsSkeleton()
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
private fun SearchNoResultsState(
    query: String,
    hasActiveFilters: Boolean,
    onClearFilters: () -> Unit
) {
    val body = if (query.isBlank()) {
        stringResource(R.string.search_no_results_filters_body)
    } else {
        stringResource(R.string.search_no_results_body, query)
    }
    CenteredStatusState(
        icon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(40.dp)
            )
        },
        title = stringResource(R.string.search_no_results_title),
        body = body,
        action = if (hasActiveFilters) {
            {
                TextButton(onClick = onClearFilters) {
                    Text(stringResource(R.string.search_clear_filters))
                }
            }
        } else {
            null
        }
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
        isError = true,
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
