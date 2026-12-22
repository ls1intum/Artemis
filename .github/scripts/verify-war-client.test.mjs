import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { strToU8, zipSync } from 'fflate';

const VERIFY = fileURLToPath(new URL('./verify-war-client.mjs', import.meta.url));
const STATIC = 'WEB-INF/classes/static/';
const OPTIMIZED = `const optimized='${'a'.repeat(4000)}';\n`;
const UNOPTIMIZED = 'let unoptimized = 1;\n'.repeat(10);

// Build the fixture from the real startup scripts and the extra stylesheet loader emitted by Angular.
const SOURCE_INDEX = readFileSync(new URL('../../src/main/webapp/index.html', import.meta.url), 'utf8');
const STYLE_LOADER =
    "<script>document.querySelectorAll('link[data-beasties-media]').forEach(function(l){l.media=l.getAttribute('data-beasties-media');l.removeAttribute('data-beasties-media')})</script>";

const directory = mkdtempSync(join(tmpdir(), 'verify-war-client-'));
after(() => rmSync(directory, { recursive: true, force: true }));

let counter = 0;

/** Writes a WAR with the given entries (names relative to the static directory, `null` for no index.html) and runs the check on it. */
function verify(index, bundles, shell = SOURCE_INDEX + STYLE_LOADER) {
    const entries = Object.fromEntries(Object.entries(bundles).map(([name, content]) => [STATIC + name, strToU8(content)]));
    if (index !== null) {
        entries[`${STATIC}index.html`] = strToU8(shell + index);
    }
    const war = join(directory, `Artemis-test-${counter++}.war`);
    writeFileSync(war, zipSync(entries));
    return run(war);
}

function run(...args) {
    return spawnSync(process.execPath, [VERIFY, ...args], { encoding: 'utf8' });
}

test('rejects an unminified entry point even with an unused minified bundle', () => {
    const result = verify('<script src="main-served.js" type="module"></script>', { 'main-served.js': UNOPTIMIZED, 'main-unused.js': OPTIMIZED });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /main-served\.js is not minified/);
});

test('accepts the referenced minified bundle with an unused unminified bundle', () => {
    const result = verify("<script type='module' src='./main-served.js'></script>", { 'main-served.js': OPTIMIZED, 'main-unused.js': UNOPTIMIZED });

    assert.equal(result.status, 0, result.stdout + result.stderr);
});

test('accepts a query string and an absolute path on the script reference', () => {
    const result = verify('<script src="/main-served.js?v=1" type="module"></script>', { 'main-served.js': OPTIMIZED });

    assert.equal(result.status, 0, result.stdout + result.stderr);
});

test('rejects additional inline scripts, including modules, in a minified WAR', () => {
    for (const script of ['<script>unexpected()</script>', '<script type="module">unexpected()</script>', STYLE_LOADER]) {
        const result = verify('<script src="main-served.js"></script>' + script, { 'main-served.js': OPTIMIZED });

        assert.equal(result.status, 1);
        assert.match(result.stdout, /Unexpected inline script/);
    }
});

test('rejects a changed script even if the script count stays the same', () => {
    const changed = SOURCE_INDEX.replace('setTimeout(showHelp, 8000)', 'setTimeout(showHelp, 9000)');
    const result = verify('<script src="main-served.js"></script>', { 'main-served.js': OPTIMIZED }, changed + STYLE_LOADER);

    assert.equal(result.status, 1);
    assert.match(result.stdout, /Unexpected inline script/);
});

test('rejects a missing stylesheet loader', () => {
    const result = verify('<script src="main-served.js"></script>', { 'main-served.js': OPTIMIZED }, SOURCE_INDEX);

    assert.equal(result.status, 1);
    assert.match(result.stdout, /Missing inline script.*stylesheet/);
});

test('rejects a stylesheet loader that cannot run even when its digest is unchanged', () => {
    for (const tag of ['<script type="text/plain">', '<script type="application/json">', '<script nomodule>']) {
        const loader = STYLE_LOADER.replace('<script>', tag);
        const result = verify('<script src="main-served.js" type="module"></script>', { 'main-served.js': OPTIMIZED }, SOURCE_INDEX + loader);

        assert.equal(result.status, 1, tag);
        assert.match(result.stdout, /Missing inline script.*stylesheet/);
    }
});

test('accepts a JavaScript MIME type with mixed case and surrounding whitespace', () => {
    const loader = STYLE_LOADER.replace('<script>', '<script type=" Text/JavaScript ">');
    const result = verify('<script src="main-served.js" type="module"></script>', { 'main-served.js': OPTIMIZED }, SOURCE_INDEX + loader);

    assert.equal(result.status, 0, result.stdout + result.stderr);
});

test('rejects an index whose only main script is a data block', () => {
    const result = verify('<script src="main-served.js" type="text/plain"></script>', { 'main-served.js': OPTIMIZED });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /found 0/);
});

test('rejects a missing referenced bundle', () => {
    const result = verify('<script src="/main-missing.js" type="module"></script>', { 'main-unused.js': OPTIMIZED });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /referenced by index\.html/);
});

test('rejects an index without a main script, and ignores a script in a comment', () => {
    const result = verify('<!-- <script src="main-unused.js"></script> -->', { 'main-unused.js': OPTIMIZED });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /found 0/);
});

test('ignores a script inside a template, which does not run, and rejects an index with no other main script', () => {
    const result = verify('<template><script src="main-served.js"></script></template>', { 'main-served.js': OPTIMIZED });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /found 0/);
});

test('selects the active main script next to a script inside a template', () => {
    const result = verify('<template><script src="main-inert.js"></script></template><script src="main-served.js"></script>', {
        'main-served.js': OPTIMIZED,
        'main-inert.js': UNOPTIMIZED,
    });

    assert.equal(result.status, 0, result.stdout + result.stderr);
});

test('rejects multiple main scripts', () => {
    const result = verify('<script src="main-first.js"></script><script src="main-second.js"></script>', {
        'main-first.js': OPTIMIZED,
        'main-second.js': OPTIMIZED,
    });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /found 2/);
});

test('rejects a WAR without index.html', () => {
    const result = verify(null, { 'main-served.js': OPTIMIZED });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /exactly one WEB-INF\/classes\/static\/index\.html/);
});

test('counts the lines of a bundle with Windows line endings', () => {
    // 10 lines of 21 bytes plus the carriage return are far below the threshold, and the heuristic must not see a single long line
    const result = verify('<script src="main-served.js"></script>', { 'main-served.js': UNOPTIMIZED.replaceAll('\n', '\r\n') });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /in 10 lines/);
});

test('rejects an empty bundle', () => {
    const result = verify('<script src="main-served.js"></script>', { 'main-served.js': '' });

    assert.equal(result.status, 1);
    assert.match(result.stdout, /in 0 lines/);
});

test('reports a file that is not an archive as an error annotation', () => {
    const file = join(directory, 'not-a-war.war');
    writeFileSync(file, 'this is not a zip archive');

    const result = run(file);

    assert.equal(result.status, 1);
    assert.match(result.stdout, /^::error::.*not-a-war\.war: /);
});

test('reports a missing file as an error annotation', () => {
    const result = run(join(directory, 'missing.war'));

    assert.equal(result.status, 1);
    assert.match(result.stdout, /^::error::.*missing\.war: /);
});

test('asks for the path of the WAR', () => {
    const result = run();

    assert.equal(result.status, 2);
    assert.match(result.stderr, /usage:/);
});
