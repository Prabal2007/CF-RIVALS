# CF Rivals pilot plan

**Product outcome.** A student can use Android or a browser to pick a problem from a finished contest, explain why they picked it, and return after an accepted submission to see the queue update. A student can start with their own practice history and add a rival when they choose.

## Starting point and unknowns

The Kotlin app has profile comparison, a Battle Log, handle validation and tests for its three calculators. Home and Battle Log currently fetch at most 10,000 submissions per handle. Data lives in a process-local cache. The launcher asks for name, email, phone and age. The repository has no web client at the start of this plan.

Which problems students struggle to choose, how they move from phone to laptop, whether rivalry helps them return, and what club leads need are open questions. Use interviews and a pilot to answer them. Feature descriptions below are proposals until observed use supports them.

## Delivery sequence

| Order | Deliverable | Acceptance check |
| --- | --- | --- |
| 1 | Accurate Android submission history | Both comparison screens use a paged reader. A solve beyond the old cutoff removes that problem from the catch-up list. A failed or cancelled page does not become a successful partial snapshot. Respect Codeforces request pacing. |
| 2 | Web practice workspace | A responsive page under version control can show an explicitly labeled sample, explain each suggestion, open the original problem, save a queue across reloads, and support keyboard navigation. Verify narrow and wide viewports. |
| 3 | Live web practice | Enter a public handle and optionally a rival. Combine public submission history with problem metadata; distinguish unfinished attempts and rival-only solves. Include unrated, loading, stale, empty, and error states. Reuse requests and pace them within Codeforces limits. |
| 4 | Android practice entry | Start with a handle or an explicit demo. Preserve saved handles on upgrade. Support solo practice and optional rivals. Confirm new installs and returning users can reach a recommendation without disclosing personal contact information. |
| 5 | Durable data and shared recommendations | Cache snapshots by user and problem; display last successful sync. Make replays and retries idempotent, handle provisional verdicts and rejudges, and test both clients against the same recommendation fixtures. Exclude ongoing contests from practice recommendations. |
| 6 | Private cross-device queue | Offer an optional paired session or account with access control. A student saves on Android, opens the same queue on desktop, and sees an accepted solve update on both. Test sign-out, revoked access, conflicting edits and isolation between two students. Public handle lookup alone grants no access to a private queue. |
| 7 | Pilot build and verification | Produce an installable beta, a reachable pilot website, reproducible build instructions, and a tested recovery path when Codeforces is unavailable. Run automated checks, Android end-to-end verification and browser accessibility/responsiveness checks; capture versions, results, limitations and how to submit feedback. |

Each deliverable can span several issue-sized sessions. Use the next dependency-ready item if an external service blocks a particular issue. One GitHub issue should describe an observable result, the failure it addresses, and its acceptance checks before implementation starts. Record the issue number in the commit.

## Working cadence

Work in this chat daily at **11:30 am, 2:30 pm, 5:30 pm and 8:30 pm India Standard Time**, beginning with the first session on 11 December 2026. A session may finish later than its start. Leave at least two elapsed hours between actual pilot commits. Prefer a three-hour cadence and let verification finish before committing. Use the actual commit time. Report any deferred issue; a quiet slot does not require a commit.

For the opening day, target Android history, the web workspace, live web data, then the Android practice entry, in dependency order. Carry incomplete work forward. Keep changes on a dedicated pilot branch. Inspect the previous session, working tree and open issues before resuming. Report commit IDs, test results and relevant blockers. Stop the schedule once the pilot acceptance checks pass.

## Pilot readiness and research

A pilot is ready when a fresh student can enter through either client, pick and save a justified recommendation, open the original Codeforces problem, resume on their other device, and observe an accepted submission remove it from outstanding work. Exercise the full sequence with controlled test data and check the public Codeforces integration separately. Verify an unrated student, duplicate submissions, large histories, an interrupted sync, an unavailable API and two independent accounts. Deliver an installable Android build and reachable web build with their exact revisions. Record any access or deployment dependency that still prevents testing.

Proposed research: invite 8–12 students of different experience levels and two club leads. Ask them to show their most recent practice session before demonstrating the product. Compare revisiting an unfinished attempt with chasing a rival-only solve. Measure how many participants return the following week and attempt another problem they found through CF Rivals. Track accepted solves separately. Collect feedback with consent. Recruitment and invitations are separate from software delivery.

## After pilot feedback

- **Contest review.** Separate in-contest solves and later upsolves, add private mistake notes, hide tags on a retry, and let students schedule revision. Expand when students revisit reviews after successive rounds.
- **Club workflows.** Test invite-only groups, assigned sets and organizer summaries with a club already running recurring practices. Expand when the organizer runs a second cycle and members use the assignments.
- **Multiple colleges.** Add shared practice libraries, mentor roles, leagues and season standings once independent clubs demonstrate demand. Verify handle ownership before using a handle for scored participation.

## References

- [Codeforces API limits](https://codeforces.com/apiHelp)
- [Codeforces public methods](https://codeforces.com/apiHelp/methods)
- [Codeforces object and verdict definitions](https://codeforces.com/apiHelp/objects)
