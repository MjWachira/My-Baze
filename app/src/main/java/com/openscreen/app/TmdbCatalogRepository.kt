package com.mybaze.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class TmdbCatalogRepository(private val readAccessToken: String) {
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
                    ))
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun movieSections(): List<CatalogSection> = coroutineScope {
        val nowPlaying = async(Dispatchers.IO) { fetchMedia("movie/now_playing", isSeries = false) }
        val upcoming = async(Dispatchers.IO) { fetchMedia("movie/upcoming", isSeries = false) }
        val popular = async(Dispatchers.IO) { fetchMedia("movie/popular", isSeries = false) }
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
        val popular = async(Dispatchers.IO) { fetchMedia("tv/popular", isSeries = true) }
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

    private suspend fun fetchMedia(endpoint: String, isSeries: Boolean): List<Movie> = withContext(Dispatchers.IO) {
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
