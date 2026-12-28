#!/usr/bin/env node
/**
 * Lists the documentation trailers that no longer show the current documentation screenshots.
 *
 * render_trailer.py writes a file into rendered/ for every video that it replaces: the path of the video and the SHA-256 checksum of
 * each screenshot in it. This script compares the checksums with the screenshots of today. `docs-maintenance.yml` runs it every three
 * months and turns the list into an issue. The list is advice: it never fails the run.
 *
 * Usage:
 *     node supporting_scripts/trailer/check-trailers.mjs
 *     node --test supporting_scripts/trailer/check-trailers.test.mjs
 */

import { createHash } from 'node:crypto';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { basename, join, resolve } from 'node:path';

const REPO_ROOT = resolve(import.meta.dirname, '../..');
const RECORDS = 'supporting_scripts/trailer/rendered';

const checksum = (path) => createHash('sha256').update(readFileSync(path)).digest('hex');

/** The trailers that are outdated, each with the reasons. */
export function outdatedTrailers(root = REPO_ROOT) {
    const records = existsSync(join(root, RECORDS))
        ? readdirSync(join(root, RECORDS))
              .filter((name) => name.endsWith('.json'))
              .map((name) => JSON.parse(readFileSync(join(root, RECORDS, name), 'utf8')))
        : [];
    const videos = readdirSync(join(root, 'documentation/docs'), { recursive: true })
        .map((path) => `documentation/docs/${path.replaceAll('\\', '/')}`)
        .filter((path) => /^trailer-.*\.mp4$/.test(basename(path)))
        .sort();
    return videos
        .map((video) => {
            const record = records.find((candidate) => candidate.video === video);
            if (!record) {
                return { video, reasons: ['no record of its screenshots'] };
            }
            const reasons = Object.entries(record.screenshots).flatMap(([path, recorded]) => {
                if (!existsSync(join(root, path))) {
                    return [`\`${path}\` was removed`];
                }
                return checksum(join(root, path)) === recorded ? [] : [`\`${path}\` changed`];
            });
            return { video, reasons };
        })
        .filter(({ reasons }) => reasons.length);
}

/** The list as Markdown. The first line starts with the number of trailers, which the workflow reads. */
export function report(outdated) {
    const lines = [`${outdated.length} trailer(s) do not show the current documentation screenshots.`];
    for (const { video, reasons } of outdated) {
        lines.push('', `**\`${video}\`**`, '', ...reasons.map((reason) => `- ${reason}`));
    }
    return lines.join('\n');
}

if (import.meta.main) {
    console.log(report(outdatedTrailers()));
}
