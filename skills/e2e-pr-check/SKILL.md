---
name: e2e-pr-check
description: Select, run, or debug Artemis Playwright tests for a branch or pull request, or write a layout contract that measures element sizes and alignment.
---

# Run the E2E tests this change affects

Select affected specs before running Playwright. Use the result and the runner's topology to
classify failures.

## Establish the revision and the environment

- Read `git status --short --branch` and `git rev-parse HEAD`. For a PR, get its base and head with
  `gh pr view --json baseRefName,headRefOid,isDraft`. Separate local edits from the revision tested by CI.
- Before any runner start, reuse or stop, inspect `docker context show`, `docker ps -a`,
  `docker volume ls --filter name=artemis`, `lsof -nP -iTCP -sTCP:LISTEN` and the runner PID files.
  Both fast runners share the development volume. A normal single-node start runs `down -v` and can delete
  it even when the database is stopped. Both stop commands can remove it. Worktrees share the Docker daemon.
  The full `run-e2e-tests-local-multinode.sh --stop` also targets `artemis-data` and `artemis-data-exports`.
  Check all three volumes even if no containers remain.
  The runners can also kill listeners on 8080, 9000 and 7921 or the extra multi-node ports.
  Check 8000 for Iris and the mock model port (default 8090) for Hyperion when enabling those suites.
- Use only a disposable E2E stack you can identify. If ownership is uncertain, leave services and volumes
  untouched. Continue with selection, discovery and existing CI evidence. Report which execution is blocked.
  `--skip-db` still lets tests write to the running database. Even with a different `BASE_URL`,
  `src/test/playwright/init/global-setup.ts` tries to delete group chats in seed courses 9003 and 9004
  via `docker exec artemis-postgres` in the active Docker context.

## Step 1: work out which specs are affected

Use the CI resolver instead of selecting specs by inspection. Its output depends on the base
revision and committed diff:

```bash
./supporting_scripts/ci/E2E-tests/determine-relevant-tests.sh origin/develop
```

Read the reason and the five `OUTPUT:` fields. Parse values as data. Never evaluate the output as shell code.
`RELEVANT_COUNT` and `REMAINING_COUNT` count files, not individual tests. In full mode both are zero.

- `RUN_ALL_TESTS=true` requires the full suite. This includes configuration and Playwright
  infrastructure changes, global/shared runtime changes, unmapped files, an invalid mapping, or an
  unavailable base comparison. Say why the selector chose a full
  run. Do not present a subset as sufficient coverage.
- When `RUN_ALL_TESTS=false`, `RELEVANT_TESTS` is the space-separated set of paths relative to
  `src/test/playwright`. It includes module tests, declared cross-module consumer workflows, changed specs
  and the always-run smoke specs (`e2e/Login.spec.ts`, `e2e/Logout.spec.ts`, `e2e/SystemHealth.spec.ts`).
- `REMAINING_TESTS` contains the disjoint rest of the discovered suite. Computing this
  set does not mean CI ran it. Ordinary eligible internal PRs run Phase 1 only and intentionally
  omit Phase 2. Full PR mode (`run_full_suite=true` on the reusable workflow) runs Phase 2 after
  Phase 1 passes its gate. Locally, use selected scope only when the resolver authorizes it, including
  eligible application-source changes. Do not reduce the selection to the changed module's folder:
  the consumer workflows are part of its coverage.

Two things about the input:

- **It diffs commits, not the working tree.** The script compares `<base>...HEAD` from the merge
  base. Uncommitted changes are invisible; identify their affected specs separately. Do not commit
  only to make the selector work. No committed changes or a failed base comparison selects all
  tests. Renames classify both the old and new paths; deleted specs are omitted from test arguments.
- **Use the pull request's actual base.** The base is the first argument. `origin/develop` is only
  correct for a pull request that targets `develop`.

CI sets `run_full_suite=false` for ordinary internal PR runs. The selector can still require all
E2E tests, which run in one full-suite job for global runtime, helpers and unknown inputs. The mapping's
dependency contract must account for every discovered spec before partial coverage is allowed. Adding
a new unassigned spec requires updating the contract. Java/client unit tests and documentation alongside
a mapped source change do not independently force full E2E.
Fork PRs do not start E2E; draft and test/documentation-only PRs can also skip it through the umbrella
workflow's change filters.

Non-PR E2E runs use the full suite: integration-branch pushes, release events, merge-group events
when a merge queue is configured, and manual CI runs. A green selective PR result does not prove a
full E2E run, and merge-group coverage is not guaranteed for every PR. To request full CI for a
branch explicitly, get authorization before dispatching the workflow:

```bash
gh workflow run ci.yml --ref <branch> -f force_build=true
```

The PR comment and job summary identify selected versus full scope. Report the scope actually
executed, including intentional Phase 2 omission.

## Step 2: choose the runner

Check the paths relative to `src/test/playwright` and the matching projects. A discovery run from
the repository root can confirm the project and titles without a server or a new JUnit report:

```bash
pnpm --dir src/test/playwright exec playwright test e2e/SystemHealth.spec.ts --project=fast-tests --project=slow-tests --list --reporter=list
```

Replace the example with the paths under review. Include `--project=multi-node-tests` for a cluster.
Neither fast runner runs `kubernetes-tests`. Discovery is not execution.
See the [local setup and examples](../../documentation/docs/developer/e2e-testing-playwright.mdx#set-up-playwright-locally).

Default to the single-node runner. It is faster and it is what most changes need. When step 1
requires the full suite, omit `--specs` from the chosen runner command.

```bash
./supporting_scripts/e2e/run-e2e-tests-local-fast.sh --specs "<RELEVANT_TESTS from step 1>"
```

Use the multi-node runner instead when the diff touches cluster-sensitive code, because a single
node cannot reproduce cross-node failures at all:

```bash
./supporting_scripts/e2e/run-e2e-tests-local-multinode-fast.sh --specs "<RELEVANT_TESTS from step 1>"
```

Treat a change as cluster-sensitive when it touches any of:

- `src/main/java/de/tum/cit/aet/artemis/core/service/distributed/` or any caller of
  `DistributedDataProvider`
- `src/main/java/de/tum/cit/aet/artemis/core/config/cache/`
- the build job queue and dispatch in `src/main/java/de/tum/cit/aet/artemis/localci/`
- websocket broker or scheduling configuration

For changes to the distributed data abstraction, run the shared provider contract tests and exercise cross-node behavior with the multi-node runner:

```bash
./supporting_scripts/e2e/run-e2e-tests-local-multinode-fast.sh --specs "<paths>"
```

## Step 3: re-runs

The runners keep services alive. Reuse them only if they serve this revision and the intended seed
data. Restart changed services and rebuild a stale WAR. Preserve the prior run's reports before a rerun.
For a test-only edit on the same single-node stack:

```bash
./supporting_scripts/e2e/run-e2e-tests-local-fast.sh --skip-server --skip-client --skip-db --specs "<paths>"
```

For the multi-node runner the equivalent is `--skip-build --skip-up`.

The runners can stop services they did not start. Use `--stop` only after you have identified
the services and confirmed that the runner owns them. It also tears down its database.

## Step 4: interpret the result

A red spec is not automatically a bug in the change. Work through these before concluding anything.

**Does it already fail on develop?** Some specs fail only in develop's full-suite job, so a green
run on a pull request proves less than it looks and a red one may be pre-existing. Check the same
spec on develop before attributing the failure to the branch.

**Which revision is running?** With the skip flags, verify the client on 9000 and the server on
8080 belong to the intended checkout. A fresh start can terminate existing listeners.

**Is the assertion counting shared state?** Tests run across parallel workers against one server,
so anything asserting on a server-wide counter must assert a lower bound, not an exact value or an
exact delta. A single-worker local run hides this class of bug entirely, so a test that passes
locally and fails in CI with an off-by-a-few count is usually this.

**Does the test assert exact request counts for one navigation?** The page fixture enables navigation recovery by default and may reload a slow route. Set `test.use({ recoverNavigation: false })` for that contract and wait for the actual page content. This keeps automatic recovery from adding cancelled requests to the count; retain the exact request assertions and existing timeouts.

**Never fix a flake by raising a timeout.** Raising a timeout hides the race rather than fixing it,
and the test stays flaky in CI where the machine is slower and more loaded. Find what the test is
actually waiting for.

**Is the failure just a bad `--specs` path?** Paths are relative to `src/test/playwright`. A typo
makes Playwright print `Error: No tests found.` and exit non-zero, which the runner reports as a
failed run. An empty run can also mean the project excluded the tests or setup failed. Compare
the selected paths with discovery for the same projects and title filter. Check the report for
the tests that actually ran.

## Writing a layout contract

To pin how big an element is, how elements line up or that a page does not scroll sideways,
measure in the browser. Never compare screenshots, and never find an element by a styling class.

1. State the rule as a number or as a relation between elements.
2. Find the elements by `data-testid`; add one to the template when it is missing.
3. Assert inside `forEachViewport` from `src/test/playwright/support/layout.ts` with
   `expectHeight`, `expectAligned`, `expectFillsParent`, `expectInside` (with a `margin` for air),
   `expectInset` (name the scroll containers as `scrollers`, so that their scrollbars are not
   counted as inset), `expectGap` (the divider between two panels), `expectBelow`, `expectNoOverlap`,
   `expectInsideOrBelow` (a layout that depends on the room), `expectWithinViewport`,
   `expectNoHorizontalOverflow`, `expectNoHorizontalScrollAround` or `expectSameComputedStyle`, and
   give each element a `name`. A page in a card that scrolls on its own needs both sideways-scroll
   helpers, because the document keeps the width of the window. A click that must not move the page
   runs inside `expectScrollPositionKept`. A divider that is dragged keeps the width it was given in
   px, which a smaller window does not undo, so drag it after the viewport matrix.
4. For a new or changed helper, add a case that holds and one that must fail to
   `src/test/playwright/e2e/shared/LayoutHelpers.spec.ts`.

A change under `src/test/playwright/support/` makes the resolver in step 1 report
`RUN_ALL_TESTS=true`. The helpers, the viewport matrix and the exam example are in the section
"Layout contract tests" of `documentation/docs/developer/e2e-testing-playwright.mdx`.

## Reporting back

Use the [test report fields](../../documentation/docs/developer/work-with-ai.mdx#report-what-ran).
State the revision and local edits, the selector reason, runner and projects, exact command and exit status.
Separate selected files from executed tests. Report failures, retries, skips and missing coverage, including
a narrowed full run. Link the CI run or give the local report path and first failing step.
