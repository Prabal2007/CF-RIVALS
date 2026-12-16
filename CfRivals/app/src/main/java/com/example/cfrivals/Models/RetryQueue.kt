package com.example.cfrivals.Models

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.MainThread
import com.google.gson.Gson

private fun ReviewedProblem.hasEvidenceFor(owner: String) = events.isNotEmpty() && events.all {
    it.author.isIndividualAttemptBy(owner) && it.contestId == problem.contestId &&
        it.problem.contestId == problem.contestId && it.problem.index == problem.index
}

/** The outcome, acceptance and check time are always the last verified record. */
data class SavedRetry(
    val contestId: Int,
    val index: String,
    val title: String,
    val roundName: String,
    val rating: Int?,
    val savedAt: Long,
    val checkedAt: Long,
    val outcome: ReviewOutcome = ReviewOutcome.OPEN,
    val acceptedAt: Long? = null,
    val uncertain: Boolean = false,
    val acceptedSubmissionId: Long? = null,
    // Earlier v1 records were all saved from the owner's contest review.
    val practice: Boolean = false
) {
    internal fun matches(id: Int, problemIndex: String) = contestId == id && index == problemIndex

    internal fun refreshed(task: ReviewedProblem?, owner: String, now: Long): SavedRetry {
        if (now < checkedAt) return this
        if (task == null || task.outcome == ReviewOutcome.UNCERTAIN ||
            !matches(task.problem.contestId, task.problem.index) || !task.hasEvidenceFor(owner)
        ) return copy(uncertain = true)

        val acceptance = task.firstInRound ?: task.firstAfter
        // A missing acceptance is not proof of a rejudge. Require the original ID with a
        // current final failure before reopening, unless another acceptance still proves a solve.
        if (acceptance == null && acceptedSubmissionId != null &&
            task.events.none { it.id == acceptedSubmissionId }
        ) return copy(uncertain = true)

        return copy(
            checkedAt = now,
            outcome = task.outcome,
            acceptedAt = acceptance?.creationTimeSeconds,
            acceptedSubmissionId = acceptance?.id,
            uncertain = false
        )
    }

    internal fun refreshedPractice(evidence: PracticeEvidence, owner: String): SavedRetry {
        if (evidence.checkedAt < checkedAt) return this
        val record = evidence.record(owner, contestId, index) ?: return copy(uncertain = true)
        val accepted = record.acceptance
        if (accepted == null && outcome != ReviewOutcome.OPEN) {
            // A vanished acceptance or a later failed attempt cannot establish a rejudge.
            if (acceptedSubmissionId == null || acceptedAt == null ||
                record.failures[acceptedSubmissionId] != acceptedAt
            ) return copy(uncertain = true)
        }
        return copy(
            checkedAt = evidence.checkedAt,
            outcome = when {
                accepted == null -> ReviewOutcome.OPEN
                accepted.author?.participantType == "CONTESTANT" -> ReviewOutcome.IN_ROUND
                else -> ReviewOutcome.LATER
            },
            acceptedAt = accepted?.creationTimeSeconds,
            acceptedSubmissionId = accepted?.id,
            uncertain = false
        )
    }
}

/** One versioned preference per practicing handle. The device-only demo has its own key. */
@MainThread
class RetryQueue internal constructor(
    profile: PracticeProfile,
    private val load: (String) -> String?,
    private val store: (String, String) -> Unit,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 }
) {
    constructor(context: Context, profile: PracticeProfile) :
        this(context.getSharedPreferences("saved_retries", Context.MODE_PRIVATE), profile)

    private constructor(prefs: SharedPreferences, profile: PracticeProfile) : this(
        profile,
        { key -> prefs.getString(key, null) },
        { key, value -> prefs.edit().putString(key, value).apply() }
    )

    private val handle = if (profile.demo) "demo" else profile.handle.orEmpty().trim().lowercase()
    private val key = if (profile.demo) "v1/demo" else "v1/handle/$handle"
    private val gson = Gson()

    fun read(): List<SavedRetry> = readForDisplay().orEmpty()

    fun save(round: ReviewedRound, task: ReviewedProblem, checkedAt: Long): Boolean {
        val problem = task.problem
        if (task.outcome != ReviewOutcome.OPEN || round.id != problem.contestId ||
            task !in round.problems || checkedAt < round.end || problem.index.isBlank() ||
            problem.name.isBlank() || round.name.isBlank() || !task.hasEvidenceFor(handle)
        ) return false
        return insert(SavedRetry(
            round.id, problem.index, problem.name, round.name, problem.rating, clock(), checkedAt
        ))
    }

    fun savePractice(evidence: PracticeEvidence, problem: Problem): Boolean {
        val record = evidence.open(handle, problem) ?: return false
        // Use the imported problem metadata even when this was opened through a different tag.
        val verified = record.problem
        return insert(SavedRetry(
            verified.contestId, verified.index, verified.name, record.roundName, verified.rating,
            clock(), evidence.checkedAt, practice = true
        ))
    }

    private fun insert(item: SavedRetry): Boolean {
        val items = readForDisplay() ?: return false
        if (items.any { it.matches(item.contestId, item.index) }) return false
        store(key, gson.toJson(listOf(item) + items))
        return true
    }

    fun remove(item: SavedRetry): Boolean {
        val items = readForDisplay() ?: return false
        val kept = items.filterNot { it.matches(item.contestId, item.index) }
        if (kept.size == items.size) return false
        store(key, gson.toJson(kept))
        return true
    }

    /** Called only after all pages and the contest catalog loaded successfully. */
    fun reconcile(review: ContestReview, checkedAt: Long, practice: PracticeEvidence? = null) {
        if (practice != null && !practice.belongsTo(handle, checkedAt)) return
        val items = readForDisplay() ?: return
        if (items.isEmpty()) return
        val rounds = review.rounds.associateBy { it.id }
        val updated = items.map { saved ->
            if (saved.practice) {
                return@map if (practice == null) saved else saved.refreshedPractice(practice, handle)
            }
            // Missing metadata in an unrelated round must not block a verified result.
            val task = rounds[saved.contestId]?.problems
                ?.firstOrNull { it.problem.index == saved.index }
            saved.refreshed(task, handle, checkedAt)
        }
        if (updated != items) store(key, gson.toJson(updated))
    }

    /** Null means the queue is unavailable. Do not overwrite unreadable data with an empty list. */
    fun readForDisplay(): List<SavedRetry>? {
        if (handle.isEmpty()) return null
        return try {
            val json = load(key) ?: return emptyList()
            gson.fromJson(json, Array<SavedRetry>::class.java).toList().takeIf { items ->
                items.all {
                    it.contestId > 0 && it.index.isNotBlank() && it.title.isNotBlank() &&
                        it.roundName.isNotBlank() && it.outcome in ReviewOutcome.entries &&
                        it.savedAt > 0 && it.checkedAt > 0
                }
            }
        } catch (_: RuntimeException) {
            null
        }
    }
}
