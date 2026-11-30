---
name: new-adr
description: Start a new architecture decision record from the template in docs/adr.
disable-model-invocation: true
argument-hint: <short title of the decision>
allowed-tools: Read, Glob, Write, Edit
---

Create an ADR titled: $ARGUMENTS

1. Find the highest number in `docs/adr/` and use the next one, zero-padded to four digits.
2. Copy `docs/adr/template.md` to `docs/adr/NNNN-<kebab-case-title>.md`. Set the status to
   **Proposed** and today's date.
3. Fill in **Context** from what you can verify in the code and docs. Leave **Decision**,
   **Consequences** and **Alternatives considered** as questions for the maintainer: the decision is
   theirs, so don't invent it.
4. Add a row to the table in `docs/adr/README.md`.
5. Ask the maintainer the open questions, one at a time, and fill in their answers in their words.

Accepted ADRs are never edited. To change a decision, write a new ADR that supersedes the old one and
update the old one's status line only.
