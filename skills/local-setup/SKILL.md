---
name: local-setup
description: Run or troubleshoot Artemis locally from the checkout or with Docker Compose, including PostgreSQL, debugging and Mailpit.
---

# Get Artemis running locally

## Choose the environment

From the repository root, identify the Docker host and existing resources before starting or stopping anything.

```bash
docker context show
docker compose ls -a
docker ps -a --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
docker volume ls --filter name=artemis
```

Reuse a suitable environment after confirming its owner and revision. The standard Compose files set
fixed names such as `artemis-postgres` and `artemis-postgres-data`. Changing `-p` alone leaves them shared.

- **Published image or PR reproduction.** Use the [Compose sandbox](../../documentation/docs/developer/docker-compose.mdx#check-the-configuration).
  It needs only Docker with Compose. Keep the same shell, project name and override files throughout.
  Check `artemis_sandbox config --images` before startup and `artemis_sandbox images` afterwards.
  For a specific revision, [match the image to the commit](../../documentation/docs/developer/docker-debugging.mdx#use-your-own-pr-image-optional).
- **Local edits.** Run the checkout below or build a distinct local image. A published image excludes working tree changes.
- **Grading programming exercises.** The sandbox has no build agent. Use the
  [LocalVC and LocalCI setup](../../documentation/docs/about/try.mdx#run-it-locally-with-docker) on a suitable host.

Record the checkout or image revision, host ports, readiness result and which services you left running.
Stop only what you started. Keep existing volumes. Avoid printing the resolved Compose configuration or secrets.

## Prerequisites for a source build

| Tool   | Version          | Note                                                                  |
| ------ | ---------------- | --------------------------------------------------------------------- |
| JDK    | 25               | Pinned by the Gradle toolchain                                        |
| Node   | 26.13.1 or newer | Pinned in `gradle.properties` and `package.json`                      |
| pnpm   | 12.30.1          | Pinned by the `packageManager` field; activate with `corepack enable` |
| Docker | current          | Required for the database and for server tests                        |

Run `npm install --global corepack` and `corepack enable` once (Node 25 and later no longer bundle
Corepack). It activates the exact pnpm version the repository pins, which avoids a whole category of
lockfile arguments.

Python helper tools install with `python -m pip install --require-hashes -r requirements.txt` in a
virtual environment. Change `requirements.in` and regenerate locks with
`supporting_scripts/update_python_dependency_locks.sh`; see
`documentation/docs/developer/builds-and-dependencies.mdx` for updates and supported Python versions.
The Ubuntu LocalCI k3s and Helm installer URLs, SHA-256 hashes and release versions must be updated
together. Never replace the verified download with a download piped into a shell.

On macOS, Homebrew's `openjdk@25` is keg-only, so nothing finds it after installation. Register it
with the system once, rather than exporting `JAVA_HOME` in every shell:

```bash
brew install openjdk@25
sudo ln -sfn "$(brew --prefix openjdk@25)/libexec/openjdk.jdk" /Library/Java/JavaVirtualMachines/openjdk-25.jdk
./gradlew --version   # confirms Gradle picks up JVM 25
```

## Install dependencies

```bash
npm install --global corepack   # once; Node 25 and later do not bundle it
corepack enable
pnpm install --frozen-lockfile
```

Use `--frozen-lockfile` unless you are deliberately changing dependencies, in which case plain
`pnpm install` lets the lockfile update.

## Run the checkout

For a new database, follow the [PostgreSQL instructions](../../documentation/docs/developer/docker-compose.mdx#standalone-usage-non-containerized-artemis).
Check `pg_isready`, merge the [datasource settings](../../documentation/docs/developer/setup.mdx#postgresql-setup)
into `application-local.yml` under `src/main/resources/config/`. Create the file if missing.
For LocalVC set `artemis.version-control.url` to `http://localhost:8080`. Keep `local` last in the active profiles.
The `dev` profile defaults to MySQL. Keep existing local settings when adding the database connection.

**Bundled client.** For server work, start both parts with Gradle.

```bash
./gradlew bootRun --args='--spring.profiles.active=dev,artemis,localci,localvc,scheduling,buildagent,core,local'
```

**Live client updates.** For Angular work, start the two processes separately.

```bash
# Terminal 1
./gradlew bootRun -x webapp --args='--spring.profiles.active=dev,artemis,localci,localvc,scheduling,buildagent,core,local'
# Terminal 2
pnpm start
```

The Angular dev server listens on port 9000. For either setup, check the server with
`curl -fsS http://127.0.0.1:8080/management/health/readiness` and expect `{"status":"UP"}`.

## Companion services

If diagrams or plagiarism checks fail, check the corresponding service and the server log.

| Feature                               | Needs                                              | Provide it                                                                                                                                                  |
| ------------------------------------- | -------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Diagrams, Hyperion problem statements | The diagram renderer, a container on port 8079     | IntelliJ run configuration **PlantUML**, or `docker compose --env-file .env -f deployment/docker/plantuml-local.yml up -d --build --wait`. Start it once.   |
| Plagiarism checks                     | The JPlag engine, a process that the server starts | `./gradlew bootRun` builds it. For an IDE run: `./gradlew -p services/jplag :worker:installDist` once, and again after pulling changes in `services/jplag`. |

Both show on the admin health page in the group Integrations (**PlantUML diagram renderer**,
**JPlag plagiarism workers**). A development server logs a warning at startup, with the fixing
command, if the renderer is unreachable or the engine is missing. Details and symptoms are in
`documentation/docs/developer/setup.mdx`.

## Choose a local account

Check the target is your own local server and identify its database and active profiles. Use a separate
browser profile per user. Start at `/sign-in`, enter the login and select **Continue**.

- For manual role checks, use [demo accounts](../../documentation/docs/developer/local-user-management.mdx#try-a-course-role).
  Seeding needs `demo`, `core` and `scheduling`. Verify the course and role before testing the action.
  An administrator can mask missing access.
- For a specific permission, [create a local account](../../documentation/docs/developer/local-user-management.mdx#create-an-internal-account)
  and assign the role on the course. The global Student role alone grants no course membership.
- For [OIDC](../../documentation/docs/developer/keycloak-oidc-setup.mdx) or
  [SAML2](../../documentation/docs/developer/keycloak-saml2-setup.mdx), use one provider at a time with
  [local Keycloak](../../documentation/docs/developer/local-user-management.mdx#start-local-keycloak).
  Confirm the redirect stays local before entering test credentials. An internal login always takes the password path.
  `use-external` controls password reset links.

[Check the sign-in method](../../documentation/docs/developer/local-user-management.mdx#verify-the-sign-in-method)
separately from successful sign-in and course access. Report the profile, method, role and observed behavior.
Keep credentials, tokens and cookies private.

## Test users

Liquibase seeds the Playwright accounts with the `e2e` context. The single-node runner sets
`SPRING_LIQUIBASE_CONTEXTS=dev,e2e`. An ordinary `dev` migration alone does not seed them.
`src/main/resources/config/liquibase/e2e/users.csv` provides exactly seven, each with its login as
the password:

| Login                  | Role in the Playwright suite |
| ---------------------- | ---------------------------- |
| `artemis_admin`        | `admin`                      |
| `artemis_test_user_1`  | `studentOne`                 |
| `artemis_test_user_2`  | `studentTwo`                 |
| `artemis_test_user_3`  | `studentThree`               |
| `artemis_test_user_4`  | `studentFour`                |
| `artemis_test_user_6`  | `tutor`                      |
| `artemis_test_user_16` | `instructor`                 |

The numbering is deliberately not contiguous, so do not assume `artemis_test_user_5` exists. The
names are exported from `src/test/playwright/support/users.ts`.
`src/test/playwright/init/importUsers.spec.ts` verifies that the accounts can sign in.

`supporting_scripts/create_test_users.sh` is a different, much smaller thing: it creates three
users, `aa01aaa` through `aa03aaa`, through the admin REST API, and it takes the server as a
required argument:

```bash
supporting_scripts/create_test_users.sh localhost:8080
```

Called without that argument it POSTs to `http://` and silently does nothing. You do not need it
for normal development or for Playwright.

## Seeing outgoing mail

Follow [Mailpit setup](../../documentation/docs/developer/mailpit-setup.mdx) for the host JVM or Compose.
Check the SMTP destination and sender before triggering a local message. Verify delivery in the inbox.
Keep reset links and message contents out of the report.

## When it will not start

**"Configure meaningful values for info.operatorName ...".** A core node under the `prod`
profile refuses to start without `info.operatorName`, `info.operatorAdminName` and
`info.universityName`, even with telemetry off, unless `info.testServer` is `true`. Development
profiles never hit it; locally it comes from the **Artemis (Server, Prod, LocalCI)** run
configuration or a prod Docker setup. Set all three in `application-local.yml` (empty and template
values such as `Admin`, `Your University` or `<name>` are rejected), or set `info.testServer: true`.

**"Unable to determine Dialect".** The Spring profile set does not include a database profile, or
an `autoconfigure.exclude` is replacing rather than merging the expected exclusions.

**Aggregate health reports DEGRADED.** An optional external system (Athena, Pyris, Hermes, Apollon,
PlantUML, Weaviate, the sharing platform, the Hyperion workers, the JPlag workers) is not reachable
or not configured. In a development run, the usual cause is a missing companion service, see
"Companion services". This is not
an error: the aggregate answers HTTP 200 and the admin health page names the component. A `DOWN`
(HTTP 503) means a critical component fails, such as the database. For "is the server up?" use the
readiness endpoint and look for "Started ArtemisApp" in the log.

**Port already in use.** Inspect `lsof -nP -iTCP -sTCP:LISTEN` and `docker ps -a`. Identify the
checkout and owner before reusing a service. Leave unrelated processes alone. The E2E runner's
`--stop` can kill listeners and delete the development database volume `artemis-postgres-data`.

## Running things

For Playwright, follow [e2e-pr-check](../e2e-pr-check/SKILL.md) before starting a runner.
Use a disposable stack. Even a fresh single-node start can remove the shared database volume.

```bash
./gradlew test -x webapp        # server tests, needs Docker
pnpm run vitest                 # client tests, watch mode
pnpm run lint                   # client lint
./gradlew spotlessApply         # fix Java formatting
```

Full setup documentation, including IDE configuration and the optional integrations:
`documentation/docs/developer/setup.mdx`.
