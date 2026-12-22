package com.example.cfrivals.Models

data class CFResponse<T>(
    val status: String,
    val result: List<T>?= null,
    val comment: String?= null
)

data class User(
    val handle: String,
    val rating: Int?,
    val rank: String,
    val titlePhoto: String
)

data class Submission(
    val id: Long,
    val verdict: String?,
    val problem: Problem,
    val author: SubmissionParty? = null,
    val creationTimeSeconds: Long = 0,
    val testset: String? = null,
    val contestId: Int? = null
)

data class SubmissionParty(val participantType: String?, val members: List<PartyMember>?, val teamId: Long?)
private val individualModes = setOf("CONTESTANT", "PRACTICE", "VIRTUAL", "OUT_OF_COMPETITION")

internal fun SubmissionParty?.isIndividualAttemptBy(handle: String): Boolean =
    this != null && teamId == null && participantType in individualModes &&
        members?.singleOrNull()?.handle.equals(handle, ignoreCase = true)

data class PartyMember(val handle: String?)
data class Contest(
    val id: Int,
    val phase: String?,
    val name: String? = null,
    val startTimeSeconds: Long? = null,
    val durationSeconds: Long? = null
)

data class Problem(
    val contestId: Int,
    val index: String,
    val name: String,
    val rating: Int?,
    val tags: List<String>? = null,
    val problemsetName: String? = null
)
