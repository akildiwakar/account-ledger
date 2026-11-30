---
name: explain-change
description: Walk the maintainer through the current uncommitted change so they can defend every line without help. Use when the maintainer asks to review or understand a diff.
disable-model-invocation: true
allowed-tools: Bash(git status *), Bash(git diff *), Read, Grep, Glob
---

The maintainer has to explain this code in a live review with no assistant present. Prepare them.

1. Run `git status --short` and `git diff` (plus `git diff --stat`). Read new, untracked files in full.
2. Group the change by behaviour, not by file. For each group, write:
   - **What changed**, in plain language, in two or three sentences.
   - **Why**: link to the requirement in `docs/SPEC.md`, the ADR, or the invariant in `AGENTS.md`.
   - **Proof**: the test that fails without this change and passes with it. If none exists, say so.
   - **Invariants touched**: by number from `AGENTS.md`, and how the change keeps each one.
3. List **three questions** a sharp reviewer would ask about this change, each with a short answer
   the maintainer could give out loud.
4. Flag anything that is hard to explain simply (clever code, a non-obvious lock, an unexplained
   constant) and propose a simpler version. Code that can't be defended is a liability.

Keep it concrete: file paths with line numbers, real class and method names, real numbers.
