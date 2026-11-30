# How AI assistance was used

This project was built with an AI coding assistant (Claude Code). This page describes who did what, how the
work actually ran, what the checks caught, and where they fall short.

## Who did what

| Me | The AI assistant |
|---|---|
| Interpreting the assignment and making every policy decision: fees, interest, E6, reversals, replay order, rounding, the architecture | Writing most of the code, tests and documentation drafts from those decisions |
| Deciding which review findings to act on, and how | Running builds, tests, the replay and mutation checks, and reporting the output |
| Reviewing the explanations, the commits and the work log | Running review passes as separate agents (a ledger reviewer, a spec checker) |

Further review passes were run in separate AI sessions, outside this repository. The expected numbers were
worked out before the Java code existed and cross-checked against a separate model of the rules.

## How the work actually ran

Requirements are in [SPEC.md](SPEC.md) with IDs. Code and tests were written against them, usually test
first, and verified by running the build and comparing the replay with the golden report. Review passes then
looked for defects, and every fix came with a regression test. The process was iterative rather than tidy:
several of the most important problems were found by review late in the work, not by the tests written
alongside the code.

## Defects found during development

- **Replay order.** The first version sorted events by their original booking day, but the assignment says
  to replay them in the given order. A review caught it, and the replay now delivers events as given, with
  E10 processed late on Day 6 (REJECTED.md).
- **Event identity.** Making some rejections retryable first released the whole claim on the event id, so a
  different event could reuse the id and be accepted. A review reproduced it. The id is now bound to its
  first content permanently, with sequential and concurrent regression tests.
- **Close failure handling.** Successive reviews found that a day close could leave an account half-closed,
  that one failing account stopped every account's close, that the overflow guard could leave an account
  unable to close, and that a failed close is only retried while its days are inside the 30-day window. The
  first two are fixed. The third is mitigated: closes have a reserved share of the limit, which is finite.
  The last is documented and pinned by a characterization test (ADR 0006).
- **Stale compilation.** After an API change, an incremental build reported success because it didn't
  recompile unchanged test sources. A clean build showed the errors. The compile hook, `/verify` and CI now
  build from clean.

## Limits of the automated checks

- Tests only check what they were written to check. The replay-order mismatch, the event-identity hole and
  the 30-day recovery limit all passed the existing suite until a review found them.
- The concurrency tests detect races by repetition, so whether they catch a broken mechanism depends on
  thread scheduling (NUMBERS.md).
- AI reviewers can be wrong. Their findings were reproduced before anything was changed. In one review, for
  example, the test count was wrong because two builds overlapped in the same directory.
- The hooks and permission rules in `.claude/` apply only when Claude Code runs inside this repository. Much
  of the work ran from outside it, so those checks were run by hand at milestones.
- Policy choices, regulatory reading, and whether a document claims more than the code does still need
  human review.

## Configuration

[`AGENTS.md`](../AGENTS.md) and [`CLAUDE.md`](../CLAUDE.md) hold the instructions an assistant follows in this
repository. [`.claude/settings.json`](../.claude/settings.json) adds two hooks. They are automated checks with
limits, not enforcement:
- one flags floating-point types in production Java after an Edit or Write. It is a word match, it runs only
  after the file is written and only on those tools, and it skips the check if `jq` isn't installed;
- one compiles main and test sources from clean before a turn ends. It doesn't run the tests.

Its permission rules require approval to change the golden report, commit or push, and deny editing
`WORKLOG.md` or rewriting history. The rules match command patterns, so they can be bypassed by a command
written differently. None of this applies outside Claude Code. There, the build and CI compile and test
the code, and nothing else checks for floating-point types.
