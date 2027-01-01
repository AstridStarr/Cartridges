// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.ui.components

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.astridstarr.cartridges.R
import io.github.astridstarr.cartridges.data.remote.DirectIgdbException
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestratorException
import io.github.astridstarr.cartridges.data.remote.ProxyIgdbException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.serialization.SerializationException

/**
 * A localized user-facing message backed by a string resource.
 *
 * ViewModels expose [UiText] instead of raw exception messages or hardcoded
 * English strings so screens can resolve them with the active configuration.
 */
sealed interface UiText {
    data class StringResource(
        @param:StringRes val resId: Int,
        val args: List<Any> = emptyList()
    ) : UiText

    data class Literal(val text: String) : UiText
}

fun uiText(@StringRes resId: Int, vararg args: Any): UiText =
    UiText.StringResource(resId = resId, args = args.toList())

@Composable
fun UiText.asString(): String = when (this) {
    is UiText.StringResource -> stringResource(resId, *args.toTypedArray())
    is UiText.Literal -> text
}

fun UiText.asString(context: Context): String = when (this) {
    is UiText.StringResource -> context.getString(resId, *args.toTypedArray())
    is UiText.Literal -> text
}

/**
 * Converts a thrown exception into a human-readable localized message.
 * Technical exception details are never shown to the user.
 */
fun mapThrowableToUiText(
    error: Throwable,
    @StringRes fallbackResId: Int
): UiText = mapThrowableInternal(error, fallbackResId, depth = 0)

private fun mapThrowableInternal(
    error: Throwable,
    @StringRes fallbackResId: Int,
    depth: Int
): UiText {
    if (depth > 6) return UiText.StringResource(fallbackResId)
    return when (error) {
        is MetadataOrchestratorException -> mapOrchestratorException(error, fallbackResId, depth)
        is DirectIgdbException -> mapDirectIgdbException(error, fallbackResId, depth)
        is ProxyIgdbException -> mapProxyIgdbException(error, fallbackResId, depth)
        is SocketTimeoutException -> UiText.StringResource(R.string.error_timeout)
        is UnknownHostException, is ConnectException, is NoRouteToHostException,
        is SocketException -> UiText.StringResource(R.string.error_network_unavailable)
        is SSLException -> UiText.StringResource(R.string.error_secure_connection)
        is SerializationException -> UiText.StringResource(R.string.error_invalid_response)
        is SecurityException -> UiText.StringResource(R.string.error_permission_denied)
        is IOException -> mapIOException(error, fallbackResId, depth)
        else -> UiText.StringResource(fallbackResId)
    }
}

private fun mapOrchestratorException(
    error: MetadataOrchestratorException,
    @StringRes fallbackResId: Int,
    depth: Int
): UiText {
    val technical = error.failures.joinToString(separator = " ") { it.message }
    when {
        technical.contains("Twitch Client ID", ignoreCase = true) ||
            technical.contains("Client Secret", ignoreCase = true) ||
            technical.contains("BYOK", ignoreCase = true) ->
            return UiText.StringResource(R.string.error_byok_required)

        technical.contains("Custom Proxy", ignoreCase = true) ||
            technical.contains("Worker URL", ignoreCase = true) ||
            technical.contains("proxy base URL", ignoreCase = true) ||
            technical.contains("proxy URL", ignoreCase = true) ->
            return UiText.StringResource(R.string.error_proxy_config)

        technical.contains("Invalid base URL", ignoreCase = true) ->
            return UiText.StringResource(R.string.error_byok_config)
    }
    val failure = error.failures.lastOrNull()
    val cause = failure?.cause
    if (cause != null && cause !== error) {
        return mapThrowableInternal(cause, fallbackResId, depth + 1)
    }
    return UiText.StringResource(fallbackResId)
}

private fun mapDirectIgdbException(
    error: DirectIgdbException,
    @StringRes fallbackResId: Int,
    depth: Int
): UiText {
    val message = error.message.orEmpty()
    return when {
        error.statusCode == 400 || error.statusCode == 401 || error.statusCode == 403 ->
            UiText.StringResource(R.string.error_igdb_auth)

        error.statusCode == 429 ->
            UiText.StringResource(R.string.error_rate_limited)

        error.statusCode != null && error.statusCode in 500..599 ->
            UiText.StringResource(R.string.error_server)

        message.contains("Twitch Client ID", ignoreCase = true) ||
            message.contains("Client Secret", ignoreCase = true) ->
            UiText.StringResource(R.string.error_byok_required)

        message.contains("Invalid base URL", ignoreCase = true) ->
            UiText.StringResource(R.string.error_igdb_config)

        message.contains("Malformed", ignoreCase = true) ||
            message.contains("JSON", ignoreCase = true) ||
            message.contains("empty response", ignoreCase = true) ->
            UiText.StringResource(R.string.error_invalid_response)

        else -> mapCauseOrFallback(error, fallbackResId, depth)
    }
}

private fun mapProxyIgdbException(
    error: ProxyIgdbException,
    @StringRes fallbackResId: Int,
    depth: Int
): UiText {
    val message = error.message.orEmpty()
    return when {
        message.contains("Invalid proxy base URL", ignoreCase = true) ->
            UiText.StringResource(R.string.error_proxy_config)

        error.statusCode == 429 ->
            UiText.StringResource(R.string.error_rate_limited)

        error.statusCode != null && error.statusCode in 500..599 ->
            UiText.StringResource(R.string.error_server)

        message.contains("Malformed", ignoreCase = true) ||
            message.contains("JSON", ignoreCase = true) ||
            message.contains("empty response", ignoreCase = true) ->
            UiText.StringResource(R.string.error_invalid_response)

        else -> mapCauseOrFallback(error, fallbackResId, depth)
    }
}

private fun mapCauseOrFallback(
    error: Throwable,
    @StringRes fallbackResId: Int,
    depth: Int
): UiText {
    val cause = error.cause
    if (cause != null && cause !== error) {
        return mapThrowableInternal(cause, fallbackResId, depth + 1)
    }
    return if (error is IOException) {
        mapIOException(error, fallbackResId, depth + 1)
    } else {
        UiText.StringResource(fallbackResId)
    }
}

private fun mapIOException(
    error: IOException,
    @StringRes fallbackResId: Int,
    depth: Int
): UiText {
    val cause = error.cause
    if (cause != null && cause !== error) {
        return mapThrowableInternal(cause, fallbackResId, depth + 1)
    }
    return when (error) {
        is SocketTimeoutException -> UiText.StringResource(R.string.error_timeout)
        is UnknownHostException, is ConnectException, is NoRouteToHostException,
        is SocketException -> UiText.StringResource(R.string.error_network_unavailable)
        else -> UiText.StringResource(fallbackResId)
    }
}
