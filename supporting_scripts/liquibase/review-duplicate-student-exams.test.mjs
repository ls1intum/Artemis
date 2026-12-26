import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const script = fileURLToPath(new URL('./review-duplicate-student-exams.mjs', import.meta.url));

function generate(...args) {
    return spawnSync(process.execPath, [script, ...args], { encoding: 'utf8' });
}

test('the default report issues a single read-only query', () => {
    const { status, stdout } = generate();
    assert.equal(status, 0);
    assert.match(stdout.trim(), /^WITH duplicates AS .+;$/s);
    assert.doesNotMatch(stdout, /\b(INSERT|UPDATE|DELETE|CREATE|DROP|TRUNCATE|ALTER)\b|;.+\S/is);
});

test('rejects incomplete or ambiguous approvals without emitting SQL', () => {
    for (const args of [
        ['--apply'],
        ['--keep', '1', '--remove', '2'],
        ['--apply', '--keep', '1'],
        ['--apply', '--keep', '1', '--remove', '2', '--remove', '3'],
        ...['1', '01', '0', '-1', '1.1', '1e2', '9223372036854775808', '2; DROP TABLE exam'].map((id) => ['--apply', '--keep', '1', '--remove', id]),
    ]) {
        const { status, stdout } = generate(...args);
        assert.notEqual(status, 0, args.join(' '));
        assert.equal(stdout, '');
    }
});

test('approval preserves exact BIGINTs and rechecks eligibility inside the transaction', () => {
    const { status, stdout } = generate('--apply', '--keep', '9223372036854775806', '--remove', '9223372036854775807');
    assert.equal(status, 0);
    assert.match(stdout, /START TRANSACTION;.*FOR UPDATE;.*keep_id = 9223372036854775806 AND remove_id = 9223372036854775807 AND decision = 'Eligible'.*COMMIT;/s);
});
