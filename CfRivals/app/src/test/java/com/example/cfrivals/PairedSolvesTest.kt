package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.*
import org.junit.Test

class PairedSolvesTest {
    private val finished = Contest(101, "FINISHED", "Past round", 100, 60)
    private val active = Contest(102, "CODING", "Ongoing round", 200, 600)
    private val rounds = listOf(finished, active)

    private fun row(
        id: Long, index: String, owner: String = "Ada", contest: Int = 101, team: Boolean = false
    ): Submission {
        val members = if (team) listOf(PartyMember(owner), PartyMember("TeamMate")) else listOf(PartyMember(owner))
        return Submission(
            id, "OK", Problem(contest, index, "Fixture $index", 1200),
            SubmissionParty("CONTESTANT", members, if (team) 19L else null),
            if (contest == 101) 120 else 210, "TESTS", contest
        )
    }

    private fun compare(
        mine: List<Submission>, theirs: List<Submission>, catalog: List<Contest> = rounds
    ) = PairedSolves.from("ada", "LIN", mine, theirs, catalog, checkedAt = 300)

    @Test fun onlyTheRivalsIndividualSolveRemainsOpenAfterAStudentTeamAcceptance() {
        val mine = listOf(row(1, "A"), row(2, "A"), row(3, "B", team = true), row(4, "E", contest = 102))
        val theirs = listOf(row(5, "B", "Lin"), row(6, "C", "Lin", team = true), row(7, "D", "Lin", 102))
        val expected = PairedSolves(1, 1, listOf(theirs.first().problem), excluded = true)
        assertEquals(expected, compare(mine, theirs))
    }

    @Test fun duplicatePagesAreIdempotentAndPreserveOrderOfVerifiedRivalTasks() {
        val b = row(10, "B", "Lin")
        val a = row(11, "A", "Lin")
        val later = b.copy(id = 12, verdict = "WRONG_ANSWER")
        val result = compare(emptyList(), listOf(b, b, later, a, b.copy(id = 13)))
        assertEquals(PairedSolves(0, 2, listOf(b.problem, a.problem)), result)
    }

    @Test fun missingOwnershipOrProvisionalJudgingBlocksOnlyTheAffectedKey() {
        val mine = row(1, "A")
        val a = row(2, "A", "Lin")
        val b = row(3, "B", "Lin")
        val unverified = listOf(
            mine.copy(author = null), row(1, "A", "Ben"), mine.copy(testset = "PRETESTS"),
            mine.copy(verdict = null), mine.copy(verdict = "TESTING"), mine.copy(id = 0),
            mine.copy(creationTimeSeconds = 301), mine.copy(contestId = null), mine.copy(testset = null)
        )
        for (entry in unverified) {
            val expected = PairedSolves(0, 2, listOf(b.problem), myCountUncertain = true)
            assertEquals(entry.toString(), expected, compare(listOf(entry), listOf(a, b)))
        }
    }

    @Test fun aKnownIndividualFailureLeavesAValidSuggestion() {
        val a = row(2, "A", "Lin")
        val failed = row(1, "A").copy(verdict = "WRONG_ANSWER")
        assertEquals(PairedSolves(0, 1, listOf(a.problem)), compare(listOf(failed), listOf(a)))
    }

    @Test fun pendingRivalKeepsMyVerifiedZero() {
        val result = compare(emptyList(), listOf(row(2, "A", "Lin").copy(verdict = "TESTING")))
        assertEquals(PairedSolves(0, 0, emptyList(), rivalCountUncertain = true), result)
        assertTrue(result.uncertain)
        assertEquals(PairedSolves(0, 0, emptyList()), compare(emptyList(), emptyList()))
    }

    @Test fun pendingOwnerKeepsRivalZero() {
        val pending = row(1, "A").copy(verdict = "TESTING")
        val result = compare(listOf(pending), emptyList())
        assertEquals(PairedSolves(0, 0, emptyList(), myCountUncertain = true), result)
        assertTrue(result.uncertain)
    }

    @Test fun onlyTheIncompleteCountIsAMinimum() {
        val mine = listOf(row(1, "A"), row(2, "B"))
        val theirs = listOf(row(3, "C", "Lin"), row(4, "D", "Lin").copy(verdict = null))
        val result = compare(mine, theirs)
        assertEquals(PairedSolves(2, 1, listOf(theirs.first().problem), rivalCountUncertain = true), result)
    }

    @Test fun pendingOnBothSidesHidesOnlyUnresolvedSuggestions() {
        val mine = listOf(row(1, "A").copy(verdict = "TESTING"))
        val theirs = listOf(row(2, "A", "Lin"), row(3, "B", "Lin"), row(4, "C", "Lin").copy(verdict = null))
        val result = compare(mine, theirs)
        assertTrue(result.myCountUncertain && result.rivalCountUncertain)
        assertEquals(listOf(theirs[1].problem), result.catchUp)
    }

    @Test fun anUnknownIndexBlocksOneRoundWhileAnUnknownRoundBlocksTheWholeList() {
        val more = Contest(103, "FINISHED", "Another", 190, 50)
        val entries = listOf(row(3, "A", "Lin"), row(4, "B", "Lin", 103))
        val partial = compare(listOf(row(1, "")), entries, rounds + more)
        assertTrue(partial.uncertain)
        assertEquals(listOf(entries.last().problem), partial.catchUp)
        val unknown = compare(listOf(row(2, "B", contest = 0).copy(contestId = null)), entries, rounds + more)
        assertTrue(unknown.uncertain)
        assertTrue(unknown.catchUp.isEmpty())
    }

    @Test fun mismatchedRoundIdentityAndConflictingVerdictsCannotHideBehindANormalKey() {
        val second = Contest(103, "FINISHED", "Another", 190, 50)
        val a = row(1, "A")
        val theirs = listOf(row(3, "A", "Lin"), row(4, "A", "Lin", 103))
        val result = compare(listOf(a.copy(contestId = 103)), theirs, rounds + second)
        assertTrue(result.uncertain)
        assertTrue(result.catchUp.isEmpty())
        val conflict = compare(listOf(a, a.copy(verdict = "WRONG_ANSWER")), theirs.take(1))
        assertTrue(conflict.uncertain)
        assertTrue(conflict.catchUp.isEmpty())
    }

    @Test fun namedProblemSetsAndTeamRowsCannotBecomePersonalAcceptances() {
        val b = row(1, "B", "Lin")
        val custom = b.copy(problem = b.problem.copy(problemsetName = "special"))
        val team = row(2, "A", "Lin", team = true)
        val party = requireNotNull(team.author)
        val result = compare(emptyList(), listOf(custom, team.copy(author = party.copy(teamId = null))))
        assertEquals(PairedSolves(0, 0, emptyList(), excluded = true), result)
    }

    @Test fun absentOrConflictingCatalogDataIsNotProofOfEligibility() {
        val unexpected = row(1, "A", "Lin", contest = 500001)
        val unknown = compare(emptyList(), listOf(unexpected))
        assertTrue(unknown.uncertain)
        assertTrue(unknown.catchUp.isEmpty())
        val conflict = compare(emptyList(), listOf(row(3, "A", "Lin")), rounds + finished.copy(phase = "CODING"))
        assertTrue(conflict.uncertain)
        assertTrue(conflict.catchUp.isEmpty())
    }

    @Test fun aLongHistoryDoesNotDuplicateTheLastProblem() {
        val history = List(10_001) { row(it.toLong() + 1, if (it == 10_000) "B" else "A", "Lin") }
        val result = compare(listOf(row(20000, "A")), history)
        assertEquals(PairedSolves(1, 2, listOf(history.last().problem)), result)
    }
}
