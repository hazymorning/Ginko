package io.github.hazymorning.ginko.ha

import android.content.Context
import io.github.hazymorning.ginko.R

/** User-facing description of a Home Assistant error; never contains the token. */
object HaErrorText {
    fun of(context: Context, error: HaError): String = when (error) {
        is HaError.Unreachable -> context.getString(R.string.ha_error_unreachable, error.detail)
        HaError.LocalNetworkDenied -> context.getString(R.string.ha_error_local_network)
        HaError.Unauthorized -> context.getString(R.string.ha_error_unauthorized)
        HaError.NotAdmin -> context.getString(R.string.ha_error_not_admin)
        is HaError.Template -> context.getString(R.string.ha_error_template, error.message)
        is HaError.Http -> context.getString(R.string.ha_error_http, error.code)
        HaError.UnexpectedAnswer -> context.getString(R.string.ha_error_unexpected)
        is HaError.Rejected -> context.getString(R.string.ha_error_rejected, error.message)
        is HaError.PlainHttpRefused -> context.getString(R.string.ha_error_plain_http, error.host, error.address)
    }
}
