package com.brovsbro.app.data.remote

import java.io.IOException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/**
 * What an API call can fail with, before a repository maps it onto its own typed exception
 * (`AuthException`, `GroupException`, ...). Repositories never let this escape.
 */
sealed class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** A non-2xx answer. [code] is the contract's `error.code` (null if the body was not the usual envelope). */
    class Http(
        val status: Int,
        val code: String?,
        message: String,
        val retryAfterSeconds: Int? = null,
    ) : ApiException("HTTP $status ${code ?: ""} $message".trim())

    /** The server could not be reached or the answer could not be read. */
    class Io(cause: Throwable) : ApiException("Network error: ${cause.message}", cause)
}

/** Stable `error.code` values from the contract. */
object ErrorCodes {
    const val VALIDATION_ERROR = "VALIDATION_ERROR"
    const val UNAUTHORIZED = "UNAUTHORIZED"
    const val INVALID_CODE = "INVALID_CODE"
    const val FORBIDDEN = "FORBIDDEN"
    const val NOT_FOUND = "NOT_FOUND"
    const val RATE_LIMITED = "RATE_LIMITED"
    const val CHAT_LOCKED = "CHAT_LOCKED"
    const val INVALID_GOOGLE_TOKEN = "INVALID_GOOGLE_TOKEN"
    const val GOOGLE_NOT_CONFIGURED = "GOOGLE_NOT_CONFIGURED"
}

/**
 * Runs a Retrofit call and normalises failures: HTTP errors become [ApiException.Http] (with the
 * parsed `{error:{code,message}}` and `Retry-After`), IO and unreadable bodies become [ApiException.Io].
 * Coroutine cancellation passes through untouched.
 */
suspend fun <T> apiCall(block: suspend () -> T): T = try {
    block()
} catch (e: HttpException) {
    throw e.toApiException()
} catch (e: IOException) {
    throw ApiException.Io(e)
} catch (e: SerializationException) {
    // A 2xx body that does not match the contract is as unusable as a dropped connection.
    throw ApiException.Io(e)
}

private fun HttpException.toApiException(): ApiException.Http {
    val response = response()
    val error = try {
        response?.errorBody()?.string()?.let { ApiJson.decodeFromString<ErrorResponse>(it).error }
    } catch (_: Exception) {
        null
    }
    return ApiException.Http(
        status = code(),
        code = error?.code,
        message = error?.message ?: message(),
        retryAfterSeconds = response?.headers()?.get("Retry-After")?.trim()?.toIntOrNull(),
    )
}
