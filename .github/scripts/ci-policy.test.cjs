const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');
const workflow = fs.readFileSync(path.join(__dirname, '../workflows/ci.yml'), 'utf8');
function job(name, source = workflow) {
    const start = source.indexOf(`\n  ${name}:\n`);
    assert.notEqual(start, -1, `Expected job ${name}`);
    const rest = source.slice(start + 1);
    const end = rest.slice(1).search(/^  [a-z][a-z-]+:\n/m);
    return end === -1 ? rest : rest.slice(0, end + 1);
}
function reusable(file) {
    return fs.readFileSync(path.join(__dirname, '../workflows', file), 'utf8');
}
function expression(text) {
    return new Function('github', 'needs', `return (${text.replace(/^\$\{\{\s*|\s*\}\}$/g, '').replaceAll('needs.detect-changes', 'needs.detect_changes')});`);
}
function testCondition() {
    const match = job('test').match(/    if: >-\n((?:      [^\n]*\n)+)/);
    assert.ok(match);
    return expression(match[1].trim().replace(/\s+/g, ' '));
}
function gateName() {
    const run = expression(job('all-required-ci-passed').match(/    name: (.+)\n/)[1]);
    return (github, values = needs()) => run(github, values);
}
function context(event, draft, action = 'synchronize') {
    return { event_name: event, event: { action, pull_request: { draft } } };
}
function needs({ current = 'true', deferred = 'false', relevant = 'true', serverInputs = 'false' } = {}) {
    return { detect_changes: { outputs: { current, tests_deferred: deferred, build_relevant: relevant, server_test_inputs: serverInputs } }, e2e: { outputs: {} } };
}
test('draft code changes skip the entire expensive test workflow', () => {
    assert.equal(testCondition()(context('pull_request', true), needs({ deferred: 'true' })), false);
});
test('a ready event on the same SHA runs tests and restores the canonical merge gate', () => {
    assert.equal(testCondition()(context('pull_request', false, 'ready_for_review'), needs()), true);
    assert.equal(gateName()(context('pull_request', false, 'ready_for_review')), 'All required CI Passed');
    assert.notEqual(gateName()(context('pull_request', true)), 'All required CI Passed');
});
test('draft completion never reports the required full-test status, even for docs-only changes', () => {
    assert.equal(gateName()(context('pull_request', true)), 'Draft checks passed (tests deferred)');
    assert.equal(testCondition()(context('pull_request', true), needs({ deferred: 'true', relevant: 'false' })), false);
});
for (const event of ['push', 'merge_group', 'workflow_dispatch', 'release']) {
    test(`${event} retains tests and the canonical required gate`, () => {
        assert.equal(testCondition()(context(event, false), needs()), true);
        assert.equal(gateName()(context(event, false)), 'All required CI Passed');
    });
}
test('server disk inputs still run tests on ready PRs when build is irrelevant', () => {
    assert.equal(testCondition()(context('pull_request', false), needs({ relevant: 'false', serverInputs: 'true' })), true);
});
test('irrelevant ready changes remain skipped, and stale heads never allocate test runners', () => {
    assert.equal(testCondition()(context('pull_request', false), needs({ relevant: 'false' })), false);
    assert.equal(testCondition()(context('pull_request', false), needs({ current: 'false' })), false);
});
test('a superseded revision cannot leave a reusable green full-test check on its SHA', () => {
    for (const draft of [true, false]) {
        assert.equal(gateName()(context('pull_request', draft), needs({ current: 'false' })), 'Superseded revision (tests skipped)');
    }
});
test('the current-head check shares change detection and its failure remains required', () => {
    const detect = job('detect-changes');
    assert.match(detect, /require\('\.\/\.github\/scripts\/pr-ready.js'\)/);
    assert.match(detect, /tests_deferred: \$\{\{ steps.ready.outputs.tests_deferred \}\}/);
    assert.doesNotMatch(workflow, /^  pr-ready:/m);
    assert.match(job('all-required-ci-passed'), /      - detect-changes/);
    assert.match(workflow, /types: \[opened, synchronize, reopened, ready_for_review, edited\]/);
});
test('only develop pushes share the E2E queue without replacing running or pending calls', () => {
    const e2e = job('e2e');
    const concurrency = e2e.match(/^    concurrency:\n((?:      [^\n]*\n)+)/m)?.[1];
    assert.ok(concurrency, 'Expected E2E job concurrency settings');
    const match = concurrency.match(/^      group: artemis-e2e-(.+)$/m);
    assert.ok(match);
    const group = expression(match[1]);
    const push = { event_name: 'push', ref: 'refs/heads/develop', run_id: '1' };
    assert.equal(group(push), group({ ...push, run_id: '2' }));
    for (const event of ['pull_request', 'merge_group', 'workflow_dispatch', 'release']) {
        assert.notEqual(group(push), group({ ...push, event_name: event }));
        assert.notEqual(group({ ...push, event_name: event }), group({ ...push, event_name: event, run_id: '2' }));
    }
    assert.notEqual(group(push), group({ ...push, ref: 'refs/heads/release/10.8' }));
    assert.match(concurrency, /^      queue: max$/m);
    assert.match(concurrency, /^      cancel-in-progress: false$/m);
    assert.doesNotMatch(job('build'), /artemis-e2e/);
});

test('the queued E2E workflow reads the develop tip before requesting a self-hosted runner', (t) => {
    const workflow = reusable('ci-e2e.yml');
    const tip = job('develop-e2e-tip', workflow);
    assert.match(tip, /runs-on: ubuntu-latest/);
    const checksTip = expression(tip.match(/    if: (.+)\n/)[1].replace('inputs.is_pr', 'github.is_pr'));
    const push = { event_name: 'push', ref: 'refs/heads/develop', is_pr: false };
    assert.equal(checksTip(push), true);
    assert.equal(checksTip({ ...push, ref: 'refs/heads/main' }), false);
    for (const event of ['pull_request', 'merge_group', 'workflow_dispatch', 'release']) {
        assert.equal(checksTip({ ...push, event_name: event }), false);
    }
    const script = tip.match(/        run: \|\n((?:          [^\n]*\n)+)/)[1].replace(/^ {10}/gm, '');
    const revision = 'a'.repeat(40);
    const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'ci-develop-tip-'));
    t.after(() => fs.rmSync(directory, { recursive: true, force: true }));
    const output = path.join(directory, 'output');
    function runTip(value, status = 0) {
        fs.writeFileSync(output, '');
        const result = spawnSync('bash', ['-c', 'gh() { printf "%s" "$MOCK_TIP"; return "$MOCK_STATUS"; }\n' + script], {
            encoding: 'utf8',
            env: {
                ...process.env,
                GITHUB_REPOSITORY: 'ls1intum/Artemis',
                COMMIT_SHA: revision,
                GITHUB_OUTPUT: output,
                GITHUB_STEP_SUMMARY: '/dev/null',
                MOCK_TIP: value,
                MOCK_STATUS: status,
            },
        });
        return { status: result.status, stderr: result.stderr, output: fs.readFileSync(output, 'utf8') };
    }
    for (const [tipSha, expected] of [
        [revision, 'true'],
        ['b'.repeat(40), 'false'],
    ]) {
        const result = runTip(tipSha);
        assert.equal(result.status, 0, result.stderr);
        assert.equal(result.output.trim(), `current=${expected}`);
    }
    for (const result of [runTip('null'), runTip(revision, 1)]) {
        assert.equal(result.status, 1);
        assert.equal(result.output, '');
    }
    const e2e = job('run-e2e-all-non-pr', workflow);
    assert.match(e2e, /needs: develop-e2e-tip/);
    const admits = expression(
        e2e
            .match(/    if: >-\n((?:      [^\n]*\n)+)/)[1]
            .trim()
            .replace(/\s+/g, ' ')
            .replace('!cancelled()', 'true')
            .replace('inputs.is_pr', 'github.is_pr')
            .replaceAll('needs.develop-e2e-tip', 'needs.tip'),
    );
    assert.equal(admits(push, { tip: { result: 'success', outputs: { current: 'true' } } }), true);
    assert.equal(admits(push, { tip: { result: 'success', outputs: { current: 'false' } } }), false);
    assert.equal(admits(push, { tip: { result: 'success', outputs: {} } }), false);
    assert.equal(admits(push, { tip: { result: 'failure', outputs: { current: 'true' } } }), false);
    const skipped = { tip: { result: 'skipped', outputs: {} } };
    assert.equal(admits(push, skipped), false);
    assert.equal(admits({ ...push, ref: 'refs/heads/main' }, skipped), true);
    for (const event of ['merge_group', 'workflow_dispatch', 'release']) {
        assert.equal(admits({ ...push, event_name: event }, skipped), true);
    }
    const n = needs();
    n.e2e.outputs.e2e_result = 'superseded';
    assert.equal(gateName()(context('push', false), n), 'Superseded develop E2E (tests skipped)');
});

test('drafts keep the client type check on the public quality runner', () => {
    const quality = reusable('ci-quality.yml');
    assert.match(job('quality'), /check_test_types: \$\{\{ github.event_name == 'pull_request' && github.event.pull_request.draft == true \}\}/);
    const step = quality.match(/name: Type Check Client and Angular Signal Rules\n([\s\S]*?)(?=\n      -|$)/)?.[1];
    assert.ok(step, 'Expected the client type check step in ci-quality.yml');
    assert.match(step, /if: inputs.check_test_types/);
    assert.match(step, /run: pnpm run type-check:client/);
});
function matchesPathFilter(name, files) {
    const block = job('detect-changes').match(new RegExp(`^            ${name}:\\n((?:              - '[^']+'\\n)+)`, 'm'));
    assert.ok(block, `Expected path filter ${name}`);
    const patterns = [...block[1].matchAll(/- '([^']+)'/g)].map((match) => match[1]);
    const exclusions = patterns.every((pattern) => pattern.startsWith('!'));
    assert.ok(exclusions || patterns.every((pattern) => !pattern.startsWith('!')), 'Mixed path predicates need explicit quantifier handling');
    // The relevant step uses every for exclusions; the area step uses some for inclusions.
    return files.some((file) =>
        exclusions ? patterns.every((pattern) => !path.matchesGlob(file, pattern.slice(1))) : patterns.some((pattern) => path.matchesGlob(file, pattern)),
    );
}
test('security scans skip documentation-only PRs and always run on develop pushes', () => {
    const condition = expression(
        job('security')
            .match(/    if: >-\n((?:      [^\n]*\n)+)/)[1]
            .trim(),
    );
    function scans(event, branch, files, count = files.length) {
        const values = needs();
        values.detect_changes.outputs.security_relevant = String(matchesPathFilter('security', files));
        return condition({ event_name: event, ref: `refs/heads/${branch}`, event: { pull_request: { base: { ref: branch }, changed_files: count } } }, values);
    }
    const docs = ['documentation/docs/developer/example.mdx'];
    assert.equal(scans('pull_request', 'develop', docs), false);
    assert.equal(scans('pull_request', 'develop', [...docs, 'README.md']), true);
    assert.equal(scans('pull_request', 'develop', docs, 3000), true);
    assert.equal(scans('pull_request', 'main', ['README.md']), false);
    assert.equal(scans('push', 'develop', docs), true);
    assert.equal(scans('push', 'main', ['README.md']), false);
});

const migrationAreas = [...job('detect-changes').matchAll(/^            (migration_\w+):$/gm)].map((match) => match[1]);

function changeOutputs({ draft, files, paths, event = 'pull_request', force = false }) {
    const script = job('detect-changes')
        .match(/      - id: decide[\s\S]*?        run: \|\n((?:          [^\n]*\n|\n)+)/)[1]
        .replace(/^ {10}/gm, '');
    const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'ci-change-policy-'));
    const output = path.join(directory, 'output');
    try {
        const result = spawnSync('bash', ['-c', script], {
            encoding: 'utf8',
            env: {
                ...process.env,
                MATCHED_AREAS: JSON.stringify(migrationAreas.filter((area) => matchesPathFilter(area, paths ?? []))),
                ...(paths && {
                    F_LIQUIBASE: String(matchesPathFilter('has_liquibase', paths)),
                    F_BUILD: String(matchesPathFilter('build', paths)),
                    F_SERVER_TESTS: String(matchesPathFilter('server_tests', paths)),
                    F_SERVER_TEST_INPUTS: String(matchesPathFilter('has_server_test_inputs', paths)),
                    F_CLIENT_TESTS: String(matchesPathFilter('client_tests', paths)),
                }),
                FORCE: String(force),
                EVENT_NAME: event,
                IS_DRAFT: String(draft),
                CHANGED_FILES: String(paths?.length ?? files),
                GITHUB_OUTPUT: output,
            },
        });
        assert.equal(result.status, 0, result.stderr);
        return Object.fromEntries(
            fs
                .readFileSync(output, 'utf8')
                .trim()
                .split('\n')
                .map((line) => line.split('=')),
        );
    } finally {
        fs.rmSync(directory, { recursive: true, force: true });
    }
}
test('populated-data fixtures run against both supported database engines', () => {
    const matrix = job('schema', reusable('ci-liquibase.yml')).match(/^ +database: \[([^\]]+)\]$/m);
    assert.ok(matrix, 'Expected a database matrix for the Liquibase schema job');
    assert.deepEqual(
        matrix[1]
            .split(',')
            .map((engine) => engine.trim())
            .sort(),
        ['mysql', 'postgres'],
    );
});

test('a migration script or its changelog selects only its populated-data test', () => {
    const directory = 'supporting_scripts/liquibase';
    const root = path.join(__dirname, '../..');
    const liquibase = reusable('ci-liquibase.yml');
    for (const script of fs.readdirSync(path.join(root, directory)).filter((file) => /^test_.*_migration\.py$/.test(file))) {
        const area = script.replace(/^test_/, 'migration_').replace(/_migration\.py$/, '');
        const file = directory + '/' + script;
        const changelog = fs.readFileSync(path.join(root, file), 'utf8').match(/"(\d+_changelog\.xml)"/)[1];
        for (const changed of [file, 'src/main/resources/config/liquibase/changelog/' + changelog]) {
            const outputs = changeOutputs({ paths: [changed] });
            assert.equal(outputs.has_liquibase, 'true', changed);
            assert.deepEqual(JSON.parse(outputs.liquibase_areas), [area], changed);
        }
        assert.ok(liquibase.includes(`if: env.ALL_MIGRATIONS == 'true' || contains(fromJSON(inputs.matched_areas), '${area}')\n        run: python3 ${file} --database`));
    }
});

test('a push affecting two migrations selects both fixtures', () => {
    const outputs = changeOutputs({
        event: 'push',
        paths: ['src/main/resources/config/liquibase/changelog/20261204145202_changelog.xml', 'supporting_scripts/liquibase/test_reset_key_migration.py'],
    });
    assert.equal(outputs.has_liquibase, 'true');
    assert.deepEqual(JSON.parse(outputs.liquibase_areas).sort(), ['migration_exam_user_unique', 'migration_reset_key']);
});

test('schema-only changes skip populated-data tests; shared inputs and full runs select every fixture', () => {
    const outputs = changeOutputs({ paths: ['src/main/resources/config/liquibase/changelog/unrelated.xml', 'src/main/resources/config/liquibase/master.xml'] });
    assert.equal(outputs.has_liquibase, 'true');
    assert.deepEqual(JSON.parse(outputs.liquibase_areas), []);
    for (const input of [
        { paths: ['gradle.properties'] },
        { paths: ['supporting_scripts/liquibase/verify_schema.py'] },
        { paths: ['.github/workflows/ci-liquibase.yml'] },
        { event: 'workflow_dispatch', force: true },
        { files: 3000 },
    ]) {
        const all = changeOutputs(input);
        assert.equal(all.has_liquibase, 'true');
        assert.deepEqual(JSON.parse(all.liquibase_areas), ['migration_all']);
    }
});
const stylelintConfigs = ['config/stylelint/stylelint.config.json', 'config/stylelint/stylelint.config.js'];
for (const file of stylelintConfigs) {
    test(`${file} alone keeps client validation and skips server tests`, () => {
        const outputs = changeOutputs({ draft: false, paths: [file] });
        assert.equal(outputs.run_server_tests, 'false');
        assert.equal(outputs.run_client_tests, 'true');
        assert.equal(outputs.build_relevant, 'true');
    });
}
test('both Stylelint configs with documentation still skip server tests', () => {
    const outputs = changeOutputs({ draft: false, paths: [...stylelintConfigs, 'documentation/docs/developer/example.mdx'] });
    assert.equal(outputs.run_server_tests, 'false');
    assert.equal(outputs.run_client_tests, 'true');
});
for (const file of [
    'src/main/java/de/tum/cit/aet/artemis/quiz/service/QuizService.java',
    'src/main/webapp/i18n/en/global.json',
    'gradle/test.gradle',
    'config/stylelint/unknown-server-input.json',
]) {
    test(`Stylelint mixed with ${file} still runs server tests`, () => {
        const outputs = changeOutputs({ draft: false, paths: [...stylelintConfigs, file] });
        assert.equal(outputs.run_server_tests, 'true');
    });
}
for (const event of ['push', 'merge_group', 'workflow_dispatch']) {
    test(`Stylelint changes on ${event} retain complete server validation`, () => {
        const outputs = changeOutputs({ draft: false, paths: stylelintConfigs, event });
        assert.equal(outputs.run_server_tests, 'true');
    });
}
test('explicit full validation overrides the Stylelint-only server skip', () => {
    const outputs = changeOutputs({ draft: false, paths: stylelintConfigs, force: true });
    assert.equal(outputs.run_server_tests, 'true');
});
test('the 3000-file fallback still defers E2E for drafts and preserves their test-server image', () => {
    const outputs = changeOutputs({ draft: true, files: 3000 });
    assert.equal(outputs.run_e2e, 'false');
    assert.equal(outputs.build_pr_image, 'true');
    assert.equal(outputs.run_server_tests, 'true');
    assert.equal(outputs.run_client_tests, 'true');
});
test('promoting a 3000-file PR retains complete suite eligibility despite truncated path filters', () => {
    const outputs = changeOutputs({ draft: false, files: 3000 });
    for (const key of ['run_e2e', 'build_pr_image', 'run_server_tests', 'run_client_tests']) assert.equal(outputs[key], 'true');
});
test('manual area filtering can skip Test unless the full-CI override is enabled', () => {
    const filtered = changeOutputs({ draft: false, files: 0, event: 'workflow_dispatch' });
    const forced = changeOutputs({ draft: false, files: 0, event: 'workflow_dispatch', force: true });
    assert.equal(filtered.build_relevant, 'false');
    assert.equal(filtered.server_test_inputs, 'false');
    assert.equal(forced.build_relevant, 'true');
    assert.equal(forced.run_server_tests, 'true');
    assert.equal(forced.run_client_tests, 'true');
    assert.equal(forced.run_e2e, 'true');
});
test('an area filter contains the files that implement its check, so that an edited check runs itself', () => {
    const checks = '.github/workflows/ci-repository-checks.yml';
    const implementations = {
        has_workflows: [
            '.github/scripts/ci-policy.test.cjs',
            'supporting_scripts/get_changed_modules.sh',
            'supporting_scripts/select_server_test_modules.py',
            'supporting_scripts/tests/test_changed_modules.py',
            'supporting_scripts/client/run-affected-tests.mjs',
            'supporting_scripts/ci/E2E-tests/select-tests.mjs',
        ],
        has_java: [
            '.github/workflows/ci-quality.yml',
            'config/checkstyle/checkstyle.xml',
            'config/spotless/artemis-spotless-style.xml',
            'config/pmd/ruleset.xml',
            'supporting_scripts/analyze_java_files.py',
            'supporting_scripts/find_slow_queries.py',
        ],
        has_docs: ['.github/workflows/ci-docs.yml'],
        has_i18n: [checks, 'supporting_scripts/ci/translation-file-checker/translation_file_checker.py'],
        has_gradle: ['.github/workflows/ci-gradle-wrapper.yml'],
        has_version: [checks, 'supporting_scripts/update_version.sh'],
        has_beans: ['.github/workflows/ci-bean-instantiations.yml'],
        has_skills: [checks, 'supporting_scripts/check_skill_references.py'],
        has_exercise_images: [checks, 'supporting_scripts/check_exercise_image_sync.py'],
        has_helm: ['.github/workflows/ci-helm.yml', 'supporting_scripts/check_helm_chart.sh'],
        has_liquibase: [checks, '.github/workflows/ci-liquibase.yml', 'supporting_scripts/liquibase/verify_schema.py'],
    };
    for (const [filter, files] of Object.entries(implementations)) {
        for (const file of filter === 'has_workflows' ? files : ['.github/workflows/ci.yml', ...files]) {
            assert.ok(matchesPathFilter(filter, [file]), `${filter} must contain ${file}`);
        }
    }
});
test('every repository check runs even if another one failed, and the last step can name it', () => {
    const checks = reusable('ci-repository-checks.yml');
    const steps = checks
        .slice(checks.indexOf('    steps:\n'))
        .split(/\n      - (?=name: )/)
        .slice(1)
        // Checkout, Python and Node
        .filter((step) => !step.includes('\n        uses: '));
    const [first, ...others] = steps.slice(0, -1);
    assert.match(first, /^name: Dead code of the server\n        id: server-dead-code\n        run:/);
    for (const step of others) {
        assert.match(step, /\n        if: \$\{\{ !cancelled\(\)/, step);
        assert.match(step, /\n        (?:id: [a-z-]+|continue-on-error: true)\n/, step);
    }
    assert.match(steps.at(-1), /^name: Name the failed checks\n        if: failure\(\)/);
});
test('the build selects the E2E tests exactly for the pull requests that run them', () => {
    const selects = expression(
        job('build')
            .match(/      select_e2e_tests: >-\n((?:        [^\n]*\n)+)/)[1]
            .trim()
            .replace(/\s+/g, ' '),
    );
    const runs = expression(
        job('e2e')
            .match(/    if: >-\n((?:      [^\n]*\n)+)/)[1]
            .trim()
            .replace(/\s+/g, ' '),
    );
    for (const event of ['pull_request', 'push', 'merge_group']) {
        for (const fork of [true, false]) {
            for (const deferred of ['true', 'false']) {
                for (const runE2e of ['true', 'false', undefined]) {
                    const github = {
                        event_name: event,
                        repository: 'ls1intum/Artemis',
                        event: { pull_request: { head: { repo: { full_name: fork ? 'fork/Artemis' : 'ls1intum/Artemis' } } } },
                    };
                    const values = needs({ deferred });
                    values.detect_changes.outputs.run_e2e = runE2e;
                    assert.equal(selects(github, values), event === 'pull_request' && runs(github, values), JSON.stringify({ event, fork, deferred, runE2e }));
                }
            }
        }
    }
    for (const output of ['run_all', 'relevant', 'remaining']) {
        const name = output === 'run_all' ? 'run_all_e2e_tests' : `${output}_e2e_tests`;
        assert.match(job('e2e'), new RegExp(`      ${output}_tests: \\$\\{\\{ needs\\.build\\.outputs\\.${name} \\}\\}`));
        assert.match(reusable('ci-build.yml'), new RegExp(`        value: \\$\\{\\{ jobs\\.build-war\\.outputs\\.${name} \\}\\}`));
    }
});
test('only develop writes Docker layers into the Actions cache, which all jobs share', () => {
    const directory = path.join(__dirname, '../workflows');
    for (const file of fs.readdirSync(directory).filter((name) => name.endsWith('.yml'))) {
        const source = fs.readFileSync(path.join(directory, file), 'utf8');
        for (const [, target] of source.matchAll(/^ +cache-to: (.+)$/gm)) {
            const writes = expression(target);
            assert.equal(writes({ ref: 'refs/pull/1/merge' }), '', `${file} must not write layers for a pull request`);
            assert.match(writes({ ref: 'refs/heads/develop' }), /^type=gha,scope=[a-z-]+,mode=max$/, file);
        }
    }
});
test('the existing summary records intentional test scope without allocating another job', () => {
    const match = job('ci-summary').match(/      - name: "Test validation scope: (.+?) \(\$\{\{ needs\.test\.result \}\}\)"\n/);
    assert.ok(match, 'Expected run-attempt scope marker in the existing summary');
    const scope = expression(match[1]);
    const values = (deferred, result, affected = '') => ({ ...needs({ deferred }), test: { result, outputs: { affected_tests: affected } } });
    assert.equal(scope({}, values('true', 'skipped')), 'deferred');
    assert.equal(scope({}, values('false', 'success', 'true')), 'affected');
    assert.equal(scope({}, values('false', 'failure', 'true')), 'affected');
    assert.equal(scope({}, values('false', 'success', 'false')), 'full');
    assert.equal(scope({}, values('false', 'skipped')), 'unavailable');
    assert.equal(scope({}, values('false', 'failure')), 'unavailable');
});
test('client execution reuses the assets prepared by strict test compilation on every scope path', () => {
    const tests = reusable('ci-test.yml');
    const client = tests.slice(tests.indexOf('\n  client-tests:\n'));
    const compile = client.indexOf('run: pnpm run compile:tests');
    const execution = client.indexOf('name: TypeScript Test Without Typechecking');
    assert.ok(compile !== -1 && execution > compile, 'Strict compilation must prepare assets before execution');
    const calls = client.split('\n').filter((line) => line.includes('pnpm run test:ci:affected'));
    assert.equal(calls.length, 3, 'Full, affected and fetch-failure paths all need the prepared assets');
    for (const call of calls) assert.match(call, /--prebuilt\b/);
});

function serverPlan(plan, { full = false, exitCode = 0, architectureTests = true } = {}) {
    const tests = reusable('ci-test.yml');
    const script = job('server-test-shards', tests)
        .match(/      - id: plan\n[\s\S]*?        run: \|\n((?:          [^\n]*\n|\n)+)/)[1]
        .replace(/^ {10}/gm, '');
    const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'ci-server-plan-'));
    const output = path.join(directory, 'output');
    const summary = path.join(directory, 'summary');
    try {
        fs.writeFileSync(path.join(directory, 'git'), '#!/bin/sh\nexit 0\n', { mode: 0o755 });
        fs.writeFileSync(path.join(directory, 'python3'), '#!/bin/sh\nprintf "%s\\n" "$SERVER_PLAN"\nexit "$SERVER_PLAN_EXIT"\n', { mode: 0o755 });
        const result = spawnSync('bash', ['-c', script], {
            cwd: directory,
            encoding: 'utf8',
            env: {
                ...process.env,
                PATH: `${directory}${path.delimiter}${process.env.PATH}`,
                RUN_ALL_TESTS: String(full),
                RUN_ARCHITECTURE_TESTS: String(architectureTests),
                DEFAULT_BRANCH: 'develop',
                SERVER_PLAN: typeof plan === 'string' ? plan : JSON.stringify(plan),
                SERVER_PLAN_EXIT: String(exitCode),
                GITHUB_OUTPUT: output,
                GITHUB_STEP_SUMMARY: summary,
            },
        });
        const outputs = Object.fromEntries(
            fs
                .readFileSync(output, 'utf8')
                .trim()
                .split('\n')
                .map((line) => {
                    const separator = line.indexOf('=');
                    return [line.slice(0, separator), line.slice(separator + 1)];
                }),
        );
        return { ...result, outputs, summary: fs.readFileSync(summary, 'utf8') };
    } finally {
        fs.rmSync(directory, { recursive: true, force: true });
    }
}
test('the actual server planner carries an exact affected-class plan to one execution shard', () => {
    const classes = ['de.tum.cit.aet.artemis.quiz.QuizExerciseIntegrationTest', 'de.tum.cit.aet.artemis.core.architecture.ArchitectureTest'];
    const result = serverPlan({ mode: 'selected', reason: 'Quiz service consumers', modules: ['quiz'], tests: classes });
    assert.equal(result.status, 0, result.stderr);
    assert.equal(result.outputs.full_suite, 'false');
    assert.deepEqual(result.outputs.tests.split(',').sort(), [...classes].sort());
    assert.equal(JSON.parse(result.outputs.shards).length, 1);
    assert.match(result.summary, /Quiz service consumers/);
    const tests = reusable('ci-test.yml');
    assert.match(job('server-tests', tests), /-Dartemis\.test\.classes="\$SELECTED_TEST_CLASSES"/);
});
for (const [name, plan, options] of [
    ['explicit full validation', { mode: 'selected', modules: ['quiz'], tests: ['de.tum.cit.aet.artemis.quiz.QuizTest'] }, { full: true }],
    ['a selector error', { mode: 'selected', modules: ['quiz'], tests: ['de.tum.cit.aet.artemis.quiz.QuizTest'] }, { exitCode: 1 }],
    ['malformed JSON', '{broken', {}],
    ['an empty class selection', { mode: 'selected', modules: ['quiz'], tests: [] }, {}],
    ['an unsafe class filter', { mode: 'selected', modules: ['quiz'], tests: ['*'] }, {}],
    ['an output-injection class name', { mode: 'selected', modules: ['quiz'], tests: ['de.tum.cit.aet.artemis.quiz.QuizTest\nfull_suite=true'] }, {}],
]) {
    test(`${name} retains all four server shards`, () => {
        const result = serverPlan(plan, options);
        assert.equal(result.status, 0, result.stderr);
        assert.equal(result.outputs.full_suite, 'true');
        assert.equal(JSON.parse(result.outputs.shards).length, 4);
        assert.ok(!result.outputs.tests);
    });
}

test('the shards of a full server suite cover every bucket exactly once', () => {
    const base = path.join(__dirname, '../../src/test/java/de/tum/cit/aet/artemis/shared/base');
    const tags = new Set(fs.readdirSync(base).flatMap((file) => [...fs.readFileSync(path.join(base, file), 'utf8').matchAll(/^@Tag\("(Bucket\w+)"\)/gm)].map((match) => match[1])));
    const shards = JSON.parse(serverPlan('', { full: true }).outputs.shards).map((shard) => shard.bucket);
    const rest = shards.pop();
    const assigned = shards.flatMap((bucket) => bucket.split(' | '));
    assert.equal(new Set(assigned).size, assigned.length, 'No bucket runs in two shards');
    for (const bucket of assigned) assert.ok(tags.has(bucket), `${bucket} is the tag of a base class`);
    // The last shard runs what the others do not, so that a new bucket and tests without a bucket are never left out.
    assert.deepEqual(
        rest
            .match(/^!\((.*)\)$/)[1]
            .split(' | ')
            .sort(),
        assigned.sort(),
    );
});
test('the full server suite leaves out the architecture tests only if another job runs them', () => {
    const buckets = (architectureTests) => JSON.parse(serverPlan('', { full: true, architectureTests }).outputs.shards).map((shard) => shard.bucket);
    assert.ok(buckets(true).every((bucket) => !bucket.includes('ArchitectureTest')));
    assert.deepEqual(buckets(false), [...buckets(true).slice(0, -1), `${buckets(true).at(-1)} & !ArchitectureTest`]);
});

function runGate(results, deferred) {
    const script = job('all-required-ci-passed')
        .match(/        run: \|\n((?:          [^\n]*\n|\n)+)/)[1]
        .replace(/^ {10}/gm, '');
    const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'ci-policy-gate-'));
    const summary = path.join(directory, 'summary');
    try {
        const result = spawnSync('bash', ['-c', script], {
            encoding: 'utf8',
            env: { ...process.env, NEEDS: JSON.stringify(results), TESTS_DEFERRED: deferred, GITHUB_STEP_SUMMARY: summary },
        });
        return { status: result.status, stdout: result.stdout, summary: fs.existsSync(summary) ? fs.readFileSync(summary, 'utf8') : '' };
    } finally {
        fs.rmSync(directory, { recursive: true, force: true });
    }
}
test('the actual draft gate shell reports its limited scope explicitly', () => {
    const result = runGate({ 'detect-changes': { result: 'success' }, test: { result: 'skipped' }, quality: { result: 'success' } }, 'true');
    assert.equal(result.status, 0);
    assert.match(result.stdout, /Draft checks passed/);
    assert.match(result.summary, /required full-test status is not published/);
});
for (const failure of ['failure', 'cancelled']) {
    test(`a ${failure} producer cannot be hidden by cascading skipped tests`, () => {
        const result = runGate({ 'detect-changes': { result: failure }, test: { result: 'skipped' }, quality: { result: 'skipped' } }, 'false');
        assert.equal(result.status, 1);
        assert.match(result.summary, /detect-changes/);
    });
}
