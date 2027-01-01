package com.mybaze.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Image
import coil.compose.AsyncImage

class MainActivity : ComponentActivity() {
    private var firstLoadFinished = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { !firstLoadFinished }
        super.onCreate(savedInstanceState)
        setContent { MyBazeApp { firstLoadFinished = true } }
    }
}

private suspend fun rankAutoPlayCandidates(streams: List<AddonStream>): List<AddonStream> {
    if (streams.isEmpty()) return emptyList()
    val measuredMbps = NetworkSpeedProbe.measureNetworkSpeedMbps()
    return NetworkSpeedProbe.rankStreamsForNetwork(streams, measuredMbps).take(6)
}

private enum class CatalogTab { All, Movies, Series }
private data class AppPage(
    val route: String,
    val movie: Movie? = null,
    val tab: CatalogTab = CatalogTab.All,
    val featuredMovie: Movie? = null,
    val streamCandidates: List<AddonStream> = emptyList(),
    val episode: EpisodeSelection? = null,
    val backdropUrl: String? = null,
    val showMovieSources: Movie? = null,
)
private data class EpisodeSelection(val series: Movie, val episode: TvEpisode)

@Composable
private fun MyBazeApp(onInitialLoadFinished: () -> Unit) {
    var showStartupSplash by remember { mutableStateOf(true) }
    var movieSections by remember { mutableStateOf(emptyList<CatalogSection>()) }
    var seriesSections by remember { mutableStateOf(emptyList<CatalogSection>()) }
    var addonCatalogs by remember { mutableStateOf(emptyList<AddonCatalogContent>()) }
    var installedAddonUrls by remember { mutableStateOf(emptyList<String>()) }
    var activeTab by remember { mutableStateOf(CatalogTab.All) }
    var selected by remember { mutableStateOf<Movie?>(null) }
    var detailMovie by remember { mutableStateOf<Movie?>(null) }
    var selectedEpisode by remember { mutableStateOf<EpisodeSelection?>(null) }
    var activeStreamCandidates by remember { mutableStateOf(emptyList<AddonStream>()) }
    var activeBackdropUrl by remember { mutableStateOf<String?>(null) }
    var showMovieSources by remember { mutableStateOf<Movie?>(null) }
    var showAddons by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var reloadVersion by remember { mutableIntStateOf(0) }
    var addonReloadVersion by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(emptyList<Movie>()) }
    var searching by remember { mutableStateOf(false) }
    val token = BuildConfig.TMDB_READ_ACCESS_TOKEN
    val appContext = LocalContext.current
    val addonPrefs = remember(appContext) { appContext.getSharedPreferences("my_baze_addons", android.content.Context.MODE_PRIVATE) }
    val appScope = rememberCoroutineScope()
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {}
    )
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    suspend fun loadCatalog() {
        if (token.isBlank()) {
            status = "Add your TMDB API Read Access Token to local.properties, then sync and build again."
            return
        }
        loading = true
        status = null
        try {
            val catalogs = TmdbCatalogRepository(token).allCatalogSections()
            movieSections = catalogs.first
            seriesSections = catalogs.second
            val sections = sectionsForTab(activeTab, movieSections, seriesSections, addonCatalogs)
            selected = sections.firstOrNull()?.movies?.firstOrNull()
            if (movieSections.none { it.movies.isNotEmpty() } && seriesSections.none { it.movies.isNotEmpty() }) {
                status = "TMDB returned no titles. Try again shortly."
            }
        } catch (error: Exception) {
            status = error.message ?: "Could not load the catalog. Check your connection and try again."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(token, reloadVersion, addonReloadVersion) {
        val isStartup = reloadVersion == 0
        if (isStartup) onInitialLoadFinished()
        val startedAt = SystemClock.elapsedRealtime()
        loadCatalog()
        val defaultAddonUrls = setOf("https://v3-cinemeta.strem.fun/manifest.json")
        val savedUrls = addonPrefs.getStringSet("urls", null)
        val manifestUrls = if (savedUrls == null) {
            addonPrefs.edit().putStringSet("urls", defaultAddonUrls).apply()
            defaultAddonUrls
        } else {
            savedUrls
        }
        installedAddonUrls = manifestUrls.toList().sorted()
        addonCatalogs = StremioAddonRepository().loadCatalogs(manifestUrls)
        if (addonCatalogs.isNotEmpty()) {
            val sections = sectionsForTab(activeTab, movieSections, seriesSections, addonCatalogs)
            if (selected == null) selected = sections.firstOrNull()?.movies?.firstOrNull()
        }
        if (isStartup) {
            val timeLeft = (1_500L - (SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(0L)
            if (timeLeft > 0) kotlinx.coroutines.delay(timeLeft)
            showStartupSplash = false
        }
    }
    LaunchedEffect(searchQuery, token) {
        val query = searchQuery.trim()
        if (query.length < 2 || token.isBlank()) {
            searchResults = emptyList()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(350)
        searching = true
        try { searchResults = TmdbCatalogRepository(token).search(query) }
        finally { searching = false }
    }
    BackHandler(enabled = showAddons) { showAddons = false; addonReloadVersion++ }
    BackHandler(enabled = showDownloads) { showDownloads = false }
    BackHandler(enabled = showMovieSources != null) { showMovieSources = null }
    BackHandler(enabled = detailMovie != null) { detailMovie = null }
    BackHandler(enabled = activeStreamCandidates.isNotEmpty()) { activeStreamCandidates = emptyList(); activeBackdropUrl = null }
    BackHandler(enabled = selectedEpisode != null && activeStreamCandidates.isEmpty()) { selectedEpisode = null }

    MaterialTheme {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF101316)) {
            Box(Modifier.fillMaxSize()) {
                val compact = LocalConfiguration.current.screenWidthDp.dp < 600.dp
                val currentDetail = detailMovie
                val targetPage = when {
                    activeStreamCandidates.isNotEmpty() -> AppPage("playback", streamCandidates = activeStreamCandidates, backdropUrl = activeBackdropUrl)
                    selectedEpisode != null -> AppPage("episode-sources", episode = selectedEpisode)
                    showMovieSources != null -> AppPage("movie-sources", showMovieSources = showMovieSources)
                    showAbout -> AppPage("about")
                    showAddons -> AppPage("addons")
                    showDownloads -> AppPage("downloads")
                    currentDetail != null -> AppPage("detail", currentDetail)
                    else -> AppPage("browse", tab = activeTab, featuredMovie = selected)
                }
                AnimatedContent(
                    targetState = targetPage,
                    transitionSpec = {
                        if (initialState.route == "browse" && targetState.route == "browse") {
                            val direction = if (targetState.tab.ordinal > initialState.tab.ordinal) 1 else -1
                            (fadeIn(tween(380, easing = FastOutSlowInEasing)) +
                                slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { direction * it / 8 }) togetherWith
                                (fadeOut(tween(280, easing = FastOutSlowInEasing)) +
                                    slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -direction * it / 8 })
                        } else {
                            (fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                                slideInVertically(tween(420, easing = FastOutSlowInEasing)) { it / 24 }) togetherWith
                                (fadeOut(tween(300, easing = FastOutSlowInEasing)) +
                                    slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { -it / 24 })
                        }
                    },
                    label = "page-transition",
                ) { page ->
                    when {
                        page.route == "playback" && page.streamCandidates.isNotEmpty() -> PlaybackScreen(page.streamCandidates, page.backdropUrl) { activeStreamCandidates = emptyList(); activeBackdropUrl = null }
                        page.route == "episode-sources" && page.episode != null -> EpisodeSourcesScreen(
                            selection = page.episode,
                            compact = compact,
                            token = token,
                            addonManifestUrls = installedAddonUrls,
                            onBack = { selectedEpisode = null },
                            onPlayStream = { activeStreamCandidates = listOf(it); activeBackdropUrl = page.episode.series.backdropUrl },
                            onAutoPlayStreams = { streams ->
                                appScope.launch {
                                    activeStreamCandidates = rankAutoPlayCandidates(streams)
                                    activeBackdropUrl = page.episode.series.backdropUrl
                                }
                            },
                        )
                        page.route == "movie-sources" && page.showMovieSources != null -> MovieSourcesScreen(
                            movie = page.showMovieSources,
                            compact = compact,
                            addonManifestUrls = installedAddonUrls,
                            token = token,
                            onBack = { showMovieSources = null },
                            onPlayStream = { activeStreamCandidates = listOf(it); activeBackdropUrl = page.showMovieSources.backdropUrl },
                            onAutoPlayStreams = { streams ->
                                appScope.launch {
                                    activeStreamCandidates = rankAutoPlayCandidates(streams)
                                    activeBackdropUrl = page.showMovieSources.backdropUrl
                                }
                            },
                        )
                        page.route == "about" -> AboutAppScreen(compact) { showAbout = false }
                        page.route == "addons" -> AddonsScreen(compact) { showAddons = false; addonReloadVersion++ }
                        page.route == "downloads" -> DownloadsScreen(compact, onBack = { showDownloads = false }) { title, filePath ->
                            activeStreamCandidates = listOf(AddonStream("Downloaded", title, filePath, null, null, null, emptyList(), emptyMap(), null, true, null))
                            activeBackdropUrl = null
                        }
                        page.route == "detail" && page.movie != null -> MovieDetails(
                            movie = page.movie,
                            compact = compact,
                            token = token,
                            addonManifestUrls = installedAddonUrls,
                            onBack = { detailMovie = null },
                            onPlayStream = { activeStreamCandidates = listOf(it); activeBackdropUrl = page.movie.backdropUrl },
                            onAutoPlayStreams = { streams ->
                                appScope.launch {
                                    activeStreamCandidates = rankAutoPlayCandidates(streams)
                                    activeBackdropUrl = page.movie.backdropUrl
                                }
                            },
                            onOpenSources = { showMovieSources = it },
                            onOpenEpisode = { selectedEpisode = EpisodeSelection(page.movie, it) },
                        )
                        else -> {
                            BrowseScreen(
                                compact = compact,
                                sections = sectionsForTab(page.tab, movieSections, seriesSections, addonCatalogs),
                                activeTab = page.tab,
                                selected = page.featuredMovie,
                                loading = loading,
                                status = status,
                                tokenIsSet = token.isNotBlank(),
                                searchQuery = searchQuery,
                                searchResults = searchResults,
                                searching = searching,
                                onSearchChange = { searchQuery = it },
                                onSelect = { selected = it },
                                onOpenDetails = { detailMovie = it },
                                onTabChange = { tab ->
                                    activeTab = tab
                                    val sections = sectionsForTab(tab, movieSections, seriesSections, addonCatalogs)
                                    selected = sections.firstOrNull()?.movies?.firstOrNull()
                                },
                                onOpenMenu = { showMenu = true },
                                onRetry = { reloadVersion++ },
                            )
                            if (showMenu) {
                                NavigationDrawer(
                                    compact = compact,
                                    onClose = { showMenu = false },
                                    onChooseTab = { tab ->
                                        activeTab = tab
                                        val sections = sectionsForTab(tab, movieSections, seriesSections, addonCatalogs)
                                        selected = sections.firstOrNull()?.movies?.firstOrNull()
                                        showMenu = false
                                    },
                                    onAddons = { showMenu = false; showAddons = true },
                                    onDownloads = { showMenu = false; showDownloads = true },
                                    onAbout = { showMenu = false; showAbout = true },
                                )
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = showStartupSplash,
                    enter = fadeIn(tween(220, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(520, easing = FastOutSlowInEasing)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    StartupSplash()
                }
            }
        }
    }
}

@Composable
private fun StartupSplash() {
    var titleVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(420)
        titleVisible = true
    }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val density = LocalDensity.current
    val startOffset = with(density) { screenWidth.toPx() + 80.dp.toPx() }
    val transition = rememberInfiniteTransition(label = "camera-sweep")
    val cameraOffset by transition.animateFloat(
        initialValue = startOffset,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 2_600
                startOffset at 0
                0f at 1_050
                0f at 2_250
            },
        ),
        label = "camera-position",
    )
    val glow by transition.animateFloat(
        initialValue = 0.12f,
        targetValue = 0.32f,
        animationSpec = infiniteRepeatable(animation = tween(1_100, easing = FastOutSlowInEasing)),
        label = "camera-glow",
    )

    Box(Modifier.fillMaxSize().background(Color(0xFF101316)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(62.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(56.dp).graphicsLayer {
                            translationX = cameraOffset
                            alpha = glow
                        }.clip(CircleShape).background(Color(0xFFB4F0C0)),
                    )
                    Image(
                        painter = painterResource(R.drawable.my_baze_logo),
                        contentDescription = "My Baze cinema camera",
                        modifier = Modifier.size(58.dp).graphicsLayer { translationX = cameraOffset },
                    )
                }
                Spacer(Modifier.width(8.dp))
                AnimatedVisibility(
                    visible = titleVisible,
                    enter = fadeIn(tween(650, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(650, easing = FastOutSlowInEasing)) { it / 5 },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("MY ", color = Color(0xFFB4F0C0), fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text("BAZE", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            AnimatedVisibility(
                visible = titleVisible,
                enter = fadeIn(tween(700, delayMillis = 180, easing = FastOutSlowInEasing)),
            ) {
                Text("MOVIES  ·  SERIES", color = Color(0xFF929DA2), fontSize = 11.sp, letterSpacing = 3.sp)
            }
        }
    }
}

private fun sectionsForTab(
    tab: CatalogTab,
    movieSections: List<CatalogSection>,
    seriesSections: List<CatalogSection>,
    addonCatalogs: List<AddonCatalogContent> = emptyList(),
): List<CatalogSection> {
    val addonSections = addonCatalogs.filter { catalog ->
        when (tab) {
            CatalogTab.All -> true
            CatalogTab.Movies -> catalog.mediaType == "movie"
            CatalogTab.Series -> catalog.mediaType == "series"
        }
    }.map { it.section }
    return when (tab) {
        CatalogTab.All -> listOfNotNull(
            movieSections.firstOrNull { it.title == "Popular" }?.copy(title = "Popular Movies"),
            seriesSections.firstOrNull { it.title == "Popular Series" },
        ) + addonSections
        CatalogTab.Movies -> movieSections + addonSections
        CatalogTab.Series -> seriesSections + addonSections
    }
}

@Composable
private fun BrowseScreen(
    compact: Boolean,
    sections: List<CatalogSection>,
    activeTab: CatalogTab,
    selected: Movie?,
    loading: Boolean,
    status: String?,
    tokenIsSet: Boolean,
    searchQuery: String,
    searchResults: List<Movie>,
    searching: Boolean,
    onSearchChange: (String) -> Unit,
    onSelect: (Movie) -> Unit,
    onOpenDetails: (Movie) -> Unit,
    onTabChange: (CatalogTab) -> Unit,
    onOpenMenu: () -> Unit,
    onRetry: () -> Unit,
) {
    var searchExpanded by remember { mutableStateOf(searchQuery.isNotBlank()) }
    val context = LocalContext.current
    val downloadManager = remember(context) { TorrentDownloadManager.get(context) }
    var activeDownloads by remember { mutableStateOf(downloadManager.getTasks().filter { it.status == "Downloading..." || it.status == "Starting..." || it.status == "Finding metadata..." }) }
    LaunchedEffect(Unit) {
        while (true) {
            activeDownloads = downloadManager.getTasks().filter { it.status == "Downloading..." || it.status == "Starting..." || it.status == "Finding metadata..." }
            kotlinx.coroutines.delay(1_000)
        }
    }
    Column(
        Modifier.fillMaxSize()
            .pointerInput(activeTab, searchExpanded) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var distanceX = 0f
                    var distanceY = 0f
                    var childConsumedGesture = down.isConsumed
                    var pointer = down
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) childConsumedGesture = true
                        val movement = change.positionChange()
                        distanceX += movement.x
                        distanceY += movement.y
                        pointer = change
                    } while (pointer.pressed)
                    val threshold = 72.dp.toPx()
                    if (!childConsumedGesture && !searchExpanded && kotlin.math.abs(distanceX) > threshold && kotlin.math.abs(distanceX) > kotlin.math.abs(distanceY) * 1.35f) {
                        val nextTab = when {
                            distanceX < 0f && activeTab == CatalogTab.All -> CatalogTab.Movies
                            distanceX < 0f && activeTab == CatalogTab.Movies -> CatalogTab.Series
                            distanceX > 0f && activeTab == CatalogTab.Series -> CatalogTab.Movies
                            distanceX > 0f && activeTab == CatalogTab.Movies -> CatalogTab.All
                            else -> activeTab
                        }
                        if (nextTab != activeTab) onTabChange(nextTab)
                    }
                }
            }
            .windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 18.dp else 28.dp, vertical = if (compact) 14.dp else 22.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("☰", Modifier.clickable(onClick = onOpenMenu).padding(end = 7.dp), color = Color(0xFFB4F0C0), fontSize = 24.sp)
                Image(
                    painter = painterResource(R.drawable.my_baze_logo),
                    contentDescription = "My Baze logo",
                    modifier = Modifier.size(if (compact) 25.dp else 30.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("MY ", color = Color(0xFFB4F0C0), fontWeight = FontWeight.Black, fontSize = if (compact) 16.sp else 20.sp, letterSpacing = 1.5.sp)
                Text("BAZE", color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (compact) 16.sp else 20.sp, letterSpacing = 1.5.sp)
            }
            Box(
                Modifier.then(if (!compact || !searchExpanded) Modifier.weight(1f) else Modifier.width(0.dp))
                    .animateContentSize(animationSpec = tween(360, easing = FastOutSlowInEasing)),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !compact || !searchExpanded,
                    modifier = Modifier,
                    enter = fadeIn(tween(320, easing = FastOutSlowInEasing)) + slideInVertically(tween(320, easing = FastOutSlowInEasing)) { -it / 5 },
                    exit = fadeOut(tween(240, easing = FastOutSlowInEasing)) + slideOutVertically(tween(240, easing = FastOutSlowInEasing)) { -it / 5 },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InlineTab("ALL", activeTab == CatalogTab.All, compact) { onTabChange(CatalogTab.All) }
                        InlineTab("MOVIES", activeTab == CatalogTab.Movies, compact) { onTabChange(CatalogTab.Movies) }
                        InlineTab("SERIES", activeTab == CatalogTab.Series, compact) { onTabChange(CatalogTab.Series) }
                    }
                }
            }
            SearchField(
                query = searchQuery,
                onChange = onSearchChange,
                compact = compact,
                expanded = searchExpanded,
                onExpandedChange = { searchExpanded = it },
                modifier = if (compact && searchExpanded) {
                    Modifier.weight(1f).animateContentSize(animationSpec = tween(360, easing = FastOutSlowInEasing))
                } else {
                    Modifier.width(if (searchExpanded) 240.dp else 42.dp)
                        .animateContentSize(animationSpec = tween(360, easing = FastOutSlowInEasing))
                },
            )
        }
        if (activeDownloads.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            val current = activeDownloads.first()
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF1E2D24))
                    .border(1.dp, Color(0xFFB4F0C0), RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color(0xFFB4F0C0), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Downloading: ${current.title} (${String.format(Locale.ROOT, "%.1f", current.progress)}% · ${current.speed})", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        AnimatedVisibility(
            visible = searchQuery.isNotBlank(),
            enter = fadeIn(tween(360, easing = FastOutSlowInEasing)) + slideInVertically(tween(360, easing = FastOutSlowInEasing)) { it / 12 },
            exit = fadeOut(tween(260, easing = FastOutSlowInEasing)) + slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it / 12 },
            modifier = Modifier.animateContentSize(animationSpec = tween(360, easing = FastOutSlowInEasing)),
        ) {
            Column {
                Spacer(Modifier.height(12.dp))
                Text(if (searching) "Searching…" else "Search results", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                if (!searching && searchResults.isEmpty() && searchQuery.length >= 2) {
                    Text("No matches found.", color = Color(0xFF9BA5AA), fontSize = 13.sp)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 5.dp)) {
                    items(searchResults, key = { "search-${it.type}-${it.id}" }) { item ->
                        MovieCard(item, compact, isSelected = false) { onSelect(item); onOpenDetails(item) }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !compact || searchQuery.isBlank(),
            enter = fadeIn(tween(400, easing = FastOutSlowInEasing)) + slideInVertically(tween(400, easing = FastOutSlowInEasing)) { it / 20 },
            exit = fadeOut(tween(280, easing = FastOutSlowInEasing)) + slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { it / 20 },
            modifier = Modifier.animateContentSize(animationSpec = tween(400, easing = FastOutSlowInEasing)),
        ) {
            Column {
                Spacer(Modifier.height(if (compact) 22.dp else 30.dp))
                selected?.let { movie -> Hero(movie, compact) }
                    ?: CatalogMessage(status = if (loading) "Loading movie sections…" else status)
                if (sections.isNotEmpty()) {
                    sections.forEach { section ->
                        Spacer(Modifier.height(if (compact) 20.dp else 25.dp))
                        Text(section.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = if (compact) 19.sp else 21.sp)
                        Spacer(Modifier.height(11.dp))
                        if (section.movies.isEmpty()) {
                            Text("No titles available right now.", color = Color(0xFF9BA5AA), fontSize = 13.sp)
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp), contentPadding = PaddingValues(vertical = 5.dp)) {
                                items(section.movies, key = { "${section.title}-${it.id}" }) { movie ->
                                    MovieCard(movie, compact, isSelected = movie.id == selected?.id) {
                                        onSelect(movie)
                                        onOpenDetails(movie)
                                    }
                                }
                            }
                        }
                    }
                } else if (loading) {
                    Spacer(Modifier.height(20.dp))
                    Text(if (activeTab == CatalogTab.Movies) "Fetching movie categories…" else "Fetching TV series categories…", color = Color(0xFF9BA5AA), fontSize = 14.sp)
                }
            }
        }
        if (status != null && tokenIsSet) {
            Spacer(Modifier.height(12.dp))
            FocusButton("RETRY", onRetry)
        }
        Spacer(Modifier.height(if (compact) 28.dp else 42.dp))
    }
}

@Composable
private fun SearchField(
    query: String,
    onChange: (String) -> Unit,
    compact: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var collapseAfterClear by remember { mutableStateOf(false) }
    LaunchedEffect(query, collapseAfterClear) {
        if (query.isBlank() && collapseAfterClear) {
            kotlinx.coroutines.delay(2_000)
            onExpandedChange(false)
            collapseAfterClear = false
        }
    }
    LaunchedEffect(expanded, query) {
        if (expanded) {
            kotlinx.coroutines.delay(5_000)
            onExpandedChange(false)
        }
    }
    Box(modifier.height(if (expanded) 54.dp else 42.dp), contentAlignment = Alignment.CenterEnd) {
        if (expanded) {
            OutlinedTextField(
                value = query,
                onValueChange = { value ->
                    onExpandedChange(true)
                    collapseAfterClear = value.isEmpty() && query.isNotEmpty()
                    onChange(value)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                placeholder = { Text(if (compact) "Search…" else "Search movies and series", maxLines = 1) },
                trailingIcon = {
                    if (query.isNotEmpty()) Text("×", Modifier.clickable { collapseAfterClear = true; onChange("") }.padding(horizontal = 12.dp), color = Color(0xFFB9C0C4), fontSize = 22.sp)
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color(0xFFE4EBEE),
                    cursorColor = Color(0xFFB4F0C0),
                    focusedBorderColor = Color(0xFFB4F0C0),
                    unfocusedBorderColor = Color(0xFF536067),
                    focusedPlaceholderColor = Color(0xFF9BA5AA),
                    unfocusedPlaceholderColor = Color(0xFF9BA5AA),
                ),
            )
        } else {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF20272B))
                    .border(1.dp, Color(0xFF536067), RoundedCornerShape(12.dp)).clickable { onExpandedChange(true) },
                contentAlignment = Alignment.Center,
            ) {
                Text("⌕", color = Color(0xFFB4F0C0), fontSize = 27.sp)
            }
        }
    }
}

@Composable
private fun NavigationDrawer(
    compact: Boolean,
    onClose: () -> Unit,
    onChooseTab: (CatalogTab) -> Unit,
    onAddons: () -> Unit,
    onDownloads: () -> Unit,
    onAbout: () -> Unit,
) {
    Row(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f))) {
        Column(
            Modifier.width(if (compact) 280.dp else 360.dp).fillMaxSize()
                .background(Color(0xFF171D21)).padding(horizontal = 22.dp, vertical = 26.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF20292D))
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.my_baze_logo),
                    contentDescription = "My Baze logo",
                    modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Row {
                        Text("MY ", color = Color(0xFFB4F0C0), fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                        Text("BAZE", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    }
                    Text("MOVIES  ·  SERIES", color = Color(0xFF9BA5AA), fontSize = 10.sp, letterSpacing = 1.1.sp)
                }
            }
            Spacer(Modifier.height(24.dp))
            DrawerItem("All", onClose) { onChooseTab(CatalogTab.All) }
            DrawerItem("Movies", onClose) { onChooseTab(CatalogTab.Movies) }
            DrawerItem("Series", onClose) { onChooseTab(CatalogTab.Series) }
            Spacer(Modifier.height(16.dp))
            DrawerItem("Add-ons", onClose, onAddons)
            DrawerItem("Downloads", onClose, onDownloads)
            DrawerItem("About app", onClose, onAbout)
        }
        Spacer(Modifier.weight(1f).fillMaxSize().clickable(onClick = onClose))
    }
}

@Composable
private fun InlineTab(label: String, selected: Boolean, compact: Boolean, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clickable(onClick = onClick).padding(horizontal = if (compact) 2.dp else 6.dp, vertical = 8.dp),
        color = if (selected) Color(0xFFB4F0C0) else Color(0xFFB9C0C4),
        fontSize = if (compact) 10.sp else 12.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

@Composable
private fun AboutAppScreen(compact: Boolean, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 20.dp else 42.dp, vertical = 24.dp),
    ) {
        BackArrowButton(onBack)
        Spacer(Modifier.height(24.dp))
        Text("About My Baze", color = Color.White, fontSize = if (compact) 28.sp else 36.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Text("Movie and series details and posters are provided by TMDB.", color = Color(0xFFD8E0E3), fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        Text("This product uses the TMDB API but is not endorsed or certified by TMDB.", color = Color(0xFFB9C0C4), fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        Text("Playback sources are read from your installed add-ons when provided.", color = Color(0xFFB4F0C0), fontSize = 14.sp)
    }
}

@Composable
private fun DrawerItem(label: String, onClose: () -> Unit, action: () -> Unit) {
    Text(
        label,
        Modifier.fillMaxWidth().clickable { onClose(); action() }.padding(vertical = 14.dp, horizontal = 8.dp),
        color = Color(0xFFE4EBEE), fontSize = 18.sp, fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun AddonsScreen(compact: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("my_baze_addons", android.content.Context.MODE_PRIVATE) }
    var url by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var addonUrls by remember { mutableStateOf(prefs.getStringSet("urls", emptySet()).orEmpty().toList().sorted()) }
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 18.dp else 36.dp, vertical = 24.dp),
    ) {
        BackArrowButton(onBack)
        Spacer(Modifier.height(24.dp))
        Text("Your Add-ons", color = Color.White, fontSize = if (compact) 28.sp else 36.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Add a Stremio-compatible manifest URL for an add-on you operate or are authorized to use.", color = Color(0xFFB9C0C4), fontSize = 14.sp)
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it; message = null },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Add-on manifest URL") },
            placeholder = { Text("https://your-addon.example/manifest.json") },
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                val value = url.trim()
                if (!value.startsWith("https://", ignoreCase = true) || !value.endsWith("manifest.json", ignoreCase = true)) {
                    message = "Enter an HTTPS URL ending in manifest.json."
                } else {
                    val updated = (addonUrls + value).distinct().sorted()
                    prefs.edit().putStringSet("urls", updated.toSet()).apply()
                    addonUrls = updated
                    url = ""
                    message = "Add-on saved. Its catalogs will load when you return to browse."
                }
            },
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFB4F0C0)),
            shape = RoundedCornerShape(10.dp),
        ) { Text("ADD ADD-ON", color = Color(0xFF101316), fontWeight = FontWeight.Bold) }
        message?.let { Text(it, color = Color(0xFFB4F0C0), modifier = Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(18.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1F2B30)).padding(16.dp),
        ) {
            Text("⚡ Debrid Preset Helper (Instant Playback)", color = Color(0xFFB4F0C0), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Tap a service preset to load the Torrentio manifest URL template:", color = Color(0xFFB9C0C4), fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        url = "https://torrentio.strem.fun/realdebrid=YOUR_API_KEY/manifest.json"
                        message = "Replace YOUR_API_KEY with your Real-Debrid API key, then tap ADD ADD-ON."
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                    shape = RoundedCornerShape(8.dp),
                ) { Text("Real-Debrid", color = Color(0xFFB4F0C0), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                Button(
                    onClick = {
                        url = "https://torrentio.strem.fun/alldebrid=YOUR_API_KEY/manifest.json"
                        message = "Replace YOUR_API_KEY with your AllDebrid API key, then tap ADD ADD-ON."
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                    shape = RoundedCornerShape(8.dp),
                ) { Text("AllDebrid", color = Color(0xFFB4F0C0), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                Button(
                    onClick = {
                        url = "https://torrentio.strem.fun/premiumize=YOUR_API_KEY/manifest.json"
                        message = "Replace YOUR_API_KEY with your Premiumize API key, then tap ADD ADD-ON."
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                    shape = RoundedCornerShape(8.dp),
                ) { Text("Premiumize", color = Color(0xFFB4F0C0), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Saved add-ons", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        addonUrls.forEach { addonUrl ->
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(addonUrl, Modifier.weight(1f), color = Color(0xFFD8E0E3), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("REMOVE", Modifier.clickable {
                    val updated = addonUrls - addonUrl
                    prefs.edit().putStringSet("urls", updated.toSet()).apply()
                    addonUrls = updated
                }.padding(10.dp), color = Color(0xFFB4F0C0), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DownloadsScreen(compact: Boolean, onBack: () -> Unit, onPlayFile: (String, String) -> Unit) {
    val context = LocalContext.current
    val downloadManager = remember(context) { TorrentDownloadManager.get(context) }
    var tasks by remember { mutableStateOf(downloadManager.getTasks()) }

    LaunchedEffect(Unit) {
        while (true) {
            tasks = downloadManager.getTasks()
            kotlinx.coroutines.delay(1_000)
        }
    }

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 18.dp else 36.dp, vertical = 24.dp),
    ) {
        BackArrowButton(onBack)
        Spacer(Modifier.height(24.dp))
        Text("Downloads", color = Color.White, fontSize = if (compact) 28.sp else 36.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Manage active downloads and play completed videos offline.", color = Color(0xFFB9C0C4), fontSize = 14.sp)
        Spacer(Modifier.height(20.dp))

        if (tasks.isEmpty()) {
            Spacer(Modifier.height(40.dp))
            Text("No active or completed downloads.", color = Color(0xFF9BA5AA), fontSize = 15.sp)
        } else {
            tasks.forEach { task ->
                Column(
                    Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1B2327)).padding(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(task.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(task.status, color = if (task.status == "Completed") Color(0xFFB4F0C0) else Color(0xFFFFC107), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (task.status != "Completed" && !task.status.startsWith("Failed")) {
                        Text("Progress: ${String.format(Locale.ROOT, "%.1f", task.progress)}%  •  Speed: ${task.speed}  •  Peers: ${task.peers}", color = Color(0xFF9BA5AA), fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { task.progress / 100f },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = Color(0xFFB4F0C0),
                            trackColor = Color(0xFF2C383E),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (task.status == "Completed" && task.localFilePath != null) {
                            Button(
                                onClick = { onPlayFile(task.title, task.localFilePath!!) },
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFB4F0C0)),
                                shape = RoundedCornerShape(10.dp),
                            ) { Text("PLAY OFFLINE", color = Color(0xFF101316), fontWeight = FontWeight.Bold) }
                        }
                        Button(
                            onClick = { downloadManager.cancelTask(task.id) },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF382323)),
                        ) { Text("CANCEL / DELETE", color = Color(0xFFFFB4AB)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogMessage(status: String?) {
    Column(
        Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF253138)).padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Your movie catalog", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(status ?: "Loading movie sections…", color = Color(0xFFD8E0E3), fontSize = 14.sp)
    }
}

@Composable
private fun CatalogTabButton(label: String, selected: Boolean, compact: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.onFocusChanged { focused = it.isFocused }.focusable().clickable(onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected || focused) Color(0xFFB4F0C0) else Color(0xFF20272B))
            .border(if (focused) 2.dp else 1.dp, if (selected || focused) Color(0xFFB4F0C0) else Color(0xFF4B585E), RoundedCornerShape(10.dp))
            .padding(horizontal = if (compact) 13.dp else 18.dp, vertical = if (compact) 9.dp else 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected || focused) Color(0xFF111719) else Color(0xFFD8E0E3), fontWeight = FontWeight.Bold, fontSize = if (compact) 10.sp else 12.sp, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun Hero(movie: Movie, compact: Boolean) {
    Box(
        Modifier.fillMaxWidth().height(if (compact) 205.dp else 260.dp).clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF315A70)),
    ) {
        movie.backdropUrl?.let { imageUrl ->
            AsyncImage(model = imageUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.52f)))
        }
        Row(
            Modifier.fillMaxSize().padding(if (compact) 18.dp else 24.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f)) {
                Text("${movie.type.uppercase()}  •  ${movie.genre.uppercase()}  •  ${movie.year}", color = Color(0xFFD8E6E9), fontSize = if (compact) 9.sp else 11.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                Text(movie.title, color = Color.White, fontSize = if (compact) 28.sp else 36.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                Text(movie.description, color = Color(0xFFE2E8E8), fontSize = if (compact) 12.sp else 14.sp, maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MovieCard(movie: Movie, compact: Boolean, isSelected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val titleUpper = movie.title.uppercase(Locale.ROOT)
    val isCam = titleUpper.contains("CAM") || titleUpper.contains("TS") || titleUpper.contains("TELESYNC") || titleUpper.contains("CAMRIP") || titleUpper.contains("HD-TS")
    val isCinema = movie.isInCinemas && !movie.type.contains("TV", ignoreCase = true)

    Column(
        Modifier.width(if (compact) 116.dp else 142.dp).onFocusChanged { focused = it.isFocused }
            .focusable().clickable(onClick = onClick)
            .border(if (focused || isSelected) 3.dp else 0.dp, if (focused) Color(0xFFB4F0C0) else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(3.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(if (compact) 150.dp else 184.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFF315A70)), contentAlignment = Alignment.Center) {
            if (movie.posterUrl != null) {
                AsyncImage(model = movie.posterUrl, contentDescription = "Poster for ${movie.title}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text(movie.title.take(1), color = Color.White.copy(alpha = 0.75f), fontWeight = FontWeight.Black, fontSize = 48.sp)
            }
            if (isCam) {
                Text(
                    "CAM",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFFD32F2F)).padding(horizontal = 5.dp, vertical = 2.dp),
                )
            } else if (isCinema) {
                Text(
                    "CINEMA",
                    color = Color(0xFF101316),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFFB4F0C0)).padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(movie.title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = if (compact) 12.sp else 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
        Text("${movie.year}  •  ${movie.genre}", color = Color(0xFF9BA5AA), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip)
    }
}

@Composable
private fun MovieDetails(
    movie: Movie,
    compact: Boolean,
    token: String,
    addonManifestUrls: List<String>,
    onBack: () -> Unit,
    onPlayStream: (AddonStream) -> Unit,
    onAutoPlayStreams: (List<AddonStream>) -> Unit,
    onOpenSources: (Movie) -> Unit,
    onOpenEpisode: (TvEpisode) -> Unit,
) {
    val context = LocalContext.current
    var trailerUrl by remember(movie.id, movie.type) { mutableStateOf<String?>(null) }
    var trailerLoading by remember(movie.id, movie.type) { mutableStateOf(true) }
    var trailerMessage by remember(movie.id, movie.type) { mutableStateOf<String?>(null) }
    val isSeries = movie.type == "TV Series"
    var seasons by remember(movie.id) { mutableStateOf(emptyList<TvSeason>()) }
    var selectedSeason by remember(movie.id) { mutableIntStateOf(1) }
    var episodes by remember(movie.id) { mutableStateOf(emptyList<TvEpisode>()) }
    var episodesLoading by remember(movie.id) { mutableStateOf(isSeries) }
    var episodesMessage by remember(movie.id) { mutableStateOf<String?>(null) }
    var addonStreams by remember(movie.id, movie.sourceItemId) { mutableStateOf(emptyList<AddonStream>()) }
    var streamsLoading by remember(movie.id, movie.sourceItemId) { mutableStateOf(true) }
    var streamsMessage by remember(movie.id, movie.sourceItemId) { mutableStateOf<String?>(null) }
    LaunchedEffect(movie.id, movie.type, token) {
        trailerLoading = true
        trailerMessage = null
        if (movie.sourceAddonManifest != null) {
            trailerMessage = "Trailer details are not included in this add-on catalog."
        } else if (token.isBlank()) {
            trailerMessage = "Set your TMDB token to load the trailer."
        } else {
            try {
                trailerUrl = TmdbCatalogRepository(token).trailerUrl(movie)
                if (trailerUrl == null) trailerMessage = "No trailer is available for this title."
            } catch (_: Exception) {
                trailerMessage = "Trailer information could not be loaded."
            }
        }
        trailerLoading = false
    }
    LaunchedEffect(movie.id, movie.sourceItemId, addonManifestUrls, token) {
        streamsLoading = true
        streamsMessage = null
        addonStreams = emptyList()
        if (isSeries) {
            streamsLoading = false
        } else if (addonManifestUrls.isEmpty()) {
            streamsMessage = "Add a stream add-on to find playback sources."
        } else {
            val imdbId = if (movie.sourceAddonManifest == null && token.isNotBlank()) {
                runCatching { TmdbCatalogRepository(token).externalImdbId(movie) }.getOrNull()
            } else null
            addonStreams = StremioAddonRepository().loadStreams(movie, addonManifestUrls, imdbId)
            if (addonStreams.isEmpty()) streamsMessage = "No streams were returned by your installed add-ons."
        }
        streamsLoading = false
    }
    LaunchedEffect(movie.id, token) {
        if (isSeries && movie.sourceAddonManifest != null) {
            episodesLoading = true
            episodesMessage = null
            try {
                episodes = StremioAddonRepository().loadSeriesEpisodes(movie)
                seasons = episodes.groupBy { it.seasonNumber }.map { (number, seasonEpisodes) ->
                    TvSeason(number, if (number == 0) "Specials" else "Season $number", seasonEpisodes.size)
                }.sortedBy { it.number }
                seasons.firstOrNull()?.let { selectedSeason = it.number }
                if (episodes.isEmpty()) episodesMessage = "This add-on catalog does not include episode details."
            } catch (_: Exception) {
                episodesMessage = "Episode information could not be loaded from this add-on."
            } finally {
                episodesLoading = false
            }
        } else if (isSeries && token.isNotBlank()) {
            try {
                seasons = TmdbCatalogRepository(token).tvSeasons(movie)
                seasons.firstOrNull { it.number == 1 }?.let { selectedSeason = it.number }
                    ?: seasons.firstOrNull()?.let { selectedSeason = it.number }
            } catch (_: Exception) {
                episodesMessage = "Episode information could not be loaded."
            }
        }
    }
    LaunchedEffect(movie.id, selectedSeason, token) {
        if (isSeries && movie.sourceAddonManifest == null && token.isNotBlank()) {
            episodesLoading = true
            episodesMessage = null
            episodes = emptyList()
            try {
                episodes = TmdbCatalogRepository(token).tvEpisodes(movie, selectedSeason)
                if (episodes.isEmpty()) episodesMessage = "No episodes are listed for this season."
            } catch (_: Exception) {
                episodesMessage = "Episode information could not be loaded."
            } finally {
                episodesLoading = false
            }
        }
    }
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(scrollState)) {
        Box(
            Modifier.fillMaxWidth().height(if (compact) 330.dp else 520.dp)
                .background(Color(0xFF23333A)),
        ) {
            movie.backdropUrl?.let { imageUrl ->
                AsyncImage(model = imageUrl, contentDescription = "Backdrop for ${movie.title}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            }
            Column(
                Modifier.fillMaxSize().padding(horizontal = if (compact) 20.dp else 48.dp, vertical = if (compact) 18.dp else 32.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                BackArrowButton(onBack)
                Column {
                    Text("${movie.type}  •  ${movie.year}  •  ${movie.genre}", color = Color(0xFFD8E6E9), fontSize = if (compact) 12.sp else 15.sp, letterSpacing = 1.sp)
                    movie.rating?.let { rating ->
                        Spacer(Modifier.height(6.dp))
                        Text("TMDB ★ ${"%.1f".format(rating)} / 10", color = Color(0xFFB4F0C0), fontSize = if (compact) 13.sp else 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(movie.title, color = Color.White, fontSize = if (compact) 32.sp else 52.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 20.dp else 48.dp, vertical = 22.dp)) {
            Text("Overview", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(movie.description.ifBlank { "No overview is available for this title yet." }, color = Color(0xFFD0D7DA), fontSize = if (compact) 14.sp else 17.sp)

            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF172026)).border(1.dp, Color(0xFF32424A), RoundedCornerShape(16.dp))
                    .padding(16.dp),
            ) {
                Text(
                    "The system will automatically select the best quality and seeders for your network.",
                    color = Color(0xFFD8E6E9), fontSize = 13.sp, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(14.dp))
                if (!isSeries) {
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { if (addonStreams.isNotEmpty()) onAutoPlayStreams(addonStreams) },
                            enabled = !streamsLoading && addonStreams.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFB4F0C0)),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(if (streamsLoading) "Checking..." else "▶ Play", color = Color(0xFF101316), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }

                        Button(
                            onClick = {
                                if (trailerUrl != null) {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(trailerUrl)))
                                }
                            },
                            enabled = trailerUrl != null,
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("▶ Trailer", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }

                        Button(
                            onClick = { onOpenSources(movie) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("≡ Sources", color = Color(0xFFB4F0C0), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            if (trailerUrl != null) {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(trailerUrl)))
                            }
                        },
                        enabled = trailerUrl != null,
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("▶ Play Trailer", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
            if (isSeries) {
                Spacer(Modifier.height(24.dp))
                Text("Episodes", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(5.dp))
                Text("Episode titles are listed here. Available add-on sources appear below.", color = Color(0xFF9BA5AA), fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                if (seasons.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        items(seasons, key = { "season-${movie.id}-${it.number}" }) { season ->
                            CatalogTabButton(
                                label = season.name,
                                selected = selectedSeason == season.number,
                                compact = compact,
                                onClick = { selectedSeason = season.number },
                            )
                        }
                    }
                }
                when {
                    episodesLoading -> Text("Loading episodes…", color = Color(0xFFB4F0C0), fontSize = 14.sp)
                    episodesMessage != null -> Text(episodesMessage.orEmpty(), color = Color(0xFF9BA5AA), fontSize = 14.sp)
                    else -> episodes.filter { it.seasonNumber == selectedSeason }.forEach { episode ->
                        Column(
                            Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF1B2327)).clickable { onOpenEpisode(episode) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.width(if (compact) 94.dp else 128.dp).height(if (compact) 58.dp else 76.dp)
                                        .clip(RoundedCornerShape(7.dp)).background(Color(0xFF315A70)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (episode.stillUrl != null) {
                                        AsyncImage(
                                            model = episode.stillUrl,
                                            contentDescription = "Still from ${episode.name}",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop,
                                        )
                                    } else {
                                        Text("E${episode.number.toString().padStart(2, '0')}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "S${selectedSeason.toString().padStart(2, '0')} · E${episode.number.toString().padStart(2, '0')}  ${episode.name}",
                                        color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = if (compact) 14.sp else 16.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(episode.airDate, color = Color(0xFFB4F0C0), fontSize = 12.sp)
                                }
                            }
                            if (episode.overview.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(episode.overview, color = Color(0xFFB9C0C4), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text("TAP FOR SOURCES  ›", color = Color(0xFFB4F0C0), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MovieSourcesScreen(
    movie: Movie,
    compact: Boolean,
    addonManifestUrls: List<String>,
    token: String,
    onBack: () -> Unit,
    onPlayStream: (AddonStream) -> Unit,
    onAutoPlayStreams: (List<AddonStream>) -> Unit,
) {
    val context = LocalContext.current
    var streams by remember(movie.id, addonManifestUrls) { mutableStateOf(emptyList<AddonStream>()) }
    var loading by remember(movie.id, addonManifestUrls) { mutableStateOf(addonManifestUrls.isNotEmpty()) }
    var message by remember(movie.id, addonManifestUrls) { mutableStateOf<String?>(null) }
    var selectedFilter by remember { mutableStateOf("All") }

    LaunchedEffect(movie, addonManifestUrls, token) {
        streams = emptyList()
        if (addonManifestUrls.isEmpty()) {
            loading = false
            message = "Add a stream add-on from the menu to find sources."
            return@LaunchedEffect
        }
        loading = true
        message = null
        try {
            val imdbId = if (movie.sourceAddonManifest == null && token.isNotBlank()) {
                runCatching { TmdbCatalogRepository(token).externalImdbId(movie) }.getOrNull()
            } else null
            streams = StremioAddonRepository().loadStreams(movie, addonManifestUrls, imdbId)
            if (streams.isEmpty()) message = "No add-on sources were returned for this title."
        } catch (_: Exception) {
            message = "Sources could not be loaded. Check your connection."
        } finally {
            loading = false
        }
    }

    val filters = listOf("All", "4K", "2K", "1080p", "720p", "480p", "360p", "Cam")
    val filteredStreams = streams.filter { stream ->
        if (selectedFilter == "All") true
        else if (selectedFilter == "Cam") {
            val title = stream.title.uppercase(Locale.ROOT)
            title.contains("CAM") || title.contains("TELESYNC") || title.contains("TS") || title.contains("CAMRIP")
        } else {
            stream.resolution.equals(selectedFilter, ignoreCase = true)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF101316)).verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 18.dp else 48.dp, vertical = 20.dp),
    ) {
        BackArrowButton(onBack)
        Spacer(Modifier.height(18.dp))
        Text(movie.title, color = Color.White, fontSize = if (compact) 24.sp else 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Available stream sources & filters", color = Color(0xFF9BA5AA), fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filters) { filter ->
                CatalogTabButton(
                    label = filter,
                    selected = selectedFilter == filter,
                    compact = compact,
                    onClick = { selectedFilter = filter },
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1B3128)).border(1.dp, Color(0xFFB4F0C0), RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("▶ AUTO PLAY", color = Color(0xFFB4F0C0), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Auto-selects best 480p / seeder stream for this title", color = Color(0xFFD8E6E9), fontSize = 11.sp)
            }
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = { if (streams.isNotEmpty()) onAutoPlayStreams(streams) },
                enabled = !loading && streams.isNotEmpty(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFB4F0C0)),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(if (loading) "CHECKING..." else "PLAY NOW", color = Color(0xFF101316), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(20.dp))
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = Color(0xFFB4F0C0), strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text("Checking installed add-ons…", color = Color(0xFFB4F0C0), fontSize = 14.sp)
            }
            message != null -> Text(message.orEmpty(), color = Color(0xFF9BA5AA), fontSize = 14.sp)
            filteredStreams.isEmpty() -> Text("No sources match filter '$selectedFilter'.", color = Color(0xFF9BA5AA), fontSize = 14.sp)
            else -> filteredStreams.forEachIndexed { index, stream ->
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1B2327)).padding(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stream.addonName, color = Color(0xFFB4F0C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (index == 0 && selectedFilter == "All") Text("TOP MATCH", color = Color(0xFFB4F0C0), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(stream.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (stream.isCam) {
                            Text("CAM", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFD32F2F)).padding(horizontal = 7.dp, vertical = 3.dp))
                        }
                        stream.resolution?.let { Text(it, color = Color(0xFFD8E6E9), fontSize = 12.sp) }
                        stream.seeders?.let { Text("$it seeders", color = if (it >= 20) Color(0xFFB4F0C0) else Color(0xFFFFC107), fontSize = 12.sp) }
                        if (stream.isDebrid) Text("INSTANT", color = Color(0xFFB4F0C0), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (stream.url != null || stream.infoHash != null) {
                            Button(
                                onClick = { onPlayStream(stream) },
                                modifier = Modifier.weight(1f),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFB4F0C0)),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("▶ Play", color = Color(0xFF101316), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            val downloadManager = remember(context) { TorrentDownloadManager.get(context) }
                            var downloadStarted by remember(stream) { mutableStateOf(false) }
                            Button(
                                onClick = {
                                    downloadManager.startDownload(stream)
                                    downloadStarted = true
                                },
                                modifier = Modifier.weight(1f),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(if (downloadStarted) "Downloading..." else "↓ Download", color = Color(0xFFB4F0C0), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        } else if (stream.externalUrl != null) {
                            Button(
                                onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stream.externalUrl))) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Open Source", color = Color(0xFFB4F0C0), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeSourcesScreen(
    selection: EpisodeSelection,
    compact: Boolean,
    token: String,
    addonManifestUrls: List<String>,
    onBack: () -> Unit,
    onPlayStream: (AddonStream) -> Unit,
    onAutoPlayStreams: (List<AddonStream>) -> Unit,
) {
    val context = LocalContext.current
    val series = selection.series
    val episode = selection.episode
    var streams by remember(selection, addonManifestUrls) { mutableStateOf(emptyList<AddonStream>()) }
    var loading by remember(selection, addonManifestUrls) { mutableStateOf(addonManifestUrls.isNotEmpty()) }
    var message by remember(selection, addonManifestUrls) { mutableStateOf<String?>(null) }

    LaunchedEffect(selection, addonManifestUrls, token) {
        streams = emptyList()
        if (addonManifestUrls.isEmpty()) {
            loading = false
            message = "Add a stream add-on from the menu to find episode sources."
            return@LaunchedEffect
        }
        loading = true
        message = null
        try {
            val imdbId = if (series.sourceAddonManifest != null) {
                series.sourceItemId?.takeIf { it.startsWith("tt", ignoreCase = true) }
            } else if (token.isNotBlank()) {
                TmdbCatalogRepository(token).externalImdbId(series)
            } else null
            streams = StremioAddonRepository().loadStreams(
                movie = series,
                manifestUrls = addonManifestUrls,
                imdbId = imdbId,
                episode = episode.seasonNumber to episode.number,
            )
            if (streams.isEmpty()) message = "No add-on streams were found for this episode."
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = "Episode sources could not be loaded. Check your add-ons and connection."
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF101316)).verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 18.dp else 48.dp, vertical = 16.dp),
    ) {
        BackArrowButton(onBack)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.width(if (compact) 112.dp else 168.dp).height(if (compact) 72.dp else 108.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0xFF263A42)),
                contentAlignment = Alignment.Center,
            ) {
                episode.stillUrl?.let { still ->
                    AsyncImage(still, "${series.title} episode ${episode.number}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } ?: Text("E${episode.number.toString().padStart(2, '0')}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(series.title, color = Color(0xFFB4F0C0), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Season ${episode.seasonNumber} · Episode ${episode.number}",
                    color = Color.White, fontSize = if (compact) 23.sp else 34.sp, fontWeight = FontWeight.Bold,
                )
                Text(episode.name, color = Color(0xFFD8E6E9), fontSize = if (compact) 15.sp else 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (episode.overview.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(episode.overview, color = Color(0xFFB9C0C4), fontSize = 14.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1B3128)).border(1.dp, Color(0xFFB4F0C0), RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("▶ AUTO PLAY EPISODE", color = Color(0xFFB4F0C0), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Auto-selects 480p / best seeder stream for S${episode.seasonNumber} E${episode.number}", color = Color(0xFFD8E6E9), fontSize = 11.sp)
            }
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = { if (streams.isNotEmpty()) onAutoPlayStreams(streams) },
                enabled = !loading && streams.isNotEmpty(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFB4F0C0)),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(if (loading) "CHECKING..." else "PLAY NOW", color = Color(0xFF101316), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Available add-on sources", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("Sources are requested for S${episode.seasonNumber} · E${episode.number}.", color = Color(0xFF9BA5AA), fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = Color(0xFFB4F0C0), strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text("Checking installed add-ons…", color = Color(0xFFB4F0C0), fontSize = 14.sp)
            }
            message != null -> Text(message.orEmpty(), color = Color(0xFF9BA5AA), fontSize = 14.sp)
            else -> streams.forEachIndexed { index, stream ->
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF1B2327)).padding(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stream.addonName, color = Color(0xFFB4F0C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (index == 0) Text("TOP MATCH", color = Color(0xFFB4F0C0), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(stream.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (stream.isCam) {
                            Text("CAM", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFD32F2F)).padding(horizontal = 7.dp, vertical = 3.dp))
                        }
                        stream.resolution?.let { Text(it, color = Color(0xFFD8E6E9), fontSize = 12.sp) }
                        stream.seeders?.let { Text("$it seeders", color = if (it >= 20) Color(0xFFB4F0C0) else Color(0xFFFFC107), fontSize = 12.sp) }
                        if (stream.isDebrid) Text("INSTANT", color = Color(0xFFB4F0C0), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (stream.url != null || stream.infoHash != null) {
                            Button(
                                onClick = { onPlayStream(stream) },
                                modifier = Modifier.weight(1f),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFB4F0C0)),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("▶ Play", color = Color(0xFF101316), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            val downloadManager = remember(context) { TorrentDownloadManager.get(context) }
                            var downloadStarted by remember(stream) { mutableStateOf(false) }
                            Button(
                                onClick = {
                                    downloadManager.startDownload(stream)
                                    downloadStarted = true
                                },
                                modifier = Modifier.weight(1f),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(if (downloadStarted) "Downloading..." else "↓ Download", color = Color(0xFFB4F0C0), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        } else if (stream.externalUrl != null) {
                            Button(
                                onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stream.externalUrl))) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23333A)),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Open Source", color = Color(0xFFB4F0C0), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PlaybackScreen(candidates: List<AddonStream>, backdropUrl: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }
    DisposableEffect(activity) {
        val previousOrientation = activity?.requestedOrientation
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        onDispose {
            if (window != null) {
                WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
                WindowCompat.setDecorFitsSystemWindows(window, true)
            }
            if (activity != null && previousOrientation != null) activity.requestedOrientation = previousOrientation
        }
    }
    var candidateIndex by remember(candidates) { mutableIntStateOf(0) }
    val stream = candidates.getOrElse(candidateIndex) { candidates.first() }
    var playbackLandscape by remember(activity) { mutableStateOf(true) }
    var showPlaybackChrome by remember(stream) { mutableStateOf(false) }
    var torrentSession by remember(stream) { mutableStateOf<TorrentPlaybackSession?>(null) }
    var useVlcFallback by remember(stream) { mutableStateOf(false) }
    var torrentLoading by remember(stream) { mutableStateOf(stream.url == null && stream.infoHash != null) }
    var playbackMessage by remember(stream) {
        mutableStateOf(
            if (stream.url == null && stream.infoHash != null) {
                if (candidates.size > 1) "Testing source ${candidateIndex + 1} of ${candidates.size} (${stream.title})…"
                else "Preparing torrent stream…"
            } else null,
        )
    }
    val rawMediaUrl = if (stream.infoHash != null) torrentSession?.url else stream.url
    val mediaUrl = rawMediaUrl?.let { path ->
        when {
            path.startsWith("http://") || path.startsWith("https://") || path.startsWith("file://") || path.startsWith("content://") -> path
            else -> Uri.fromFile(java.io.File(path)).toString()
        }
    }
    var playbackError by remember(mediaUrl) { mutableStateOf<String?>(null) }

    fun advanceCandidate(reason: String) {
        if (candidateIndex + 1 < candidates.size) {
            candidateIndex++
            useVlcFallback = false
            playbackError = null
            torrentSession?.close()
            torrentSession = null
        } else {
            playbackError = reason
        }
    }

    LaunchedEffect(stream) {
        if (stream.url == null && stream.infoHash != null) {
            playbackMessage = if (candidates.size > 1) "Testing stream ${candidateIndex + 1}/${candidates.size} (${stream.title})…" else "Connecting to torrent peers and loading metadata…"
            try {
                coroutineScope {
                    val timeoutJob = launch {
                        delay(12_000)
                        if (torrentSession == null && candidateIndex + 1 < candidates.size) {
                            advanceCandidate("Source ${candidateIndex + 1} timed out searching peers.")
                        }
                    }
                    val session = TorrentPlaybackEngine(context).start(stream) { status -> playbackMessage = status }
                    timeoutJob.cancel()
                    torrentSession = session
                }
                torrentLoading = false
                playbackMessage = null
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                torrentLoading = false
                if (candidateIndex + 1 < candidates.size) {
                    advanceCandidate("Candidate ${candidateIndex + 1} failed: ${error.message ?: "Unavailable"}")
                } else {
                    playbackMessage = error.message ?: "This torrent source could not be started."
                }
            } catch (error: LinkageError) {
                torrentLoading = false
                if (candidateIndex + 1 < candidates.size) {
                    advanceCandidate("Candidate engine error")
                } else {
                    playbackMessage = "The native playback engine could not start: ${error.message ?: "missing or incompatible native library"}"
                }
            }
        }
    }
    val activeTorrentSession = torrentSession
    DisposableEffect(activeTorrentSession) {
        onDispose { activeTorrentSession?.close() }
    }
    val player = remember(mediaUrl, stream.requestHeaders, useVlcFallback) {
        if (mediaUrl == null || useVlcFallback) return@remember null
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(45_000)
            .setReadTimeoutMs(180_000)
            .setDefaultRequestProperties(stream.requestHeaders)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 90_000, 1_200, 3_000)
            .build()
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        val cause = error.cause?.message?.takeIf(String::isNotBlank)
                        val decoderFailure = error.errorCodeName.startsWith("ERROR_CODE_DECODING_") ||
                            error.errorCodeName.startsWith("ERROR_CODE_AUDIO_TRACK_")
                        if (decoderFailure) {
                            useVlcFallback = true
                            playbackError = null
                            return
                        }
                        if (candidateIndex + 1 < candidates.size) {
                            advanceCandidate(error.message ?: "Stream candidate failed")
                            return
                        }
                        playbackError = buildString {
                            append(error.errorCodeName)
                            append(": ")
                            append(error.message ?: "The video format or stream is unavailable.")
                            if (cause != null && cause != error.message) append(" · ").append(cause)
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) playbackError = null
                    }
                })
                setMediaItem(MediaItem.fromUri(mediaUrl))
                playWhenReady = true
                prepare()
            }
    }
    var showSourceSelector by remember { mutableStateOf(false) }
    val activePlayer = player
    DisposableEffect(activePlayer) {
        onDispose { activePlayer?.release() }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            useVlcFallback && mediaUrl != null -> VlcFallbackPlayer(mediaUrl, stream.requestHeaders) { showPlaybackChrome = it }
            player != null && !torrentLoading -> AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = true
                        controllerAutoShow = false
                        controllerShowTimeoutMs = 4_000
                        keepScreenOn = true
                        setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
                            showPlaybackChrome = visibility == View.VISIBLE
                        })
                        this.player = player
                        hideController()
                    }
                },
                update = { view -> view.player = player },
            )
            else -> Box(Modifier.fillMaxSize()) {
                if (backdropUrl != null) {
                    AsyncImage(model = backdropUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)))
                } else {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101316)))
                }
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = Color(0xFFB4F0C0), strokeWidth = 3.dp, modifier = Modifier.size(52.dp))
                    Spacer(Modifier.height(20.dp))
                    Text(stream.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Text(playbackMessage ?: "Buffering stream…", color = Color(0xFFB4F0C0), fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    if (candidates.size > 1) {
                        Button(
                            onClick = { showSourceSelector = true },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF20292D)),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("Switch Quality / Source (${candidateIndex + 1}/${candidates.size})", color = Color(0xFFB4F0C0), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = showPlaybackChrome,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(240)),
        ) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xCC101316)).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackArrowButton(onBack)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stream.addonName, color = Color(0xFFB4F0C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(stream.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { showSourceSelector = true },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF20292D)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Quality / Sources", color = Color(0xFFB4F0C0), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        playbackError?.let { error ->
            Text(error, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xE6101316)).padding(18.dp), color = Color(0xFFFFB4AB), fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }

        if (showSourceSelector) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showSourceSelector = false },
                containerColor = Color(0xFF171D21),
                title = { Text("Quality & Sources", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        candidates.forEachIndexed { idx, cand ->
                            val isSelected = idx == candidateIndex
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) Color(0xFF1E3A2A) else Color(0xFF20292D))
                                    .clickable {
                                        candidateIndex = idx
                                        showSourceSelector = false
                                        useVlcFallback = false
                                        playbackError = null
                                        torrentSession?.close()
                                        torrentSession = null
                                    }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(cand.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(3.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        cand.resolution?.let { Text(it, color = Color(0xFFB4F0C0), fontSize = 11.sp) }
                                        cand.seeders?.let { Text("$it seeders", color = Color(0xFF9BA5AA), fontSize = 11.sp) }
                                        cand.fileSizeMb?.let { sz -> Text("${String.format(Locale.ROOT, "%.1f", sz / 1024f)} GB", color = Color(0xFF9BA5AA), fontSize = 11.sp) }
                                    }
                                }
                                if (isSelected) {
                                    Text("ACTIVE", color = Color(0xFFB4F0C0), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { showSourceSelector = false }) { Text("Close") }
                },
            )
        }
    }
}

private data class VlcPlayback(val libVlc: LibVLC, val player: VlcMediaPlayer)

@Composable
private fun VlcFallbackPlayer(mediaUrl: String, requestHeaders: Map<String, String>, onChromeChanged: (Boolean) -> Unit) {
    val context = LocalContext.current
    val playback = remember(mediaUrl, requestHeaders) {
        runCatching {
            val libVlc = LibVLC(context, arrayListOf("--network-caching=3000", "--audio-time-stretch"))
            try {
                VlcPlayback(libVlc, VlcMediaPlayer(libVlc))
            } catch (error: Throwable) {
                libVlc.release()
                throw error
            }
        }.getOrNull()
    }
    if (playback == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("The compatibility decoder could not start on this device.", color = Color(0xFFFFB4AB), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        return
    }

    val vlcPlayer = playback.player
    var isPlaying by remember(playback) { mutableStateOf(false) }
    var positionMs by remember(playback) { mutableStateOf(0L) }
    var durationMs by remember(playback) { mutableStateOf(0L) }
    var audioTracks by remember(playback) { mutableStateOf(emptyList<VlcMediaPlayer.TrackDescription>()) }
    var dragging by remember(playback) { mutableStateOf(false) }
    var showControls by remember(playback) { mutableStateOf(false) }
    var interactionVersion by remember(playback) { mutableIntStateOf(0) }

    LaunchedEffect(playback) {
        while (true) {
            isPlaying = vlcPlayer.isPlaying
            durationMs = vlcPlayer.length.coerceAtLeast(0L)
            if (!dragging) positionMs = vlcPlayer.time.coerceAtLeast(0L)
            audioTracks = vlcPlayer.audioTracks?.filter { it.id >= 0 }.orEmpty()
            delay(500)
        }
    }
    LaunchedEffect(showControls, interactionVersion) {
        onChromeChanged(showControls)
        if (showControls) {
            delay(4_000)
            showControls = false
        }
    }
    DisposableEffect(playback) {
        onDispose {
            runCatching { vlcPlayer.stop() }
            runCatching { vlcPlayer.detachViews() }
            runCatching { vlcPlayer.release() }
            runCatching { playback.libVlc.release() }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                VLCVideoLayout(viewContext).apply {
                    keepScreenOn = true
                    vlcPlayer.attachViews(this, null, false, false)
                    val media = Media(playback.libVlc, Uri.parse(mediaUrl))
                    requestHeaders.forEach { (name, value) ->
                        when (name.lowercase(Locale.ROOT)) {
                            "user-agent" -> media.addOption(":http-user-agent=$value")
                            "referer", "referrer" -> media.addOption(":http-referrer=$value")
                        }
                    }
                    vlcPlayer.media = media
                    media.release()
                    vlcPlayer.play()
                }
            },
        )
        Box(Modifier.fillMaxSize().clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
        ) {
            showControls = !showControls
            interactionVersion++
        })
        AnimatedVisibility(
            visible = showControls,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(240)),
        ) {
            Column(
                Modifier.fillMaxWidth().background(Color(0xD9101316)).padding(horizontal = 14.dp, vertical = 8.dp)
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) { interactionVersion++ },
            ) {
                Slider(
                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                    onValueChange = { value -> dragging = true; positionMs = value.toLong(); interactionVersion++ },
                    onValueChangeFinished = { vlcPlayer.time = positionMs; dragging = false },
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${formatPlaybackTime(positionMs)} / ${formatPlaybackTime(durationMs)}", color = Color.White, fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { vlcPlayer.time = (vlcPlayer.time - 10_000L).coerceAtLeast(0L); interactionVersion++ }) { Text("−10s") }
                    Button(onClick = { if (vlcPlayer.isPlaying) vlcPlayer.pause() else vlcPlayer.play(); interactionVersion++ }) { Text(if (isPlaying) "PAUSE" else "PLAY") }
                    Button(onClick = { vlcPlayer.time = (vlcPlayer.time + 10_000L).coerceAtMost(durationMs); interactionVersion++ }) { Text("+10s") }
                    if (audioTracks.isNotEmpty()) {
                        var selectedAudio by remember(playback) { mutableIntStateOf(vlcPlayer.audioTrack) }
                        Button(onClick = {
                            val ids = audioTracks.map { it.id }
                            val nextIndex = (ids.indexOf(selectedAudio) + 1).mod(ids.size)
                            selectedAudio = ids[nextIndex]
                            vlcPlayer.setAudioTrack(selectedAudio)
                            interactionVersion++
                        }) { Text("AUDIO") }
                    }
                }
            }
        }
    }
}

private fun formatPlaybackTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1_000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}



@Composable
private fun BackArrowButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.size(46.dp).onFocusChanged { focused = it.isFocused }.focusable().clickable(onClick = onClick)
            .clip(RoundedCornerShape(23.dp))
            .background(Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Text("←", color = if (focused) Color.White else Color(0xFFB4F0C0), fontSize = 25.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun FocusButton(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.onFocusChanged { focused = it.isFocused }.focusable().clickable(onClick = onClick)
            .clip(RoundedCornerShape(10.dp)).background(if (focused) Color.White else Color(0xFFB4F0C0))
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color(0xFF111719), fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}
