package io.github.hazymorning.ginko.sources

import kotlinx.serialization.Serializable

/** The place weather widgets show, chosen in the settings. */
@Serializable
data class Place(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    /** Region and country, to tell places of the same name apart in the search results. */
    val region: String? = null,
)
