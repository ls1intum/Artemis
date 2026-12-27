import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { afterEach, beforeEach, test } from 'node:test';
import { outdatedTrailers, report } from './check-trailers.mjs';

const VIDEO = 'documentation/docs/student/assets/trailer-student.mp4';
const IMAGE = 'documentation/docs/student/assets/editor.png';
const RECORD = 'supporting_scripts/trailer/rendered/programming-student.json';

let root;

const write = (path, text) => {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), text);
};

beforeEach(() => {
    root = mkdtempSync(join(tmpdir(), 'check-trailers-'));
    write(VIDEO, 'video');
    write(IMAGE, 'old screenshot');
    write(RECORD, JSON.stringify({ video: VIDEO, screenshots: { [IMAGE]: createHash('sha256').update('old screenshot').digest('hex') } }));
});

afterEach(() => rmSync(root, { recursive: true, force: true }));

test('a trailer with unchanged screenshots is current', () => {
    assert.deepEqual(outdatedTrailers(root), []);
    assert.match(report([]), /^0 trailer\(s\)/);
});

test('a changed screenshot makes the trailer outdated', () => {
    write(IMAGE, 'new screenshot');
    const outdated = outdatedTrailers(root);
    assert.deepEqual(outdated, [{ video: VIDEO, reasons: [`\`${IMAGE}\` changed`] }]);
    assert.match(report(outdated), /^1 trailer\(s\)[^]*trailer-student\.mp4[^]*editor\.png` changed/);
});

test('a removed screenshot makes the trailer outdated', () => {
    rmSync(join(root, IMAGE));
    assert.deepEqual(outdatedTrailers(root)[0].reasons, [`\`${IMAGE}\` was removed`]);
});

test('a trailer without a record is listed', () => {
    rmSync(join(root, RECORD));
    assert.deepEqual(outdatedTrailers(root)[0].reasons, ['no record of its screenshots']);
});
