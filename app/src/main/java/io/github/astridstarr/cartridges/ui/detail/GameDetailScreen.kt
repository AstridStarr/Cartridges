// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.net.toUri

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import io.github.astridstarr.cartridges.ui.theme.pressScale
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.StarHalf
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.input.nestedscroll.nestedScroll
import io.github.astridstarr.cartridges.ui.theme.EmphasizedAccelerateEasing
import io.github.astridstarr.cartridges.ui.theme.EmphasizedDecelerateEasing
import io.github.astridstarr.cartridges.ui.theme.MotionDuration
import io.github.astridstarr.cartridges.ui.theme.StandardEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.ui.components.AddToLibraryDialog
import io.github.astridstarr.cartridges.ui.components.CenteredStatusState
import io.github.astridstarr.cartridges.ui.components.DetailMediaSkeleton
import io.github.astridstarr.cartridges.ui.components.DetailSectionSkeleton
import io.github.astridstarr.cartridges.ui.components.GameCoverImage
import io.github.astridstarr.cartridges.ui.components.GameDetailFullSkeleton
import io.github.astridstarr.cartridges.ui.components.ScreenshotViewerDialog
import io.github.astridstarr.cartridges.ui.components.formatRatingDisplay
import io.github.astridstarr.cartridges.ui.components.rememberSkeletonBrush
import io.github.astridstarr.cartridges.ui.theme.LocalAppHaptics
import io.github.astridstarr.cartridges.data.remote.IgdbImageUrls
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import io.github.astridstarr.cartridges.domain.model.Game
import io.github.astridstarr.cartridges.domain.model.GameVideo
import io.github.astridstarr.cartridges.domain.model.GameStatus
import io.github.astridstarr.cartridges.domain.model.IgdbTimeToBeat
import io.github.astridstarr.cartridges.domain.model.ProtonDbTier
import io.github.astridstarr.cartridges.domain.model.RelatedGameRef
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun GameDetailRoute(
    repository: LibraryRepository,
    gameId: String,
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
    modifier: Modifier = Modifier,
    preferences: AppPreferences? = null,
    onOpenGenre: (String) -> Unit = {},
    onOpenPlatform: (String) -> Unit = {},
    onOpenCompany: (String) -> Unit = {}
) {
    val viewModel: GameDetailViewModel = viewModel(
        key = "game_detail_$gameId",
        factory = GameDetailViewModel.factory(repository, gameId, preferences)
    )
    val state by viewModel.uiState.collectAsState()
    val feedback by viewModel.feedback.collectAsState()
    val defaultAddStatus by viewModel.defaultAddStatus.collectAsState()

    GameDetailScreen(
        state = state,
        feedback = feedback,
        onMessageShown = viewModel::consumeMessage,
        onBack = onBack,
        onOpenGame = onOpenGame,
        onRetry = viewModel::retryLoad,
        onRefresh = viewModel::refresh,
        onAddToLibrary = { status, makeDefault ->
            viewModel.addToLibrary(status, makeDefault)
        },
        defaultAddStatus = defaultAddStatus,
        onRemoveFromLibrary = viewModel::removeFromLibrary,
        onUndoRemove = viewModel::undoRemoveFromLibrary,
        onStatusChange = viewModel::updateStatus,
        onRatingChange = viewModel::updateRating,
        onTogglePin = viewModel::togglePinned,
        onNotesChange = viewModel::onNotesChange,
        onSaveNotes = viewModel::saveNotes,
        onCompletionHoursChange = viewModel::onCompletionHoursChange,
        onSaveCompletionHours = viewModel::saveCompletionHours,
        onOpenGenre = onOpenGenre,
        onOpenPlatform = onOpenPlatform,
        onOpenCompany = onOpenCompany,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameDetailScreen(
    state: GameDetailUiState,
    feedback: DetailFeedback?,
    onMessageShown: () -> Unit,
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onAddToLibrary: (GameStatus, Boolean) -> Unit,
    defaultAddStatus: GameStatus? = null,
    onRemoveFromLibrary: () -> Unit,
    onUndoRemove: () -> Unit,
    onStatusChange: (GameStatus) -> Unit,
    onRatingChange: (Float?) -> Unit,
    onTogglePin: () -> Unit,
    onNotesChange: (String) -> Unit,
    onSaveNotes: () -> Unit,
    onCompletionHoursChange: (String) -> Unit,
    onSaveCompletionHours: () -> Unit,
    onOpenGenre: (String) -> Unit = {},
    onOpenPlatform: (String) -> Unit = {},
    onOpenCompany: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val haptics = LocalAppHaptics.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val undoLabel = stringResource(R.string.detail_undo)
    val shareChooserTitle = stringResource(R.string.detail_share_chooser_title)
    val defaultThresholdPx = with(density) { 72.dp.toPx() }
    val minThresholdPx = with(density) { 48.dp.toPx() }
    val listState = remember(state.gameId) { LazyListState() }
    var headerTopYPx by remember { mutableFloatStateOf(Float.NaN) }
    var titleBottomYPx by remember { mutableFloatStateOf(Float.NaN) }
    var titleCollapseThresholdPx by remember { mutableFloatStateOf(0f) }
    val collapseThresholdPx = if (titleCollapseThresholdPx > 0f) {
        titleCollapseThresholdPx
    } else {
        defaultThresholdPx
    }
    val collapseFractionState = remember(listState, collapseThresholdPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / collapseThresholdPx.coerceAtLeast(1f))
                    .coerceIn(0f, 1f)
            }
        }
    }
    val isTitleCollapsed by remember(collapseFractionState) {
        derivedStateOf { collapseFractionState.value >= 0.65f }
    }
    val topBarTitleAlpha by animateFloatAsState(
        targetValue = if (isTitleCollapsed) 1f else 0f,
        animationSpec = tween(MotionDuration.SHORT, easing = StandardEasing),
        label = "top_bar_title_alpha"
    )
    val heroTitleAlpha by animateFloatAsState(
        targetValue = if (isTitleCollapsed) 0f else 1f,
        animationSpec = tween(MotionDuration.SHORT, easing = StandardEasing),
        label = "hero_title_alpha"
    )
    val topBarTitleOffsetPx = with(density) { 8.dp.toPx() }

    LaunchedEffect(listState, collapseThresholdPx) {
        snapshotFlow { listState.isScrollInProgress }.collect { isScrolling ->
            if (!isScrolling && listState.firstVisibleItemIndex == 0) {
                val thresholdPx = collapseThresholdPx.roundToInt()
                val offset = listState.firstVisibleItemScrollOffset
                if (thresholdPx > 0 && offset in 1 until thresholdPx) {
                    if (collapseFractionState.value >= 0.5f && listState.canScrollForward) {
                        listState.animateScrollToItem(0, thresholdPx)
                    } else {
                        listState.animateScrollToItem(0, 0)
                    }
                }
            }
        }
    }

    LaunchedEffect(headerTopYPx, titleBottomYPx) {
        if (!headerTopYPx.isNaN() && !titleBottomYPx.isNaN()) {
            val measured = titleBottomYPx - headerTopYPx
            if (measured > 0f) {
                titleCollapseThresholdPx = measured.coerceAtLeast(minThresholdPx)
            }
        }
    }

    var showRemoveConfirm by rememberSaveable { mutableStateOf(false) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var activeScreenshotIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    LaunchedEffect(feedback?.id) {
        if (feedback != null) {
            try {
                val result = snackbarHostState.showSnackbar(
                    message = feedback.message,
                    actionLabel = if (feedback.canUndoRemoval) undoLabel else null,
                    duration = if (feedback.canUndoRemoval) {
                        SnackbarDuration.Long
                    } else {
                        SnackbarDuration.Short
                    }
                )
                if (result == SnackbarResult.ActionPerformed && feedback.canUndoRemoval) {
                    onUndoRemove()
                }
            } finally {
                onMessageShown()
            }
        }
    }

    val activeGame = state.game
    val shareGame: (Game) -> Unit = { game ->
        val shareUrl = game.igdbUrl?.takeIf { it.isNotBlank() }
            ?: "https://www.igdb.com/search?q=${Uri.encode(game.title)}"
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareUrl)
        }
        runCatching {
            val chooser = Intent.createChooser(sendIntent, shareChooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    if (showAddDialog && activeGame != null) {
        AddToLibraryDialog(
            gameTitle = activeGame.title,
            onConfirm = { status, makeDefault ->
                showAddDialog = false
                onAddToLibrary(status, makeDefault)
            },
            onDismiss = { showAddDialog = false }
        )
    }

    if (activeScreenshotIndex != null &&
        activeGame != null &&
        activeGame.screenshotUrls.isNotEmpty()
    ) {
        ScreenshotViewerDialog(
            screenshots = activeGame.screenshotUrls,
            initialIndex = activeScreenshotIndex ?: 0,
            gameTitle = activeGame.title,
            onDismiss = { activeScreenshotIndex = null }
        )
    }

    if (showRemoveConfirm && activeGame != null && state.isSaved) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            title = { Text(stringResource(R.string.detail_remove_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.detail_remove_confirm_body,
                        activeGame.title
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRemoveConfirm = false
                        haptics.reject()
                        onRemoveFromLibrary()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(R.string.detail_remove_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }) {
                    Text(stringResource(R.string.detail_remove_cancel))
                }
            }
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = {
                    Text(
                        text = state.game?.title
                            ?: stringResource(R.string.detail_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = topBarTitleAlpha
                            translationY = (1f - topBarTitleAlpha) * topBarTitleOffsetPx
                        }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.detail_back)
                        )
                    }
                },
                actions = {
                    val game = state.game
                    if (game != null) {
                        if (state.isSaved) {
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
                                        if (game.isPinned) R.string.detail_unpin else R.string.detail_pin
                                    ),
                                    tint = if (game.isPinned) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                haptics.click()
                                shareGame(game)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = stringResource(R.string.detail_share)
                            )
                        }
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
            val phase = when {
                state.isLoading -> 0
                state.game == null -> 1
                else -> 2
            }
            Crossfade(
                targetState = phase,
                animationSpec = tween(240, easing = EmphasizedDecelerateEasing),
                label = "detail_content_crossfade"
            ) { currentPhase ->
                when (currentPhase) {
                    0 -> DetailLoadingState()
                    1 -> DetailErrorState(
                        message = state.errorMessage
                            ?: stringResource(R.string.detail_error_body),
                        onRetry = onRetry
                    )
                    else -> state.game?.let { loadedGame ->
                        PullToRefreshBox(
                            isRefreshing = state.isRefreshing,
                            onRefresh = {
                                haptics.click()
                                onRefresh()
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            DetailContent(
                                state = state,
                                game = loadedGame,
                                listState = listState,
                                heroTitleAlpha = heroTitleAlpha,
                                onHeaderTopPositioned = { headerTopYPx = it.positionInRoot().y },
                                onTitleBottomPositioned = {
                                    titleBottomYPx = it.positionInRoot().y + it.size.height
                                },
                                onOpenGame = onOpenGame,
                                onOpenScreenshot = { index ->
                                    haptics.click()
                                    activeScreenshotIndex = index
                                },
                                onOpenGenre = onOpenGenre,
                                onOpenPlatform = onOpenPlatform,
                                onOpenCompany = onOpenCompany,
                                onAddToLibrary = {
                                    val defaultStatus = defaultAddStatus
                                    if (defaultStatus != null) {
                                        haptics.confirm()
                                        onAddToLibrary(defaultStatus, false)
                                    } else {
                                        haptics.click()
                                        showAddDialog = true
                                    }
                                },
                                onRemoveFromLibrary = {
                                    if (state.hasUserData) {
                                        showRemoveConfirm = true
                                    } else {
                                        haptics.reject()
                                        onRemoveFromLibrary()
                                    }
                                },
                                onStatusChange = { status ->
                                    haptics.click()
                                    onStatusChange(status)
                                },
                                onRatingChange = { rating ->
                                    if (rating != null) {
                                        haptics.confirm()
                                    } else {
                                        haptics.click()
                                    }
                                    onRatingChange(rating)
                                },
                                onNotesChange = onNotesChange,
                                onSaveNotes = onSaveNotes,
                                onCompletionHoursChange = onCompletionHoursChange,
                                onSaveCompletionHours = {
                                    haptics.confirm()
                                    onSaveCompletionHours()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailContent(
    state: GameDetailUiState,
    game: Game,
    listState: LazyListState,
    heroTitleAlpha: Float,
    onHeaderTopPositioned: (LayoutCoordinates) -> Unit,
    onTitleBottomPositioned: (LayoutCoordinates) -> Unit,
    onOpenGame: (String) -> Unit,
    onOpenScreenshot: (Int) -> Unit,
    onOpenGenre: (String) -> Unit,
    onOpenPlatform: (String) -> Unit,
    onOpenCompany: (String) -> Unit,
    onAddToLibrary: () -> Unit,
    onRemoveFromLibrary: () -> Unit,
    onStatusChange: (GameStatus) -> Unit,
    onRatingChange: (Float?) -> Unit,
    onNotesChange: (String) -> Unit,
    onSaveNotes: () -> Unit,
    onCompletionHoursChange: (String) -> Unit,
    onSaveCompletionHours: () -> Unit
) {
    val skeletonBrush = rememberSkeletonBrush()
    val dlcGames = remember(game.relatedGames) {
        game.relatedGames.filter {
            it.relation.equals("dlc", ignoreCase = true) ||
                it.relation.equals("expansion", ignoreCase = true)
        }
    }
    val seriesGames = remember(game.relatedGames) {
        game.relatedGames.filter {
            it.relation.lowercase(Locale.US) in setOf("series", "parent", "remake", "remaster")
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "header") {
            DetailHeader(
                game = game,
                isSaved = state.isSaved,
                heroTitleAlpha = heroTitleAlpha,
                onHeaderTopPositioned = onHeaderTopPositioned,
                onTitleBottomPositioned = onTitleBottomPositioned,
                onOpenGenre = onOpenGenre,
                onOpenPlatform = onOpenPlatform,
                onOpenCompany = onOpenCompany,
                onAddToLibrary = onAddToLibrary
            )
        }

        if (game.screenshotUrls.isNotEmpty() || game.videos.isNotEmpty()) {
            item(key = "screenshots") {
                MediaSection(game = game, onOpenScreenshot = onOpenScreenshot)
            }
        } else if (state.isHydrating) {
            item(key = "media_skeleton") {
                DetailMediaSkeleton(brush = skeletonBrush)
            }
        }

        if (state.isHydrating && game.summary.isNullOrBlank()) {
            item(key = "description_skeleton") {
                DetailSectionSkeleton(lines = 4, brush = skeletonBrush)
            }
        } else if (!state.isHydrating || !game.summary.isNullOrBlank()) {
            item(key = "description") {
                SectionCard(
                    title = stringResource(R.string.detail_description),
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.Description,
                            contentDescription = null
                        )
                    }
                ) {
                    Text(
                        text = game.summary?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.detail_no_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (game.summary.isNullOrBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }

        if (game.igdbRating != null) {
            item(key = "scores") {
                ScoresSection(game = game)
            }
        }

        val timeToBeat = game.timeToBeat
        if (timeToBeat != null && timeToBeat.hasAnyEstimate) {
            item(key = "time_to_beat") {
                TimeToBeatSection(timeToBeat = timeToBeat)
            }
        }

        if (!state.isHydrating || game.protonDbTier != null) {
            item(key = "protondb") {
                ProtonDbSection(game = game)
            }
        } else {
            item(key = "protondb_skeleton") {
                DetailSectionSkeleton(lines = 2, brush = skeletonBrush)
            }
        }

        if (state.isSaved) {
            item(key = "library") {
                LibrarySection(
                    state = state,
                    game = game,
                    onRemoveFromLibrary = onRemoveFromLibrary,
                    onStatusChange = onStatusChange,
                    onRatingChange = onRatingChange,
                    onNotesChange = onNotesChange,
                    onSaveNotes = onSaveNotes,
                    onCompletionHoursChange = onCompletionHoursChange,
                    onSaveCompletionHours = onSaveCompletionHours
                )
            }
        }

        if (dlcGames.isNotEmpty()) {
            item(key = "dlc_games") {
                RelatedGamesSection(
                    title = stringResource(R.string.detail_dlcs),
                    games = dlcGames,
                    showRelationBadge = true,
                    onOpenGame = onOpenGame
                )
            }
        }

        if (seriesGames.isNotEmpty()) {
            item(key = "series_games") {
                RelatedGamesSection(
                    title = stringResource(R.string.detail_series),
                    games = seriesGames,
                    showRelationBadge = true,
                    onOpenGame = onOpenGame
                )
            }
        }

        if (game.similarGames.isNotEmpty()) {
            item(key = "similar_games") {
                RelatedGamesSection(
                    title = stringResource(R.string.detail_similar),
                    games = game.similarGames,
                    showRelationBadge = false,
                    onOpenGame = onOpenGame
                )
            }
        }
    }
}

@Composable
private fun DetailHeader(
    game: Game,
    isSaved: Boolean,
    heroTitleAlpha: Float,
    onHeaderTopPositioned: (LayoutCoordinates) -> Unit,
    onTitleBottomPositioned: (LayoutCoordinates) -> Unit,
    onOpenGenre: (String) -> Unit,
    onOpenPlatform: (String) -> Unit,
    onOpenCompany: (String) -> Unit,
    onAddToLibrary: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned(onHeaderTopPositioned),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            GameCoverImage(
                coverUrl = game.coverUrl,
                contentDescription = stringResource(
                    R.string.detail_cover_description,
                    game.title
                ),
                placeholderIconSize = 40.dp,
                modifier = Modifier
                    .width(116.dp)
                    .height(164.dp)
                    .clip(RoundedCornerShape(16.dp))
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .graphicsLayer { alpha = heroTitleAlpha }
                        .onGloballyPositioned(onTitleBottomPositioned)
                )
                val metaLine = detailMetaLine(game)
                if (metaLine.isNotEmpty()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (game.developers.isNotEmpty()) {
                    TagWrap(
                        values = game.developers,
                        onTagClick = onOpenCompany,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                if (game.genres.isNotEmpty()) {
                    TagWrap(values = game.genres, onTagClick = onOpenGenre)
                }
            }
        }
        if (game.platforms.isNotEmpty()) {
            TagWrap(values = game.platforms, onTagClick = onOpenPlatform)
        }
        if (!isSaved) {
            Button(
                onClick = onAddToLibrary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.detail_add_to_library))
            }
        }
    }
}

@Composable
private fun TagWrap(
    values: List<String>,
    onTagClick: (String) -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val haptics = LocalAppHaptics.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        values.forEach { value ->
            Surface(
                shape = RoundedCornerShape(50),
                color = containerColor,
                contentColor = contentColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        haptics.click()
                        onTagClick(value)
                    }
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MediaSection(
    game: Game,
    onOpenScreenshot: (Int) -> Unit
) {
    if (game.videos.isEmpty() && game.screenshotUrls.isEmpty()) return
    val context = LocalContext.current
    SectionCard(
        title = stringResource(R.string.detail_media),
        icon = {
            Icon(
                imageVector = Icons.Filled.PhotoLibrary,
                contentDescription = null
            )
        }
    ) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(end = 4.dp)
        ) {
            items(
                items = game.videos,
                key = { "video:${it.videoId}" }
            ) { video ->
                TrailerMediaCard(
                    video = video,
                    onClick = {
                        if (GameVideo.isValidVideoId(video.videoId)) {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                "https://www.youtube.com/watch?v=${video.videoId}".toUri()
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }
                        }
                    }
                )
            }
            itemsIndexed(
                items = game.screenshotUrls,
                key = { index, url -> "shot:$index:$url" }
            ) { index, url ->
                Box(
                    modifier = Modifier
                        .width(232.dp)
                        .height(130.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenScreenshot(index) }
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    AsyncImage(
                        model = url,
                        contentDescription = stringResource(
                            R.string.detail_screenshot_description,
                            game.title,
                            index + 1
                        ),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun TrailerMediaCard(
    video: GameVideo,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .width(232.dp)
            .height(130.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = "https://i.ytimg.com/vi/${video.videoId}/hqdefault.jpg",
            contentDescription = stringResource(R.string.detail_trailer_description, video.name),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.86f)
        ) {
            Text(
                text = video.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun ScoresSection(game: Game) {
    SectionCard(
        title = stringResource(R.string.detail_scores),
        icon = {
            Icon(
                imageVector = Icons.Filled.Leaderboard,
                contentDescription = null
            )
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            game.igdbRating?.let { rating ->
                ScoreTile(
                    label = stringResource(R.string.detail_igdb_rating),
                    value = stringResource(
                        R.string.detail_score_out_of_100,
                        formatScore(rating)
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ScoreTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun TimeToBeatSection(timeToBeat: IgdbTimeToBeat) {
    val entries = buildList {
        timeToBeat.hastilyHours?.let { add(R.string.detail_ttb_hastily to it) }
        timeToBeat.normallyHours?.let { add(R.string.detail_ttb_normally to it) }
        timeToBeat.completelyHours?.let { add(R.string.detail_ttb_completely to it) }
    }
    if (entries.isEmpty()) return

    SectionCard(
        title = stringResource(R.string.detail_time_to_beat),
        icon = {
            Icon(
                imageVector = Icons.Filled.WatchLater,
                contentDescription = null
            )
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            entries.forEach { (labelRes, hours) ->
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(
                                R.string.detail_ttb_hours,
                                formatHours(hours)
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        timeToBeat.count?.takeIf { it > 0 }?.let { count ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.detail_ttb_submissions, count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProtonDbSection(game: Game) {
    SectionCard(title = stringResource(R.string.detail_protondb)) {
        val tier = game.protonDbTier
        when {
            tier != null -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProtonDbBadge(tier = tier)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(
                            R.string.detail_protondb_tier_body,
                            tier.displayName
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            else -> {
                Text(
                    text = stringResource(R.string.detail_protondb_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProtonDbBadge(tier: ProtonDbTier) {
    val (container, content) = when (tier) {
        ProtonDbTier.PLATINUM ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer

        ProtonDbTier.GOLD ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer

        ProtonDbTier.SILVER ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer

        ProtonDbTier.BRONZE ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant

        ProtonDbTier.BORKED ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer

        ProtonDbTier.NATIVE ->
            MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary

        ProtonDbTier.PENDING ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        contentColor = content
    ) {
        Text(
            text = tier.displayName,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun LibrarySection(
    state: GameDetailUiState,
    game: Game,
    onRemoveFromLibrary: () -> Unit,
    onStatusChange: (GameStatus) -> Unit,
    onRatingChange: (Float?) -> Unit,
    onNotesChange: (String) -> Unit,
    onSaveNotes: () -> Unit,
    onCompletionHoursChange: (String) -> Unit,
    onSaveCompletionHours: () -> Unit
) {
    SectionCard(title = stringResource(R.string.detail_library)) {
        Text(
            text = stringResource(R.string.detail_status),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(
                items = GameStatus.entries,
                key = { it.name }
            ) { status ->
                val isSelected = game.userStatus == status
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        if (!isSelected) onStatusChange(status)
                    },
                    label = { Text(status.displayName) }
                )
            }
        }

        AnimatedVisibility(
            visible = game.userStatus == GameStatus.COMPLETED,
            enter = fadeIn(tween(220, easing = EmphasizedDecelerateEasing)) +
                expandVertically(tween(260, easing = EmphasizedDecelerateEasing)),
            exit = fadeOut(tween(140, easing = EmphasizedAccelerateEasing)) +
                shrinkVertically(tween(200, easing = EmphasizedAccelerateEasing))
        ) {
            Column {
                Spacer(modifier = Modifier.height(16.dp))
                CompletionTimeEditor(
                    draft = state.completionHoursDraft,
                    isError = state.completionHoursError,
                    isDirty = state.completionHoursDirty,
                    isSaving = state.isSavingCompletionHours,
                    canSave = state.canSaveCompletionHours,
                    onDraftChange = onCompletionHoursChange,
                    onSave = onSaveCompletionHours
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.detail_rating),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        HalfStarRatingBar(
            rating = game.userRating,
            enabled = true,
            onRatingChange = onRatingChange
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = game.userRating?.let { rating ->
                    stringResource(R.string.detail_rating_value, formatRatingDisplay(rating))
                } ?: stringResource(R.string.detail_not_rated),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (game.userRating != null) {
                TextButton(onClick = { onRatingChange(null) }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.detail_clear_rating))
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.detail_notes),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = state.notesDraft,
            onValueChange = onNotesChange,
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            label = { Text(stringResource(R.string.detail_notes)) },
            placeholder = { Text(stringResource(R.string.detail_notes_hint)) },
            shape = RoundedCornerShape(16.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (state.notesDirty) {
                    stringResource(R.string.detail_notes_unsaved)
                } else {
                    if (state.isSavingNotes) stringResource(R.string.detail_notes_saving) else stringResource(R.string.detail_notes_saved)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (state.notesDirty) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f)
            )
            
        }

        Spacer(modifier = Modifier.height(16.dp))
        OutlinedButton(
            onClick = onRemoveFromLibrary,
            enabled = !state.isUpdatingLibrary,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.detail_remove_from_library))
        }
    }
}

@Composable
private fun CompletionTimeEditor(
    draft: String,
    isError: Boolean,
    isDirty: Boolean,
    isSaving: Boolean,
    canSave: Boolean,
    onDraftChange: (String) -> Unit,
    onSave: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.detail_completion),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = draft,
            onValueChange = onDraftChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = isError,
            label = { Text(stringResource(R.string.detail_completion_label)) },
            placeholder = { Text(stringResource(R.string.detail_completion_placeholder)) },
            supportingText = {
                Text(
                    text = if (isError) {
                        stringResource(R.string.detail_completion_invalid)
                    } else {
                        stringResource(R.string.detail_completion_hint)
                    }
                )
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = { if (canSave) onSave() }
            ),
            shape = RoundedCornerShape(16.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isDirty) {
                    stringResource(R.string.detail_notes_unsaved)
                } else {
                    if (isSaving) stringResource(R.string.detail_notes_saving) else stringResource(R.string.detail_notes_saved)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (isDirty) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onSave,
                enabled = canSave
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.detail_completion_save))
            }
        }
    }
}

@Composable
private fun RelatedGamesSection(
    title: String,
    games: List<RelatedGameRef>,
    showRelationBadge: Boolean,
    onOpenGame: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(title = title)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(end = 4.dp)
        ) {
            items(
                items = games,
                key = { "${it.relation}:${it.id}" }
            ) { ref ->
                RelatedGameCard(
                    ref = ref,
                    showRelationBadge = showRelationBadge,
                    onClick = { onOpenGame(Game.igdbUnifiedId(ref.id)) }
                )
            }
        }
    }
}

@Composable
private fun RelatedGameCard(
    ref: RelatedGameRef,
    showRelationBadge: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    ElevatedCard(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = Modifier
            .width(132.dp)
            .pressScale(interactionSource),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
            ) {
                GameCoverImage(
                    coverUrl = ref.coverImageId?.let { IgdbImageUrls.coverUrl(it) },
                    contentDescription = stringResource(
                        R.string.detail_cover_description,
                        ref.name
                    ),
                    placeholderIconSize = 30.dp,
                    modifier = Modifier.fillMaxSize()
                )
                if (showRelationBadge &&
                    ref.relation.isNotBlank() &&
                    !ref.relation.equals("series", ignoreCase = true)
                ) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        Text(
                            text = formatRelationBadge(ref.relation),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }
                }
            }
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
private fun HalfStarRatingBar(
    rating: Float?,
    enabled: Boolean,
    onRatingChange: (Float?) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        for (star in 1..5) {
            val halfValue = star - 0.5f
            val fullValue = star.toFloat()
            val filled = rating != null && rating >= fullValue
            val half = rating != null && rating >= halfValue && rating < fullValue
            Box(modifier = Modifier.width(56.dp).height(48.dp)) {
                Icon(
                    imageVector = when {
                        filled -> Icons.Filled.Star
                        half -> Icons.AutoMirrored.Filled.StarHalf
                        else -> Icons.Filled.StarBorder
                    },
                    contentDescription = stringResource(
                        R.string.detail_rate_star_description,
                        formatRatingDisplay(fullValue)
                    ),
                    tint = if (filled || half) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(30.dp)
                )
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                enabled = enabled,
                                onClickLabel = stringResource(
                                    R.string.detail_rate_half_star,
                                    formatRatingDisplay(halfValue)
                                )
                            ) {
                                onRatingChange(
                                    if (rating == halfValue) null else halfValue
                                )
                            }
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                enabled = enabled,
                                onClickLabel = stringResource(
                                    R.string.detail_rate_star,
                                    formatRatingDisplay(fullValue)
                                )
                            ) {
                                onRatingChange(
                                    if (rating == fullValue) null else fullValue
                                )
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp).animateContentSize(tween(240, easing = EmphasizedDecelerateEasing))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        Box(
                            modifier = Modifier.padding(6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            icon()
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SectionTitle(
    title: String,
    icon: (@Composable () -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                Box(
                    modifier = Modifier.padding(6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    icon()
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun DetailLoadingState() {
    GameDetailFullSkeleton()
}

@Composable
private fun DetailErrorState(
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
        title = stringResource(R.string.detail_error_title),
        body = message,
        isError = true,
        action = {
            Button(onClick = onRetry) {
                Text(stringResource(R.string.detail_retry))
            }
        }
    )
}

private fun detailMetaLine(game: Game): String =
    formatReleaseDate(game.releaseDateEpochSec, game.releaseYear)

private fun formatReleaseDate(epochSec: Long?, releaseYear: Int?): String {
    if (epochSec != null) {
        val date = Instant.ofEpochSecond(epochSec).atZone(ZoneOffset.UTC).toLocalDate()
        return date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
    return releaseYear?.toString().orEmpty()
}

private fun formatHours(hours: Float): String {
    val rounded = (hours * 10f).roundToInt() / 10f
    return if (rounded == rounded.toInt().toFloat()) {
        rounded.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", rounded)
    }
}

private fun formatScore(value: Float): String =
    if (value == value.toInt().toFloat()) {
        value.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }

private fun formatRelationBadge(raw: String): String = when (raw.trim().lowercase(Locale.US)) {
    "dlc" -> "DLC"
    "expansion" -> "Expansion"
    "parent" -> "Parent"
    "remake" -> "Remake"
    "remaster" -> "Remaster"
    "edition" -> "Edition"
    "series" -> "Series"
    else -> raw.trim().replaceFirstChar { it.uppercase(Locale.US) }
}
