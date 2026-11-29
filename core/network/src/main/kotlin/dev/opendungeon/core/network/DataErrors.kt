package dev.opendungeon.core.network

import dev.opendungeon.core.model.DataError

/**
 * What a non-success status from OpenRouter means to the app, with the message from its error envelope. Status codes
 * are OpenRouter's wire protocol, so they are read here and nowhere above: features only ever see a [DataError].
 */
public fun dataErrorOf(status: Int, message: String): DataError = when (status) {
    UNAUTHORIZED -> DataError.Unauthorized(message)
    PAYMENT_REQUIRED -> DataError.InsufficientCredits(message)
    TOO_MANY_REQUESTS -> DataError.RateLimited(message)
    else -> DataError.Remote(status, message)
}

/** How a REST call's failure reads to the app. */
public fun NetworkError.toDataError(): DataError = when (this) {
    is NetworkError.Transport -> DataError.Network
    is NetworkError.Decoding -> DataError.UnexpectedResponse
    is NetworkError.Http -> dataErrorOf(status, body?.message.orEmpty())
}

private const val UNAUTHORIZED = 401
private const val PAYMENT_REQUIRED = 402
private const val TOO_MANY_REQUESTS = 429
