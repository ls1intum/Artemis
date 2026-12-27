/**
 * Fails when a test class did not run completely. Tests that depend on an environment variable are skipped without it, and a
 * skipped test leaves the job green, so a job that exists for such tests has to check that they ran.
 *
 * Usage: node .github/scripts/verify-suites-ran.mjs <results directory> <test class>...
 */
import { readFileSync, readdirSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

/** Returns one message per test class whose report is missing, empty or contains skipped tests. */
export function findIncompleteSuites(resultsDirectory, testClasses) {
    const reports = readdirSync(resultsDirectory);
    return testClasses.flatMap((testClass) => {
        const matching = reports.filter((name) => name.startsWith('TEST-') && name.endsWith(`.${testClass}.xml`));
        if (matching.length !== 1) {
            return [`Expected one test report for ${testClass}, found ${matching.length}`];
        }
        const [suite] = readFileSync(path.join(resultsDirectory, matching[0]), 'utf8').match(/<testsuite\s[^>]*>/) ?? [''];
        const count = (attribute) => Number(suite.match(new RegExp(`\\s${attribute}="(\\d+)"`))?.[1] ?? NaN);
        return count('tests') > 0 && count('skipped') === 0 ? [] : [`${testClass} did not run every test (tests: ${count('tests')}, skipped: ${count('skipped')})`];
    });
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    const [resultsDirectory, ...testClasses] = process.argv.slice(2);
    if (!testClasses.length) {
        console.error('Usage: verify-suites-ran.mjs <results directory> <test class>...');
        process.exit(2);
    }
    const problems = findIncompleteSuites(resultsDirectory, testClasses);
    problems.forEach((problem) => console.error(`::error::${problem}`));
    process.exitCode = problems.length ? 1 : 0;
}
