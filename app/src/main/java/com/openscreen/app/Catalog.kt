package com.mybaze.app

data class Movie(
    val id: Int,
    val title: String,
    val year: String,
    val genre: String,
    val description: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val type: String = "Movie",
    val rating: Double? = null,
    val sourceAddonManifest: String? = null,
    val sourceItemId: String? = null,
    val isInCinemas: Boolean = false,
)

data class CatalogSection(val title: String, val movies: List<Movie>)

data class TvSeason(val number: Int, val name: String, val episodeCount: Int)

data class TvEpisode(
    val number: Int,
    val name: String,
    val airDate: String,
    val overview: String,
    val stillUrl: String?,
    val seasonNumber: Int = 1,
)
