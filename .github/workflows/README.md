# GitHub Actions Workflows

This directory hosts the Artemis CI/CD pipeline. The model is **one entry point + reusable
children + one required status check**.

## Entry point — `ci.yml`

`ci.yml` is the single CI entry point. It registers every trigger that should run the main
CI pipeline (pull requests, pushes to `develop` / `main` / `release/*`, published Artemis
releases, merge-queue runs, and a manual `workflow_dispatch`) so that the answer to "what
runs on event X?" is in exactly one file.

The one deliberate exception is `ci-gradle-wrapper.yml`: besides being called by `ci.yml` for
Gradle-related pull requests, it also runs directly on pushes to `develop`, `main`, and `release/*`.
OpenSSF Scorecard only treats the committed `gradle-wrapper.jar` as a verified binary when it can
associate a successful Gradle wrapper validation workflow with the latest commit, which it cannot do
reliably through a reusable-workflow call alone. The direct push trigger provides that evidence while
the reusable call keeps wrapper validation inside the existing required PR gate. On a push, `ci.yml` skips its own
call, so the wrapper is validated once per commit.

`security-scans.yml` is called by `ci.yml` and keeps its weekly `schedule:` for the scan of the whole history, as
`ci-sonar.yml` keeps its manual trigger. The other events that start workflows next to `ci.yml` are
`pull_request_target` (`pr-automation.yml`), which needs a write token, and the `workflow_run` listeners below.

`scorecard.yml` starts after that direct validation succeeds on `develop`, using a `workflow_run`
trigger. Starting both workflows on the same push lets Scorecard finish before validation and flag
all six wrapper JARs as unverified binaries. The weekly, manual and branch-protection triggers remain
available to refresh repository settings independently of a push.

```text
ci.yml                                                            (single entry workflow)
├── detect-changes               (current-head check + dorny/paths-filter, emits per-area booleans)
│
│   REQUIRED — gated by `All required CI Passed` (run when relevant):
├── build           ── uses ci-build.yml          (the .war + Docker images; selects the E2E tests of a pull request)
├── test            ── uses ci-test.yml           (server + client + AI worker sandbox tests; deferred on draft PRs)
├── quality         ── uses ci-quality.yml        (server + client style/lint/type-check, Java analyses, eager-chunk report)
├── gradle-wrapper  ── uses ci-gradle-wrapper.yml (if has_gradle; wrapper-jar integrity)
├── docs            ── uses ci-docs.yml           (if has_docs, or on every develop push; builds the site)
├── workflows       ── uses ci-workflows.yml      (if .github changed; actionlint, tests of the CI and deployment scripts)
├── bean-instantiations ─ uses ci-bean-instantiations.yml (if has_beans; boots the app, checks startup bean metrics)
├── helm            ── uses ci-helm.yml           (if has_helm; deployment/helm/artemis lints, renders in its variants and validates against the Kubernetes schemas, without a cluster)
├── repository-checks ─ uses ci-repository-checks.yml (checks that only read the sources, one step each on one runner. Always: unreachable Java classes, terminology, documentation; if their inputs changed: translation keys, version, agent skills, exercise templates against their image, changelog layout)
├── liquibase       ── uses ci-liquibase.yml      (if has_liquibase; changelogs, seed data and baseline replayed on PostgreSQL and MySQL)
├── sonar           ── uses ci-sonar.yml          (after test; required PR/new-code gate; GitHub-hosted)
├── e2e             ── uses ci-e2e.yml            (after build; required; known-flaky-only failures are exonerated when history is available)
├── buildagent-go                (if has_buildagent_go, after build; checks the Go build agent against the packaged Java agent)
│
│   ADVISORY — runs for signal, never blocks merge:
├── codeql          ── uses ci-codeql.yml         (Java + JS/TS security scan; non-fork; not gated)
├── coverage-report                 (internal PRs; posts the coverage table at ~test time; not a check, not gated)
├── security        ── uses security-scans.yml    (develop pushes and PRs against develop with changes outside documentation/ or 3000+ changed files; Semgrep, gitleaks, OSV, Trivy)
├── android         ── uses test-android.yml      (only with the repository variable ANDROID_E2E=true; non-fork, non-draft, build-relevant; self-hosted Android runner)
├── pr-title                        (pull requests; module prefix of the title; also runs on title edits)
│
│   DEPLOY — develop only, never on a PR:
├── deploy-docs                  (publishes the docs to GitHub Pages; needs `docs`; job-level `pages` concurrency)
├── coverage-badge               (publishes the README coverage figure to the orphan `badges` branch; needs a GREEN `test`)
│
├── all-required-ci-passed       (jq gate over the required jobs — excludes the advisory codeql/coverage-report — the required check)
└── ci-summary                   (Gantt timeline + per-job table; informational)
```

`ci-summary` is a second terminal job (`needs:` every required and advisory job, `if: ${{ !cancelled() }}`).
The develop-only deploy jobs — `deploy-docs` and `coverage-badge` — are deliberately outside
its `needs:`, so they never appear in its table and never hold it up. On the run's
**Summary** page it renders a per-job table (job · required/advisory · result), a failure-only
local-fix table, and a Gantt timeline (`Kesin11/actions-timeline`) covering the reusable
children (`Build / …`, `Test / …`), so the critical-path bottleneck is visible at a glance. It
is informational — never required, never in another job's `needs:` — so it never blocks merging.
Its only permission is `actions: read` (the timeline reads the jobs API).

### Required vs. advisory

The single required check is `CI / All required CI Passed`. It includes change detection and
the relevant build, tests, quality, wrapper, docs, workflow, repository, bean, Helm and migration
checks, the compatibility check of the Go build agent, plus **Sonar** and **E2E**.

Sonar waits for measured test coverage and the server-side quality-gate verdict, so it can add merge
latency. E2E also gates merges, with a flakiness-aware verdict that exonerates failures known to be
flaky. Without history, failures after Playwright retries remain blocking. Path-skipped jobs report
`skipped`, which the aggregate accepts. Mandatory scope outputs are validated first so missing
metadata cannot conceal a required analysis behind a skipped result.

Draft PR runs use the aggregate name **Draft checks passed (tests deferred)**. They do not publish
the required **All required CI Passed** check for an untested revision. Marking a PR **Ready for review**
triggers a normal CI run even when its head SHA is unchanged; that run must satisfy the required
check before merge. Non-PR events, including manual runs on a draft branch, retain the canonical
required-check name and use full suites when the Test stage is selected. Enable **Bypass change
detection and run every job** on a manual run to require all stages.

On pull requests, changes confined to `config/stylelint/stylelint.config.json` and its
`stylelint.config.js` discovery wrapper skip server tests while retaining client validation.
The server class selector also ignores these two files alongside Java changes, preserving the
affected Java test selection. Other configuration files, server disk inputs and explicit full
validation retain their existing server-test requirements.

`quality` (`ci-quality.yml`) is where all static analysis lives, for **both** server and
client — Java/TypeScript style, lint, type-check, architecture, plus the Java-only analyses
(class-dependency caps, query over-fetching). `test` (`ci-test.yml`) runs only the server and
client test suites and the AI worker sandbox tests. On draft PRs the whole `test` workflow is deferred,
while `quality` still runs relevant style, lint, architecture and type checks on GitHub-hosted runners.
On drafts, **Quality / Client Style and Compilation** also type-checks the client with
`pnpm run type-check:client` after the existing compilation prebuild, so draft test-code type errors and the
type-aware Angular signal rules remain visible. This split (mirroring Angular/TypeScript/Vite) keeps a 30-second style
failure from being buried behind the multi-minute test jobs; the Java analyses are the server
half of a symmetric `quality` stage, alongside the client checks.

`e2e` **is** part of the required `all-required-ci-passed` gate. Helios history can exonerate known
flakes; without history, the ordinary Playwright verdict applies:

- **`e2e`.** E2E takes up to ~2 hours and is flaky enough that a naive required gate would block
  good PRs on noise. Instead, `report-results` classifies each surviving failure against Helios
  history (`classify-failures.js`): a real (non-flaky) regression fails the job and **blocks
  merge**, while a run whose only failures are known-flaky is **exonerated and passes green**. The
  per-test detail (✅/⚪/❌ per phase, plus Helios flakiness scores) lives in the E2E PR comment. The
  test steps are `continue-on-error`, so the honest verdict is decided once in `report-results`, not
  by any single phase job.

    Helios is optional. A missing secret, HTTP 401/403, outage, timeout or invalid response produces a
    warning and falls back to Playwright: passing tests (including those recovered by its existing
    retries) pass, while failures after retries remain blocking. Tests without matching history are
    classified as `unknown`, not as confirmed regressions or known flakes. An unknown failure cannot
    be exonerated by a known-flaky failure in another phase, and an unknown Phase 1 failure stops
    Phase 2. Infrastructure failures and missing results remain blocking. The history request has a
    ten-second deadline covering the complete response.

`codeql` is deliberately **advisory** (not in the gate's `needs:`): it runs for signal and reds the
run on a genuine failure, but never blocks merge.

- **`codeql`.** Static security analysis (Java + JS/TS) on every PR/push that changes scanned
  code. It is advisory because CodeQL must build the code itself to trace it (it cannot reuse
  `build`'s WAR), so it is a slow, heavyweight job that should not pace merge — but it runs on the
  GitHub-hosted pool, in parallel, so it adds no load on the self-hosted runners and no merge
  latency. That pool is shared with the required jobs, though, and a scan holds a slot for about
  12 minutes, so the job is skipped when it has nothing new to look at: for draft PRs (promoting
  one runs it), and when every changed file is a test, a translation, the generated OpenAPI
  client, a workflow, a skill or documentation (the `codeql_relevant` output of `detect-changes`).
  The same paths are excluded from analysis in `.github/codeql/codeql-config.yml`; keep the two
  lists in sync. Edits to `ci.yml`, `ci-codeql.yml` or the config file still run the scan. Fork
  PRs are excluded (the SARIF upload needs `security-events: write`, which fork tokens lack); forks
  are still covered by the post-merge push scan and the weekly scheduled scan. The `schedule:` cron
  lives in `codeql-analysis.yml` because cron cannot be expressed in a `workflow_call` reusable;
  that thin remnant reuses `ci-codeql.yml`, so the scan steps exist in one place.

To change the required set, edit `all-required-ci-passed`'s `needs:` (and mirror it in
`ci-summary`'s `ADVISORY` env, which labels the table). Branch protection still references one
context, so it never needs touching again.

### Why one entry point and not many

- **One trigger surface.** Path filters, branch filters, and concurrency live in one place.
- **No `workflow_run` chain.** E2E is a direct `needs: [build]` dependency, never a separate
  `workflow_run`-triggered workflow. A `workflow_run` listener executes the _default-branch_
  copy of the workflow file — so a PR editing E2E couldn't test its own changes — and needs a
  hand-rolled cancellation workaround for queue-stacking. Keep E2E a direct `needs:` edge.
- **Stable required check.** Branch protection requires exactly one job:
  `CI / All required CI Passed`. Renaming or adding child jobs does not require updating it.

### One runner for several short checks

Every job waits for a runner of the shared GitHub-hosted pool and then spends 15 to 40 seconds on the checkout and the
tools before its first check starts. A check of a few seconds is therefore a **step** of an existing job and not a job of
its own: `ci-repository-checks.yml`, `security-scans.yml` and the `workflow-checks` job of `ci-workflows.yml` collect
them. In these jobs

- every check is a step with a name of its own and `if: ${{ !cancelled() }}`, so that a failed check does not hide the
  result of the next one, and
- `ci-repository-checks.yml` ends with a step that names the failed checks as annotations on the page of the run.

A job of its own is right for a check that takes minutes, needs other permissions, or must not delay another job. For the
same reason `build-war` selects the E2E tests: it has the history and Node.js anyway, and E2E starts after it.

A job that compares commits needs the history (`fetch-depth: 0`). Add `filter: blob:none`, so that it downloads the
commits without the contents of old files: 51 MB instead of 721 MB. Leave the filter out where old contents are read, as in
the secret scan.

### Cancellation of superseded pull request runs

The umbrella workflow groups runs by PR number and sets `cancel-in-progress` for pull requests.
A new push cancels the previous revision so its E2E jobs release their self-hosted runners and the
new revision can start.

The `cancel-ci` job of `pr-automation.yml` also cancels active umbrella runs when the PR is closed or
merged. Because the security scans, the Android E2E tests and the title check are jobs of the umbrella, this
cancels them too. It looks up the exact `ci-pr-{N}` concurrency group and confirms the PR is still closed
before requesting cancellation. The closure workflow uses trusted base code and leaves the CI
run for the resulting `develop` push in its own group.

For pull requests, `build-war` runs on the self-hosted `aet-large-ubuntu` runners, so that a change reaches a test server
quickly. Pushes and releases build the `.war` on a fresh GitHub-hosted runner, because the self-hosted runners are
persistent and run the code of all pull requests.

Before reserving build or self-hosted test capacity, a step in the existing `detect-changes` job
checks that the PR is open and the run's head is current. It calls `.github/scripts/pr-ready.js`
immediately, reusing that job's runner and checkout. There is no deliberate delay or separate
readiness job. Non-PR events pass through, and PR concurrency cancels a superseded run when another
push arrives. API failures fail the required gate closed; an obsolete head skips expensive work.
Because `detect-changes` is in `all-required-ci-passed.needs`, a failed revision check cannot become
a green skip.

Jobs that must evaluate failed or skipped dependencies use `!cancelled()` in their job-level `if`,
including Phase 2, the E2E reporter, coverage reporting, the required gate and the CI summary.
This overrides the implicit `success()` check while allowing cancellation. Keep the explicit
result checks that decide whether Phase 2 is eligible and whether required jobs passed.

Do not use job-level `always()` for these jobs: GitHub re-evaluates job conditions during
cancellation, and a true condition keeps the job alive. An obsolete Phase 2 can then wait hours
for a runner while holding the PR concurrency slot and blocking the latest revision. Step-level
`always()` is still appropriate for bounded cleanup and diagnostics inside a cancellable job.
See [GitHub's cancellation reference](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-cancellation).

### Why `build_relevant` uses ignore-semantics

`detect-changes` decides whether the required `build`, `test`, and `quality` jobs run. It uses
**ignore-semantics**: they run unless _every_ changed file is clearly irrelevant
(markdown, `LICENSE`, or under `documentation/`). A new code or config path therefore causes
an _over-run_ (safe), never a silent skip of a required check (which would merge unbuilt
code). This is implemented as a dedicated `dorny/paths-filter` step with
`predicate-quantifier: every` and negation patterns — under the action's default `some`
quantifier the negations are inert, so the area filters (positive allow-lists) live in a
second step. Area filters include their own `ci-*.yml` workflow and helper-script paths, so
a PR that edits a required check also runs that check. Cascading skips don't bypass the gate
either: `detect-changes` is in the gate's `needs:`, so a change-detection failure fails the
gate closed.

### Skipping tests on a pull request

A draft `pull_request` event defers the entire `ci-test.yml` workflow: server tests, client tests and
AI worker sandbox tests. E2E and CodeQL also defer draft PRs. Relevant public style, lint,
architecture and type checks continue, including test TypeScript compilation in
**Quality / Client Style and Compilation**. The WAR build and the PR image needed for a draft test server
remain available. This saves test-runner time during implementation, with the tradeoff that
integration-test feedback arrives after **Ready for review** or a manual full CI run.

The `ready_for_review` event starts normal CI with conservative affected selection and full-suite
fallbacks. A successful draft run reports **Draft checks passed (tests deferred)** and cannot satisfy
**All required CI Passed**, including when the promotion keeps the same commit. Manual
`workflow_dispatch` runs on any branch, including a draft PR branch, use full suites when selected.
Area filtering can skip the Test stage for documentation-only changes. Enable **Bypass change
detection and run every job** to request complete validation regardless of the diff.

For ready PRs, the server suite is by far the largest consumer of the self-hosted `aet-large-ubuntu` runners
(four shards per run), and E2E is the slowest stage, so a **pull request** skips what it cannot
affect. `detect-changes` emits `run_server_tests` and `run_client_tests`, which `ci.yml` passes to
`ci-test.yml`, and `run_e2e`, which gates the `e2e` job. The skipped jobs report `skipped`; the `test` call as a whole still reports `success` when the other
suite passes, which is all the gate sees. A skipped or affected suite produces no full-coverage
artifact. Coverage reporters show the validation scope and only publish tables from complete suites.

- All three outputs are **deny-lists** in the `relevant` step, so a path nobody has classified runs
  the suite. The server suite is skipped only if every changed file is markdown, `LICENSE`,
  documentation, a client file (`src/main/webapp/**`), a client test (`src/test/javascript`,
  `src/test/vitest`), Playwright (`src/test/playwright`), or under `skills/`. The
  client suite is skipped only if every changed file is markdown, `LICENSE`, documentation, or under
  `src/main/java`, `src/main/resources`, `src/test/java` or `src/test/resources`. `build.gradle`
  is deliberately in neither list: `supporting_scripts/client/prebuild.mjs` reads the app version
  from it.
- Server tests read some files that the deny-lists (and `build`) treat as irrelevant: the
  translations under `src/main/webapp/i18n/`, `documentation/docs/developer/feature-usage-catalogue.mdx`
  and the markdown templates under `src/main/resources/` (`has_server_test_inputs`). Changing any of
  them runs the server suite, and `test` runs for it even when `build` would skip the whole run (a
  documentation-only change that includes the catalogue runs only the server suite). If a server
  test starts reading another client, documentation or markdown file, add it there, or the suite can
  be skipped under it.
- E2E runs against the built Docker image, so it is skipped only if every changed file is markdown,
  `LICENSE`, documentation, or a test that is not an E2E test: `src/test/java`, `src/test/resources`,
  `src/test/javascript`, `src/test/vitest`, and the `*.spec.ts` files under `src/main/webapp` and
  `packages`. Playwright specs are `*.spec.ts` too, which is why client specs are matched by
  location, and a change under `src/test/playwright` always runs E2E. `build` and the other required
  checks still run.
- Marking a draft ready for review starts a CI run,
  which runs E2E only if the changes also pass the `e2e_tests` filter above (a pull request that only
  changes tests still skips it). The PR Docker image (`docker-pr` in `ci-build.yml`) is built for
  internal pull requests only, because fork pull requests cannot push to GHCR, and only if the changes
  pass that same filter (`build_pr_image`). That includes Playwright files and drafts: a test server
  deploys the image of an open pull request, drafts included. A pull request that only changes tests
  gets no image, because neither E2E nor a deploy needs it, and a deploy of such a commit has no
  `sha-<commit>` image to find.
- Only `pull_request` events select individual affected suites. When the Test stage is selected,
  a push to `develop`, a merge group, a manual run and a release run both suites, because the coverage badge and Sonar read both
  suites' coverage there and `develop` is where anything that slipped past a pull request's own run
  would show up. Area filtering can skip an irrelevant Test stage; use the manual bypass to run every job.
- A pull request with 3000 changed files or more expands every suite's relevance: the changed files come from the pulls
  API, which stops at 3000, so the filters may not have seen all of them. That covers the server
  suite, the client suite, E2E, the PR image and the Liquibase checks (`has_liquibase`). Draft test/E2E
  deferral still applies; the image remains available and promotion enables normal test execution.

### Selecting tests within a pull request

Ready PRs use affected selection after the area filters decide a suite is relevant. Selection is
relative to the merge base with the actual PR target; missing history falls back to complete tests.

- **Server:** the Python source dependency selector emits an explicit class plan on a public runner.
  It follows imports, same-package references and injectable inheritance through both source revisions.
  Type arguments and empty marker interfaces do not connect unrelated implementations. Production
  changes include tests of affected modules and their typed and HTTP endpoint consumers; isolated test edits can select
  individual classes. Mandatory architecture and source-scanning guards remain included and count
  toward the breadth limit. The plan's exact classes reach Gradle through `artemis.test.classes`;
  execution jobs need only a shallow checkout. Shared contracts, core/configuration, ambiguous wiring,
  unknown inputs and broad selections retain the four-shard suite. `get_changed_modules.sh` retains
  its conservative CSV interface for other callers.
  The full suite leaves out the tests tagged `ArchitectureTest` when `quality` runs, because its
  **Server Code Style** job runs the same tests for the same commit. A change that starts the Test stage but
  not `quality` keeps them.
- **Client:** `pnpm run test:ci:affected --base-ref <fetched-pr-target-ref>` expands changed Angular templates
  and styles to their TypeScript owners, including stylesheet imports, then uses Vitest's transitive dependency
  graph for both ordinary and Monaco specs. Specs importing Node's filesystem APIs always run because
  source reads do not create graph edges. These guards do not suppress the full-suite fallback when the
  changed source has no related specs: every changed source or resource owner must have a graph
  relationship in at least one project. Shared leaf components, services and utilities use that same
  graph instead of forcing full tests by directory name. The job prints the selected specs. Bootstrap,
  generated inputs, configuration, unsupported resources, deletions/renames and graph failures retain
  full validation. Strict test compilation prepares assets once; `--prebuilt` reuses them for test
  execution, including full fallbacks. Standalone callers still prepare assets by default.
  Ready PRs retain the strict client type check and the custom lint-rule tests in the client suite.
  Drafts run the type check in **Quality / Client Style and Compilation**. A selected test failure fails;
  it does not retry as a full suite.
- **E2E:** mapped application changes run their module tests, declared cross-module consumer workflows,
  changed E2E specs and login/logout/system-health smoke specs. The checked-in dependency contract must
  account for every discovered spec; additions or unsupported inputs fall back to complete validation.
  An audited exact-file client surface can replace its broad module for that file only; for example,
  exam-management UI fixes do not inherit the shared student-course container's exam dependency.
  A mixed change still unions the broader files' consumers.
  Java/client unit tests and documentation accompanying a bugfix do not force full E2E. Neither do the
  exact ESLint, Oxlint and Stylelint entrypoints. A TUM AET UI version update changes `package.json` and
  `pnpm-lock.yaml` and therefore always runs the complete client and E2E suites.
  In mixed changes the selector still evaluates the runtime changes and their consumers. Shared runtime,
  configuration, Playwright helpers and unknown dependencies do. The selector resolves exact spec paths
  and computes a disjoint remaining set. Ordinary eligible PRs intentionally omit Phase 2; full callers
  retain it. Missing expected results fail, and non-PR events keep complete validation.

Use `supporting_scripts/ci/E2E-tests/verify-test-determination.sh --all` to verify every mapping against
the production selector. It rejects overlapping phase assignments and missing specs; it does not
maintain a second selection algorithm.

Affected tests keep JUnit results and diagnostics but omit whole-project coverage generation,
thresholds and uploads. Both internal and fork PR reporters remove stale coverage tables when a
complete result is unavailable and state the scope and actual test result. Only successful full-mode
jobs publish `Server JaCoCo XML` and `Client Coverage Summaries`; fork reporting infers coverage scope
from GitHub's exact run-attempt scope marker and artifact metadata without executing PR code.

Pushes to `develop`, `main` and `release/*`, merge groups, published Artemis releases and manual CI
runs retain full suites and coverage when their Test stage runs. To request complete validation of a PR branch before merging,
dispatch **CI** on that branch with **Bypass change detection and run every job** enabled. Re-running
a PR event preserves affected selection. Full validation on a merge group depends on use of the merge
queue; a normal PR's green required gate certifies its selected scope.

`ci-workflows.yml` runs behavioral tests for selection, current-revision checks and coverage reporting
when their implementations change. New global inputs or unsupported dependency mechanisms should
fall back to full validation until their selection is explicitly covered.

### Dependency submission

`dependency-submission.yml` is the sole Gradle dependency snapshot producer. It runs on dependency
changes on `develop`, weekly and on demand, using GitHub-hosted runners. Keep **Automatic dependency
submission** disabled under **Settings → Advanced Security**, while leaving **Dependency graph** and
**Dependabot alerts** enabled. The managed producer also runs on PR updates and branches, duplicating
work whose non-default-branch snapshots do not update the repository graph. This switch is a repository
setting, so reviewing or reverting the workflow files does not change it; re-enable the managed producer
if the dedicated workflow is removed without a replacement.

## Action pinning policy

- **All external actions**, including `actions/*` and `github/*`, are pinned to a
  40-character commit SHA with a `# vX.Y.Z` trailing comment. This is the
  [GitHub-recommended supply-chain mitigation](https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions#using-third-party-actions)
  and matches the org policy GitHub now supports enforcing.
- **Local actions and reusable workflows** use relative paths. The `actionlint` install
  script uses a release tag and a verified SHA-256 checksum before execution.
- **Don't hand-bump the SHAs.** Renovate (`renovate.json`) reads the `@<sha> # vX.Y.Z`
  format and opens PRs that update both the SHA and the comment together — keep the comment
  in that exact shape so it stays auto-maintained.
  The `helpers:pinGitHubActionDigests` preset also pins newly added action references.
- **The policy is enforced.** `supporting_scripts/check_action_pinning.py` runs in `ci-workflows.yml`
  and fails on any `uses:` in `.github/workflows` or `.github/actions` that is not a local path,
  a Docker image digest, or `owner/repo@<40-hex SHA> # vX.Y.Z`. It parses the files with PyYAML,
  which the Ubuntu runners provide. Run it locally with
  `python3 supporting_scripts/check_action_pinning.py`; its unit test is
  `supporting_scripts/test_check_action_pinning.py`.

## Gradle build cache

`gradle.properties` sets `org.gradle.caching=true`. Gradle then stores task outputs, compiled classes above all,
in the local build cache, and `setup-gradle` saves that cache with the rest of the Gradle home. As with the
dependency cache, only `develop` runs write it; pull request and merge queue runs restore the entry of the same job
and only read it.

A pull request that changes no test source and no public signature in `src/main/java` gets `compileTestJava` from the
cache, provided its job's `develop` run saved an entry for the same inputs: Gradle keys test compilation on the test
sources and on the ABI of the main classes, not on their method bodies. `compileJava` itself recompiles whenever any main source
changes, since the server is a single Gradle project. Jobs on the same run do not share the cache with each other; they
start in parallel and each one reads what its own `develop` run saved.

Two exceptions keep the cache from changing what CI checks:

- `Test` tasks never use the cache (`gradle/test.gradle`). Their results depend on Docker, Testcontainers and images
  that Gradle does not track, and CI reads each run's console log for failed tests and server starts.
- `ci-codeql.yml` builds with `--no-build-cache`. CodeQL extracts Java by tracing javac, so classes taken from the cache
  would be missing from its database.

## Reusable workflows — `ci-*.yml`

Most `ci-*.yml` files have `on: workflow_call:` and are invoked only by `ci.yml`. `ci-gradle-wrapper.yml` also has the direct push trigger documented above. Rules:

1. **No `concurrency:` block inside a reusable.** The parent's group already applies. A
   child-level `concurrency:` block can cancel a queued child while the parent run stays
   alive, leaving the parent hung. This is the documented pitfall in
   [actions/runner#3205](https://github.com/actions/runner/issues/3205).
2. **Per-job `permissions:`** with default-deny at workflow level. Reusables cannot elevate
   permissions above what the caller grants — they can only narrow them.
3. **Secrets declared explicitly.** No `secrets: inherit`. The
   [2026 Actions security roadmap](https://github.blog/news-insights/product-news/whats-coming-to-our-github-actions-2026-security-roadmap/)
   removes implicit inheritance.
4. **Inputs typed as `boolean` / `number` where appropriate** (not stringy).

## Retained top-level workflows

These workflows are intentionally NOT folded into the umbrella:

| Workflow                                                | Reason                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| ------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `codeql-analysis.yml`                                   | Holds only the weekly `schedule:` cron (cron cannot live in a `workflow_call` child). The PR/push CodeQL signal is folded into the umbrella as the advisory `codeql` job (→ `ci-codeql.yml`), which the scheduled remnant also reuses.                                                                                                                                                                                                                                                                        |
| `publish-hyperion-sandbox-image.yml`                    | Manual publication of independently versioned Hyperion toolchain images; separate from Artemis application releases.                                                                                                                                                                                                                                                                                                                                                                                          |
| `test-mysql.yml`                                        | Manual-only (`workflow_dispatch`). Sibling DB engine to PostgreSQL.                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `nightly-lti-interop.yml`                               | Scheduled default-branch interop check; not part of PR/push CI.                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| `nightly-exercise-images.yml`                           | Scheduled (daily, 05:00 UTC) and manually dispatchable offline build of the Java, Kotlin, Rust, JavaScript, TypeScript, Swift, Ruby, Dart, C#, Python, R, C, C++, Go, OCaml, Bash, VHDL, Assembler and Haskell exercise templates in their configured images, including the project type image of C (no network, so a missing dependency fails); opens a tracking issue on failure; not part of PR/push CI.                                                                                                   |
| `nightly-iris-e2e.yml`, `nightly-hyperion-e2e.yml`      | Scheduled (daily, 02:00 and 04:00 UTC) and manually dispatchable E2E checks of the latest `develop` with a mocked LLM (Iris against the real Pyris service, Hyperion with a local mock); non-blocking monitoring, not part of PR/push CI.                                                                                                                                                                                                                                                                     |
| `dependency-submission.yml`                             | Submits the Gradle dependency graph on `develop` pushes that change a build file, weekly, and on demand (`workflow_dispatch`). Replaces the repository setting "Automatic dependency submission", which ran on every branch and pull request although GitHub discards a snapshot of any non-default branch. Keep that setting off.                                                                                                                                                                            |
| `docs-maintenance.yml`                                  | Weekly `schedule:` cron (cannot live in a `workflow_call` child). Keeps one issue open for the pages that were not reviewed for a year and one for external links that no longer work, and closes them when the problem is gone.                                                                                                                                                                                                                                                                              |
| `deploy-documentation.yml`                              | **Split:** the automatic develop-push docs deploy is now ci.yml's `deploy-docs` job (reusing `ci-docs.yml`'s build); this file is the `workflow_dispatch` manual-redeploy fallback. Both share the `pages` concurrency group.                                                                                                                                                                                                                                                                                 |
| `testserver-deployment.yml`, `prod-like-deployment.yml` | Manual deploy workflows.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| `pullrequest-coverage-reporter.yml`                     | **Fork PRs only.** Posts the coverage table for fork PRs (where an in-run token can't write); hardened against a `workflow_run` pwn-request. Internal PRs use `ci.yml`'s in-run `coverage-report` job instead, so the table appears at ~test time rather than after the run.                                                                                                                                                                                                                                  |
| `pr-automation.yml`                                     | The single `pull_request_target` workflow: labels, author assignment, the `ready for review` label, the `ready to merge` and description validators and the cancellation of a closed PR's CI. These jobs need a write token or secrets, which a fork's `pull_request` run never gets. Each job's `if` selects the event actions it handles, so every pull request event starts this workflow at most once. GitHub always runs the default branch's copy, so a pull request cannot test its own changes to it. |
| All `issues` / `schedule` workflows                     | Run on different trigger surfaces.                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |

The documentation maintenance link check resolves root-relative site URLs against the checked-out documentation
root before filtering to external HTTP(S) links. Maintenance issue bodies stay below GitHub's limit; oversized
reports link to the full workflow logs, which retain every finding. Transient external outages remain report findings.

## Docker images

`ci-build.yml` builds the server and client once, in `build-war`, and every Docker image packages that `.war`
through the Dockerfile's `external_builder` stage instead of building the application inside the image:

- `exam-pdf` tests and builds the exam PDF renderer (`ci-exam-pdf.yml`) and publishes it with the tag of the commit, except for forks. E2E and test servers pull that tag.
- `docker-pr` pushes an amd64 image per role for internal pull requests (`pr-<number>`, `sha-<commit>`), which E2E and test
  server deployments pull.
- When the build runs for any other event (a push, a merge group, a release or a manual run), `docker-release-platform`
  builds one image per role (`universal`, `core`, `buildagent`, `aiworker`) and architecture on a native
  GitHub-hosted runner (`ubuntu-24.04`, `ubuntu-24.04-arm`) and pushes it by digest. `docker-release` then publishes
  the two images of each role as one multi-arch manifest with the tags `latest` (default branch), the branch or
  release tag name and `sha-<commit>`. For releases and `develop`, `main` and `release/*` pushes,
  `sign-mainline-image` signs it; merge-group and manual images stay unsigned.

### Docker layer cache

All caches of the repository share 10 GB, and GitHub evicts the entries that were not used for the longest time.

- **The Artemis images use no layer cache.** Most of their layers hold the `.war`, which is new in every commit. Writing
  the layers took 50 to 220 seconds per image, a hit saved less than 50, and the layers of a few pull requests filled
  the 10 GB, so that the Gradle and pnpm caches were gone when the next run needed them (3 minutes more per Gradle job).
- **The renderers, the JPlag worker and the Apollon converter use one**, because their sources rarely change and an
  uncached build takes up to 15 minutes. Only `develop` writes it. Every other run reads it, so a pull request that does
  not change such a service gets its image within a minute. `ci-policy.test.cjs` checks this rule.

### What the images hold

Each image holds exactly the `.war` that E2E tests and that a release uploads, and a release or mainline
image carries the SBOM because `build-war` builds those with `-Psbom`. The Dockerfile's own `builder` stage remains
for local builds and for `testserver-deployment.yml`, which builds an image itself when CI has not published one for
the commit.

## E2E image identity and readiness

PR images are deliberately retained after a PR closes. Immediate deletion is housekeeping,
and GitHub currently provides container-image storage and bandwidth free of charge
([billing policy](https://docs.github.com/en/billing/concepts/product-billing/github-packages)).
The same image version carries both `pr-<number>` and `sha-<commit>` tags; deleting the version
can break CI still pulling it after a merge and remove images needed for later reproduction or
redeployment.
Registry deletion also does not reclaim Docker disk space on self-hosted runners.

After stopping the dedicated E2E runner's containers, setup prunes unused images older
than 24 hours carrying this repository's OCI source label. Exercise, browser and database
images remain cached. Setup then checks the Docker data filesystem for the broker's
10% free-space requirement plus 10 GiB for image pulls, builds and artifacts. If space is
low, it evicts unused default-builder cache until the reserve is met, retaining a
512 MB cache floor. It then reads the filesystem statistics again against the same reserve.
If space remains low, setup removes the age restriction for unused Artemis images carrying
the same source label and checks space again. Images referenced by containers and the
exercise, browser and database image caches remain protected. Recent application images
are kept whenever the reserve is already met; a busy runner can otherwise accumulate
more than a day's available space before the normal retention window expires.
Persistent insufficient space or failed cleanup is a setup failure: reclaim space or expand the runner disk rather than
raising the broker's disk limit or retrying websocket-dependent tests. Setup failures
still run teardown, but do not require or classify reports from tests that never started;
missing reports after test execution starts remain fatal.

There is no PR-close image-cleanup workflow. Automatic deletion would require package **Admin**
access, expanding the capabilities of repository jobs with package-write tokens across the shared
PR/release package. Keep the current package permissions. If registry growth becomes a practical
problem, design a separate retention policy that protects release images and images still in use.

Both build paths upload a `docker-tag` artifact containing `sha-<commit_sha>` for the exact
revision checked out by the build. E2E setup rejects an artifact for any other revision;
branch names and PR aliases remain convenient publishing tags but are never E2E inputs.
After pulling, `verify-image-revision.sh` checks the image's
`org.opencontainers.image.revision` label before Compose starts any services. The PR build
sets this label to the PR head SHA explicitly, because the event SHA identifies a merge commit.
All nodes in the multi-node stack use the same verified image.

Nginx waits for healthy application services. Before authenticating users or warming caches,
Playwright global setup polls `/management/health/readiness` on the configured base URL and
every direct core-node URL in `MULTI_NODE_URLS`. Each must report HTTP 200 and status `UP`
within a shared readiness budget of ten minutes in CI, because the test container installs its
dependencies while the server still starts; failure lists each unavailable URL and its last
probe result. This uses the readiness group so an unrelated external connector does not block
startup. JUnit reporting jobs receive `checks: write` from the umbrella and narrow that
permission to the jobs that create report check runs.

Regression tests for delayed readiness, unavailable nodes and image revision mismatches run
with `pnpm run test:rules` (or select `supporting_scripts/ci/E2E-tests/setup.spec.mjs`).

## Docker Hub images on the self-hosted runners

The jobs on the self-hosted runners never pull from Docker Hub. Docker Hub limits anonymous pulls per IP address,
and the runners share few addresses, so when the allowance is used up a pull stalls without an error: Testcontainers
reports `Docker image pull has not made progress` and the E2E setup cannot provision the exercise images. The AET
Harbor instance runs a proxy cache for Docker Hub, `harbor.aet.cit.tum.de/dockerhub-ghr-proxy`, and every Docker Hub
image comes through it:

- `supporting_scripts/ci/pull-through-registry-proxy.sh` pulls a Docker Hub image from the cache and tags it with
  its original name, so compose files and the Artemis build agent find it under the name they ask for. Images of other
  registries (`ghcr.io`, `quay.io`, ...) are pulled directly. The E2E jobs use it for the exercise images and for all
  images of the compose stack (with `--refresh`, in place of `docker compose pull`); the Android job uses it for the
  MySQL image. It pulls all images it is given at the same time.
- `.github/actions/testcontainers-registry-proxy` pulls the Ryuk image and sets `TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX`
  for the server test jobs, so Testcontainers sends all its Docker Hub pulls to the cache. It also provisions the two
  exercise images that `LocalCIDockerImageIntegrationTest` preloads, under their original names: with the prefix set,
  Testcontainers would cache them under the proxy name, and the build agent, which asks for the original name, would
  pull them from Docker Hub on a cold runner.
- The small Alpine container that returns the ownership of leftover files before a checkout is pulled through the
  cache as well.

There is deliberately no fallback to Docker Hub: it would hide a broken cache until Docker Hub throttles the runners
again. When the cache cannot be reached, the helper fails after a ten second probe with `Registry proxy unreachable`.
The runners must therefore be able to connect to `harbor.aet.cit.tum.de:443`. Check it from a runner with
`curl -sS -o /dev/null -w '%{http_code}\n' https://harbor.aet.cit.tum.de/v2/`, which prints `401` when the cache
answers.

The runners also have a Docker registry mirror in `/etc/docker/daemon.json`, `docker-mirror.aet.cit.tum.de:8765`, which
serves Docker Hub images at the registry root. It is a transparent path for every project that shares the runners,
but it only applies to images with a Docker Hub name, and the Docker daemon falls back to Docker Hub when the
mirror does not answer, after a connect timeout on every pull. That is why the Artemis jobs name Harbor explicitly
instead of relying on it: the helper pulls from `harbor.aet.cit.tum.de/dockerhub-ghr-proxy`, which the mirror does not
touch, and fails visibly.

The Harbor check above says nothing about the mirror, because they are separate endpoints. Check the mirror on its own
from a runner when pulls stall. `docker info --format '{{json .RegistryConfig.Mirrors}}'` prints the mirrors the Docker
daemon actually uses; a change to `/etc/docker/daemon.json` only counts after `systemctl reload docker`. Then
`curl -sS -o /dev/null -w '%{http_code}\n' https://docker-mirror.aet.cit.tum.de:8765/v2/` prints `200` when each
mirror answers. A mirror entry that points at a host the runners cannot reach makes every pull slow.

Images that Docker pulls by itself during a job are not covered by the helper or the action. Adding such an image to
the helper does not help when a command pulls it again: `docker pull`, `docker run --pull=always` and
`docker compose pull` contact Docker Hub for a Docker Hub name whatever the helper provisioned, and the Testcontainers
prefix does not affect Docker CLI commands. Replace those pulls with the helper (`--refresh` forces a fresh pull) or
name the Harbor image directly (`harbor.aet.cit.tum.de/dockerhub-ghr-proxy/library/postgres:18` instead of
`postgres:18`). The images of a job `container:` or of `services:` are pulled by the runner before the first step runs,
so neither the helper nor the action can route them; name the Harbor image in the declaration. No workflow declares
either today. A Docker Hub image in a workflow of a GitHub-hosted runner needs no change, because those runners have
their own allowance.

## Concurrency model

| Event                        | Group key                      | Cancel in progress? |
| ---------------------------- | ------------------------------ | ------------------- |
| `pull_request`               | `ci-pr-{N}`                    | yes                 |
| `merge_group`                | `ci-mq-{head_sha}`             | no                  |
| `release`                    | `ci-release-{tag}`             | no                  |
| `push` / `workflow_dispatch` | `ci-{github.ref}-{github.sha}` | no                  |

Concurrency is configured on the umbrella and its calling jobs. Reusables share the umbrella's `run_id`, so the
parent's concurrency lock applies transitively. **Never** add a `concurrency:` block to a
`ci-*.yml` reusable — it creates a second lock that can deadlock the parent
([actions/runner#3205](https://github.com/actions/runner/issues/3205)).

Distinct push commits run independently so a long E2E phase cannot hold back the next commit's
WAR or image build. Their mutable publishing aliases can therefore move while an earlier run
is still active, which is why E2E consumes the exact commit tag and checks its revision.

Within the umbrella, E2E calls for `develop` pushes share a separate job concurrency group.
The running suite finishes. GitHub queues the other calls so out-of-order builds cannot
displace the tip. When a call starts, a hosted job compares its build SHA with the current
`develop` tip. Superseded calls finish without using an E2E runner and report their skip
in CI. A failed tip check fails CI. Release, merge-queue, manual and PR suites keep their
individual validation. Per-commit builds still produce the WAR and image.

E2E jobs use the `e2e-test` label. A runner with only this custom label supplies dedicated E2E
capacity. A runner that also has `aet-large-ubuntu` accepts general build/test jobs as well.
The infrastructure inventory owns these labels so that re-registration preserves the reservation.

The umbrella keeps one pending run per workflow-level concurrency group. Repeated runs for the same ref and
commit can still replace a pending run. Documentation builds on every `develop` push so any
replacement run deploys the complete documentation tree. Pull requests use `has_docs`.

The `deploy-docs` **job** in `ci.yml` carries a job-level
`concurrency: { group: pages, cancel-in-progress: false }`. Job-level concurrency is safe (it is
not the reusable-workflow lock that #3205 warns about), and the repo-global `pages` group
serializes every GitHub Pages deploy across umbrella runs and manual redeploys in
`deploy-documentation.yml`. `coverage-badge` has no job-level group. Badge and release metadata
updates can overlap; the shared publisher retries a non-force push after fetching and rebasing
over the other writer. A conflict keeps the published files and emits a warning.

## The coverage badge

The `coverage` badge in the root `README.md` is a self-hosted `coverage.svg` on the orphan
**`badges`** branch, rendered locally from our own `coverage.json` without a hosted badge API.
`ci.yml`'s `coverage-badge` job recomputes it on every `develop` push,
from the same `Server JaCoCo XML` and `Client Coverage Summaries` artifacts the `test` job already
uploads — no test re-run. The figure is
`(server.covered + client.covered) / (server.total + client.total)` over **lines**, the one metric
JaCoCo and Vitest both emit natively, so it is weighted by codebase size rather than being a mean
of two percentages. E2E contributes nothing: `ci-e2e.yml` is black-box Playwright with no JaCoCo
agent and no instrumented client build, so it produces no coverage data.

**The badge is deliberately sticky.** Three guards each cause the previous value to stand rather
than publishing a worse one:

1. The job runs only when `test` **succeeded**. A run with a flaky failure has artificially low
   coverage — tests that never ran cover nothing — so it is never published.
2. `compute-coverage-badge.mjs` refuses a report that is missing, truncated, or measured/covered
   zero lines. Truncation matters more than it sounds: the parser anchors on the last `</package>`,
   so a report cut short mid-package would otherwise read a _sourcefile_-level counter and publish a
   small but entirely plausible wrong number. It therefore asserts that nothing but report-level
   counters separates that anchor from `</report>`.
3. It refuses a value whose combined line **total** collapsed below half the published total. That
   catches a vanished module report without freezing on a genuine coverage regression, which leaves
   the denominator intact.

Every rejection is a no-op: the job exits 0 without committing, and GitHub keeps serving the last
good SVG. Nothing about the badge can turn `develop` red.

**Guard 3 latches, by construction.** It compares against the last _published_ total, which only
advances when something is published. So a legitimate halving of the combined line total — a large
module deleted, or Vitest's `include` narrowed — trips it on every subsequent develop push rather
than settling. That is why the script exits **4** for a tripped guard and **3** for the routine
"value unchanged" case: the job turns 4 into a `::warning::`, which is the only signal that would
make such a freeze noticeable. The escape hatch is a manual re-seed, documented in
[the script's README](../../supporting_scripts/code-coverage/coverage-badge/README.md).

Commits land on `badges` only, never on `develop`, and only when the rendered value actually
changes. Between changes the file's `exact`/`sha`/`updatedAt` fields go stale by design — they feed
only the coarse guard in (3), which does not need to be current. Nothing loops: no push trigger in
this repo matches `badges`, and GitHub does not fire workflows for `GITHUB_TOKEN` pushes.

The logic is unit-tested in `supporting_scripts/code-coverage/coverage-badge/compute-coverage-badge.spec.mjs`,
which runs as part of `pnpm run test:rules` in the client test job.

## The release and license badges

`publish-badges.yml` renders `latest-version.svg` and `license.svg` locally and publishes them to
`badges`. It runs on release publication, edits, deletion and unpublication, daily, and on manual
dispatch. The daily run repairs missed events and allows the three new SVGs to be bootstrapped
from the existing coverage JSON without another test run. GitHub serves the SVGs directly from
`raw.githubusercontent.com`; the README has no Shields dependency. No badge npm packages,
external fonts, or rendering services are involved.

The version comes from the highest stable numeric Artemis release returned by GitHub's paginated
releases API, accepting tags such as `10.3` and `v10.3.1`. Drafts, prereleases, scoped `@tumaet/*`
package releases and development version files are excluded. A late maintenance release therefore
cannot make the badge move backwards. The license is the repository's static MIT license. Source
or publishing failures preserve the previous SVGs and are advisory. Sonar and OpenSSF
badges continue to come directly from their authoritative services.

The trusted tooling is checked out from the default branch even for a release event referencing
an older tag. Only the separate `badges` checkout retains write credentials. Both publishers use
`supporting_scripts/badges/publish-badges.mjs`; concurrent writers fetch and rebase before retrying
up to three non-force pushes. No commit lands on the development branch. Tests exercise release
selection, SVG escaping, failed inputs and real Git writer races, using Node's built-in test runner
in `ci-workflows.yml`.

After deployment, manually dispatch **Publish README Badges** once to create all three SVGs before
expecting the changed README URLs to resolve. If the orphan branch is absent, follow the
[re-seeding instructions](../../supporting_scripts/code-coverage/coverage-badge/README.md#re-seeding-the-badges-branch),
then dispatch the workflow. For local rendering and tests, see
[the badge tooling README](../../supporting_scripts/badges/README.md).

## The code quality analyses

**SonarQube Cloud is a required pre-merge quality gate** for relevant ready PRs. The scanner waits
for the server verdict; scanner, upload, timeout and quality-gate failures fail **All required CI
Passed**. The Codacy integration is disabled for Artemis.

PR analysis uses the PR number, exact head SHA, original source branch and actual target branch.
All configured **new-code** conditions apply: reliability, security, maintainability, coverage,
duplication and reviewed security hotspots. Fix existing findings in source and preserve the quality
gate and scan scope.

The existing Sonar job also requires **zero newly duplicated lines** on PRs. It reads the absolute
`new_duplicated_lines` count from the completed analysis: a rounded **0.0%** does not pass if even
one newly duplicated line remains. The job summary records new duplicated lines, blocks and total
new lines. This verification performs only metadata/measure reads; it does not start another scan
or repeat tests. It applies to scanned PRs and secretless verification of maintainer-published
fork analyses. A valid Sonar response with `component.measures: []` can pass for a PR with fewer
than 3,000 changed files when GitHub confirms that every changed path is outside Sonar's source
roots or is an excluded `.spec.ts` file. If the remaining paths are all YAML files in
`src/main/resources/`, the check accepts empty metrics only when Sonar's file tree for that PR
confirms zero analyzed files.
The comparison must still match after the final Sonar request. Missing or invalid response
bodies, partial metrics, unavailable APIs, changed analyses, and source or target mismatches fail
verification. Sonar tracks the existing default-branch duplication while the PR guard checks
additions within the configured analysis scope. The generated OpenAPI client
(`src/main/webapp/app/openapi/`) is excluded from duplication detection through
`sonar.cpd.exclusions` in `gradle/sonar.gradle`; all other rules still apply to it.

### Scope, coverage and runner cost

Analysis runs on GitHub-hosted `ubuntu-latest` with Java 25, Node 26, client dependencies and
compiled Java bytecode. It skips the Angular application bundle and never
reruns tests. Drafts, superseded revisions and changes entirely outside Sonar's source/configuration
scope skip analysis. Unknown scope and the 3,000-file API limit expand validation. Draft promotion
or PR retargeting starts current validation. Body/title edits neither cancel source validation nor
publish its canonical required check.

Complete test runs reuse their JaCoCo XML and LCOV artifacts. Affected client runs emit measured
selected-spec LCOV as **Sonar Client Coverage**, with independent normal/Monaco reports. The client
runner initializes Istanbul before related-test discovery, so Angular transforms cached during
selection retain coverage instrumentation when the selected tests execute. Affected server runs
upload existing execution data as **Sonar Server Coverage**. A trusted XML-only Gradle
task generates the selected Java report on the Sonar runner after compilation, without rerunning
tests or generating the full module/HTML/coverage-verification graph.

Sonar imports reports with successful matching test producers. Full-project badges use full-suite
reports. In Sonar's selected reports, unexecuted changed lines count as uncovered. The configured
Sonar coverage conditions still apply. There are no old-revision substitutions, PR coverage
exclusions or forced complete suites solely for Sonar.

### Fork and token-restricted PRs

Automatic fork events, and token-restricted internal PRs such as Dependabot updates, execute no
source in the analysis job and do not receive the Sonar token.
A required secretless verifier accepts only a passing public Sonar record matching the original
PR number, exact head SHA, source branch and Sonar **target** branch. Missing/stale evidence,
failed gates, malformed responses and API errors block merging.

After reviewing and accepting that exact commit as trusted, a maintainer can keep the original PR:

1. Push the reviewed exact head to internal `chore/sonar/pr-<number>`. Update this promotion ref explicitly
   if the PR head changes.
2. Dispatch **Sonar** from the trusted default branch with `pull_request_number=<number>`, leaving
   `analyze_default_branch=false`. The workflow validates the promotion ref against the current open
   PR head before checkout; this input cannot choose an arbitrary SHA.
3. Wait for a passing quality gate, then rerun only the original PR's **Sonar** verification job.
   Its dependent aggregate reruns without repeating upstream tests.

Promotion is an explicit maintainer trust decision: promoted build scripts run with the analysis
token during that manual scan. Never automatically promote or analyze unreviewed fork code with
secrets. Trusted tools and source use separate checkouts, supporting promoted commits predating
these helpers.

### Develop analysis and recovery

Successful test runs on `develop` still publish full-branch analysis and README badges. The gate
badge measures new code; rating badges measure all open project findings. Fixing existing bugs
therefore accompanies prevention in PRs. Merge-group and relevant manual CI runs also include Sonar.

A standalone **Sonar** dispatch normally analyzes its selected ref. Scanner recovery can use
`analyze_default_branch=true` to analyze the real default-branch source with the selected workflow
revision. Recovery and a PR number cannot be combined. Branch recovery imports only verified
complete exact-source coverage. Promoted PR scans can import complete or explicitly selected
exact-source coverage with successful producers. Promoted PR recovery additionally requires the
successful CI run's recorded target branch to match the current PR target. Retargeted PRs and older
runs without that metadata need a fresh successful CI test run before recovery can reuse coverage.

The scanner has its own heap (`SONAR_SCANNER_JAVA_OPTS=-Xmx6g`). A failed upload leaves old analysis
and badges unchanged. Verify the processed revision and server gate as well as the job conclusion.
Sonar's GitHub App may post separate decoration; the required CI aggregate waits for the scanner's
server-side verdict directly.

## Adding a new CI check

1. Create a new reusable `ci-<name>.yml` with `on: workflow_call:` (no concurrency block).
2. Add a job in `ci.yml` (the `permissions:` block is mandatory — the workflow defaults to
   `{}`, so a job without it cannot even `checkout`):
    ```yaml
    <name>:
        name: <Human-readable name>
        needs: detect-changes
        if: needs.detect-changes.outputs.<flag> == 'true'
        uses: ./.github/workflows/ci-<name>.yml
        permissions:
            contents: read # widen to whatever the reusable's jobs actually need
    ```
3. Wire it into the two terminal jobs:
    - Add `<name>` to the `needs:` list of `all-required-ci-passed` (for a **required** check) —
      the gate accepts `success` and `skipped`, so path-filtered skips pass naturally. No
      branch-protection change is needed; the gate's `name:` field is what's required.
    - Add `<name>` to `ci-summary`'s `needs:` so it appears in the Summary table. For an
      **advisory** check, add it to `ci-summary`'s `ADVISORY` env **instead of** the gate's `needs:`.

### Hyperion sandbox image

`publish-hyperion-sandbox-image.yml` publishes independently versioned toolchain images on manual dispatch.
It is separate from Artemis release CI, like the build agents' build-image lifecycle.
See [the sandbox operations guide](../../deployment/docker/hyperion/README.md#offline-java-build-image-gradle-and-maven)
for publication, version updates and the first-publication check.
