# Server test reference

## Choosing a base class

Use plain JUnit when the behavior needs no Spring services. For integration tests, inspect a neighboring
class and the module's `*TestArchitectureTest` before choosing a base from
`src/test/java/de/tum/cit/aet/artemis/shared/base/`.

- Look for an Independent base for a database test without a build or version control integration.
- Use the matching LocalCI with LocalVC, SAML, Jenkins or build agent family for those integrations.
- Check the base's profiles and `@ResourceLock`. Batch variants use separate lock groups. Two classes
  with different locks can still run concurrently and affect the same JVM-wide state.

## The admin naming rule

`AbstractModuleTestArchitectureTest.integrationTestsShouldExtendAbstractModuleIntegrationTest` checks classes
ending in `IntegrationTest`. The admin module allows `AbstractSpringIntegrationIndependentBatchTest`,
`AbstractSpringIntegrationLocalCILocalVCTest` and `AbstractSpringIntegrationLocalCILocalVCBatchTest`.
See `src/test/java/de/tum/cit/aet/artemis/admin/architecture/AdminTestArchitectureTest.java`.

Choose a permitted base that supplies the right services. Renaming a class to bypass this check does
not isolate it. Prefer test-owned state and restore any shared settings. Check the other users of a
resource before relying on an existing lock.

## Course access

`@WithMockUser` authenticates the principal. For course access, give the corresponding user a course role
with `userUtilService.enrollUserInCourse` or use `courseUtilService.addEnrolledEmptyCourse(userPrefix)`.
For an expected `403`, verify the denied user's course membership so the request fails for the intended
reason. Check the allowed role too.

## Requests and responses

Pass `RequestUtilService` the DTO of the endpoint, never an entity: `request.get(url, HttpStatus.OK, TextExerciseResponseDTO.class)`.
Load the entity from its repository if the test needs it afterwards. `EntityJsonArchitectureTest` checks this.
`RequestUtilService` compares each successful JSON response with `config/openapi/openapi.yaml`. If a response does not match, correct the
annotations of the DTO and [generate the specification again](../../../documentation/docs/developer/openapi.mdx#check-of-the-test-responses).

## Dates

PostgreSQL stores timestamps as UTC and does not preserve the offset through a round-trip. Compare
`ZonedDateTime` values with `toInstant()`:

```java
assertThat(actual.getDueDate().toInstant()).isEqualTo(expected.getDueDate().toInstant());
```

Comparing the `ZonedDateTime` values directly passes locally in one timezone and fails in another.

## Test duration

The integration tests of a base class run one after the other, and most of their time is setup and database access. Before you add
to a `@BeforeEach`, check how many of the test methods need it, and create the rest in the tests that do.

- Create only the records that the test compares or counts. To reach a limit, request a small page or let a mocked repository return a full
  one instead of storing more records than the page size. `createEnrolledCoursesWithExercisesAndLectures` stores exercises of every type;
  use `addEnrolledEmptyCourse` if the test does not look at them.
- Create users with `userUtilService.addUsers` and `addStudents`, and enrol them by login prefix. These work in batches and hash the
  test password once. Calling `PasswordService.hashPassword` per user costs tens of milliseconds each. `addUsers` resets the existing users
  of the prefix and removes all course roles. Give people outside the course their own prefix, and create them with `addFurtherUsers`,
  which keeps the roles of the first group.
- Set all values of a course or an exercise first, then store it once with `testEntityStore.store(...)`. It creates the configuration rows as
  well. Several repository calls of a helper can share a transaction with `testEntityStore.inOneTransaction(...)`, but never the operation
  under test.
- A new programming exercise with its template and solution participations takes one call of
  `ProgrammingExerciseParticipationUtilService.storeWithParticipations`.
- `ProgrammingExerciseTestService.setup` creates a course, an exam and Git repositories. Use `connect` if the test only calls helpers of
  the service with its own exercises.
- The `@ResourceLock` of the base class already runs its tests one after the other. Do not add `@Execution(SAME_THREAD)`, which queues
  the class behind the tests of all other contexts. `@Isolated` stops everything else in the JVM while the class runs. Use it only for state
  of the whole JVM, for example the locale or a log level, and give the reason in the annotation.
- Tests without a base class run one after the other. Add `@Execution(CONCURRENT)` only to a class that mostly waits, for example for a
  container, and shares no static state.
- To check that something did not happen, call `awaitAsyncWork()` and then `verify(mock, never())`. A fixed time such as
  `after(1000).never()` always costs that time, and it can end too early on a busy machine. The fixed time remains necessary if the work
  starts on a scheduler or thread that `awaitAsyncWork()` does not cover.
- Do not wait with `Thread.sleep`. Pass a `MutableClock` to a class that takes a clock, or set one with `TimeUtil.setClock`. The latter affects
  only code that calls `TimeUtil.now()` on the thread of the test, and needs `TimeUtil.resetClock()` in `@AfterEach`. Use a latch in the mock if
  the test has to observe an intermediate state, such as a running build.
- A LocalCI test that needs a build calls `startIdleBuildAgent()` of `AbstractProgrammingIntegrationLocalCILocalVCTest` in its setup, because
  other classes of the context stop the shared agent.
- `@Disabled` needs a reason that says what has to happen before the test can run (`ArchitectureTest.testDisabledTestsStateTheReason`). Fix the
  test, or delete it if another test covers the behavior.
- Migration tests share two database containers through `MigrationTestDatabases`. Do not write another `jdbc:tc:` URL.
- An architecture test takes its classes from `AbstractArchitectureTest`. Importing them again takes more than ten seconds.

## Shared spies and background threads

For `UnfinishedStubbingException`, check for an incomplete stub first. If it only fails in the suite,
look for a background `@Async` thread touching a shared spy during `@BeforeEach`. Identify unfinished
work from the previous test and wait for its actual completion.

A spy that scheduled tasks or build threads call all the time (`BuildAgentConfiguration`) has no
quiet moment. Mockito keeps the pending stubbing in the mock, so `doReturn(x).when(spy).m()` in a
`@BeforeEach` fails with `WrongTypeOfReturnValue` when such a thread calls any method of the spy
between the two halves. Do not stub or reset it per test:
stub it once when the context is built with answers that read an `AtomicReference`, and change the
holder in the test (`BuildAgentConfigurationOverrides`, `@MockitoSpyBean(reset = MockReset.NONE)`).
Install these answers in a bean post-processor after Mockito creates the spy and before it is injected
into consumers. `SmartInitializingSingleton` is too late: a consumer can schedule work in `@PostConstruct`.
Clear the spy's recorded calls with `Mockito.clearInvocations(...)` after each test to bound its history;
this preserves the startup answers and does not start a new stubbing.

A scheduled task that replaces shared fixture state must not run autonomously while a test owns
that state. The LocalCI contexts defer the Docker image cleanup-info refresh with its interval and
initial-delay properties; tests invoke `pushDockerImageCleanupInfo()` directly to verify refreshes.
This prevents the refresh from clearing a test-owned cleanup map between setup and assertions.

Two mechanisms keep background work out of the next test:

- Mail goes through the `mailTaskExecutor`, which is synchronous under the `test` profile. An `@Async`
  method that reaches `MailSendingService` has to name it (`@Async("mailTaskExecutor")`); on the shared
  pool the mail would be sent from a pool thread. `AsyncMailArchitectureTest` rejects such a method.
- `AsyncWorkDrainExtension`, registered on `AbstractArtemisIntegrationTest`, waits after each test
  until every shared `taskExecutor` submission has actually completed, before the `@AfterEach`
  methods reset the spies. `AsyncWorkTrackingConfiguration` wraps the initialized executor before
  consumers receive it and counts work through completion; pool active/queue snapshots cannot
  prove completion because a worker can be paused between dequeueing and execution. A task that does not finish within 30 seconds is logged and the context is no
  longer awaited, so look for that warning when a test leaves a task behind.

## Coverage

CI enforces coverage thresholds per module. A new class with no test can fail the build even when
every existing test passes. Check the module's threshold before assuming a change needs no test.

## Running the suite while working

Do not run a build in the same worktree while the full suite is running. A concurrent
`spotlessApply` or `compileJava` invalidates the running build's classpath and produces scattered
failures that look like real ones but start mid-run.

For the same reason, a `clean` from a second Gradle invocation wipes the test classpath underneath
an in-flight run. If failures start appearing partway through a previously healthy run, suspect a
concurrent build before suspecting the code.
