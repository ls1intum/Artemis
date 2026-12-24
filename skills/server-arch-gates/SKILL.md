---
name: server-arch-gates
description: Apply Artemis architecture rules when changing server Java or diagnosing an ArchUnit failure.
---

# Server architecture gates

Artemis enforces server conventions with ArchUnit tests under `src/test/java`. This skill maps
server changes to those checks and explains rules whose failure messages lack context.
Start with the owning module, the entry point and the behavior to verify. For a worked example,
[trace an approval request](../../documentation/docs/developer/guidelines/server-development.mdx#general-best-practices)
from the controller to the conditional update and the response.

## Run them locally

The whole architecture suite, which is what the Server Code Style job runs:

```bash
./gradlew test -DincludeTags='ArchitectureTest' -x webapp
```

This is much faster than the full server test suite. Run it before pushing any change to
`src/main/java`. A violation fails both Server Code Style and Server Tests, so it is worth catching
locally.

Select a single class while iterating. `--tests ArchitectureTest` runs only that class.
Replace it with the test that covers the change, such as `AsyncMailArchitectureTest` for email.

```bash
./gradlew test --tests ArchitectureTest -x webapp
```

## Which rules apply to what you changed

| You changed                            | Read                                                |
| -------------------------------------- | --------------------------------------------------- |
| A service or REST resource             | Transactions, persistence access, module boundaries |
| A repository                           | Transactions, raw JDBC                              |
| A method that sends mail               | [Mail executor](../../documentation/docs/developer/guidelines/server-development.mdx#sending-emails) |
| A DTO record                           | DTO conventions                                     |
| Anything holding state across requests | Caching, distributed data                           |
| An entity or an association            | Caching, entity conventions, column mapping         |
| Anything at all in a large file        | Counted gates                                       |
| Anything that lowercases or uppercases | Case conversion                                     |
| Anything that serializes JSON          | Jackson version                                     |
| A websocket topic or message handler   | Websocket topics                                    |
| Anything that calls a language model   | Language models                                     |
| An endpoint a coding agent should call | Endpoints opted in to access tokens                 |
| A quiz endpoint or a DTO it uses       | Quiz OpenAPI specification                          |
| A dependency in `build.gradle`         | Runtime classpath                                   |

Use the sections below and `reference/gates.md` to match a failure to the rule that reports it.
Report the affected test, the commands run and what still needs verification.

**Jackson 2 must not appear in production code.** Artemis serializes with Jackson 3, whose packages are
`tools.jackson`. Jackson 2 stays on the runtime classpath for third-party libraries that carry their own
mapper, so a `com.fasterxml.jackson.databind`, `.core`, `.dataformat`, `.datatype`, `.module`, `.jr` or
`.jaxrs` import still compiles — `testNoJackson2InProductionCode` in `ArchitectureTest` is what rejects it.
The one exception is `com.fasterxml.jackson.annotation`: `jackson-annotations` never moved to the
`tools.jackson` group, so `@JsonInclude`, `@JsonProperty` and `@JsonTypeInfo` stay where they are and must
not be "fixed". Mappers are immutable in Jackson 3 — derive one with `JsonMapper.builder()` or
`rebuild()`, never `configure()` or `registerModule()` on a built instance — and its exceptions are
unchecked, so a `catch (IOException)` no longer catches a parse failure.

## Configuration lifecycle

Course and exercise settings use permanent default rows. Create courses with
`CourseRepository.saveWithDefaultConfigurations`; this initializes settings even when an optional module is disabled.
Every path that stores a new exercise (creation, every kind of import, copies) calls
`ExerciseConfigurationService.initialize` right after the first save (the programming import makes the same repository calls
itself); it inserts the team and plagiarism rows, and for a programming exercise the Metis configuration row, with a plain
INSERT after an unlocked existence read, and applies the request's settings in place. Later, only the update of a
programming, text, modeling or file upload exercise adds a team or plagiarism row that a failed creation left out; a missing
Metis row is added by the Metis module before its first write, when a request saves its Metis settings or at least one
tutorial-group window (`MetisExerciseConfigRepository.ensureExistsFor`). Programming
creation/import also persists build settings. A row of an optional module is written by its owner without any class of the
module (`CourseDefaultConfigurationsRepository`, `ExerciseDefaultConfigurationsRepository`), because the module's own
repositories do not exist while it is disabled.
Use modifying queries for feature switches and settings endpoints, preserving configuration ids. Do not recreate or
remove settings when disabling a feature. Backfill existing owners with the Liquibase migration skill. See
[database](../../documentation/docs/developer/guidelines/database.mdx#permanent-configuration-rows).

## The rules most often broken

**Ordered children.** `testOrderColumnUsage` rejects `@OrderColumn` on `@OneToMany`. Use a
`LinkedHashSet` with `@OrderBy` on a child property. Maintain any explicit positions and the parent
reference in the collection mutators, including reorders. See
[ordered associations](../../documentation/docs/developer/guidelines/database.mdx#ordered-associations).

For a repository `@Query`, prefer matching Java parameter names and named placeholders such as
`long exerciseId` and `:exerciseId`. The build retains the names. Use `@Param` consistently on all
bindable parameters of a method if names differ or a parameter expression needs it.
`testRepositoryParamAnnotation` checks implicit bindings with Spring Data's parser.

**Transaction boundaries.** Only a `@Repository` interface can declare `@Transactional`, typically on
a modifying query. Production code cannot use `TransactionTemplate` or `PlatformTransactionManager`,
including in repositories. `TransactionSynchronizationManager` is banned even in tests. Enforced globally by
`testTransactionBoundariesOnlyInRepositories`, `testNoProgrammaticTransactionManagement` and
`testNoTransactionSynchronization` in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/ArchitectureTest.java`. The replacements
are a check in the `WHERE` clause of a `@Modifying` query, or explicit compensation in a `catch`
block.

**Mail executor.** For asynchronous work that reaches `MailSendingService`, use
`@Async("mailTaskExecutor")` on the public method called through another bean. This includes lookups
and template preparation done only for mail. Inside that task use `buildAndSendSync` for templates
or the six-argument `sendEmailSync` with `MailPriority` for prepared content. Both allow queued
retries. The five-argument overload bypasses the queue. Keep synchronous sends off request threads.
The named executor runs synchronously in tests. See `src/test/java/de/tum/cit/aet/artemis/shared/architecture/AsyncMailArchitectureTest.java`.

**No direct persistence access.** No injected `EntityManager` or `EntityManagerFactory`, and no
`JdbcClient`, `JdbcTemplate`, or `DataSource`. Write the statement as a `@Query` on a repository,
with `nativeQuery = true` where there is no entity to name. Enforced by
`shouldNotUseEntityManagerDirectly` and `shouldNotUseRawJdbcDirectly` in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/ArchitectureTest.java`.

Two classes, `RepositoryImpl` and `CustomPostRepositoryImpl`, sit on that rule's exception list,
carrying a TODO to refactor them away. A new class doing the same thing fails the rule, because the
list is grandfathering rather than permission. Raw JDBC
has no per-class exceptions at all; only `core.config` may hold a `DataSource`.

**Use Redis clients only in provider adapters.** All cross-node state goes through
`DistributedDataProvider` in
`src/main/java/de/tum/cit/aet/artemis/core/service/distributed/`. Enforced by
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/DistributedDataProviderArchitectureTest.java`.
The provider is configurable, so direct usage does not fail loudly, it silently loses the state.

**No `@Lob`.** A CLOB on PostgreSQL is a large object, so the value lands in `pg_largeobject` and the
column keeps only its id - while the long text columns here are Liquibase `longtext` or `clob`, both
`text` on PostgreSQL, holding the text itself. A `String` or a converted attribute needs no
annotation at all; for a structured value use `@JdbcTypeCode(SqlTypes.JSON)` over a `json` column.
Enforced by `testNoLobAnnotation` in `ArchitectureTest.java`.

**No Hibernate second-level cache.** No `@Cache` on entities or associations. Enforced by
`testNoHibernateSecondLevelCacheAnnotation` in `ArchitectureTest.java`. For DTO and projection
caching use Spring `@Cacheable`, always paired with explicit eviction.

**Reach optional modules through their API.** Use `Optional<*Api>`, never another module's
repository directly.

**Never fold case without a locale.** `String.toLowerCase()` and `String.toUpperCase()` use the JVM
default locale, so the same input gives a different answer depending on where the server runs. Pass
`Locale.ROOT` for machine-facing values and `Locale.ENGLISH` only where the surrounding code already
does for that kind of value. Enforced by `testNoLocaleLessCaseConversion` in `ArchitectureTest.java`,
over production and test classes both.

**Every websocket destination is a declared topic.** Declare a `WebsocketTopic` with its
`WebsocketTopicAccess` rule, or a `WebsocketUserTopic` for data of one user, as a `public static final`
constant of the module's `web/<Module>WebsocketTopics` class, and send with
`websocketMessagingService.sendMessage(TOPIC.at(id), dto)`. A subscription to an undeclared destination
is rejected, so a topic that is sent but not declared silently reaches nobody. Clients send only to
`/app/...` destinations handled by `@MessageMapping` methods, which check the sender themselves.
Enforced by `WebsocketTopicArchitectureTest` in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/`.

**JSON through records, never the tree model.** Production code does not use `JsonNode`, `ObjectNode`, `ArrayNode` or the
other classes of `tools.jackson.databind.node`, and does not call `readTree`, `valueToTree`, `treeToValue`, `createObjectNode`,
`createArrayNode` or `readValueAsTree`. Model the JSON as a record and use `readValue` and `writeValueAsString`; there are no
exceptions. Enforced by `JacksonTreeModelArchitectureTest` in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/`, over production classes only.

**Endpoints opted in to access tokens.** Opting an endpoint in with `@AllowedScopes` makes it reachable by a coding agent that
holds a personal access token, so it needs an `@EnforceAtLeast...` annotation, DTOs only in its request body and response, an
`@Operation` summary, and an entry in the committed agent specification
(`./gradlew generateOpenApiDocs -PopenApiGroup=agent pruneOpenApiSpec -x webapp`). Exercise and lecture-unit endpoints with the
draft-date contract also call `AgentDraftRules`; announcements, competencies and lecture metadata are immediately visible.
No architecture test checks the draft guard, so add an endpoint test that a token cannot publish through a draft-capable endpoint.
The other rules are enforced by `AllowedScopesArchitectureTest` in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/`. See
[agent access](../../documentation/docs/developer/agent-access.mdx).

**Quiz OpenAPI specification.** The generated Angular client is built from the committed `config/openapi/openapi.yaml`, so a
quiz endpoint or DTO change must regenerate it (`./gradlew generateOpenApiDocs pruneOpenApiSpec -x webapp`, then
`./gradlew openApiGenerate -x webapp`) and commit the specification with `src/main/webapp/app/openapi`. Enforced by
`QuizOpenApiSpecificationArchitectureTest` in `src/test/java/de/tum/cit/aet/artemis/quiz/architecture/`, which compares the
operations under `/api/quiz/`, their parameters and every DTO schema they use with the committed file. See
[OpenAPI](../../documentation/docs/developer/openapi.mdx).

**Handler names in the generated client.** A generated client method takes the name of its Java handler method; operation ids are
`<ApiClass>_<handlerMethod>`, so controllers may share handler names. Each controller needs its own class name, and its own `@Tag` name if it has one, handlers set no tag of their own, and
within one controller a handler name must stand for one operation: no overloads on different paths or HTTP methods, no mapping without an HTTP method, and keep a legacy URL alias out with `springdoc.paths-to-exclude`; otherwise springdoc numbers
the operation id (`TutorialGroupFreePeriod_create_1`). Enforced by
`OpenApiOperationIdArchitectureTest` in `src/test/java/de/tum/cit/aet/artemis/shared/architecture/`, and by `pruneOpenApiSpec`
on regeneration.

## File upload entry points

Use `FileUploadService` for files uploaded by users. Keep authorization and ownership updates in the calling module.
See [file storage and REST paths](../../documentation/docs/developer/guidelines/rest-api.mdx#uploading-files)
for the stored references and the conversation cleanup lifecycle.

## Before adding a cache

The default answer is not to. The bar is a measured performance gain that justifies the
eviction-correctness work, because there is no service-level transaction boundary to coordinate
eviction within a request. See `documentation/docs/developer/guidelines/caching.mdx` for the full
rationale, and `reference/gates.md` for the pattern if you do proceed.

## Adding a capability to the distributed data layer

If `DistributedDataProvider` lacks what you need, add it there, implement it for both providers
(Local and Redis), and add a case to `AbstractDistributedDataTest`. That suite is what keeps
the providers in agreement. Request entry lifetimes at the call site with
`getExpiringMap(name, ttl)`; `getMap(name)` rejects a per-entry TTL deliberately, because a provider
map configuration only applies to that one provider. Full guidance:
`documentation/docs/developer/guidelines/distributed-data.mdx`.
