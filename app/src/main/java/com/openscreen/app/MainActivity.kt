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

private enum class CatalogTab { All, Movies, Series }
private data class AppPage(
    val route: String,
    val movie: Movie? = null,
    val tab: CatalogTab = CatalogTab.All,
    val featuredMovie: Movie? = null,
    val stream: AddonStream? = null,
    val episode: EpisodeSelection? = null,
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
    var activeStream by remember { mutableStateOf<AddonStream?>(null) }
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
        val manifestUrls = addonPrefs.getStringSet("urls", emptySet()).orEmpty()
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
    BackHandler(enabled = detailMovie != null) { detailMovie = null }
    BackHandler(enabled = activeStream != null) { activeStream = null }
    BackHandler(enabled = selectedEpisode != null && activeStream == null) { selectedEpisode = null }

    MaterialTheme {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF101316)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val compact = maxWidth < 600.dp
                val currentDetail = detailMovie
                val targetPage = when {
                    activeStream != null -> AppPage("playback", stream = activeStream)
                    selectedEpisode != null -> AppPage("episode-sources", episode = selectedEpisode)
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
                        page.route == "playback" && page.stream != null -> PlaybackScreen(page.stream) { activeStream = null }
                        page.route == "episode-sources" && page.episode != null -> EpisodeSourcesScreen(
                            selection = page.episode,
                            compact = compact,
                            token = token,
                            addonManifestUrls = installedAddonUrls,
                            onBack = { selectedEpisode = null },
                            onPlayStream = { activeStream = it },
                        )
                        page.route == "about" -> AboutAppScreen(compact) { showAbout = false }
                        page.route == "addons" -> AddonsScreen(compact) { showAddons = false; addonReloadVersion++ }
                        page.route == "downloads" -> DownloadsScreen(compact, onBack = { showDownloads = false }) { title, filePath ->
                            activeStream = AddonStream("Downloaded", title, filePath, null, null, null, emptyList(), emptyMap(), null, true, null)
                        }
                        page.route == "detail" && page.movie != null -> MovieDetails(
                            movie = page.movie,
                            compact = compact,
                            token = token,
                            addonManifestUrls = installedAddonUrls,
                            onBack = { detailMovie = null },
                            onPlayStream = { activeStream = it },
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
        Button(onClick = {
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
        }) { Text("ADD ADD-ON") }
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
                Button(onClick = {
                    url = "https://torrentio.strem.fun/realdebrid=YOUR_API_KEY/manifest.json"
                    message = "Replace YOUR_API_KEY with your Real-Debrid API key, then tap ADD ADD-ON."
                }) { Text("Real-Debrid", fontSize = 11.sp) }
                Button(onClick = {
                    url = "https://torrentio.strem.fun/alldebrid=YOUR_API_KEY/manifest.json"
                    message = "Replace YOUR_API_KEY with your AllDebrid API key, then tap ADD ADD-ON."
                }) { Text("AllDebrid", fontSize = 11.sp) }
                Button(onClick = {
                    url = "https://torrentio.strem.fun/premiumize=YOUR_API_KEY/manifest.json"
                    message = "Replace YOUR_API_KEY with your Premiumize API key, then tap ADD ADD-ON."
                }) { Text("Premiumize", fontSize = 11.sp) }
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
                            Button(onClick = { onPlayFile(task.title, task.localFilePath!!) }) { Text("PLAY OFFLINE") }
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
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())) {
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
            Spacer(Modifier.height(18.dp))
            if (trailerUrl != null) {
                Text("Trailer", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                EmbeddedTrailer(trailerUrl!!, compact)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Open in YouTube",
                    Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(trailerUrl))) }.padding(vertical = 8.dp),
                    color = Color(0xFFB4F0C0), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                )
            } else if (trailerLoading) {
                Text("Finding trailer…", color = Color(0xFFB4F0C0), fontSize = 14.sp)
            } else {
                Text(trailerMessage ?: "No trailer is available for this title.", color = Color(0xFF9BA5AA), fontSize = 14.sp)
            }
            if (!isSeries) {
                Spacer(Modifier.height(22.dp))
                Text("Available sources", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                when {
                    streamsLoading -> Text("Checking your add-ons…", color = Color(0xFFB4F0C0), fontSize = 14.sp)
                    streamsMessage != null -> Text(streamsMessage.orEmpty(), color = Color(0xFF9BA5AA), fontSize = 14.sp)
                    else -> addonStreams.forEachIndexed { index, stream ->
                    Column(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1B2327)).padding(14.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(stream.addonName, color = Color(0xFFB4F0C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            if (index == 0) {
                                Text("★ TOP RECOMMENDED", color = Color(0xFFB4F0C0), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF1E3A2A)).padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(stream.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (stream.isDebrid) {
                                Text("⚡ DEBRID (INSTANT)", color = Color(0xFFB4F0C0), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF1B3B2B)).padding(horizontal = 7.dp, vertical = 3.dp))
                            }
                            stream.seeders?.let { seeders ->
                                val isHighSeeders = seeders >= 20
                                Text("👤 $seeders seeders", color = if (isHighSeeders) Color(0xFFB4F0C0) else Color(0xFFFFC107), fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF263238)).padding(horizontal = 7.dp, vertical = 3.dp))
                            }
                            stream.resolution?.let { res ->
                                Text("📺 $res", color = Color(0xFFD8E6E9), fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF2B373E)).padding(horizontal = 7.dp, vertical = 3.dp))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            when {
                                stream.url != null -> Button(onClick = { onPlayStream(stream) }) { Text("PLAY") }
                                stream.externalUrl != null -> Button(onClick = {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stream.externalUrl)))
                                }) { Text("OPEN SOURCE") }
                                stream.infoHash != null -> Button(onClick = { onPlayStream(stream) }) { Text("PLAY TORRENT") }
                            }
                            val downloadManager = remember(context) { TorrentDownloadManager.get(context) }
                            var downloadStarted by remember(stream) { mutableStateOf(false) }
                            Button(
                                onClick = {
                                    downloadManager.startDownload(stream)
                                    downloadStarted = stream.infoHash != null || stream.url != null
                                },
                                enabled = stream.infoHash != null || stream.url != null,
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF23353A)),
                            ) {
                                Text(if (downloadStarted) "DOWNLOADING..." else "DOWNLOAD", color = Color(0xFFB4F0C0))
                            }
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
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        stream.resolution?.let { Text(it, color = Color(0xFFD8E6E9), fontSize = 12.sp) }
                        stream.seeders?.let { Text("$it seeders", color = if (it >= 20) Color(0xFFB4F0C0) else Color(0xFFFFC107), fontSize = 12.sp) }
                        if (stream.isDebrid) Text("INSTANT", color = Color(0xFFB4F0C0), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        if (stream.url != null || stream.infoHash != null) {
                            Button(onClick = { onPlayStream(stream) }) { Text("PLAY") }
                            Button(onClick = { TorrentDownloadManager.get(context).startDownload(stream) }) { Text("DOWNLOAD") }
                        } else if (stream.externalUrl != null) {
                            Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stream.externalUrl))) }) { Text("OPEN SOURCE") }
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PlaybackScreen(stream: AddonStream, onBack: () -> Unit) {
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
    var playbackLandscape by remember(activity) { mutableStateOf(true) }
    var showPlaybackChrome by remember(stream) { mutableStateOf(false) }
    var torrentSession by remember(stream) { mutableStateOf<TorrentPlaybackSession?>(null) }
    var useVlcFallback by remember(stream) { mutableStateOf(false) }
    var torrentLoading by remember(stream) { mutableStateOf(stream.url == null && stream.infoHash != null) }
    var playbackMessage by remember(stream) {
        mutableStateOf(if (stream.url == null && stream.infoHash != null) "Preparing torrent stream…" else null)
    }
    val rawMediaUrl = if (stream.infoHash != null) torrentSession?.url else stream.url
    val mediaUrl = rawMediaUrl?.let { path ->
        when {
            path.startsWith("http://") || path.startsWith("https://") || path.startsWith("file://") || path.startsWith("content://") -> path
            else -> Uri.fromFile(java.io.File(path)).toString()
        }
    }
    var playbackError by remember(mediaUrl) { mutableStateOf<String?>(null) }
    LaunchedEffect(stream) {
        if (stream.url == null && stream.infoHash != null) {
            playbackMessage = "Connecting to torrent peers and loading metadata…"
            try {
                torrentSession = TorrentPlaybackEngine(context).start(stream) { status -> playbackMessage = status }
                torrentLoading = false
                playbackMessage = null
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                torrentLoading = false
                playbackMessage = error.message ?: "This torrent source could not be started."
            } catch (error: LinkageError) {
                torrentLoading = false
                playbackMessage = "The native playback engine could not start: ${error.message ?: "missing or incompatible native library"}"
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
            .setConnectTimeoutMs(30_000)
            .setReadTimeoutMs(120_000)
            .setDefaultRequestProperties(stream.requestHeaders)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 2_500, 5_000)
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
    val activePlayer = player
    DisposableEffect(activePlayer) {
        onDispose { activePlayer?.release() }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            useVlcFallback && mediaUrl != null -> VlcFallbackPlayer(mediaUrl, stream.requestHeaders) { showPlaybackChrome = it }
            player != null -> AndroidView(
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
            else -> Column(
                Modifier.fillMaxSize().background(Color(0xFF101316)).padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (torrentLoading) {
                    CircularProgressIndicator(color = Color(0xFFB4F0C0), strokeWidth = 3.dp)
                    Spacer(Modifier.height(18.dp))
                }
                Text(playbackMessage ?: "This source cannot be played.", color = Color(0xFFB4F0C0), fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
                Button(onClick = {
                    playbackLandscape = !playbackLandscape
                    activity?.requestedOrientation = if (playbackLandscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }) { Text("ROTATE") }
            }
        }
        playbackError?.let { error ->
            Text(error, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xE6101316)).padding(18.dp), color = Color(0xFFFFB4AB), fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
private fun EmbeddedTrailer(url: String, compact: Boolean) {
    val context = LocalContext.current
    val videoId = Uri.parse(url).getQueryParameter("v") ?: return
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(if (compact) 220.dp else 400.dp)
            .clip(RoundedCornerShape(14.dp)).background(Color.Black),
        factory = { viewContext ->
            WebView(viewContext).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = WebViewClient()
                val activity = context.findActivity()
                webChromeClient = activity?.let { FullscreenTrailerChromeClient(it) } ?: WebChromeClient()
                val html = """
                    <!doctype html>
                    <html style="width:100%;height:100%"><head><meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1"></head>
                    <body style="width:100%;height:100%;margin:0;background:#000;overflow:hidden">
                    <iframe src="https://www.youtube.com/embed/$videoId?playsinline=1&rel=0&modestbranding=1&enablejsapi=1&origin=https%3A%2F%2Fwww.youtube.com"
                      title="Movie trailer" style="position:absolute;top:0;left:0;width:100%;height:100%;border:0"
                      allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
                      referrerpolicy="strict-origin-when-cross-origin" allowfullscreen></iframe>
                    </body></html>
                """.trimIndent()
                loadDataWithBaseURL("https://www.youtube.com/", html, "text/html", "UTF-8", null)
            }
        },
        onRelease = { webView ->
            (webView.webChromeClient as? FullscreenTrailerChromeClient)?.exitFullscreen()
            webView.stopLoading()
            webView.destroy()
        },
    )
}

private class FullscreenTrailerChromeClient(private val activity: Activity) : WebChromeClient() {
    private var customView: View? = null
    private var customViewCallback: CustomViewCallback? = null
    private var previousSystemUiVisibility: Int = 0

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        if (customView != null) {
            callback.onCustomViewHidden()
            return
        }
        val decor = activity.window.decorView as ViewGroup
        customView = view
        customViewCallback = callback
        previousSystemUiVisibility = decor.systemUiVisibility
        @Suppress("DEPRECATION")
        run {
            decor.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                )
        }
        decor.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun onHideCustomView() = exitFullscreen()

    fun exitFullscreen() {
        val view = customView ?: return
        (activity.window.decorView as ViewGroup).removeView(view)
        @Suppress("DEPRECATION")
        run { activity.window.decorView.systemUiVisibility = previousSystemUiVisibility }
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }
}

private tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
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
