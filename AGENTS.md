# Repository guidelines

## Task-specific guidance

Read the checked-in skill for the task at hand. Installation is optional for reading these files;
see [Work with AI](documentation/docs/developer/work-with-ai.mdx) for native skill discovery.

| Task                                                           | Guidance                                                   |
| -------------------------------------------------------------- | ---------------------------------------------------------- |
| Start a change, or decide which review comments to implement   | [scope-control](skills/scope-control/SKILL.md)             |
| Run, write, or debug Playwright E2E tests                      | [e2e-pr-check](skills/e2e-pr-check/SKILL.md)               |
| Diagnose failed, stuck, or missing CI checks                   | [ci-triage](skills/ci-triage/SKILL.md)                     |
| Change server Java or investigate an architecture violation    | [server-arch-gates](skills/server-arch-gates/SKILL.md)     |
| Change a database schema or fix a failing changeset            | [liquibase-migration](skills/liquibase-migration/SKILL.md) |
| Change Angular application code or its TUM AET UI integration  | [client-conventions](skills/client-conventions/SKILL.md)   |
| Write or debug JUnit or Vitest tests                           | [write-tests](skills/write-tests/SKILL.md)                 |
| Set up, build, or troubleshoot the local application           | [local-setup](skills/local-setup/SKILL.md)                 |
| Test a change in a local browser across every affected screen  | [browser-qa](skills/browser-qa/SKILL.md)                   |
| Render, update or add documentation trailers                   | [trailers](skills/trailers/SKILL.md)                       |
| Upgrade Spring or an overridden library version                | [spring-upgrade](skills/spring-upgrade/SKILL.md)           |
| Verify a change against the user documentation of its features | [verify-artemis](skills/verify-artemis/SKILL.md)           |

Read the relevant guideline for a rule-governed change. Keep procedures in the matching skill.
When changing a convention, update its skill and supporting documentation in the same change.

## Scope

Solve the stated problem with the least code that solves it well. [scope-control](skills/scope-control/SKILL.md)
has the procedure.

- Before coding, find or draft the [scope contract](documentation/docs/developer/development-process.mdx#scope-contract):
  problem, done when, out of scope, risky mechanisms and expected size. It lives in the GitHub issue; a small
  fix can state it in the PR description.
- Handle an edge case only if it was observed, normal use reaches it easily, or it really threatens security,
  privacy, data, grades or exams. Otherwise mention it in one line.
- Do not add locks, transactions, retries, constraints, migrations, recovery scripts or new configuration
  unless the contract names them. Stop and ask first.
- Stop and ask when the change exceeds twice its expected size. Do not rewrite the contract to fit the code.
- Do not fix unrelated problems in the same PR. Report them.
- Check every review comment against [REVIEW.md](REVIEW.md) before implementing it. "Out of scope" and
  "accepted risk" with a reason are valid answers.

## Non-negotiables

These are Artemis-specific rules. The linked guidelines give reasons and exceptions; the skills give procedures.

### Server

- Avoid explicit database, JVM and distributed locks. Prefer unique keys, idempotent writes and conditional
  updates. Get maintainer agreement before adding an exception. [Concurrency guidance](documentation/docs/developer/guidelines/server-development.mdx#avoid-explicit-locks)
- Transactions belong in repositories, not services or controllers. Do not use `@Transactional`,
  `TransactionTemplate` or `PlatformTransactionManager` there. [server development](documentation/docs/developer/guidelines/server-development.mdx)
- Do not keep `EntityManager` or `EntityManagerFactory` fields in production code. Use Spring Data
  repositories; raw JDBC access is limited to `core.config`. [server development](documentation/docs/developer/guidelines/server-development.mdx)
- Do not use `FetchType.EAGER` for `@OneToOne`, `@OneToMany` or `@ManyToMany`. Explicitly set
  `@OneToOne` to LAZY; do not grow `FIELDS_ALLOWED_TO_FETCH_EAGERLY`. [database](documentation/docs/developer/guidelines/database.mdx)
- Return a DTO projection from a query whose result is only read; load entities only to change and save them.
  Check access and input with an ID, `EXISTS` or a projection, change a few columns with a `@Modifying` query, and delete
  with a `DELETE` query. `EntityReadArchitectureTest` and `RepositoryWriteArchitectureTest` check parts of this; their lists
  of older violations may only become shorter. [database](documentation/docs/developer/guidelines/database.mdx#entities-only-for-writes)
- GET and QUERY handlers must not write, except for logging in an `@Async` method. Use `@QueryMapping` instead of
  `@PostMapping` for a request that only reads but needs a body. `ReadRequestArchitectureTest` checks the writes.
  [REST API guideline](documentation/docs/developer/guidelines/rest-api.mdx#controller-method-guidelines)
- Do not fetch a lazy configuration through its parent entity, even with `@EntityGraph` or
  `JOIN FETCH`. A dependent configuration keeps the parent's key; the parent has no inverse
  `@OneToOne` field. Read it through its own repository. [database](documentation/docs/developer/guidelines/database.mdx)
- Do not add `@Lob` or Hibernate second-level `@Cache`. Use Spring caching only with explicit
  eviction. [database](documentation/docs/developer/guidelines/database.mdx) · [caching](documentation/docs/developer/guidelines/caching.mdx)
- Cross-node state goes through `DistributedDataProvider`, never direct Redis client access.
  Use `getExpiringMap(name, ttl)` for entries with a lifetime. [distributed data](documentation/docs/developer/guidelines/distributed-data.mdx)
- Specify a locale for Java case conversion, including in tests. Use `Locale.ROOT` for machine
  values; keep `Locale.ENGLISH` only where the same login convention already applies.
  [server development](documentation/docs/developer/guidelines/server-development.mdx)
- Jackson 3 uses `tools.jackson`; annotations remain `com.fasterxml.jackson.annotation`. Inject
  the configured `JsonMapper` in Spring beans; see the [REST API guideline](documentation/docs/developer/guidelines/rest-api.mdx)
  for other contexts.
- Read and write JSON through records, never through the Jackson tree model (`JsonNode`, `ObjectNode`,
  `ArrayNode`, `readTree`, `valueToTree`, `createObjectNode`) in production code, without exceptions.
  [REST API guideline](documentation/docs/developer/guidelines/rest-api.mdx#use-records-not-the-tree-model)
- Never put an entity into a websocket message or into JSON, and never read JSON into one. Use a DTO.
  An entity has no Jackson annotations.
  [REST API guideline](documentation/docs/developer/guidelines/rest-api.mdx#data-transfer-objects-dtos)
- Every websocket destination is a declared topic: a `WebsocketTopic` with its `WebsocketTopicAccess`
  rule, or a `WebsocketUserTopic`, as a constant of the module's `web/<Module>WebsocketTopics` class.
  Send only through `WebsocketMessagingService` with `TOPIC.at(...)`. Clients send only to `/app/...`
  `@MessageMapping` handlers, which check the sender; no `@SubscribeMapping`. [websocket](documentation/docs/developer/guidelines/websocket.mdx)
- Every call to a language model, for chat or embeddings, uses a preset of `artemis.llm` and a client from
  `LlmClientService`, without exceptions. A module adds only `llm-preset` keys and registers them as
  `LlmPresetAssignments`; no own URL, API key, model or option keys, no own provider client or HTTP call. A missing
  kind of call goes into `LlmClientService`. [AI pipelines](documentation/docs/developer/ai-pipelines.mdx#connect-a-feature-to-a-language-model)
- The Docker build agent exists in Java (`buildagent` module) and in Go (`src/buildagent/go`). A PR that adds or
  changes a feature of the agent, its settings or its messages does so in both, with tests for both. Only the
  Kubernetes runner exists in Java alone. [Go build agent](src/buildagent/go/README.md)

### Client

- Use signal APIs. `@Input`, `@Output`, `@ViewChild`, `@ViewChildren`, `@ContentChild` and
  `@ContentChildren` are banned in application and test support code; `ngOnChanges` is banned.
  [client development](documentation/docs/developer/guidelines/client-development.mdx)
- Use `@if`, `@for` and `@switch`, not structural directives, and give every `@switch` a `@default`.
  Bind styles with `[style]`, not `[ngStyle]`. [client development](documentation/docs/developer/guidelines/client-development.mdx)
- Declare root services with `@Service()`, not `@Injectable({ providedIn: 'root' })`, and declare
  `inject()` fields before any other member. [client development](documentation/docs/developer/guidelines/client-development.mdx)
- Route guards return or emit a `UrlTree` or `RedirectCommand`; resolvers return, emit or throw a
  `RedirectCommand`. Never call `router.navigate()` in either, or throw a redirect from a guard.
  `localRules/no-navigation-in-guard-or-resolver` bans the navigation calls. [client development](documentation/docs/developer/guidelines/client-development.mdx#redirecting-from-guards-and-resolvers)
- Do not call `ComponentRef.setInput` in production code; its string input name is not type checked.
  Declare the components in a template (a `@switch` for a closed set) or use `setInputs`.
  `localRules/no-component-ref-set-input` bans any use of `setInput`. [client development](documentation/docs/developer/guidelines/client-development.mdx#setting-inputs-of-a-component-created-in-code)
- In production client TypeScript, do not copy objects with spread, `Object.assign` or
  `structuredClone`; use the repository's deep-clone helpers. Array spread and object rest are
  allowed. [client development](documentation/docs/developer/guidelines/client-development.mdx)
- Use TUM AET UI and Tailwind. Bootstrap, ng-bootstrap and PrimeNG are removed from the client; do
  not add them again. If TUM AET UI lacks a reusable feature, extend it in its repository
  ([ls1intum/tum-aet-ui-angular](https://github.com/ls1intum/tum-aet-ui-angular)) on native HTML,
  Angular Aria or stable Angular CDK primitives, then update `@tumaet/ui-angular`. [TUM AET UI](documentation/docs/developer/guidelines/tum-aet-ui-kit.mdx)
- Colours, text sizes, button sizes and corners are the same on every page, and CI rejects any other.
  [colors and sizes](documentation/docs/developer/guidelines/client-colors-and-sizes.mdx)
  - **Colours:** only the central ones, as a class (`text-state-danger`, `bg-surface-raised`, `bg-(--primary-bg)`) or a variable
    (`var(--border-color)`). Never a value, a colour name or a Tailwind colour (`#fff`, `white`, `text-red-500`, `bg-white`), and no
    class or variable that you did not find in the guideline (`bg-muted`, `text-foreground`, `var(--brand)`).
  - **Text:** only `text-lg`, `text-sm` and `text-xs`, or `var(--text-lg)`, `var(--text-sm)` and `var(--text-xs)`. Text and headings
    have their size already.
  - **Buttons:** `tumAetUiButton` with a `severity`, also for a link that looks like a button. Never a height, a vertical padding or a
    text size on it, and no own `<button>` with a border or a background.
  - Do not add an exception to make a check pass. Use the existing colour or size, or ask.
  - **Corners:** `rounded` or `var(--radius)` (4px) for the frame of a page: sidebars, title bars, footers and content panels, and for checkboxes and small labels. `rounded-lg` or `var(--radius-lg)` (8px) for
    cards, boxes, dialogs, buttons and inputs. No other radius. `rounded-full` is for circles and pills.

### Everywhere

- Remove unreachable code, even when its only user is its own test. The server check,
  `python3 supporting_scripts/check_dead_code.py`, runs on every PR. The client check,
  `pnpm run dead-code:client`, skips a PR that changes only Markdown and documentation.
  [dead code](documentation/docs/developer/guidelines/dead-code.mdx)
- Write new scripts for builds, CI and repository tooling in TypeScript or JavaScript (`.mjs`, run by Node) with a test
  beside them, not in Python; a workflow step calls a few commands directly and otherwise calls a script. Port an existing
  Python script when you change it substantially.
  [builds and dependencies](documentation/docs/developer/builds-and-dependencies.mdx#scripts)
- Use **client** and **server**, not "frontend" or "backend". <!-- terminology-check: allow -->
  Use **provider** for a swappable distributed-data implementation and **adapter** for its glue.
  This also applies to commit messages and PR text. [terminology](documentation/docs/developer/guidelines/terminology.mdx)

## Repository boundaries

- The server uses Spring Boot 4.2 and Java 25; the client uses Angular 22. Use the Gradle wrapper,
  Node 26, and the pnpm version pinned in `package.json` (`npm install --global corepack`, then `corepack enable`). Exact versions live
  in `gradle.properties`, `pnpm-workspace.yaml`, and `package.json`.
- Server features live under `src/main/java/de/tum/cit/aet/artemis/`; the Angular application is
  under `src/main/webapp/app/`. TUM AET UI is the npm package `@tumaet/ui-angular`, developed in
  ls1intum/tum-aet-ui-angular: depend on one exact released version and do not add its source to this
  repository. Client tests are co-located; server tests are in
  `src/test/java`, Playwright tests in `src/test/playwright`.
- `src/main/webapp/app/openapi/` is generated client code. Change the API source/generation input
  rather than hand-editing generated output.
- Before starting or stopping local services, identify the environment and who owns it. The E2E
  runners can kill processes on ports 8080, 9000 and 7921. Reuse a suitable running environment;
  do not stop unrelated services or run mutating tests against production.

## Documentation

- User-facing documentation belongs in `documentation/docs/`, grouped by audience. Tool-local
  READMEs stay beside their tools. Do not create a top-level `docs/` directory.
- When writing documentation, follow the [documentation guideline](documentation/docs/developer/guidelines/documentation.mdx).
  Register new pages in the matching sidebar and link them from related pages.
- Add documentation and screenshots only when they help users complete a task or understand a decision.
  Do not document cosmetic layout details merely to satisfy a checklist.
- Screenshots in documentation and PRs must be captured from a running Artemis instance with realistic data
  and the actual theme and background colours. Never use synthetic, AI-generated, mocked or isolated-component
  screenshots, or override theme colours or recolour a capture. Automated browser capture of the real application is allowed.
- Do not commit plans, design specs or scratch notes. Keep working notes in the issue or PR;
  maintained documentation belongs on the documentation site.

## Testing

- For Playwright locators, use `data-testid` first; never use styling classes. See
  [E2E testing](documentation/docs/developer/e2e-testing-playwright.mdx) and `write-tests`.
- Do not edit `src/main/webapp` during an E2E run; hot reload can invalidate the test.
- `pnpm run vitest:run -- <path>` runs the whole suite. Use `pnpm exec vitest run <path>` for one
  file. See [write-tests](skills/write-tests/SKILL.md) for the other test commands.

## Commits and pull requests

- Target `develop`; rebase to reduce noise. Follow `.github/CONTRIBUTING.md` and the guidelines in
  `documentation/docs/developer/guidelines/`. Start from `.github/PULL_REQUEST_TEMPLATE.md`,
  but write the description for this change: problem, solution, linked issue or scope contract, and checks run.
  Add a task or section only if the diff touches its area, and name what you checked instead of a generic
  sentence. A documentation PR has no performance, security or UI tasks.
- Before creating or updating a PR, follow [PR readiness](documentation/docs/developer/development-process.mdx#pull-request-readiness).
  Check completed author tasks with `[x]`, leave pending validation unchecked, and do not omit a task that
  applies. Never claim tests or reviews that were not performed.
- Use drafts only for unfinished implementations. Open completed work as non-draft or mark it ready for
  review immediately so full CI and review bots run. Pending CI, reviews or test-server validation do not
  require draft status; required checks and applicable reviews must still pass before merge.
- Set the PR milestone to the intended release. Keep draft state and the `ready for review` / `ready to merge`
  labels aligned with the documented stage; recheck them after updates. Add `ready to merge` only after
  all remaining tasks, the [required reviews](documentation/docs/developer/development-process.mdx#required-reviews),
  resolved threads, passing checks and mergeability are verified.
  If metadata permissions or release context are missing, report the gap and request maintainer help.
- PR titles use a backticked module followed by a colon, e.g. `` `Development`: Improve documentation ``.
  Allowed modules and the exact pattern are in the `pr-title` job of `.github/workflows/ci.yml`.
  Do not infer the format from squash-merge subjects, which omit the backticks.
- Commit subjects are concise and imperative, without backticks; wrap bodies near 72 characters.
