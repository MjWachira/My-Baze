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
)

data class CatalogSection(val title: String, val movies: List<Movie>)
