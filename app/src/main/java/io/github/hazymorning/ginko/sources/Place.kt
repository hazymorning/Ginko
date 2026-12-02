package io.github.hazymorning.ginko.sources

import kotlinx.serialization.Serializable

@Serializable
data class Place(val name: String, val latitude: Double, val longitude: Double, val region: String? = null)
