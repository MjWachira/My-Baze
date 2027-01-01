package com.mybaze.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class TmdbCatalogRepository(private val readAccessToken: String) {
    suspend fun externalImdbId(movie: Movie): String? = withContext(Dispatchers.IO) {
        val mediaType = if (movie.type == "TV Series") "tv" else "movie"
        val connection = URL("https://api.themoviedb.org/3/$mediaType/${movie.id}/external_ids")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 12_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("Authorization", "Bearer $readAccessToken")
            connection.setRequestProperty("accept", "application/json")
            if (connection.responseCode !in 200..299) return@withContext null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body).optString("imdb_id").takeUnless { it.isBlank() || it == "null" }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun search(query: String): List<Movie> = withContext(Dispatchers.IO) {
        val encoded = java.net.URLEncoder.encode(query, Charsets.UTF_8.name())
        val connection = URL("https://api.themoviedb.org/3/search/multi?query=$encoded&include_adult=false&language=en-US&page=1")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Authorization", "Bearer $readAccessToken")
            connection.setRequestProperty("accept", "application/json")
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                .bufferedReader().use { it.readText() }
            if (status !in 200..299) error("TMDB search failed (HTTP $status). Check the read access token.")
            val results = JSONObject(body).getJSONArray("results")
            buildList {
                for (index in 0 until results.length()) {
                    val item = results.getJSONObject(index)
                    val mediaType = item.optString("media_type")
                    if (mediaType != "movie" && mediaType != "tv") continue
                    val isSeries = mediaType == "tv"
                    val date = item.optString(if (isSeries) "first_air_date" else "release_date")
                    val posterPath = item.optString("poster_path").takeUnless { it.isBlank() || it == "null" }
                    val backdropPath = item.optString("backdrop_path").takeUnless { it.isBlank() || it == "null" }
                    val genres = item.optJSONArray("genre_ids")
                    add(Movie(
                        id = item.getInt("id"),
                        title = item.optString(if (isSeries) "name" else "title", "Untitled"),
                        year = date.takeIf { it.length >= 4 }?.take(4) ?: "—",
                        genre = if (genres != null && genres.length() > 0) genreName(genres.optInt(0), isSeries) else if (isSeries) "Series" else "Movie",
                        description = item.optString("overview", "No description available."),
                        posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                        backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" },
                        type = if (isSeries) "TV Series" else "Movie",
                        rating = item.optDouble("vote_average").takeIf { it > 0.0 },
                    ))
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun movieSections(): List<CatalogSection> = coroutineScope {
        val nowPlaying = async(Dispatchers.IO) { fetchMedia("movie/now_playing", isSeries = false, isInCinemas = true) }
        val upcoming = async(Dispatchers.IO) { fetchMedia("movie/upcoming", isSeries = false) }
        val popular = async(Dispatchers.IO) { fetchMedia("trending/movie/week", isSeries = false) }
        val topRated = async(Dispatchers.IO) { fetchMedia("movie/top_rated", isSeries = false) }
        listOf(
            CatalogSection("Popular", popular.await()),
            CatalogSection("In Cinemas", nowPlaying.await()),
            CatalogSection("Coming Soon", upcoming.await()),
            CatalogSection("Top Rated", topRated.await()),
        )
    }

    suspend fun seriesSections(): List<CatalogSection> = coroutineScope {
        val airingToday = async(Dispatchers.IO) { fetchMedia("tv/airing_today", isSeries = true) }
        val onTv = async(Dispatchers.IO) { fetchMedia("tv/on_the_air", isSeries = true) }
        val popular = async(Dispatchers.IO) { fetchMedia("trending/tv/week", isSeries = true) }
        val topRated = async(Dispatchers.IO) { fetchMedia("tv/top_rated", isSeries = true) }
        listOf(
            CatalogSection("Popular Series", popular.await()),
            CatalogSection("On TV", onTv.await()),
            CatalogSection("Airing Today", airingToday.await()),
            CatalogSection("Top Rated Series", topRated.await()),
        )
    }

    suspend fun allCatalogSections(): Pair<List<CatalogSection>, List<CatalogSection>> = coroutineScope {
        val movies = async { movieSections() }
        val series = async { seriesSections() }
        movies.await() to series.await()
    }

    suspend fun trailerUrl(movie: Movie): String? = withContext(Dispatchers.IO) {
        val mediaType = if (movie.type == "TV Series") "tv" else "movie"
        val connection = URL("https://api.themoviedb.org/3/$mediaType/${movie.id}/videos?language=en-US")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Authorization", "Bearer $readAccessToken")
            connection.setRequestProperty("accept", "application/json")
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                .bufferedReader().use { it.readText() }
            if (status !in 200..299) error("TMDB trailer lookup failed (HTTP $status).")

            val videos = JSONObject(body).optJSONArray("results") ?: return@withContext null
            val youtubeVideos = (0 until videos.length()).map { videos.getJSONObject(it) }
                .filter { it.optString("site") == "YouTube" && it.optString("key").isNotBlank() }
            val video = youtubeVideos.firstOrNull { it.optString("type") == "Trailer" && it.optBoolean("official") }
                ?: youtubeVideos.firstOrNull { it.optString("type") == "Trailer" }
                ?: youtubeVideos.firstOrNull { it.optString("type") == "Teaser" }
                ?: return@withContext null
            "https://www.youtube.com/watch?v=${video.getString("key")}"
        } finally {
            connection.disconnect()
        }
    }

    suspend fun tvSeasons(movie: Movie): List<TvSeason> {
        val root = requestJson("tv/${movie.id}?language=en-US")
        val seasons = root.optJSONArray("seasons") ?: return emptyList()
        return (0 until seasons.length()).map { seasons.getJSONObject(it) }
            .mapNotNull { season ->
                val count = season.optInt("episode_count")
                if (count <= 0) null else TvSeason(
                    number = season.optInt("season_number"),
                    name = season.optString("name", "Season ${season.optInt("season_number")}"),
                    episodeCount = count,
                )
            }
            .sortedBy { it.number }
    }

    suspend fun tvEpisodes(movie: Movie, seasonNumber: Int): List<TvEpisode> {
        val root = requestJson("tv/${movie.id}/season/$seasonNumber?language=en-US")
        val episodes = root.optJSONArray("episodes") ?: return emptyList()
        return (0 until episodes.length()).map { episodes.getJSONObject(it) }
            .map { episode ->
                val date = episode.optString("air_date")
                TvEpisode(
                    number = episode.optInt("episode_number"),
                    name = episode.optString("name", "Episode ${episode.optInt("episode_number")}"),
                    airDate = date.takeIf { it.length >= 4 } ?: "Date TBA",
                    overview = episode.optString("overview"),
                    stillUrl = episode.optString("still_path").takeUnless { it.isBlank() || it == "null" }
                        ?.let { "https://image.tmdb.org/t/p/w500$it" },
                    seasonNumber = seasonNumber,
                )
            }
    }

    private suspend fun requestJson(endpoint: String): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL("https://api.themoviedb.org/3/$endpoint")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Authorization", "Bearer $readAccessToken")
            connection.setRequestProperty("accept", "application/json")
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                .bufferedReader().use { it.readText() }
            if (status !in 200..299) error("TMDB request failed (HTTP $status).")
            JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun fetchMedia(endpoint: String, isSeries: Boolean, isInCinemas: Boolean = false): List<Movie> = withContext(Dispatchers.IO) {
        val connection = URL("https://api.themoviedb.org/3/$endpoint?language=en-US&page=1")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Authorization", "Bearer $readAccessToken")
            connection.setRequestProperty("accept", "application/json")

            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                .bufferedReader().use { it.readText() }
            if (status !in 200..299) error("TMDB request failed (HTTP $status). Check the read access token.")

            val results = JSONObject(body).getJSONArray("results")
            buildList {
                for (index in 0 until results.length()) {
                    val item = results.getJSONObject(index)
                    val releaseDate = item.optString(if (isSeries) "first_air_date" else "release_date")
                    val year = releaseDate.takeIf { it.length >= 4 }?.take(4) ?: "—"
                    val genreIds = item.optJSONArray("genre_ids")
                    val genre = if (genreIds != null && genreIds.length() > 0) {
                        genreName(genreIds.optInt(0), isSeries)
                    } else "Movie"
                    val posterPath = item.optString("poster_path").takeUnless { it.isBlank() || it == "null" }
                    val backdropPath = item.optString("backdrop_path").takeUnless { it.isBlank() || it == "null" }
                    add(
                        Movie(
                            id = item.getInt("id"),
                            title = item.optString(if (isSeries) "name" else "title", "Untitled"),
                            year = year,
                            genre = genre,
                            description = item.optString("overview", "No description available."),
                            posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                            backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" },
                            type = if (isSeries) "TV Series" else "Movie",
                            rating = item.optDouble("vote_average").takeIf { it > 0.0 },
                            isInCinemas = isInCinemas,
                        ),
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun genreName(id: Int, isSeries: Boolean): String = if (isSeries) when (id) {
        10759 -> "Action & Adventure"
        16 -> "Animation"
        35 -> "Comedy"
        80 -> "Crime"
        99 -> "Documentary"
        18 -> "Drama"
        10751 -> "Family"
        10762 -> "Kids"
        9648 -> "Mystery"
        10763 -> "News"
        10764 -> "Reality"
        10765 -> "Sci-Fi & Fantasy"
        10766 -> "Soap"
        10767 -> "Talk"
        10768 -> "War & Politics"
        37 -> "Western"
        else -> "Series"
    } else when (id) {
        28 -> "Action"
        12 -> "Adventure"
        16 -> "Animation"
        35 -> "Comedy"
        80 -> "Crime"
        99 -> "Documentary"
        18 -> "Drama"
        10751 -> "Family"
        14 -> "Fantasy"
        36 -> "History"
        27 -> "Horror"
        10402 -> "Music"
        9648 -> "Mystery"
        10749 -> "Romance"
        878 -> "Science Fiction"
        53 -> "Thriller"
        10752 -> "War"
        37 -> "Western"
        else -> "Movie"
    }
}
