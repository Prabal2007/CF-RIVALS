package com.example.cfrivals

import com.example.cfrivals.Models.CFResponse
import com.example.cfrivals.Models.ProfileResult.Problem
import com.example.cfrivals.Models.ProfileResult.Verified
import com.example.cfrivals.Models.User
import com.example.cfrivals.Models.lookupProfile
import com.google.gson.JsonSyntaxException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import retrofit2.Response

class ProfileLookupTest {
    private fun ok(vararg handles: String) = Response.success(
        CFResponse("OK", handles.map { User(it, 0, "", "") })
    )

    private fun failure(comment: String) = Response.success(CFResponse<User>("FAILED", comment = comment))

    private fun http(code: Int, body: String) = Response.error<CFResponse<User>>(code, body.toResponseBody())

    private val missing = """{"status":"FAILED","comment":"handles: User with handle LIN not found"}"""

    @Test fun invalidDraftsIdentifyTheFieldWithoutContactingCodeforces() = runBlocking {
        suspend fun check(owner: String, rival: String, expected: Problem) {
            assertEquals(expected, lookupProfile(owner, rival) { error("Unexpected network lookup") })
        }
        check(" \t", "Lin", Problem.OWNER_REQUIRED)
        check("Ada;Lin", "", Problem.OWNER_SINGLE)
        check("Ada Lovelace", "", Problem.OWNER_SINGLE)
        check("Ada", "Lin;Max", Problem.RIVAL_SINGLE)
        check("Ada", "Lin\nMax", Problem.RIVAL_SINGLE)
        check(" Ada ", "aDA ", Problem.SAME)
    }

    @Test fun emptyRivalMeansSoloAndPreservesCanonicalCase() = runBlocking {
        val result = lookupProfile(" ada_1 ", "\t") {
            assertEquals("ada_1", it)
            ok("Ada_1")
        }
        assertEquals(Verified("Ada_1", null), result)
    }

    @Test fun reorderedResultsAreResolvedAgainstOneBatchedRequest() = runBlocking {
        val requests = mutableListOf<String>()
        val result = lookupProfile(" ada ", " LIN ") {
            requests.add(it)
            ok("Lin", "Ada")
        }
        assertEquals(listOf("ada;LIN"), requests)
        assertEquals(Verified("Ada", "Lin"), result)
    }

    @Test fun incompleteDuplicateOrUnrelatedRowsCannotSwitchTheProfile() = runBlocking {
        for (reply in listOf(ok(), ok("Ada"), ok("Ada", "ADA"), ok("Ada", "Tim"), ok("Ada", "Lin", "Tim"))) {
            assertEquals(Problem.UNAVAILABLE, lookupProfile("Ada", "Lin") { reply })
        }
        assertEquals(Problem.UNAVAILABLE, lookupProfile("Ada", "") { Response.success(CFResponse("OK")) })
    }

    @Test fun onlyTheNamedHandleIsMarkedMissingForAnExplicitFailure() = runBlocking {
        val reply = failure("handles: User with handle aDA not found")
        assertEquals(Problem.OWNER_MISSING, lookupProfile("Ada", "Lin") { reply })
        assertEquals(Problem.RIVAL_MISSING, lookupProfile("Lin", "Ada") { reply })
        assertEquals(Problem.UNAVAILABLE, lookupProfile("Ada123", "Lin") { reply })
    }

    @Test fun badRequestCanIdentifyTheMissingRivalWithoutASecondCall() = runBlocking {
        assertEquals(Problem.RIVAL_MISSING, lookupProfile("Ada", "Lin") { http(400, missing) })
        assertEquals(Problem.OWNER_MISSING, lookupProfile("lin", "") { http(400, missing) })
        assertEquals(Problem.UNAVAILABLE, lookupProfile("Ada", "") { http(400, missing) })
    }

    @Test fun throttlingAndServerErrorsNeverBlameEitherHandle() = runBlocking {
        for (code in listOf(403, 429, 500, 503)) {
            assertEquals(Problem.UNAVAILABLE, lookupProfile("Ada", "Lin") { http(code, missing) })
        }
        for (comment in listOf("Call limit exceeded", "User not found", "User with handle Ada not found or busy")) {
            assertEquals(Problem.UNAVAILABLE, lookupProfile("Ada", "Lin") { failure(comment) })
        }
    }

    @Test fun malformedOrInconsistentResponsesOfferRetry() = runBlocking {
        for (body in listOf("", "<html>", "{", "[]", missing + missing, missing.replace("FAILED", "OK"))) {
            assertEquals(Problem.UNAVAILABLE, lookupProfile("Ada", "Lin") { http(400, body) })
        }
        assertEquals(Problem.UNAVAILABLE, lookupProfile("Ada", "Lin") { throw JsonSyntaxException("Invalid") })
    }

    @Test fun connectionFailureCanBeRetriedWithTheSameDraft() = runBlocking {
        assertEquals(Problem.OFFLINE, lookupProfile("ada", "lin") { throw IOException("Offline") })
        assertEquals(Verified("Ada", "Lin"), lookupProfile("ada", "lin") { ok("Ada", "Lin") })
    }

    @Test fun cancellationPropagatesWhenTheStudentLeaves() {
        assertThrows(CancellationException::class.java) {
            runBlocking { lookupProfile("Ada", "Lin") { throw CancellationException("Closed") } }
        }
    }
}
