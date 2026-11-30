# 0004. Java 21, Maven wrapper, no runtime dependencies

- **Status:** Accepted
- **Date:** 2026-11-29

## Context
Reviewers must be able to clone and run the suite with as little setup as possible, and every line of
the core should be readable without knowing a framework.

## Decision
- Compile for Java 21 (`maven.compiler.release=21`): the oldest long-term-support release with records,
  sealed types, pattern-matching `switch` and virtual threads (used by the concurrency tests).
- Ship the Maven wrapper (`./mvnw`) so no local Maven install is needed.
- No runtime dependencies. JUnit is the only dependency, test scope.
- The compiler runs with all warnings enabled and treats warnings as errors.
- CI builds on JDK 21 and JDK 25.

## Consequences
- Anyone with JDK 21 or newer can run `./mvnw test`.
- Features newer than 21 (scoped values, flexible constructor bodies) aren't available; none is needed.

## Alternatives considered
- **Java 25:** also LTS, but would exclude reviewers still on 21 for no gain in this codebase.
- **Gradle:** equally capable; Maven's wrapper and fixed lifecycle are one less thing to explain.
