package com.linkstreamz.app


import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState

import android.widget.Toast
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Toll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableLongStateOf

@Composable
fun HomeScreen(
    repository: EventsRepository,
    moviesRepo: MoviesRepository,
    channelsRepo: ChannelsRepository,
    settings: SettingsUiState,
    section: MainSection,
    onSectionChange: (MainSection) -> Unit,
    onOpenLimited: () -> Unit,
    focusLimited: Boolean,
    sportsTab: SportsTab = SportsTab.LIVE,
    onSportsTabChange: (SportsTab) -> Unit = {},
    onFocusConsumed: () -> Unit,
    onSettings: () -> Unit,
    onDownloads: () -> Unit = {},
    onPoints: () -> Unit = {},
    onOpenPoints: () -> Unit = onPoints,
    onPlayer: (PlayerTarget) -> Unit,
    onOpenMovieDetails: (Movie) -> Unit = { onPlayer(MovieTarget(it)) },
    onOpenSportsTab: (SportsTab) -> Unit = {},
) {
    val state by repository.state.collectAsState()
    val mediaState  by moviesRepo.state.collectAsState()
    val channelState by channelsRepo.state.collectAsState()

    // Derive live lists; empty until fetched from server
    val movies   = (mediaState  as? MediaFeedState.Ready)?.movies   ?: emptyList()
    val series   = (mediaState  as? MediaFeedState.Ready)?.series   ?: emptyList()
    val channels = (channelState as? ChannelFeedState.Ready)?.channels ?: emptyList()
    val events   = (state as? FeedState.Ready)?.feed?.events ?: emptyList()

    val context = LocalContext.current
    val pointsWallet by PointsWallet.state.collectAsState()
    LaunchedEffect(Unit) { PointsWallet.init(context) }
    var dialogTarget by remember { mutableStateOf<PlayerTarget?>(null) }
    var pendingDownload by remember { mutableStateOf<Movie?>(null) }
    var mobileConfirmDownload by remember { mutableStateOf<Movie?>(null) }
    var insufficientDownloadPoints by remember { mutableStateOf<String?>(null) }
    var movieSpendConfirmation by remember { mutableStateOf<Movie?>(null) }
    var spendReceipt by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var showDownloadRationale by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun enqueueDownload(movie: Movie) {
        when (val result = DownloadManager.downloadMovie(context, movie)) {
            is EnqueueResult.Started -> {
                Toast.makeText(context, "Download started", Toast.LENGTH_SHORT).show()
                if (result.chargedPoints > 0 && result.balanceAfter != null) {
                    spendReceipt = result.chargedPoints to result.balanceAfter
                }
            }
            is EnqueueResult.AlreadyExists -> Toast.makeText(context, "Already in Downloads", Toast.LENGTH_SHORT).show()
            is EnqueueResult.Rejected -> {
                if (result.reason.contains("Not enough points")) insufficientDownloadPoints = result.reason
                else Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
            }
        }
    }

    val downloadPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val movie = pendingDownload
        pendingDownload = null
        val storageDenied = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            grants[Manifest.permission.WRITE_EXTERNAL_STORAGE] == false
        if (storageDenied) {
            Toast.makeText(context, "Storage permission is needed to save downloads", Toast.LENGTH_LONG).show()
        } else if (movie != null) {
            enqueueDownload(movie)
        }
    }

    fun requestDownloadPermissions(movie: Movie) {
        val missing = buildList {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isEmpty()) {
            enqueueDownload(movie)
        } else {
            pendingDownload = movie
            showDownloadRationale = true
        }
    }

    fun continueMovieDownload(movie: Movie) {
        if (DownloadConditions.isMetered(context)) mobileConfirmDownload = movie
        else requestDownloadPermissions(movie)
    }

    fun requestDownload(movie: Movie) {
        if (DownloadConditions.hasLowStorage(context)) {
            Toast.makeText(context, DownloadConditions.LOW_STORAGE_MESSAGE, Toast.LENGTH_LONG).show()
            return
        }
        val cooldownKey = PointsRules.movieCooldownKey(movie.id)
        if (PointsWallet.isCooldownActive(context, cooldownKey)) continueMovieDownload(movie)
        else movieSpendConfirmation = movie
    }

    // FEED: Reload when the app returns to the foreground. If a previous Ready
    // state exists and the new fetch fails, the repository keeps old data (silent
    // mode) and we show a toast per the spec.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val hadData = state is FeedState.Ready
                scope.launch {
                    repository.load(silent = hadData)
                    // FEED: After a silent load, if we still have Ready data the
                    // repository kept old content because the refresh failed — toast.
                    if (hadData && state !is FeedState.Ready) {
                        Toast.makeText(context, "Couldn't refresh. Showing last data.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var errorSinceMs by remember { mutableLongStateOf(0L) }
    var showError by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state is FeedState.Error) {
            if (errorSinceMs == 0L) errorSinceMs = System.currentTimeMillis()
            val elapsed = System.currentTimeMillis() - errorSinceMs
            if (elapsed < 3000L) {
                delay(3000L - elapsed)
            }
            if (state is FeedState.Error) showError = true
        } else {
            errorSinceMs = 0L
            showError = false
        }
    }

    BackHandler(enabled = section != MainSection.HOME) {
        onSectionChange(MainSection.HOME)
    }

    val playChannel: (Channel) -> Unit = { onPlayer(ChannelTarget(it)) }
    val playSeriesOrMovie: (Any) -> Unit = { item ->
        if (item is Movie) onPlayer(MovieTarget(item))
        if (item is Series && item.seasons.isNotEmpty() && item.seasons.first().episodes.isNotEmpty()) {
            val season = item.seasons.first()
            val ep = season.episodes.first()
            onPlayer(EpisodeTarget(item, season, ep))
        }
    }

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize().appBackground()) {
            HomeHeader(onSettings, onDownloads, onPoints)
            MainSectionTabs(selected = section, onSelect = onSectionChange)

            Box(Modifier.weight(1f)) {
                // Compose only the active tab. Keeping hidden tabs composed
                // (the earlier alpha(0f) approach) left their nested lazy lists
                // and long-lived LaunchedEffect/produceState loops running in a
                // zero-size viewport, which froze the tab when you returned.
                // We now dispose on switch, but saveableStateHolder preserves
                // each tab's rememberSaveable state (scroll offset, filters)
                // so a return is instant without stale live state.
                val keepAlive = rememberSaveableStateHolder()
                keepAlive.SaveableStateProvider(section.name) {
                    SectionContent(
                        entry = section,
                        movies = movies,
                        series = series,
                        channels = channels,
                        events = events,
                        state = state,
                        mediaState = mediaState,
                        channelState = channelState,
                        sportsTab = sportsTab,
                        showError = showError,
                        focusLimited = focusLimited,
                        onFocusConsumed = onFocusConsumed,
                        onSectionChange = onSectionChange,
                        onSportsTabChange = onSportsTabChange,
                        onRetry = { scope.launch { repository.load() } },
                        onDownload = ::requestDownload,
                        onWatchChannel = playChannel,
                        onPlayer = onPlayer,
                         onDialogTarget = { dialogTarget = it },
                         onOpenMovieDetails = onOpenMovieDetails,
                         onOpenSportsTab = onOpenSportsTab,
                         onOpenPoints = onOpenPoints,
                     )
                }
            }
        }
    }

    dialogTarget?.let { target ->
        ServerChooserSheet(
            target = target,
            onDismiss = { dialogTarget = null },
            onPick = { server -> dialogTarget = null; onPlayer(target.withServer(server)) },
        )
    }

    insufficientDownloadPoints?.let { reason ->
        AlertDialog(
            onDismissRequest = { insufficientDownloadPoints = null },
            containerColor = LsColor.Card,
            title = { Text("Not enough points", color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold) },
            text = { Text("$reason Earn points or open the points wallet to continue.", color = LsColor.TextDim, fontFamily = BodyFont) },
            confirmButton = { AppButton("Open points", { insufficientDownloadPoints = null; onOpenPoints() }) },
            dismissButton = { AppButton("Cancel", { insufficientDownloadPoints = null }, variant = AppButtonVariant.Secondary) },
        )
    }

    movieSpendConfirmation?.let { movie ->
        AlertDialog(
            onDismissRequest = { movieSpendConfirmation = null },
            containerColor = LsColor.Card,
            title = { Text("Confirm point spend", color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold) },
            text = { Text("Downloading ${movie.title} costs ${PointsRules.MOVIE_DOWNLOAD} points. Your balance is ${pointsWallet.balance}. This item won't cost points again for 24 hours. Continue?", color = LsColor.TextDim, fontFamily = BodyFont) },
            confirmButton = { AppButton("Spend ${PointsRules.MOVIE_DOWNLOAD} points", { movieSpendConfirmation = null; continueMovieDownload(movie) }) },
            dismissButton = { AppButton("Cancel", { movieSpendConfirmation = null }, variant = AppButtonVariant.Secondary) },
        )
    }

    spendReceipt?.let { (spent, balance) ->
        AlertDialog(
            onDismissRequest = { spendReceipt = null },
            containerColor = LsColor.Card,
            title = { Text("Points deducted", color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold) },
            text = { Text("$spent points deducted. Remaining balance: $balance points.", color = LsColor.TextDim, fontFamily = BodyFont) },
            confirmButton = { AppButton("Close", { spendReceipt = null }) },
        )
    }

    mobileConfirmDownload?.let { movie ->
        AlertDialog(
            onDismissRequest = { mobileConfirmDownload = null },
            containerColor = LsColor.Card,
            title = { Text("Download over mobile data?", color = LsColor.Text, fontFamily = BodyFont, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
            text = { Text(DownloadConditions.MOBILE_DATA_MESSAGE, color = LinkColors.MutedText) },
            confirmButton = {
                AppButton("Download", {
                    mobileConfirmDownload = null
                    requestDownloadPermissions(movie)
                })
            },
            dismissButton = {
                AppButton("Cancel", { mobileConfirmDownload = null }, variant = AppButtonVariant.Secondary)
            },
        )
    }

    if (showDownloadRationale) {
        AlertDialog(
            onDismissRequest = { showDownloadRationale = false; pendingDownload = null },
            containerColor = LsColor.Card,
            title = { Text("Allow download permissions", color = LsColor.Text, fontFamily = BodyFont, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
            text = {
                Text(
                    "Notifications show download progress. On Android 9 and older, storage access saves the file to your Downloads folder.",
                    color = LinkColors.MutedText,
                )
            },
            confirmButton = {
                AppButton("Continue", {
                    showDownloadRationale = false
                    val missing = buildList {
                        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                        ) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    if (missing.isEmpty()) {
                        pendingDownload?.let { enqueueDownload(it) }
                        pendingDownload = null
                    } else {
                        downloadPermissionLauncher.launch(missing.toTypedArray())
                    }
                })
            },
            dismissButton = {
                AppButton(
                    "Not now",
                    { showDownloadRationale = false; pendingDownload = null },
                    variant = AppButtonVariant.Text,
                )
            },
        )
    }
}

@Composable
private fun SectionContent(
    entry: MainSection,
    movies: List<Movie>,
    series: List<Series>,
    channels: List<Channel>,
    events: List<Event>,
    state: FeedState,
    mediaState: MediaFeedState,
    channelState: ChannelFeedState,
    sportsTab: SportsTab,
    showError: Boolean,
    focusLimited: Boolean,
    onFocusConsumed: () -> Unit,
    onSectionChange: (MainSection) -> Unit,
    onSportsTabChange: (SportsTab) -> Unit,
    onRetry: () -> Unit,
    onDownload: (Movie) -> Unit,
    onWatchChannel: (Channel) -> Unit,
    onPlayer: (PlayerTarget) -> Unit,
    onDialogTarget: (PlayerTarget) -> Unit,
    onOpenMovieDetails: (Movie) -> Unit,
    onOpenSportsTab: (SportsTab) -> Unit,
    onOpenPoints: () -> Unit,
) {
    val context = LocalContext.current
    when (entry) {
        MainSection.HOME -> HomeSummary(
            movies = movies,
            channels = channels,
            events = events,
            onOpenLimited = { onSectionChange(MainSection.MOVIES) },
            onDownload = onDownload,
            onOpenMovies = { onSectionChange(MainSection.MOVIES) },
            onWatchChannel = onWatchChannel,
            onPlayer = onPlayer,
            selectTarget = { target -> selectTarget(target, onPlayer, onDialogTarget, context) },
            onOpenMovieDetails = onOpenMovieDetails,
            onOpenSportsTab = onOpenSportsTab,
        )

        MainSection.SPORTS -> SportsContent(
            state = state,
            minDelayPassed = true,
            showError = showError,
            selectedTab = sportsTab,
            onSelectTab = onSportsTabChange,
            onRetry = onRetry,
            onEvent = { selectTarget(EventTarget(it), onPlayer, onDialogTarget, context) },
            onHighlight = { selectTarget(HighlightTarget(it), onPlayer, onDialogTarget, context) },
            onOpenPoints = onOpenPoints,
        )

        MainSection.MOVIES -> {
            if (mediaState is MediaFeedState.Loading && movies.isEmpty()) {
                LoadingList()
            } else {
                MoviesScreen(
                    movies = movies,
                    series = series,
                    onWatch = { item ->
                        if (item is Movie) onPlayer(MovieTarget(item))
                        if (item is Series && item.seasons.isNotEmpty() && item.seasons.first().episodes.isNotEmpty()) {
                            val season = item.seasons.first()
                            onPlayer(EpisodeTarget(item, season, season.episodes.first()))
                        }
                    },
                    onDownload = onDownload,
                    focusLimited = focusLimited,
                    onFocusConsumed = onFocusConsumed,
                )
            }
        }

        MainSection.CHANNELS -> {
            if (channelState is ChannelFeedState.Loading && channels.isEmpty()) {
                LoadingList()
            } else {
                ChannelsScreen(channels = channels, onWatch = onWatchChannel)
            }
        }
    }
}

@Composable
private fun MainSectionTabs(selected: MainSection, onSelect: (MainSection) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(AppControlSpec.ChipGap),
    ) {
        MainSection.entries.forEach { item ->
            AppTab(
                label = item.label,
                selected = selected == item,
                onClick = { onSelect(item) },
                contentDescription = item.label,
            )
        }
    }
}

@Composable
private fun HomeSummary(
    movies: List<Movie>,
    channels: List<Channel>,
    events: List<Event>,
    onOpenLimited: () -> Unit,
    onDownload: (Movie) -> Unit,
    onOpenMovies: () -> Unit,
    onWatchChannel: (Channel) -> Unit,
    onPlayer: (PlayerTarget) -> Unit,
    selectTarget: (PlayerTarget) -> Unit,
    onOpenMovieDetails: (Movie) -> Unit,
    onOpenSportsTab: (SportsTab) -> Unit,
) {
    // Ended time-limited movies are dead content: they must not reach any rail
    // or the carousel. A downloaded copy is a local file, so it stays reachable
    // from the Downloads screen instead.
    val visibleMovies = remember(movies) { movies.visibleCatalogue() }

    val homeMovies = remember(visibleMovies) { visibleMovies.filter { it.translated }.ifEmpty { visibleMovies } }
    val newlyAdded = remember(homeMovies) { homeMovies.takeLast(10).reversed() }
    val trending = remember(homeMovies) { homeMovies.take(10) }
    val carouselMovies = remember(visibleMovies) {
        visibleMovies.map { movie ->
            CarouselMovie(
                id = movie.id,
                title = movie.title,
                genre = movie.genre,
                year = movie.year,
                vj = movie.vj,
                thumbUrl = movie.thumbUrl,
                videoUrl = movie.videoUrl,
                timeLimited = movie.timeLimited,
                allowDownload = movie.allowDownload,
                servers = movie.servers,
            )
        }
    }
    // Rebuilt when the feeds change, or once a minute so a window that opens or
    // closes while Home is idle drops out of the list. The pager keeps its slide
    // by key, so a rebuild never jumps back to the first slide.
    val carouselTick by produceState(0L, movies, events) {
        while (true) {
            delay(60_000L)
            value += 1L
        }
    }
    val carouselSlides = remember(carouselMovies, events, carouselTick) {
        val now = ServerClock.now()
        val slides = HomeCarousel.build(
            movies = carouselMovies,
            events = events,
            nowMs = now,
        )
        HomeCarouselSlides.resolve(slides = slides, movies = carouselMovies)
    }
    val newestLimited = remember(visibleMovies) { TimeLimitedBannerSelector.newest(visibleMovies, ServerClock.now()) }
    val homeSportsEvents = remember(events) {
        events.sortedByDescending { it.startMs ?: Long.MIN_VALUE }
    }

    // LazyListState is saveable, so rememberSaveableStateHolder would otherwise
    // restore the previous run's scroll offset — which hides the channel
    // marquee above the viewport. Snap to the top once the marquee actually
    // exists. Waiting for `channels` matters: on a cold launch it is empty, so
    // an earlier reset would land on the carousel before the marquee is added.
    val homeScroll = rememberLazyListState()
    LaunchedEffect(channels.isNotEmpty()) {
        if (channels.isNotEmpty()) {
            val needsReset = !HomeLaunchScrollReset.consumed ||
                homeScroll.firstVisibleItemIndex > 0 ||
                homeScroll.firstVisibleItemScrollOffset > 0
            if (needsReset) {
                HomeLaunchScrollReset.consumed = true
                homeScroll.scrollToItem(0)
            }
        }
    }

    LazyColumn(
        state = homeScroll,
        contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (channels.isNotEmpty()) {
            item(key = "home-channel-marquee") {
                HomeChannelMarquee(
                    channels = channels,
                    onPlay = onWatchChannel,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }

        if (carouselSlides.isNotEmpty()) {
            item(key = "home-carousel") {
                HomeCarousel(
                    slides = carouselSlides,
                    visible = true,
                    onOpenSportsTab = onOpenSportsTab,
                    onPlayEvent = { selectTarget(EventTarget(it)) },
                    onOpenLimited = onOpenLimited,
                    onWatchMovie = { selectTarget(MovieTarget(it)) },
                    onDownloadMovie = onDownload,
                    onOpenMovieDetails = onOpenMovieDetails,
                )
            }
        }

        if (homeSportsEvents.isNotEmpty()) {
            item(key = "home-event-spotlight") {
                HomeEventSpotlightCard(
                    events = homeSportsEvents,
                    onClick = { event -> selectTarget(EventTarget(event)) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }

        if (newlyAdded.isNotEmpty()) {
            item(key = "home-newly") {
                HomeRailHeader(title = "Newly Added", onViewAll = onOpenMovies)
                HomeMovieRail(
                    movies = newlyAdded,
                    onWatch = { item -> onPlayer(MovieTarget(item)) },
                )
            }
        }

        if (newestLimited.isNotEmpty()) {
            item(key = "home-limited-rail") {
                HomeRailHeader(title = "Limited Time", onViewAll = onOpenLimited)
                HomeMovieRail(
                    movies = newestLimited,
                    onWatch = { item -> onPlayer(MovieTarget(item)) },
                )
            }
        }



        if (trending.isNotEmpty()) {
            item(key = "home-trending") {
                HomeRailHeader(title = "Trending", onViewAll = onOpenMovies)
                HomeMovieRail(
                    movies = trending,
                    onWatch = { item -> onPlayer(MovieTarget(item)) },
                )
            }
        }

    }
}

@Composable
private fun HomeRailHeader(title: String, onViewAll: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            title,
            color = LsColor.Text,
            fontFamily = DisplayFont,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
        )
        Box(
            Modifier.heightIn(min = 48.dp).clickable(onClick = onViewAll).padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "View all",
                color = LsColor.Accent,
                fontFamily = MonoFont,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun HomeMovieRail(movies: List<Movie>, onWatch: (Movie) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(movies, key = { it.id }) { movie ->
            MediaCard(item = movie, onClick = { onWatch(movie) })
        }
    }
}

@Composable
private fun SportsContent(
    state: FeedState,
    minDelayPassed: Boolean,
    showError: Boolean,
    selectedTab: SportsTab,
    onSelectTab: (SportsTab) -> Unit,
    onRetry: () -> Unit,
    onEvent: (Event) -> Unit,
    onHighlight: (Highlight) -> Unit,
    onOpenPoints: () -> Unit,
) {
    val events = (state as? FeedState.Ready)?.feed?.events.orEmpty()
    // Highlights are ordered by playedAt (newest first); undated ones keep the
    // server order and sit at the end.
    val highlights = remember(state) {
        HighlightFooterFormatter.newestFirst(
            (state as? FeedState.Ready)?.feed?.highlights.orEmpty(),
        )
    }
    // Counts only need minute-level accuracy; a 10 s tick would rebuild the tab
    // row (and every card below it) for no visible change.
    val countsNowMs by produceState(ServerClock.now(), events, highlights) {
        while (true) {
            delay(60_000L)
            value = ServerClock.now()
        }
    }
    val counts = remember(events, highlights, countsNowMs) {
        mapOf(
            SportsTab.LIVE to events.count { MatchClock.status(it, countsNowMs) == "live" },
            SportsTab.UPCOMING to events.count { MatchClock.status(it, countsNowMs) == "upcoming" },
            SportsTab.FINISHED to events.count { MatchClock.status(it, countsNowMs) == "finished" },
            SportsTab.HIGHLIGHTS to highlights.size,
        )
    }

    // Highlight downloads: the card carries the action, so the state lives here.
    val context = LocalContext.current
    val pointsWallet by PointsWallet.state.collectAsState()
    LaunchedEffect(Unit) { PointsWallet.init(context) }
    val downloads by DownloadManager.items.collectAsState()
    var pickerHighlight by remember { mutableStateOf<Highlight?>(null) }
    var confirmHighlightDownload by remember { mutableStateOf<HighlightDownloadRequest?>(null) }
    var highlightPointsMessage by remember { mutableStateOf<String?>(null) }
    var highlightSpendConfirmation by remember { mutableStateOf<HighlightDownloadRequest?>(null) }
    var highlightSpendReceipt by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    fun proceedHighlightDownload(highlight: Highlight, server: StreamServer?) {
        val cooldownKey = PointsRules.highlightCooldownKey(highlight.id)
        if (PointsWallet.isCooldownActive(context, cooldownKey)) {
            if (DownloadConditions.isMetered(context)) {
                confirmHighlightDownload = HighlightDownloadRequest(highlight, server)
            } else {
                enqueueHighlightDownload(
                    context, highlight, server,
                    onInsufficientPoints = { highlightPointsMessage = it },
                ) { charged, balance -> highlightSpendReceipt = charged to balance }
            }
        } else {
            highlightSpendConfirmation = HighlightDownloadRequest(highlight, server)
        }
    }

    fun startHighlightDownload(highlight: Highlight) {
        if (DownloadConditions.hasLowStorage(context)) {
            Toast.makeText(context, DownloadConditions.LOW_STORAGE_MESSAGE, Toast.LENGTH_LONG).show()
            return
        }
        val servers = DownloadSupport.downloadableHighlightServers(highlight)
        when {
            servers.isEmpty() ->
                Toast.makeText(context, "Download not available for this highlight", Toast.LENGTH_SHORT).show()
            // Several mirrors: let the user pick before anything starts.
            servers.size > 1 -> pickerHighlight = highlight
            else -> proceedHighlightDownload(highlight, servers.first())
        }
    }

    Column(Modifier.fillMaxSize()) {
        SportsSubTabs(selected = selectedTab, counts = counts, onSelect = onSelectTab)
        Box(Modifier.weight(1f)) {
            when (state) {
                FeedState.Loading -> LoadingList()
                FeedState.Error -> if (minDelayPassed && showError) ErrorState(onRetry) else LoadingList()
                is FeedState.Ready -> {
                    if (!minDelayPassed) {
                        LoadingList()
                    } else {
                        val list: List<Any> = when (selectedTab) {
                            SportsTab.HIGHLIGHTS -> highlights.map { it as Any }
                            else -> events.filter {
                                MatchClock.status(it, ServerClock.now()) == selectedTab.name.lowercase()
                            }.map { it as Any }
                        }
                        if (list.isEmpty()) {
                            EmptyState(if (selectedTab == SportsTab.HIGHLIGHTS) "No highlights yet." else "No events here yet.")
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(
                                    list,
                                    key = { item ->
                                        if (item is Event) "event-${item.id}" else "highlight-${(item as Highlight).id}"
                                    },
                                ) { item ->
                                    when (item) {
                                        is Event -> EventCard(item) { onEvent(item) }
                                        is Highlight -> HighlightCard(
                                            highlight = item,
                                            onClick = { onHighlight(item) },
                                            download = downloads.firstOrNull {
                                                it.movieId == DownloadManager.highlightKey(item.id)
                                            },
                                            onDownload = if (DownloadSupport.canDownloadHighlight(item)) {
                                                { startHighlightDownload(item) }
                                            } else {
                                                null
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pickerHighlight?.let { highlight ->
        HighlightServerPickerDialog(
            servers = DownloadSupport.downloadableHighlightServers(highlight),
            onDismiss = { pickerHighlight = null },
            onPick = { server ->
                pickerHighlight = null
                proceedHighlightDownload(highlight, server)
            },
        )
    }

    highlightPointsMessage?.let { reason ->
        AlertDialog(
            onDismissRequest = { highlightPointsMessage = null },
            containerColor = LsColor.Card,
            title = { Text("Not enough points", color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold) },
            text = { Text("$reason Earn points or open the points wallet to continue.", color = LsColor.TextDim, fontFamily = BodyFont) },
            confirmButton = { AppButton("Open points", { highlightPointsMessage = null; onOpenPoints() }) },
            dismissButton = { AppButton("Cancel", { highlightPointsMessage = null }, variant = AppButtonVariant.Secondary) },
        )
    }

    highlightSpendConfirmation?.let { request ->
        AlertDialog(
            onDismissRequest = { highlightSpendConfirmation = null },
            containerColor = LsColor.Card,
            title = { Text("Confirm point spend", color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold) },
            text = { Text("Downloading ${request.highlight.title} costs ${PointsRules.HIGHLIGHT_ACTION} points. Your balance is ${pointsWallet.balance}. This item won't cost points again for 24 hours. Continue?", color = LsColor.TextDim, fontFamily = BodyFont) },
            confirmButton = {
                AppButton("Spend ${PointsRules.HIGHLIGHT_ACTION} points", {
                    highlightSpendConfirmation = null
                    if (DownloadConditions.isMetered(context)) confirmHighlightDownload = request
                    else enqueueHighlightDownload(context, request.highlight, request.server, onInsufficientPoints = { highlightPointsMessage = it }) { charged, balance -> highlightSpendReceipt = charged to balance }
                })
            },
            dismissButton = { AppButton("Cancel", { highlightSpendConfirmation = null }, variant = AppButtonVariant.Secondary) },
        )
    }

    highlightSpendReceipt?.let { (spent, balance) ->
        AlertDialog(
            onDismissRequest = { highlightSpendReceipt = null },
            containerColor = LsColor.Card,
            title = { Text("Points deducted", color = LsColor.Text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold) },
            text = { Text("$spent points deducted. Remaining balance: $balance points.", color = LsColor.TextDim, fontFamily = BodyFont) },
            confirmButton = { AppButton("Close", { highlightSpendReceipt = null }) },
        )
    }

    confirmHighlightDownload?.let { request ->
        AlertDialog(
            onDismissRequest = { confirmHighlightDownload = null },
            containerColor = LsColor.Card,
            title = { Text("Download over mobile data?", color = LsColor.Text, fontFamily = BodyFont, fontWeight = FontWeight.Bold, fontSize = 18.sp) },
            text = { Text(DownloadConditions.MOBILE_DATA_MESSAGE, color = LinkColors.MutedText) },
            confirmButton = {
                AppButton("Download", {
                    confirmHighlightDownload = null
                    enqueueHighlightDownload(context, request.highlight, request.server, onInsufficientPoints = { highlightPointsMessage = it }) { charged, balance -> highlightSpendReceipt = charged to balance }
                })
            },
            dismissButton = {
                AppButton("Cancel", { confirmHighlightDownload = null }, variant = AppButtonVariant.Secondary)
            },
        )
    }
}

/** A highlight download waiting on the metered-connection confirmation. */
private data class HighlightDownloadRequest(val highlight: Highlight, val server: StreamServer?)

/** Saves a highlight from a card action, reporting the outcome to the user. */
private fun enqueueHighlightDownload(
    context: Context,
    highlight: Highlight,
    server: StreamServer? = null,
    onInsufficientPoints: (String) -> Unit = {},
    onCharged: (Int, Int) -> Unit = { _, _ -> },
) {
    when (val result = DownloadManager.downloadHighlight(context, highlight, server)) {
        is EnqueueResult.Started -> {
            Toast.makeText(context, "Download started", Toast.LENGTH_SHORT).show()
            if (result.chargedPoints > 0 && result.balanceAfter != null) {
                onCharged(result.chargedPoints, result.balanceAfter)
            }
        }
        is EnqueueResult.AlreadyExists -> Toast.makeText(context, "Already in Downloads", Toast.LENGTH_SHORT).show()
        is EnqueueResult.Rejected -> {
            if (result.reason.contains("Not enough points")) onInsufficientPoints(result.reason)
            else Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun SportsSubTabs(
    selected: SportsTab,
    counts: Map<SportsTab, Int>,
    onSelect: (SportsTab) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(AppControlSpec.ChipGap),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        items(SportsTab.entries, key = { it.name }) { tab ->
            val label = "${tab.label} ${counts[tab] ?: 0}"
            AppTab(
                label = label,
                selected = selected == tab,
                onClick = { onSelect(tab) },
                contentDescription = label,
            )
        }
    }
}

private fun selectTarget(
    target: PlayerTarget,
    onPlayer: (PlayerTarget) -> Unit,
    onDialog: (PlayerTarget) -> Unit,
    context: android.content.Context,
) {
    when {
        target.servers.isEmpty() -> Toast.makeText(context, if (target is EventTarget && MatchClock.status(target.event) == "upcoming") "This event hasn't started yet" else "No streams available yet", Toast.LENGTH_SHORT).show()
        target.servers.size == 1 -> onPlayer(target.withServer(target.servers.first()))
        else -> onDialog(target)
    }
}

@Composable
private fun HomeHeader(onSettings: () -> Unit, onDownloads: () -> Unit, onPoints: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.weight(1.12f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            AppLogoMark(size = 38.dp)
            Column(Modifier.weight(1f)) {
                Text("LINK STREAMZ", color = LsColor.Text, fontFamily = DisplayFont, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .15.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, modifier = Modifier.fillMaxWidth())
                Text("Your Home For Streams", color = LsColor.TextDim, fontFamily = MonoFont, fontSize = 7.sp, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), letterSpacing = 0.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIconButton(Icons.Default.Settings, "Settings", onSettings)
            AppIconButton(Icons.Default.Download, "Downloads", onDownloads)
            AppIconButton(Icons.Default.Toll, "Points", onPoints, tint = LsColor.Accent)
        }
    }
}

@Composable
private fun LoadingList() {
    val shimmer = rememberInfiniteTransition(label = "shimmer")
    val shimmerX by shimmer.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(5) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                (shimmerX - 0.3f).coerceIn(0f, 1f) to LinkColors.CardBg,
                                shimmerX.coerceIn(0f, 1f) to Color(0xFF2A2015),
                                (shimmerX + 0.3f).coerceIn(0f, 1f) to LinkColors.CardBg,
                            )
                        ),
                        RoundedCornerShape(18.dp)
                    )
            )
        }
    }
}

@Composable
private fun ErrorState(onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Can't reach the server", color = LinkColors.PrimaryText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Check your connection and try again.", color = LinkColors.MutedText, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            AppButton("Retry", onRetry, modifier = Modifier.padding(top = 18.dp))
        }
    }
}

@Composable
private fun EmptyState(message: String) {
    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        Text(message, color = LinkColors.MutedText, fontSize = 13.sp)
    }
}
