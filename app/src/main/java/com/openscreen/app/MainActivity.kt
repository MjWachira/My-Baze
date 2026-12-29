package com.mybaze.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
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

@Composable
private fun MyBazeApp(onInitialLoadFinished: () -> Unit) {
    var movieSections by remember { mutableStateOf(emptyList<CatalogSection>()) }
    var seriesSections by remember { mutableStateOf(emptyList<CatalogSection>()) }
    var activeTab by remember { mutableStateOf(CatalogTab.All) }
    var selected by remember { mutableStateOf<Movie?>(null) }
    var detailMovie by remember { mutableStateOf<Movie?>(null) }
    var showAddons by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var reloadVersion by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(emptyList<Movie>()) }
    var searching by remember { mutableStateOf(false) }
    val token = BuildConfig.TMDB_READ_ACCESS_TOKEN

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
            val sections = sectionsForTab(activeTab, movieSections, seriesSections)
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

    LaunchedEffect(token, reloadVersion) {
        loadCatalog()
        onInitialLoadFinished()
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
    BackHandler(enabled = detailMovie != null) { detailMovie = null }

    MaterialTheme {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF101316)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val compact = maxWidth < 600.dp
                val currentDetail = detailMovie
                val pageKey = when {
                    showAbout -> "about"
                    showAddons -> "addons"
                    currentDetail != null -> "detail-${currentDetail.type}-${currentDetail.id}"
                    else -> "browse"
                }
                AnimatedContent(
                    targetState = pageKey,
                    transitionSpec = {
                        (fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(420, easing = FastOutSlowInEasing)) { it / 24 }) togetherWith
                            (fadeOut(tween(300, easing = FastOutSlowInEasing)) +
                                slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { -it / 24 })
                    },
                    label = "page-transition",
                ) { page ->
                    when {
                        page == "about" -> AboutAppScreen(compact) { showAbout = false }
                        page == "addons" -> AddonsScreen(compact) { showAddons = false }
                        page.startsWith("detail-") && detailMovie != null -> MovieDetails(detailMovie!!, compact) { detailMovie = null }
                        else -> {
                            BrowseScreen(
                                compact = compact,
                                sections = sectionsForTab(activeTab, movieSections, seriesSections),
                                activeTab = activeTab,
                                selected = selected,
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
                                    val sections = sectionsForTab(tab, movieSections, seriesSections)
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
                                        val sections = sectionsForTab(tab, movieSections, seriesSections)
                                        selected = sections.firstOrNull()?.movies?.firstOrNull()
                                        showMenu = false
                                    },
                                    onAddons = { showMenu = false; showAddons = true },
                                    onAbout = { showMenu = false; showAbout = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun sectionsForTab(
    tab: CatalogTab,
    movieSections: List<CatalogSection>,
    seriesSections: List<CatalogSection>,
): List<CatalogSection> = when (tab) {
    CatalogTab.All -> listOfNotNull(
        movieSections.firstOrNull { it.title == "Popular" }?.copy(title = "Popular Movies"),
        seriesSections.firstOrNull { it.title == "Popular Series" },
    )
    CatalogTab.Movies -> movieSections
    CatalogTab.Series -> seriesSections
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
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 18.dp else 28.dp, vertical = if (compact) 14.dp else 22.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("☰", Modifier.clickable(onClick = onOpenMenu).padding(end = 7.dp), color = Color(0xFFB4F0C0), fontSize = 24.sp)
                Text("MY ", color = Color(0xFFB4F0C0), fontWeight = FontWeight.Black, fontSize = if (compact) 16.sp else 20.sp, letterSpacing = 1.5.sp)
                Text("BAZE", color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (compact) 16.sp else 20.sp, letterSpacing = 1.5.sp)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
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
                modifier = Modifier.width(if (searchExpanded) { if (compact) 158.dp else 240.dp } else 42.dp)
                    .animateContentSize(animationSpec = tween(360, easing = FastOutSlowInEasing)),
            )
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
    onAbout: () -> Unit,
) {
    Row(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f))) {
        Column(
            Modifier.width(if (compact) 280.dp else 360.dp).fillMaxSize()
                .background(Color(0xFF171D21)).padding(horizontal = 22.dp, vertical = 26.dp),
        ) {
            Text("MY BAZE", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Spacer(Modifier.height(28.dp))
            DrawerItem("All", onClose) { onChooseTab(CatalogTab.All) }
            DrawerItem("Movies", onClose) { onChooseTab(CatalogTab.Movies) }
            DrawerItem("Series", onClose) { onChooseTab(CatalogTab.Series) }
            Spacer(Modifier.height(16.dp))
            DrawerItem("Add-ons", onClose, onAddons)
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
        Text("Playback sources are not connected yet.", color = Color(0xFFB4F0C0), fontSize = 14.sp)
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
                message = "Add-on saved. Catalog and playback integration is not connected yet."
            }
        }) { Text("ADD ADD-ON") }
        message?.let { Text(it, color = Color(0xFFB4F0C0), modifier = Modifier.padding(top = 10.dp)) }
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
private fun MovieDetails(movie: Movie, compact: Boolean, onBack: () -> Unit) {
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
                    Spacer(Modifier.height(8.dp))
                    Text(movie.title, color = Color.White, fontSize = if (compact) 32.sp else 52.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 20.dp else 48.dp, vertical = 22.dp)) {
            Text("Overview", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(movie.description.ifBlank { "No overview is available for this title yet." }, color = Color(0xFFD0D7DA), fontSize = if (compact) 14.sp else 17.sp)
            Spacer(Modifier.height(20.dp))
            Text("Playback source not connected yet.", color = Color(0xFFB4F0C0), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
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
