// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.library

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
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
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.ui.components.CenteredStatusState
import io.github.astridstarr.cartridges.ui.components.GameCoverImage
import io.github.astridstarr.cartridges.ui.components.LibrarySkeleton
import io.github.astridstarr.cartridges.ui.components.UiText
import io.github.astridstarr.cartridges.ui.components.asString
import io.github.astridstarr.cartridges.ui.components.formatRatingDisplay
import io.github.astridstarr.cartridges.ui.components.localizedLabel
import io.github.astridstarr.cartridges.ui.theme.LocalAppHaptics
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.LibrarySort
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LibraryRoute(
    repository: LibraryRepository,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
    scrollToTopTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val viewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.factory(repository)
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()

    LibraryScreen(
        state = state,
        errorMessage = errorMessage,
        onQueryChange = viewModel::onQueryChange,
        onStatusFilterChange = viewModel::onStatusFilterChange,
        onSortChange = viewModel::onSortChange,
        onClearFilters = viewModel::clearFilters,
        onTogglePin = viewModel::togglePinned,
        onErrorShown = viewModel::consumeError,
        onOpenSettings = onOpenSettings,
        onOpenGame = onOpenGame,
        scrollToTopTrigger = scrollToTopTrigger,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    errorMessage: UiText?,
    onQueryChange: (String) -> Unit,
    onStatusFilterChange: (GameStatus?) -> Unit,
    onSortChange: (LibrarySort) -> Unit,
    onClearFilters: () -> Unit,
    onTogglePin: (String) -> Unit,
    onErrorShown: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
    scrollToTopTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val listState = rememberLazyListState()
    var lastHandledTrigger by rememberSaveable { mutableIntStateOf(scrollToTopTrigger) }
    val errorText = errorMessage?.asString()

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

    LaunchedEffect(errorMessage) {
        if (errorText != null) {
            try {
                snackbarHostState.showSnackbar(errorText)
            } finally {
                onErrorShown()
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
                title = { Text(stringResource(R.string.library_title)) },
                actions = {
                    SortMenu(
                        currentSort = state.sort,
                        onSortChange = onSortChange
                    )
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
            val showLibraryControls = !state.isLoading && state.totalCount > 0
            if (showLibraryControls) {
                LibrarySearchField(
                    query = state.query,
                    onQueryChange = onQueryChange,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                StatusFilterRow(
                    selectedStatus = state.statusFilter,
                    onStatusFilterChange = onStatusFilterChange
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            val libraryPhase = when {
                state.isLoading -> 0
                state.isEmptyLibrary -> 1
                state.isFilteredEmpty -> 2
                else -> 3
            }
            Crossfade(
                targetState = libraryPhase,
                animationSpec = tween(220, easing = EmphasizedDecelerateEasing),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                label = "library_phase_crossfade"
            ) { phase ->
                when (phase) {
                    0 -> LoadingState()
                    1 -> EmptyLibraryState()
                    2 -> FilteredEmptyState(onClearFilters = onClearFilters)
                    else -> LibraryContent(
                        state = state,
                        listState = listState,
                        onTogglePin = onTogglePin,
                        onOpenGame = onOpenGame,
                        onStatusFilterChange = onStatusFilterChange,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun SortMenu(
    currentSort: LibrarySort,
    onSortChange: (LibrarySort) -> Unit
) {
    val haptics = LocalAppHaptics.current
    var expanded by rememberSaveable { mutableStateOf(false) }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Sort,
                contentDescription = stringResource(R.string.library_sort)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            LibrarySort.entries.forEach { sort ->
                val selected = sort == currentSort
                DropdownMenuItem(
                    text = {
                        Text(
                            text = sort.localizedLabel(),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        haptics.click()
                        expanded = false
                        onSortChange(sort)
                    },
                    leadingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null
                            )
                        }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@Composable
private fun LibrarySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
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
        placeholder = { Text(stringResource(R.string.library_search_hint)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.library_clear_search)
                    )
                }
            }
        } else {
            null
        }
    )
}

@Composable
private fun StatusFilterRow(
    selectedStatus: GameStatus?,
    onStatusFilterChange: (GameStatus?) -> Unit
) {
    val haptics = LocalAppHaptics.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "all") {
            FilterChip(
                selected = selectedStatus == null,
                onClick = {
                    haptics.click()
                    onStatusFilterChange(null)
                },
                label = { Text(stringResource(R.string.library_status_all)) }
            )
        }
        items(
            items = GameStatus.entries,
            key = { it.name }
        ) { status ->
            FilterChip(
                selected = selectedStatus == status,
                onClick = {
                    haptics.click()
                    onStatusFilterChange(status)
                },
                label = { Text(status.localizedLabel()) }
            )
        }
    }
}

@Composable
private fun LibraryContent(
    state: LibraryUiState,
    listState: LazyListState,
    onTogglePin: (String) -> Unit,
    onOpenGame: (String) -> Unit,
    onStatusFilterChange: (GameStatus?) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!state.hasActiveFilters && state.totalCount > 0) {
            item(key = "library_stats") {
                LibraryStatsCard(
                    stats = state.stats,
                    onStatusFilterChange = onStatusFilterChange
                )
            }
        }
        if (state.pinnedGames.isNotEmpty()) {
            item(key = "pinned_header") {
                SectionHeader(
                    title = stringResource(R.string.library_pinned),
                    count = state.pinnedGames.size,
                    icon = true
                )
            }
            item(key = "pinned_row") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = state.pinnedGames,
                        key = { it.id }
                    ) { game ->
                        PinnedGameCard(
                            game = game,
                            onOpen = { onOpenGame(game.id) },
                            onTogglePin = { onTogglePin(game.id) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }

        if (state.games.isNotEmpty()) {
            item(key = "library_header") {
                SectionHeader(
                    title = stringResource(R.string.library_section),
                    count = state.games.size,
                    icon = false
                )
            }
            items(
                items = state.games,
                key = { it.id }
            ) { game ->
                LibraryGameCard(
                    game = game,
                    onOpen = { onOpenGame(game.id) },
                    onTogglePin = { onTogglePin(game.id) },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}

@Composable
private fun LibraryStatsCard(
    stats: LibraryStats,
    onStatusFilterChange: (GameStatus?) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalAppHaptics.current
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatTile(
                    value = stats.totalGames.toString(),
                    label = stringResource(R.string.library_stats_total),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    value = stats.playingCount.toString(),
                    label = stringResource(R.string.library_stats_playing),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) {
                            haptics.click()
                            onStatusFilterChange(GameStatus.PLAYING)
                        }
                )
                StatTile(
                    value = stats.completedCount.toString(),
                    label = stringResource(R.string.library_stats_completed),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) {
                            haptics.click()
                            onStatusFilterChange(GameStatus.COMPLETED)
                        }
                )
            }
            val footerParts = buildList {
                if (stats.totalHours > 0.0) {
                    add(
                        stringResource(
                            R.string.library_stats_hours,
                            formatStatHours(stats.totalHours)
                        )
                    )
                }
                stats.averageRating?.let { rating ->
                    add(
                        stringResource(
                            R.string.library_stats_average_rating,
                            formatRatingDisplay(rating)
                        )
                    )
                }
            }
            if (footerParts.isNotEmpty()) {
                Text(
                    text = footerParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatStatHours(hours: Double): String {
    val rounded = (hours * 10.0).roundToInt() / 10.0
    return if (rounded == rounded.toInt().toDouble()) {
        rounded.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", rounded)
    }
}

@Composable
private fun SectionHeader(
    title: String,
    count: Int,
    icon: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon) {
            Icon(
                imageVector = Icons.Filled.PushPin,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PinnedGameCard(
    game: Game,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalAppHaptics.current
    val interactionSource = remember { MutableInteractionSource() }
    ElevatedCard(
        onClick = onOpen,
        interactionSource = interactionSource,
        modifier = modifier
            .width(152.dp)
            .pressScale(interactionSource),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(188.dp)
            ) {
                GameCover(
                    game = game,
                    modifier = Modifier.fillMaxSize()
                )
                IconButton(
                    onClick = {
                        haptics.toggle(!game.isPinned)
                        onTogglePin()
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PushPin,
                            contentDescription = stringResource(
                                R.string.library_unpin_game,
                                game.title
                            ),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(status = game.userStatus)
                    game.userRating?.let { rating ->
                        Spacer(modifier = Modifier.width(6.dp))
                        RatingLabel(rating = rating)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryGameCard(
    game: Game,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalAppHaptics.current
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
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GameCover(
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
                val meta = gameMetaLine(game)
                if (meta.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(status = game.userStatus)
                    game.userRating?.let { rating ->
                        Spacer(modifier = Modifier.width(8.dp))
                        RatingLabel(rating = rating)
                    }
                }
            }
            IconButton(
                onClick = {
                    haptics.toggle(!game.isPinned)
                    onTogglePin()
                }
            ) {
                Icon(
                    imageVector = if (game.isPinned) {
                        Icons.Filled.PushPin
                    } else {
                        Icons.Outlined.PushPin
                    },
                    contentDescription = stringResource(
                        if (game.isPinned) {
                            R.string.library_unpin_game
                        } else {
                            R.string.library_pin_game
                        },
                        game.title
                    ),
                    tint = if (game.isPinned) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun GameCover(
    game: Game,
    modifier: Modifier = Modifier
) {
    GameCoverImage(
        coverUrl = game.coverUrl,
        contentDescription = stringResource(
            R.string.library_cover_description,
            game.title
        ),
        modifier = modifier
    )
}

@Composable
private fun StatusPill(status: GameStatus) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Text(
            text = status.localizedLabel(),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun RatingLabel(rating: Float) {
    val formatted = formatRatingDisplay(rating)
    val description = stringResource(R.string.library_rating_description, formatted)
    Row(
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Star,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(2.dp))
        Text(
            text = formatted,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LoadingState() {
    LibrarySkeleton()
}

@Composable
private fun EmptyLibraryState() {
    CenteredStatusState(
        icon = {
            Icon(
                imageVector = Icons.Filled.VideogameAsset,
                contentDescription = null,
                modifier = Modifier.size(40.dp)
            )
        },
        title = stringResource(R.string.library_empty_title),
        body = stringResource(R.string.library_empty_body)
    )
}

@Composable
private fun FilteredEmptyState(
    onClearFilters: () -> Unit
) {
    CenteredStatusState(
        icon = {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(40.dp)
            )
        },
        title = stringResource(R.string.library_no_matches_title),
        body = stringResource(R.string.library_no_matches_body),
        action = {
            Button(onClick = onClearFilters) {
                Text(stringResource(R.string.library_clear_filters))
            }
        }
    )
}

private fun gameMetaLine(game: Game): String = buildList {
    game.releaseYear?.let { add(it.toString()) }
    game.genres.firstOrNull()?.let { add(it) }
    game.developers.firstOrNull()?.let { add(it) }
}.joinToString(" · ")
