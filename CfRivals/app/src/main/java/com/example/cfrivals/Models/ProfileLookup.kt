package com.example.cfrivals.Models

import com.example.cfrivals.Models.ProfileResult.Problem
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.MalformedJsonException
import java.io.EOFException
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import retrofit2.Response

internal sealed interface ProfileResult {
    data class Verified(val owner: String, val rival: String?) : ProfileResult

    enum class Problem : ProfileResult {
        OWNER_REQUIRED, OWNER_SINGLE, RIVAL_SINGLE, SAME,
        OWNER_MISSING, RIVAL_MISSING, OFFLINE, UNAVAILABLE
    }
}

private val missingUser = Regex(
    """(?:handles?:\s*)?User with handle (\S+) not found\.?""", RegexOption.IGNORE_CASE
)

/** Validate one draft without changing the profile. Only a complete match can start practice. */
internal suspend fun lookupProfile(
    owner: String,
    rival: String,
    request: suspend (String) -> Response<CFResponse<User>>
): ProfileResult {
    fun invalid(value: String) = value.any { it == ';' || it.isWhitespace() || it.isISOControl() }
    val mine = owner.trim()
    val other = rival.trim()
    if (mine.isEmpty()) return Problem.OWNER_REQUIRED
    if (invalid(mine)) return Problem.OWNER_SINGLE
    if (invalid(other)) return Problem.RIVAL_SINGLE
    if (mine.equals(other, ignoreCase = true)) return Problem.SAME

    val handles = listOf(mine, other).filter { it.isNotEmpty() }
    val response = try {
        request(handles.joinToString(";"))
    } catch (_: JsonParseException) {
        return Problem.UNAVAILABLE
    } catch (e: IOException) {
        currentCoroutineContext().ensureActive()
        return if (e is MalformedJsonException || e is EOFException) Problem.UNAVAILABLE else Problem.OFFLINE
    }
    currentCoroutineContext().ensureActive()
    val body = response.body()
    if (!response.isSuccessful || body?.status != "OK") {
        // A failed batch does not tell us which field to correct unless it names that handle.
        val failure = if (response.isSuccessful) body else response.readFailure()
        if (failure?.status != "FAILED" || !failure.result.isNullOrEmpty()) return Problem.UNAVAILABLE
        val name = missingUser.matchEntire(failure.comment.orEmpty().trim())?.groupValues?.get(1)
            ?: return Problem.UNAVAILABLE
        return when {
            name.equals(mine, ignoreCase = true) -> Problem.OWNER_MISSING
            name.equals(other, ignoreCase = true) -> Problem.RIVAL_MISSING
            else -> Problem.UNAVAILABLE
        }
    }

    // JSON can contain null entries even though User is declared non-null.
    val rows: List<User?> = body.result ?: return Problem.UNAVAILABLE
    if (rows.size != handles.size) return Problem.UNAVAILABLE
    val canonical = handles.map { input ->
        rows.singleOrNull { it?.handle.equals(input, ignoreCase = true) }?.handle
            ?: return Problem.UNAVAILABLE
    }
    return ProfileResult.Verified(canonical.first(), canonical.getOrNull(1))
}

/** Retrofit keeps HTTP 400 error details separate from its typed success body. */
private fun Response<CFResponse<User>>.readFailure(): CFResponse<*>? = errorBody()?.use { error ->
    if (code() != 400 || error.contentLength() !in 1L..4096L) return null
    try {
        val reader = JsonReader(error.charStream())
        val payload = Gson().getAdapter(CFResponse::class.java).read(reader)
        payload?.takeIf { reader.peek() == JsonToken.END_DOCUMENT }
    } catch (_: IOException) {
        null
    } catch (_: JsonParseException) {
        null
    }
}
