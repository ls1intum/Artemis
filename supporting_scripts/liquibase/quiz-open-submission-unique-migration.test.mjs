/**
 * Exercises the quiz open submission migration against a populated PostgreSQL database. The migration is PostgreSQL only, see its changelog.
 *
 * Run with Docker available: node --test supporting_scripts/liquibase/quiz-open-submission-unique-migration.test.mjs
 * It uses the pinned Liquibase image and JDBC driver of the application, like verify_schema.py, and disposable containers on ports 16500 and 16510.
 * With --database mysql it does nothing, so that the Liquibase workflow can run it on both entries of its matrix.
 */
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { copyFileSync, existsSync, mkdtempSync, readdirSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { setTimeout as sleep } from 'node:timers/promises';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const REPO = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const CHANGELOG = '20261207123719_changelog.xml';
const DRIVER_DIR = join(REPO, 'build/liquibase-drivers');
const INDEX = 'uq_submission_open_quiz_participation';
const ROW = 'INSERT INTO submission (id, discriminator, submitted, participation_id) VALUES ';
const TABLES = `
    CREATE TABLE submission (id BIGINT PRIMARY KEY, discriminator VARCHAR(31) NOT NULL, submitted BOOLEAN, participation_id BIGINT);
    CREATE TABLE submitted_answer (id BIGINT PRIMARY KEY, submission_id BIGINT NOT NULL);
    CREATE TABLE result (id BIGINT PRIMARY KEY, submission_id BIGINT);
    CREATE TABLE submission_version (id BIGINT PRIMARY KEY, submission_id BIGINT NOT NULL);
`;

const databaseArgument = process.argv.indexOf('--database');
const onlyMysql = databaseArgument >= 0 && process.argv[databaseArgument + 1] === 'mysql';

function run(argv, options = {}) {
    const result = spawnSync(argv[0], argv.slice(1), { encoding: 'utf8', maxBuffer: 1 << 26, ...options });
    if (result.error) {
        throw result.error;
    }
    return result;
}

function gradleProperty(name) {
    const line = readFileSync(join(REPO, 'gradle.properties'), 'utf8')
        .split('\n')
        .find((candidate) => candidate.startsWith(`${name}=`));
    if (!line) {
        throw new Error(`${name} is not set in gradle.properties`);
    }
    return line.slice(name.length + 1).trim();
}

/** The PostgreSQL driver of the application, exported by Gradle if it is missing. */
function postgresDriver() {
    const drivers = () => (existsSync(DRIVER_DIR) ? readdirSync(DRIVER_DIR).filter((file) => file.startsWith('postgresql-') && file.endsWith('.jar')) : []);
    if (drivers().length === 0) {
        const exported = run(['./gradlew', 'exportLiquibaseDrivers', '-q'], { cwd: REPO });
        assert.equal(exported.status, 0, `could not export the JDBC drivers:\n${exported.stdout}\n${exported.stderr}`);
    }
    const found = drivers();
    // The build pins exactly one version; more than one means a stale export.
    assert.equal(found.length, 1, `expected one postgresql-*.jar in ${DRIVER_DIR}, found ${found.length}; delete it and run ./gradlew exportLiquibaseDrivers`);
    return join(DRIVER_DIR, found[0]);
}

/** Starts a throwaway PostgreSQL container, hands it to the callback and removes it afterwards, also when the callback fails. */
async function withDatabase(label, port, callback) {
    const container = `lbverify-postgres-${label}-${randomUUID().slice(0, 8)}`;
    const workspace = mkdtempSync(join(tmpdir(), 'quiz-open-submission-migration-'));
    try {
        copyFileSync(join(REPO, 'src/main/resources/config/liquibase/changelog', CHANGELOG), join(workspace, CHANGELOG));
        const started = run([
            'docker',
            'run',
            '-d',
            '--name',
            container,
            '-e',
            'POSTGRES_USER=artemis',
            '-e',
            'POSTGRES_PASSWORD=artemis',
            '-e',
            'POSTGRES_DB=Artemis',
            '-p',
            `${port}:5432`,
            'postgres:18',
        ]);
        assert.equal(started.status, 0, `could not start ${container}: ${started.stderr}`);
        // The probe goes over TCP: the image first runs a temporary server on a unix socket only, which a socket probe would take for the real one.
        const deadline = Date.now() + 180_000;
        while (run(['docker', 'exec', container, 'pg_isready', '-h', '127.0.0.1', '-U', 'artemis', '-q']).status !== 0) {
            assert.ok(Date.now() < deadline, `${container} did not become ready within 180 s`);
            await sleep(1000);
        }
        await callback({ container, port, workspace });
    } finally {
        run(['docker', 'rm', '-f', '--volumes', container]);
        rmSync(workspace, { recursive: true, force: true });
    }
}

/** Runs the queries with psql in the container and returns the result, whose output has one row per line and tabs between the columns. */
function psql(database, query) {
    return run(['docker', 'exec', '-i', database.container, 'psql', '-U', 'artemis', '-d', 'Artemis', '-t', '-A', '-F', '\t', '-v', 'ON_ERROR_STOP=1'], { input: query });
}

function sql(database, query) {
    const result = psql(database, query);
    assert.equal(result.status, 0, result.stderr);
    return result.stdout.trim();
}

/** Applies the changelog with the Liquibase CLI of the version the application uses. */
function liquibaseUpdate(database) {
    return run([
        'docker',
        'run',
        '--rm',
        // Docker Desktop resolves host.docker.internal on its own; Linux, which CI runs, does not.
        '--add-host',
        'host.docker.internal:host-gateway',
        '-v',
        `${database.workspace}:/lb`,
        '-v',
        `${postgresDriver()}:/liquibase/lib/driver.jar`,
        `liquibase/liquibase:${gradleProperty('liquibase_version')}`,
        '--search-path=/lb',
        `--changeLogFile=${CHANGELOG}`,
        `--url=jdbc:postgresql://host.docker.internal:${database.port}/Artemis`,
        '--username=artemis',
        '--password=artemis',
        '--contexts=prod',
        'update',
    ]);
}

const ids = (...values) => values.join('\n');

if (onlyMysql) {
    // The Liquibase workflow runs every migration test on both entries of its matrix, and this migration changes nothing on MySQL.
    console.log('The quiz open submission migration is PostgreSQL only, nothing to test on MySQL.');
} else {
    test('resolves duplicate open quiz submissions and refuses new ones', async () => {
        await withDatabase('quiz-open-submission-data', 16500, async (database) => {
            const rows = [
                // participation 1: three empty open submissions, as parallel starts leave them: the oldest stays
                "(1, 'Q', NULL, 1)",
                "(2, 'Q', NULL, 1)",
                "(3, 'Q', FALSE, 1)",
                // participation 2: the oldest is submitted, as the end of the quiz leaves a duplicate of a student who never saved: nothing to resolve
                "(4, 'Q', TRUE, 2)",
                "(5, 'Q', NULL, 2)",
                // participation 3: the newer duplicate holds an answer: it stays, but as a submitted one
                "(6, 'Q', NULL, 3)",
                "(7, 'Q', NULL, 3)",
                // participation 4: the newer duplicate holds a result
                "(8, 'Q', NULL, 4)",
                "(9, 'Q', NULL, 4)",
                // participation 5: the newer duplicate holds a version, and a third one is empty
                "(10, 'Q', NULL, 5)",
                "(11, 'Q', NULL, 5)",
                "(12, 'Q', NULL, 5)",
                // participation 6: attempts in practice mode are submitted, and any number of them is allowed
                "(13, 'Q', TRUE, 6)",
                "(14, 'Q', TRUE, 6)",
                "(15, 'Q', TRUE, 6)",
                // participation 7: other submissions are not limited to one open submission
                "(16, 'T', NULL, 7)",
                "(17, 'T', NULL, 7)",
                "(18, 'M', FALSE, 7)",
                // submissions without a participation are no duplicates of each other
                "(19, 'Q', NULL, NULL)",
                "(20, 'Q', NULL, NULL)",
                // participation 8: one open submission, the normal case
                "(21, 'Q', NULL, 8)",
            ];
            sql(
                database,
                `${TABLES}${ROW}${rows.join(', ')};
                INSERT INTO submitted_answer (id, submission_id) VALUES (1, 7);
                INSERT INTO result (id, submission_id) VALUES (1, 9);
                INSERT INTO submission_version (id, submission_id) VALUES (1, 11);`,
            );

            const update = liquibaseUpdate(database);
            assert.equal(update.status, 0, `liquibase update failed:\n${update.stdout}\n${update.stderr}`);

            // 2, 3 and 12 were empty duplicates and are gone. 7, 9 and 11 hold data, so they stay and are submitted now.
            assert.equal(sql(database, 'SELECT id FROM submission ORDER BY id;'), ids(1, 4, 5, 6, 7, 8, 9, 10, 11, 13, 14, 15, 16, 17, 18, 19, 20, 21));
            assert.equal(
                sql(database, "SELECT id FROM submission WHERE discriminator = 'Q' AND participation_id IS NOT NULL AND (submitted IS NULL OR submitted = FALSE) ORDER BY id;"),
                ids(1, 5, 6, 8, 10, 21),
            );
            assert.equal(sql(database, 'SELECT COUNT(*) FROM submission WHERE id IN (7, 9, 11) AND submitted;'), '3');
            // nothing that held data was lost
            assert.equal(sql(database, 'SELECT (SELECT COUNT(*) FROM submitted_answer) + (SELECT COUNT(*) FROM result) + (SELECT COUNT(*) FROM submission_version);'), '3');

            // a participation can no longer get a second open quiz submission
            for (const row of ["(100, 'Q', NULL, 1)", "(101, 'Q', FALSE, 8)"]) {
                const refused = psql(database, `${ROW}${row};`);
                assert.notEqual(refused.status, 0, `${row} was accepted`);
                assert.match(refused.stderr, new RegExp(INDEX));
            }
            // but a submitted one, a submission of another type and the first open one of another participation are accepted
            sql(database, `${ROW}(102, 'Q', TRUE, 1), (103, 'T', NULL, 1), (104, 'Q', NULL, 9);`);
            // and the open one can be submitted, after which the next attempt may be open again
            sql(database, `UPDATE submission SET submitted = TRUE WHERE id = 21; ${ROW}(105, 'Q', NULL, 8);`);
        });
    });

    test('a failing index undoes the cleanup', async () => {
        await withDatabase('quiz-open-submission-atomic', 16510, async (database) => {
            // Something else already uses the name of the index, so that creating it fails after the cleanup has run
            sql(database, `${TABLES}CREATE INDEX ${INDEX} ON submission (id);${ROW}(1, 'Q', NULL, 1), (2, 'Q', NULL, 1), (3, 'Q', NULL, 1);`);

            const update = liquibaseUpdate(database);
            assert.notEqual(update.status, 0, 'liquibase update succeeded although the index could not be created');
            assert.match(`${update.stdout}\n${update.stderr}`, new RegExp(INDEX));
            // The empty duplicates were deleted before the index failed, and they are back, so that the next start resolves them again
            assert.equal(sql(database, 'SELECT id FROM submission ORDER BY id;'), ids(1, 2, 3));
            assert.equal(sql(database, 'SELECT COUNT(*) FROM databasechangelog;'), '0');
        });
    });
}
