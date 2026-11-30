---
name: verify
description: Build the project, run the full test suite and the replay, compare the replay with the golden output, and report the evidence. Use before calling any change done.
allowed-tools: Bash(./mvnw *), Bash(java -cp target/classes *), Bash(git status *), Bash(git diff *), Read, Grep, Glob
---

Verify the current state of the working tree and report **evidence**, not expectations.

1. Run `./mvnw -B clean verify` (from clean: an incremental build can miss stale test sources). Record the test counts (run, failures, errors, skipped) from the
   Surefire summary. If the build fails, stop here and report the first failure with its message.
2. Run the replay, `java -cp target/classes ledger.adapter.in.replay.ReplayMain`, and show the output.
   Compare it with `src/test/resources/golden/replay.txt` if that file exists, and list every line that
   differs. Never edit the golden file to make them match.
3. Run `./mvnw test -Pknown-failure` and confirm `FeesOutliveTheirCauseTest` fails **only** on Days 2, 4
   and 5, as its annotation describes. A different failure, or a pass, is a finding.
4. Run `git status --short` so the maintainer sees exactly what the result covers.

Report in this shape:

```
Build:        PASS | FAIL (command, first error)
Tests:        <run> run, <failures> failures, <errors> errors, <skipped> skipped
Replay:       matches golden | <n> lines differ (list them)
Known-failure: fails as documented | unexpected result (details)
Tree:         <git status summary>
```

Quote real output. If you didn't run a step, say "not run" and why.
