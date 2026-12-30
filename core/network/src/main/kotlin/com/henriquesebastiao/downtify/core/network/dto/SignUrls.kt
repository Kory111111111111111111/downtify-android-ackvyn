package com.henriquesebastiao.downtify.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SignUrlItem(val path: String, val params: Map<String, String> = emptyMap())

@Serializable
data class SignUrlsRequest(val items: List<SignUrlItem>, val ttl: Int)

@Serializable
data class SignUrlsResponse(val urls: List<String>, @SerialName("expires_at") val expiresAt: Long)
