package dev.opendungeon.core.network

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.network.dto.ErrorDto
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

class DataErrorsTest {

    @Test
    fun `key, credit and rate statuses keep their meaning`() {
        assertEquals(DataError.Unauthorized("gone"), dataErrorOf(401, "gone"))
        assertEquals(DataError.InsufficientCredits("broke"), dataErrorOf(402, "broke"))
        assertEquals(DataError.RateLimited("slow down"), dataErrorOf(429, "slow down"))
    }

    @Test
    fun `any other status is a remote failure with its status`() {
        assertEquals(DataError.Remote(503, "down"), dataErrorOf(503, "down"))
    }

    @Test
    fun `a failed call reads as what went wrong`() {
        assertEquals(DataError.Network, NetworkError.Transport(IOException()).toDataError())
        assertEquals(DataError.UnexpectedResponse, NetworkError.Decoding(IllegalStateException()).toDataError())
        assertEquals(DataError.Remote(500, ""), NetworkError.Http(500, body = null).toDataError())
        assertEquals(
            DataError.Unauthorized("no such key"),
            NetworkError.Http(401, ErrorDto(code = 401, message = "no such key")).toDataError(),
        )
    }
}
