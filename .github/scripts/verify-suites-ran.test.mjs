import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { afterEach, beforeEach, test } from 'node:test';
import { findIncompleteSuites } from './verify-suites-ran.mjs';

let directory;

beforeEach(() => {
    directory = mkdtempSync(path.join(tmpdir(), 'verify-suites-ran-'));
});

afterEach(() => rmSync(directory, { recursive: true }));

function report(testClass, attributes) {
    writeFileSync(
        path.join(directory, `TEST-de.tum.cit.aet.artemis.${testClass}.xml`),
        `<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="${testClass}" ${attributes} failures="0" errors="0">\n  <testcase name="a"/>\n</testsuite>\n`,
    );
}

test('accepts suites that ran completely', () => {
    report('IsolationTest', 'tests="7" skipped="0"');
    report('BuildTest', 'tests="23" skipped="0"');
    assert.deepEqual(findIncompleteSuites(directory, ['IsolationTest', 'BuildTest']), []);
});

test('reports skipped, empty and missing suites', () => {
    report('IsolationTest', 'tests="7" skipped="1"');
    report('BuildTest', 'tests="0" skipped="0"');
    // The name of another class ends with the requested one, but it is not that class.
    report('OtherMissingTest', 'tests="3" skipped="0"');
    assert.deepEqual(findIncompleteSuites(directory, ['IsolationTest', 'BuildTest', 'MissingTest']), [
        'IsolationTest did not run every test (tests: 7, skipped: 1)',
        'BuildTest did not run every test (tests: 0, skipped: 0)',
        'Expected one test report for MissingTest, found 0',
    ]);
});

test('reports a suite whose report has no counts', () => {
    writeFileSync(path.join(directory, 'TEST-de.tum.cit.aet.artemis.BrokenTest.xml'), '');
    assert.equal(findIncompleteSuites(directory, ['BrokenTest']).length, 1);
});
