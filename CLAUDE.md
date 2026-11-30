@AGENTS.md

## Claude Code

Project settings in `.claude/` are committed and shared. Personal overrides go in
`.claude/settings.local.json` or `CLAUDE.local.md` (both gitignored).

### Guardrails (enforced, not just requested)

| Mechanism | What it enforces |
|---|---|
| Hook after every `Edit`/`Write` (`.claude/hooks/check-money-types.sh`) | Rejects `double`/`float` in `src/main` (invariant 1) and reports the line |
| Hook on `Stop` (`.claude/hooks/compile-gate.sh`) | Main and test code must compile before a turn can end |
| Permission `ask` | Editing the golden expected output; `git commit`; `git push` |
| Permission `deny` | Editing `WORKLOG.md`; force-push, `reset --hard`, `rebase`, `commit --amend` |

The Stop hook only compiles. It doesn't run the tests, because a deliberately failing test is a normal
step of test-first work. Use `/verify` to run everything.

### Skills

| Skill | Use it to |
|---|---|
| `/verify` | Build, run the suite and the replay, compare with the golden output, and report evidence |
| `/explain-change` | Walk the maintainer through the current diff: what, why, invariants touched, likely questions |
| `/new-adr <title>` | Start an architecture decision record from the template |

### Subagents

| Agent | Use it to |
|---|---|
| `ledger-reviewer` | Read-only review of a change against the invariants in AGENTS.md |
| `spec-checker` | Read-only check that every requirement in `docs/SPEC.md` is covered by a named test |

Run `ledger-reviewer` after any change to `ledger.domain` or `ledger.application`, and
`spec-checker` before calling a feature done.

### Working style

- Use plan mode for anything that touches more than one package or changes a policy.
- When a test fails, read the failure and fix the cause. Don't weaken the assertion.
- Report results with the command you ran and its output, not a summary of what should happen.
