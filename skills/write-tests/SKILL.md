---
name: write-tests
description: Select, run, write or debug Artemis JUnit and Vitest tests, including failures that differ between local runs and CI.
---

# Write and run Artemis tests

1. Read `git status --short --branch` and `git rev-parse HEAD`. Identify the behavior and any local changes.
2. Find the existing test by path, class or title. Choose the smallest test that observes the behavior.
   Use [e2e-pr-check](../e2e-pr-check/SKILL.md) when the outcome requires a complete browser workflow, and
   [Keep the suite fast](../../documentation/docs/developer/e2e-testing-playwright.mdx#keep-the-suite-fast) when you write one.
3. Run commands from the repository root. Replace the example with the actual class, file or method.
   For a regression, reproduce the failure before fixing it when possible and repeat the same test afterwards.

## Server tests

A plain JUnit calculation needs no database. For integration tests, check `docker context show` and `docker info`.
Testcontainers starts PostgreSQL by default. Leave development services alone. Keep other builds and `clean` out
of the same worktree during a Gradle test run.

```bash
./gradlew test --tests RoundingUtilTest -x webapp
./gradlew test --tests ExamIntegrationTest.testGetExamScore_tutor_forbidden -x webapp
```

- Check `Results:` and the matching XML in `build/test-results/test/`. Verify the method and number of successes.
  For a fresh execution of an up-to-date task, place `--rerun` immediately after `test`.
- Drop the method suffix to run a class. Use `./gradlew test -DincludeTags=ArchitectureTest -x webapp` for architecture
  tests or `./gradlew test -x webapp` for the regular suite. See [local server tests](../../documentation/docs/developer/local-database-tests.mdx)
  for database selection and reports.
- Name test files `*Test.java`. Check the module's architecture test for the allowed bases of `*IntegrationTest` classes.
  A different lock group does not isolate global state. See [the server reference](reference/server.md)
  for course access, time comparisons, shared spies and background work.

## Client tests

Install dependencies with `pnpm install --frozen-lockfile` on a fresh checkout. For one file, use `test:one` with
a path so that prebuild generates the required imports. The second command narrows that file to a single case.

```bash
pnpm run test:one src/main/webapp/app/assessment/manage/secure-link.directive.spec.ts
pnpm exec vitest run src/main/webapp/app/assessment/manage/secure-link.directive.spec.ts -t 'should preserve the original href attribute'
```

- Check the **Tests** count and the file path. Save the generated JUnit report before the next run overwrites it.
  Find its path under `outputFile` in `vitest.config.ts`.
  `pnpm run vitest:run -- <path>` can run the entire suite. Use `pnpm exec vitest run <path>` after prebuild.
- `pnpm run test-diff` targets `origin/develop` and accepts zero tests. Refresh the ref and verify the actual base.
  Run the relevant file explicitly when a behavior needs proof.
- Use `pnpm run compile:tests` after spec changes. For structural template changes also run `pnpm run webapp:prod`.
  Use `pnpm run vitest:monaco` for real editor behavior. The default suite uses a stub.
- For directives that act on their own host, use `TestBed.createDirective` and apply inputs with `detectChanges()`.
  See [the client reference](reference/client.md) and [tested examples](../../documentation/docs/developer/guidelines/client-tests.mdx)
  for host components, signals, zoneless rendering and HTTP requests.
- Never wait in real time for a debounce, a delay or polling. Use `vi.useFakeTimers()`, advance by the delay and call
  `vi.useRealTimers()` in `afterEach`.

## Report what ran

Report the revision and local edits, exact commands and filters, environment, exit status, executed and skipped
counts, report paths and any remaining checks. For a failure, give the first failing assertion or setup step.
Omit credentials and personal data from logs. If a dependency is unavailable, run independent checks and state
what remains unverified. A skipped task, no matching tests or a type check alone cannot prove the behavior.
