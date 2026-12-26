# Server architecture gates in detail

Every rule here is enforced by a test. The reason matters as much as the rule: several of these
forbid something that looks perfectly reasonable, and knowing why stops you working around the
check instead of the problem.

## Transactions

**Rule.** No `@Transactional`, `TransactionTemplate`, or `PlatformTransactionManager` in services or
controllers. Transaction boundaries may only be defined inside repositories, typically for
modifying queries.

**Enforced by.** Three rules in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/ArchitectureTest.java`, all checked over
the whole code base rather than per module:

- `testTransactionBoundariesOnlyInRepositories` — a `@Transactional` method must be declared in a
  repository interface, and no class outside one may carry the annotation.
- `testNoProgrammaticTransactionManagement` — production code may not touch anything in
  `org.springframework.transaction` except the annotation package, which is what covers
  `TransactionTemplate` and `PlatformTransactionManager`. Tests are exempt: one may legitimately
  open a transaction to seed data, or hold a row lock while asserting the code under test waits.
- `testNoTransactionSynchronization` — nothing anywhere may use `TransactionSynchronizationManager`
  or a `TransactionSynchronization`. Without a boundary the callbacks never fire and nothing is
  logged, so the code silently does not run.

`AbstractModuleRepositoryArchitectureTest` carries the first rule per module as well, but only
modules with a `*RepositoryArchitectureTest` subclass get it, which is why the global rules exist.

**Consequence for you.** A REST call is not one transaction. Do not write code that assumes reads
later in the call see writes from earlier in the call rolled into one atomic unit, and do not
attempt to coordinate cache eviction across a request boundary that does not exist.

**What to write instead.** Two patterns cover nearly every boundary that looked necessary:

- To make a check and a write atomic, move the check into the `WHERE` clause of a `@Modifying`
  query and act on the row count — `AnswerPostRepository.verifyIfUnverified`,
  `LectureUnitProcessingStateRepository.claimIdleForDispatch`. This also replaces
  `SELECT ... FOR UPDATE SKIP LOCKED`.
- To undo work when a later step fails, compensate in a `catch` block —
  `SlideSplitterService.SlideOperation`.

Full reasoning: `documentation/docs/developer/guidelines/performance.mdx` (Avoid Transactions).

## Persistence access

**Rule.** No injected `EntityManager` or `EntityManagerFactory`. No `JdbcClient`, `JdbcTemplate`, or
`DataSource`. All persistence goes through Spring Data repositories. Where there is no entity to
name, write a `@Query` with `nativeQuery = true`.

**Enforced by.** `shouldNotUseEntityManagerDirectly` and `shouldNotUseRawJdbcDirectly` in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/ArchitectureTest.java`. The raw JDBC rule
permits `core.config` only.

**The exception list is grandfathering, not permission.** `shouldNotUseEntityManagerDirectly`
excludes two classes and carries a TODO to refactor them away: `RepositoryImpl` and
`CustomPostRepositoryImpl`. A new class taking an `EntityManager` or `EntityManagerFactory` fails
the rule, and adding yourself to the list is the wrong fix.

## Fetching

**Rule.** No `@OneToOne`, `@OneToMany` or `@ManyToMany` fetches eagerly. The rule reads the fetch
type that applies, not the one written down, so an omitted `fetch` on a `@OneToOne` counts as eager
and has to be spelled out as `FetchType.LAZY`; `@OneToMany` and `@ManyToMany` are lazy by default.

**Enforced by.** `testNoEagerFetching` in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/ArchitectureTest.java`.

**`@ManyToOne` is out of scope.** Hibernate cannot make a to-one association lazy without bytecode
enhancement or a proxy, and a proxied `@ManyToOne` does not work with entity hierarchies. Do not add
`fetch = FetchType.LAZY` there expecting it to take effect.

**Read a configuration through its own repository.** Do not put a lazy association into an
`@EntityGraph` or a `JOIN FETCH` so that code further down can read it off the entity. Besides
coupling unrelated queries to that decision, it does not work where the owner is reached through an
eager `@ManyToOne` chain (`Exercise` to `ExerciseGroup` to `Exam` to `Course`): Hibernate resolves
that chain by secondary select and the fetch plan no longer applies, so the association stays
uninitialized however the query is written. `CourseAthenaConfigRepository` and
`CourseConfigurationRepository` are the pattern.

**`FIELDS_ALLOWED_TO_FETCH_EAGERLY` is grandfathering, not permission.** 38 associations, and the
list may only shrink.

**Turning an existing one lazy is not free.** `open-in-view` is disabled, so an association a query
did not fetch reads as absent once the session closes - a `LazyInitializationException`, or a
silently wrong value where the getter guards with `Hibernate.isInitialized`. Convert every reader,
then pin the result with a wire-contract test; `AthenaConfigWireContractTest` is the pattern.

## Distributed data

Use `DistributedDataProvider` in `src/main/java/de/tum/cit/aet/artemis/core/service/distributed/`.
Local keeps state in one JVM. Redis shares state across processes through Redis or Valkey.
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/DistributedDataProviderArchitectureTest.java`
restricts Redisson and Spring Data Redis dependencies to named adapters.

- Use `getExpiringMap(name, ttl)` when an entry has a lifetime. `getMap(name)` rejects per-entry expiry.
- Claim a slot with `putIfAbsent`. Several callers can run a `computeIfAbsent` callback.
- For conditional `replace` and `remove`, Redis compares encoded bytes. Use `CanonicalMaps.copyOf`
  for nested maps and test encoding stability. Local uses `equals` and can miss the problem.
- Implement new operations for both providers and add a case to
  `src/test/java/de/tum/cit/aet/artemis/core/service/distributed/AbstractDistributedDataTest.java`.

Register a new root payload in `DistributedDataSurfaceTest.DECLARED_ROOTS` if the test does not
already discover it. Review `build/distributed-data-surface.actual.txt` on a mismatch. Explain the
compatibility decision before changing the baseline. Incompatible formats require an adjacent schema
migration with explicit preservation decisions. See `documentation/docs/developer/guidelines/distributed-data.mdx`.

## Websocket topics

**Rule.** Every destination the server sends to is a declared topic. A broadcast `WebsocketTopic`
carries a `WebsocketTopicAccess` rule that decides who may subscribe; a `WebsocketUserTopic` is
delivered to one user. Both are `public static final` constants of the module's
`web/<Module>WebsocketTopics` class, a lazy `@Component` implementing `WebsocketTopicProvider` with
the module's profile or condition. `WebsocketMessagingService` only accepts their destinations.

**Enforced by.**
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/WebsocketTopicArchitectureTest.java`
(topic constants, provider classes, no other broker access, no `@SubscribeMapping`, `@MessageMapping`
relative to `/app`) and
`src/test/java/de/tum/cit/aet/artemis/core/config/websocket/WebsocketSecurityConfigurationTest.java`
(the inbound channel runs Spring Security and the subscription check).

**Why it is not merely stylistic.** A broadcast topic delivers every message to every subscriber.
The registry rejects subscriptions to undeclared destinations, so a topic that is sent but not
declared reaches nobody, and a topic with a rule wider than the payload exposes it.

**Choosing the rule.** Pick the narrowest rule that fits the payload and never allow more than the
REST endpoint that returns the same data. Rules that need module data are custom checks on the
provider. Add cases for an admitted and a rejected user to
`src/test/java/de/tum/cit/aet/artemis/core/security/websocket/WebsocketTopicAuthorizationTest.java`.

Full guidance: `documentation/docs/developer/guidelines/websocket.mdx`.

## Language models

**Rule.** Every call to a language model, for chat or for embeddings, uses a preset of the catalog
under `artemis.llm` and a client from `LlmClientService` in `core.service.llm`. A module adds only
keys that name presets (`llm-preset`, `llm-presets`), registers them as `LlmPresetAssignments`, and
never reads an endpoint's URL or key. There are no exceptions; a kind of call the core does not offer
yet is added to `LlmClientService`.

**Enforced by.**
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/LlmClientArchitectureTest.java`. It fails
when a production class outside `core.service.llm` and `core.config.llm` depends on the Artemis provider transport or Responses adapter, or on `com.openai.client..`,
`com.openai.services..`, `org.springframework.ai.openai.setup..` or a Spring AI OpenAI model class, or reads `LlmProperties.Endpoint`
or the methods that return endpoints. Modules may use the shared request options, response and usage types. The test cannot see a module that adds its own URL and key properties and calls a model
with a plain HTTP client; that is forbidden too, and reviews have to catch it.

**Why it matters.** The core applies the preset's options, the timeouts, the custom headers,
Microsoft Foundry authentication and observations; chat calls also get the preset's retries, and every
chat response is tagged with its preset for cost tracking. The caller of `embed` decides whether and
when to retry a failed request. The startup validation checks
every assignment. A module with its own client skips all of that, and every deployment has to
configure the same provider a second time.

Full guidance: section "Connect a feature to a language model" in `documentation/docs/developer/ai-pipelines.mdx`.

## Caching

Keep Hibernate second-level caching disabled. `ArchitectureTest.testNoHibernateSecondLevelCacheAnnotation`
rejects Hibernate `@Cache` on entities and associations. `testNoEntityAsCacheValue` rejects entities,
including those in containers, on Spring `@Cacheable` and `@CachePut` methods. Project only the fields
the reader needs. Check permissions even on a hit.

Trace the cache name in `src/main/java/de/tum/cit/aet/artemis/core/config/cache/RoutingCacheManager.java`.

- **Per node.** `files`, `plantUmlPng` and `plantUmlSvg` use Caffeine. On a file change,
  `FileService` calls `PerNodeCacheEvictionService.evictEverywhere` with the same path string as
  the reader. A broadcast reaches peers and expiry limits staleness if a message is lost.
- **Shared through the provider.** Evict the same key and type on every write path. If an aggregate
  tolerates stale reads, define its lifetime in `CacheManagerConfiguration.EXPIRING_CACHES`.
  Unlisted shared caches have no default expiry. Check serialized DTO changes with `DistributedDataSurfaceTest`.

Report the measured gain, test reads on two nodes after a write and run the multi-node suite for
cache changes. See `documentation/docs/developer/guidelines/caching.mdx`.

## DTOs

**Rule.** REST endpoints use DTOs, written as Java records. DTOs in a `dto` package need
`@JsonInclude(JsonInclude.Include.NON_EMPTY)`, not `NON_NULL`, and a name ending in `DTO`.

**Enforced by.** `testJsonIncludeNonEmpty` and `testNoClassFieldsInDtos` in `ArchitectureTest.java`.

**Two things that surprise people.** The rule scans test classes that live in `dto` packages too,
so a test helper placed there must also satisfy the naming rule. And the architecture thresholds
count violations, not DTOs, so the number in the test does not correspond to a DTO count.

For OpenAPI, declare required DTO properties explicitly with
`@Schema(requiredMode = Schema.RequiredMode.REQUIRED)`, including always-serialized primitive response flags
and counts. There is no global primitive-field inference. Keep deliberately optional inputs optional and
document existing omission/default/null handling; schema metadata must not change runtime validation or
Jackson defaults. See the OpenAPI developer guide.

## Module boundaries

**Rule.** Modules are packages within one source set, enforced only by ArchUnit. Reach an optional
module through `Optional<*Api>`, never through its repository.

**Watch out for.** Module-scoped rules only run where the corresponding `*ArchitectureTest`
subclass exists. Some modules have no subclass for some rule families, so the absence of a failure
does not prove compliance. There is also an ignore list that can hide an optional-module repository
leak.

## Case conversion

**Rule.** `String.toLowerCase()` and `String.toUpperCase()` may not be called without a locale, in
production or in test code. `Locale.ROOT` is the default choice, because it folds case the same way
everywhere, which is what a machine-facing value needs: identifiers, logins, emails, file names and
extensions, MIME types, header values, enum names, protocol tokens, URL segments, search
normalization. `Locale.ENGLISH` is for the places where the surrounding code already uses it for the
same kind of value, so that the two agree byte for byte, as `User.setLogin` and the two
authentication providers do for logins.

**Enforced by.** `testNoLocaleLessCaseConversion` in `ArchitectureTest.java`. It has two halves,
because ArchUnit models a method reference as a `JavaMethodReference` and not as a `JavaMethodCall`:
`callMethod` catches `value.toLowerCase()`, and a separate condition catches
`String::toLowerCase`. Naming no parameter types is what restricts the first half to the
locale-less overloads, so `toLowerCase(Locale.ROOT)` is not matched.

**Why it matters.** Under a Turkish locale the ASCII letter `I` lowercases to the dotless `ı`
rather than to `i`. That turned `System.getProperty("os.name").toLowerCase()` into `wındows` and
made the Windows branch in `WebConfigurer` stop matching, with nothing in the logs to say so.

**No exemptions.** Nothing in the codebase needs the default locale, so the rule has no exception
list. If you find a call that genuinely formats text for a user in their own language, keep the
default locale, say why in a comment, and add the class to a narrowly scoped exemption rather than
widening the rule.

## Counted gates

These compare a repository-wide count against a recorded limit that develop already sits at, so an
otherwise good change can fail them.

**Large classes.** `supporting_scripts/analyze_java_files.py` flags classes over 1000 lines and
compares the count against a maximum. Touching an already-oversized class can push the count up.
Extract a service rather than raising the limit.

**Bean instantiations.** `.github/workflows/ci-bean-instantiations.yml`. Adding a `@Configuration`
or a bean can trip it, and the failure surfaces in a step whose name does not mention counting.

**Query quality.** A new `@EntityGraph` with more fetch paths than the baseline allows fails the
Query Quality Check step of the Server Code Quality job in `.github/workflows/ci-quality.yml`. Reuse an existing counted method
where you can. Local check: `supporting_scripts/find_slow_queries.py`.

## Column mapping

**Rule.** No field or method is annotated `@Lob`.

**Enforced by.** `testNoLobAnnotation` in
`src/test/java/de/tum/cit/aet/artemis/shared/architecture/ArchitectureTest.java`.

**Why.** A CLOB on PostgreSQL is a large object: Hibernate writes the value into `pg_largeobject` and
stores the object's id in the column, then reads the column back as that id. The long text columns
here are Liquibase `longtext`, and `tool_activity` is `clob`; both become `text` on PostgreSQL, so
the column holds the text itself, and a row written by anything but that same mapping fails the read
with `Bad value for type long`, taking the whole query with it rather than just the one column. The large objects are never
reclaimed either, because nothing unlinks them when the row is deleted.

**What to write instead.** Nothing: a `String`, or an attribute converted to one, round-trips as text
on both databases whatever its length, since a length in the mapping only shapes generated DDL and
Artemis generates none (`Exercise.problemStatement`). For a structured value,
`@JdbcTypeCode(SqlTypes.JSON)` over a `json` column - at the cost of the column's equality operator
on PostgreSQL, so a query fetching the entity cannot use `DISTINCT`.

## Database

**No triggers and no stored routines.** The entity design is the place to express this instead.

**Adding a NOT NULL column to an existing table** needs the guarded migration pattern. See
`skills/liquibase-migration/SKILL.md`.

## Jackson version

**Rule:** `ArchitectureTest.testNoJackson2InProductionCode`

Production code may not depend on `com.fasterxml.jackson.databind..`, `..core..`, `..dataformat..`,
`..datatype..`, `..module..`, `..jr..` or `..jaxrs..`. Artemis migrated to Jackson 3 (`tools.jackson`)
ahead of Spring Boot 4.3 removing Jackson 2 support.

`com.fasterxml.jackson.annotation` is deliberately allowed and is not a mistake: `jackson-annotations`
never moved to the `tools.jackson` group, so every `@JsonInclude`, `@JsonProperty`, `@JsonIgnore` and
`@JsonTypeInfo` in the codebase is still imported from there.

**Why the rule exists rather than the compiler:** Jackson 2 is still resolvable, because a dozen
third-party libraries ship their own mapper and the `jackson-bom` import keeps that transitive line on a
patched release. Nothing stops a new Jackson 2 import from compiling.

**Three things that compile but change behaviour:**

- Jackson 3 exceptions are unchecked and do not extend `IOException`. A `catch (IOException)` around a
  parse used to handle malformed input and silently no longer does, wherever the block still performs
  real IO. Name `JacksonException` explicitly.
- Mappers are immutable. There is no `configure(...)` or `registerModule(...)` on a built mapper — use
  `JsonMapper.builder()`, or `rebuild()` to derive from an existing configuration.
- `asString()` is not a rename of `asText()`. Jackson 2 returned `""` for a non-string node; Jackson 3
  throws. Use `asString(null)` or an `isString()` guard wherever the input is not ours.

**Configuration:** `ArtemisJacksonDefaults` is the single definition of how Artemis configures a mapper,
applied to the auto-configured `JsonMapper`, the `XmlMapper` and the shared static `JsonObjectMapper`. It
pins the Jackson 3 defaults that would otherwise change the JSON on the wire, each with a TODO naming what
has to happen before it can go. `JacksonSerializationContractTest` records the payloads those pins protect:
remove a pin, run it, and the failing fixture is the payload that would change.

## Runtime classpath

**Rule:** `./gradlew verifyRuntimeClasspathHygiene -x webapp` (`gradle/dependency-hygiene.gradle`), run by the
Server Code Style job and by `check`.

It reads the resolved `runtimeClasspath`, i.e. what the WAR ships, and fails when

- an artifact of `forbiddenRuntimeModules` is on it (Lombok, the Jersey client, the Kubernetes client's Vert.x
  transports, `sshd-osgi`, the old `com.sun.xml.bind` JAXB jars, `jakarta.servlet-api`), or
- the same class is contained in more than one jar and exactly that set of jars is not in
  `allowedDuplicateClassJars`.

**Why the rule exists rather than the compiler:** two jars with different coordinates but the same classes are
invisible to Gradle's conflict resolution and to `verifyDependencyFamilies`. The JVM loads whichever copy comes
first, so bumping only one of them is a `LinkageError` or a silent behaviour change. The 10.8 review found
`sshd-osgi` next to `sshd-core` (every SSH class twice), two JAXB implementations, and the Jersey client stack of an
unused GitLab client that nothing had failed on.

**When it fails:** do not add to the allowlist first. Run `./gradlew dependencies --configuration runtimeClasspath`
or `dependencyInsight --dependency <artifact> --configuration runtimeClasspath` to see who brings the jar, and
exclude it at that dependency in `build.gradle` with a comment saying why. Add an allowlist entry only when both
jars are wanted (the existing `commons-logging` and `jcl-over-slf4j` pair), with the reason. Entries whose jars
stop overlapping fail the task, so the list cannot rot.
