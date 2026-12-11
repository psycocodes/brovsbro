package com.brovsbro.app.data.remote

import okhttp3.Interceptor
import okhttp3.Response

/** Marks a request that must not carry the session token (login, public catalog). Stripped before sending. */
const val NO_AUTH_HEADER = "X-No-Auth"

private const val BEARER = "Bearer "

/**
 * Adds `Authorization: Bearer <token>` from [tokenProvider] and reports a 401 on a request that
 * carried a token through [onUnauthorized] (with that token, so the receiver can ignore it if the
 * session has changed since). A request that already sets `Authorization` keeps it (used by
 * `POST /auth/logout` after the local session is gone); requests marked [NO_AUTH_HEADER] get no token
 * and never trigger [onUnauthorized].
 */
class AuthInterceptor(
    private val tokenProvider: () -> String?,
    private val onUnauthorized: (token: String) -> Unit,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder().removeHeader(NO_AUTH_HEADER)
        val token = when {
            original.header(NO_AUTH_HEADER) != null -> null
            original.header("Authorization") != null -> original.header("Authorization")!!.removePrefix(BEARER)
            else -> tokenProvider()?.also { builder.header("Authorization", BEARER + it) }
        }
        val response = chain.proceed(builder.build())
        if (response.code == 401 && token != null) onUnauthorized(token)
        return response
    }
}
