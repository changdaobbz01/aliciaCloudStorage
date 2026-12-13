package com.alicia.cloudstorage.phone.ui

internal data class AuthSession(
    val token: String,
    val refreshToken: String?,
    val baseUrl: String,
)
