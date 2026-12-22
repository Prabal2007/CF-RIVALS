package com.example.cfrivals.Models

import com.example.cfrivals.Api.CodeforcesClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Keep only the confirmed comparison and practice list, never two users' full histories. */
internal data class PairedSnapshot(val me: User, val rival: User, val solves: PairedSolves)

/** Access on the main dispatcher. Clearing the session or starting a new read invalidates older responses. */
internal object CFSessionCache {
    private var snapshot: PairedSnapshot? = null
    private var generation = 0L

    fun get(owner: String, other: String) = snapshot?.takeIf {
        it.me.handle.equals(owner, ignoreCase = true) && it.rival.handle.equals(other, ignoreCase = true)
    }

    fun save(complete: PairedSnapshot) {
        generation++
        snapshot = complete
    }

    fun clear() {
        generation++
        snapshot = null
    }

    suspend fun read(
        profile: PracticeProfile,
        refresh: Boolean,
        client: () -> CodeforcesClient,
        worker: CoroutineDispatcher,
        current: () -> Boolean = { true }
    ): PairedSnapshot {
        val owner = requireNotNull(profile.handle)
        val other = requireNotNull(profile.rival)
        require(profile.isPair && !owner.equals(other, ignoreCase = true))
        if (!refresh) get(owner, other)?.let { return it }

        val stamp = ++generation
        suspend fun checkActive() {
            currentCoroutineContext().ensureActive()
            if (stamp != generation || !current()) throw CancellationException()
        }

        // Home and Battle Log share the same paced reader regardless of which tab opens first.
        val api = client()
        val response = api.getUsers("$owner;$other")
        checkActive()
        val body = response.body()
        check(response.isSuccessful && body?.status == "OK")
        val rows: List<User?> = requireNotNull(body?.result)
        check(rows.size == 2)
        fun matching(handle: String) = requireNotNull(rows.singleOrNull {
            it?.handle.equals(handle, ignoreCase = true)
        })
        val me = matching(owner)
        val rival = matching(other)

        val mine = api.getSubmissionHistory(me.handle)
        checkActive()
        val theirs = api.getSubmissionHistory(rival.handle)
        checkActive()
        val catalog = if (mine.isEmpty() && theirs.isEmpty()) emptyList() else {
            api.getRegularContests().also { check(it.isNotEmpty()) }
        }
        checkActive()
        val checkedAt = System.currentTimeMillis() / 1000
        val solves = withContext(worker) {
            PairedSolves.from(me.handle, rival.handle, mine, theirs, catalog, checkedAt)
        }
        checkActive()
        return PairedSnapshot(me, rival, solves).also(::save)
    }
}
