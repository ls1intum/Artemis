#!/usr/bin/env node
/**
 * Keeps track of how recently each documentation page was confirmed to be correct.
 *
 * check_docs_references.py proves that a page does not point at something that no longer exists. It cannot
 * prove that the text is still true. Only a person can, so this script makes that review visible:
 *
 *   * Every page below documentation/docs/ carries `last_reviewed: YYYY-MM-DD` in its front matter, the day on
 *     which someone compared the page with the code and found it correct. `--validate` fails when the date is
 *     missing, malformed or in the future. Whoever changes a page and checks it against the code updates the date.
 *   * `--stale DAYS` lists the pages that have not been reviewed for DAYS days, oldest first, as a Markdown table.
 *     A scheduled workflow turns that list into an issue, so the review is a recurring task and not a one-off audit.
 *     The table names the owner of each page from .github/CODEOWNERS, so that the review has an addressee.
 *   * `--impact` lists the pages that mention a file or a class that the change touched, which is how a
 *     pull request finds out which pages it may have made wrong. A page is listed when an inline code span names a
 *     changed repository path or the class of a changed Java file. It also lists the screenshots of
 *     documentation/screenshots/manifest.json that have a changed `source` but no changed image; test files do not count.
 *     Both lists are advice: what they name never fails the run.
 *   * `--unreviewed` lists the pages that the change touched without updating `last_reviewed`, because whoever
 *     edits a page has compared it with the code. It is advice as well.
 *   * A page may carry `globs: [src/main/webapp/app/lecture/manage/**, 'src/main/java/.../lecture/dto/**']` in its
 *     front matter, a one-line list of the repository paths whose behavior it describes. `*` and `?` stay within one
 *     path segment, `**` as a whole segment spans any number of them, the wildcards also match names that start with
 *     a dot, and nothing else is special. `--validate` fails when the list is malformed or empty, or when a pattern is
 *     absolute, contains `..`, `!` or `{`, or matches no tracked file.
 *   * `--select` picks the pages that describe what the change affects, the same way every time: a page is selected
 *     when one of its globs matches a changed path, when a screenshot of documentation/screenshots/manifest.json shows
 *     it and has a changed `source`, when it mentions a changed file as `--impact` does, or when the change edits it.
 *     It also lists every changed path below src/main/ that no page claims, and warns when more than `--max-pages`
 *     pages are selected. `--json` prints the same as JSON for a script. It is advice: the selection never fails the run,
 *     not even above the cap.
 *
 * The change is the difference between `--base` and HEAD, or the file names in the file of `--files-from`, which is
 * how a workflow with a shallow checkout passes the list of the files of a pull request. A renamed file contributes its
 * old and its new path; in a `--files-from` file, a line `old<TAB>new` names a rename. With `-z`, the file of
 * `--files-from` holds the output of `git diff --name-status -z -M`, which never quotes a path. An input that cannot be
 * read, such as a base that does not exist or a missing file, stops `--impact`, `--unreviewed` and `--select` with a
 * non-zero exit code and without a report.
 *
 * The script finds the pages from its own location, so a copy in another tree reads the pages of that tree.
 *
 * Usage:
 *     node supporting_scripts/check-docs-freshness.mjs --validate
 *     node supporting_scripts/check-docs-freshness.mjs --stale 365
 *     node supporting_scripts/check-docs-freshness.mjs --impact --base origin/develop
 *     node supporting_scripts/check-docs-freshness.mjs --select --base origin/develop --json
 *     node --test supporting_scripts/check-docs-freshness.test.mjs
 */

import { spawnSync } from 'node:child_process';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { parseArgs } from 'node:util';

const REPO_ROOT = resolve(import.meta.dirname, '..');
const DOCS_ROOT = 'documentation/docs';
const MANIFEST = 'documentation/screenshots/manifest.json';

// Pages that a program writes, and that a test or a build step compares with its output. They are as current as the code
// they are generated from, and a front matter field that the program does not write would fail that comparison.
const GENERATED_PAGES = new Set(['documentation/docs/developer/feature-usage-catalogue.mdx']);

const FRONT_MATTER = /^---\n([\s\S]*?)\n---\n/;
const LAST_REVIEWED = /^last_reviewed:\s*['"]?([^'"\n]*?)['"]?\s*$/m;
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const INLINE_CODE = /`([^`\n]+)`/g;
const FENCE = /^\s*(```|~~~)/;
const GLOBS = /^globs:(.*)$/m;
const FLOW_LIST = /^\s*\[(.*)\]\s*$/;
const DAY = 24 * 60 * 60 * 1000;

const code = (text) => '`' + text + '`';
const readText = (path) => readFileSync(path, 'utf8').replace(/\r\n?/g, '\n');
const isPage = (path) => /[^/.][^/]*\.mdx?$/.test(path);

const compare = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
/** Sorts paths segment by segment, so that `a/b` comes before `a-b/c`. */
export const byPath = (a, b) => compare(a.replaceAll('/', '\0'), b.replaceAll('/', '\0'));

/** Maps the path of every page that people write to its text. */
function readPages(root = REPO_ROOT) {
    const found = [];
    const walk = (directory) => {
        for (const entry of readdirSync(join(root, directory), { withFileTypes: true })) {
            const path = `${directory}/${entry.name}`;
            if (entry.isDirectory()) {
                walk(path);
            } else if (isPage(path) && !GENERATED_PAGES.has(path)) {
                found.push(path);
            }
        }
    };
    walk(DOCS_ROOT);
    return Object.fromEntries(found.sort(byPath).map((path) => [path, readText(join(root, path))]));
}

/** The review date of a page as YYYY-MM-DD and, when there is none, the reason. */
export function reviewedOn(text) {
    const front = FRONT_MATTER.exec(text);
    if (!front) {
        return { date: null, reason: 'has no front matter' };
    }
    const match = LAST_REVIEWED.exec(front[1]);
    if (!match) {
        return { date: null, reason: 'has no last_reviewed in its front matter' };
    }
    const date = match[1];
    // Date.parse accepts 2026-02-30 as 2026-03-02, so the date has to survive the round trip.
    if (!DATE.test(date) || Number.isNaN(Date.parse(date)) || new Date(date).toISOString().slice(0, 10) !== date) {
        return { date: null, reason: `has last_reviewed '${date}', which is not a date of the form YYYY-MM-DD` };
    }
    return { date, reason: null };
}

function localToday() {
    const now = new Date();
    return [now.getFullYear(), now.getMonth() + 1, now.getDate()].map((part, i) => String(part).padStart(i ? 2 : 4, '0')).join('-');
}

function validate(today, root) {
    const problems = [];
    let files;
    const tracked = () => (files ??= git(['ls-files', '-z'], root).split('\0').filter(Boolean));
    for (const [page, text] of Object.entries(readPages(root))) {
        const { date, reason } = reviewedOn(text);
        if (reason) {
            problems.push(`${page}: ${reason}`);
        } else if (date > today) {
            problems.push(`${page}: last_reviewed ${date} is in the future`);
        }
        problems.push(...globProblems(text, tracked).map((problem) => `${page}: ${problem}`));
    }
    return problems;
}

/** The pages that were not reviewed for `days` days, oldest first, each with its review date or null. */
function stale(days, today, root) {
    return Object.entries(readPages(root))
        .map(([page, text]) => ({ page, date: reviewedOn(text).date }))
        .filter(({ date }) => date === null || (Date.parse(today) - Date.parse(date)) / DAY >= days)
        .sort((a, b) => compare(a.date ?? '', b.date ?? '') || byPath(a.page, b.page));
}

/** The owners of a file by .github/CODEOWNERS, where the last match wins. Only the forms `*`, `/path` and `*.ext` are understood. */
export function ownersOf(path, codeowners) {
    let owners = [];
    for (const line of codeowners.split('\n')) {
        const [pattern, ...names] = line.split('#')[0].trim().split(/\s+/);
        if (!names.length) {
            continue;
        }
        const anchored = pattern.startsWith('/') && (path === pattern.slice(1) || path.startsWith(pattern.slice(1).replace(/\/+$/, '') + '/'));
        if (pattern === '*' || anchored || (pattern.startsWith('*.') && path.endsWith(pattern.slice(1)))) {
            owners = names;
        }
    }
    return owners;
}

function git(args, root) {
    const result = spawnSync('git', args, { cwd: root, encoding: 'utf8', maxBuffer: 1024 ** 3 });
    if (result.status !== 0) {
        throw new Error(`git ${args.join(' ')} failed: ${result.error?.message ?? result.stderr.trim()}`);
    }
    return result.stdout;
}

/** The changed paths: those of `filesFrom` when it is given, read as `git diff --name-status -z` output with `z`, else the difference between `base` and HEAD. */
export function changedFiles({ base, filesFrom, z = false }, root = REPO_ROOT) {
    if (filesFrom) {
        return z ? pathsOfNameStatusZ(readFileSync(filesFrom, 'utf8')) : pathsOfLines(readFileSync(filesFrom, 'utf8').split(/\r?\n/));
    }
    return pathsOfNameStatusZ(git(['diff', '--name-status', '-z', '-M', `${base}...HEAD`], root));
}

/** The paths of a --files-from file: one per line, or `old<TAB>new` for a rename. Spaces around a path belong to it. */
export function pathsOfLines(lines) {
    return lines.filter((line) => line.trim()).flatMap((line) => line.split('\t').filter(Boolean));
}

/** The paths of `git diff --name-status -z`, whose fields are NUL-terminated and never quoted: a status, then one path, or two for a rename or copy. */
export function pathsOfNameStatusZ(output) {
    const fields = output.split('\0').filter(Boolean);
    const paths = [];
    for (let i = 0; i < fields.length;) {
        const count = 'RC'.includes(fields[i][0]) ? 2 : 1;
        paths.push(...fields.slice(i + 1, i + 1 + count));
        i += 1 + count;
    }
    return paths;
}

/** Everything an inline code span of the page names: paths and bare identifiers. */
export function referencesOf(text) {
    const spans = new Set();
    let fenced = false;
    for (const line of text.split('\n')) {
        if (FENCE.test(line)) {
            fenced = !fenced;
        } else if (!fenced) {
            for (const [, span] of line.matchAll(INLINE_CODE)) {
                spans.add(span.trim().replace(/[.,:;]+$/, ''));
                spans.add(span.trim().split(/[#.(]/)[0]); // `Class.method()` names the class
            }
        }
    }
    return spans;
}

/** Maps every name by which a page can mention a changed file to the changed files of that name: its path and, for Java, its class. */
function namesOf(changed) {
    const names = new Map();
    const add = (name, path) => names.set(name, [...new Set([...(names.get(name) ?? []), path])]);
    for (const path of changed) {
        add(path, path);
        if (path.endsWith('.java')) {
            add(path.split('/').at(-1).slice(0, -'.java'.length), path);
        }
    }
    return names;
}

/** Maps every page that the change does not edit to the changed files that it mentions. */
export function impact(changed, pageTexts = readPages()) {
    const names = [...namesOf(changed)];
    const result = {};
    for (const [page, text] of Object.entries(pageTexts)) {
        if (changed.includes(page)) {
            continue; // the change already touches the page
        }
        const spans = referencesOf(text);
        const hits = new Set(names.filter(([name]) => spans.has(name)).flatMap(([, paths]) => paths));
        if (hits.size) {
            result[page] = [...hits].sort();
        }
    }
    return result;
}

/** Whether a `source` of the screenshot manifest, which is a file or a directory, covers a path. */
const covers = (source, path) => path === source || path.startsWith(source.replace(/\/+$/, '') + '/');

/** The entries of the screenshot manifest that have a changed source and an unchanged image. */
export function affectedScreenshots(changed, screenshots) {
    const paths = changed.filter((path) => !path.endsWith('.spec.ts'));
    return screenshots.filter(({ image, source = [] }) => !paths.includes(`${DOCS_ROOT}/${image}`) && source.some((entry) => paths.some((path) => covers(entry, path))));
}

/** Splits a flow list on the commas that are not inside a quoted item. */
export function splitOutsideQuotes(text) {
    const items = [''];
    let quote = '';
    for (const char of text) {
        if (quote) {
            quote = char === quote ? '' : quote;
        } else if (char === "'" || char === '"') {
            quote = char;
        } else if (char === ',') {
            items.push('');
            continue;
        }
        items[items.length - 1] += char;
    }
    return items;
}

/** The glob patterns of a page's front matter and, when the `globs` key is malformed, the reason. */
export function globsOf(text) {
    const front = FRONT_MATTER.exec(text);
    const match = front && GLOBS.exec(front[1]);
    if (!match) {
        return { patterns: [], reason: null };
    }
    const flow = FLOW_LIST.exec(match[1]);
    if (!flow) {
        return { patterns: [], reason: "has a globs key that is not a one-line list of the form [pattern, 'pattern']" };
    }
    const patterns = splitOutsideQuotes(flow[1])
        .map((item) => item.trim())
        .map((item) => (item.length >= 2 && item[0] === item.at(-1) && `'"`.includes(item[0]) ? item.slice(1, -1).trim() : item));
    if (!patterns.some(Boolean)) {
        return { patterns: [], reason: 'has an empty globs list' };
    }
    if (!patterns.every(Boolean)) {
        return { patterns: [], reason: 'has an empty item in its globs list' };
    }
    return { patterns, reason: null };
}

// In a segment that is not `*` or `**`, a run of `*` matches any characters but `/`, `?` one of them, and the rest itself.
const translateSegment = (segment) =>
    segment.replace(/\*+|\?|[^*?]+/gu, (token) => (token[0] === '*' ? '[^/]*' : token === '?' ? '[^/]' : token.replace(/[\\^$.*+?()[\]{}|/]/g, '\\$&')));

const globs = new Map();

/**
 * The regular expression of a glob, which matches a whole repository path. `*` and `?` stay within one segment, `**` as
 * a whole segment spans zero or more segments, the wildcards match names that start with a dot, and every other character,
 * `[`, `]`, `{` and `!` included, is literal. These are the rules of Python's glob.translate(recursive=True,
 * include_hidden=True) with brackets escaped, which the script used before.
 */
export function globRegex(pattern) {
    if (!globs.has(pattern)) {
        const segments = pattern.split('/');
        const last = segments.length - 1;
        const source = segments.map((segment, i) => {
            if (segment === '*') {
                return i < last ? '[^/]+/' : '[^/]+';
            }
            if (segment === '**') {
                // the separator after `**` is part of the group, so that it also matches no segment at all
                return i === last ? '.*' : segments[i + 1] === '**' ? '' : '(?:.+/)?';
            }
            return translateSegment(segment) + (i < last ? '/' : '');
        });
        globs.set(pattern, new RegExp(`^(?:${source.join('')})$`, 'su'));
    }
    return globs.get(pattern);
}

/** Everything wrong with the globs of a page. `tracked` lists the files of the repository, and is only called when needed. */
export function globProblems(text, tracked) {
    const { patterns, reason } = globsOf(text);
    if (reason) {
        return [reason];
    }
    const problems = [];
    for (const pattern of patterns) {
        if (pattern.startsWith('/') || ['..', '!', '{'].some((part) => pattern.includes(part))) {
            problems.push(`has the glob '${pattern}', which is absolute or contains '..', '!' or '{'`);
        } else if (!tracked().some((path) => globRegex(pattern).test(path))) {
            problems.push(`has the glob '${pattern}', which matches no tracked file`);
        }
    }
    return problems;
}

// Each source yields the changed paths that a page claims, each with what made the claim: the glob, the manifest source path,
// the inline code span, or the page itself. The order is the order of the output.
const MATCHERS = {
    globs: (page, changed) => page.globs.flatMap((pattern) => changed.filter((path) => globRegex(pattern).test(path)).map((path) => [path, pattern])),
    manifest: (page, changed) => page.sources.flatMap((source) => changed.filter((path) => covers(source, path)).map((path) => [path, source])),
    mentions: (page, changed) => {
        const spans = referencesOf(page.text);
        return [...namesOf(changed)].filter(([name]) => spans.has(name)).flatMap(([name, paths]) => paths.map((path) => [path, name]));
    },
    edited: (page, changed) => (changed.includes(page.path) ? [[page.path, page.path]] : []),
};
const ORDER = Object.keys(MATCHERS);
const readManifest = () => JSON.parse(readText(join(REPO_ROOT, MANIFEST)));

/**
 * Selects the pages that describe what the change affects, each with its reasons, and the changed paths below src/main/ that
 * no page claims. `pageTexts` maps page paths to their text; it and the screenshot manifest are read when omitted.
 */
export function select(changed, maxPages, pageTexts = readPages(), manifest = readManifest()) {
    const sources = new Map();
    for (const entry of manifest.screenshots ?? []) {
        for (const page of entry.pages ?? []) {
            const key = `documentation/docs/${page}`;
            sources.set(key, [...(sources.get(key) ?? []), ...(entry.source ?? [])]);
        }
    }
    const paths = [...new Set(changed)].sort();
    const selected = {};
    for (const path of Object.keys(pageTexts).sort()) {
        if (GENERATED_PAGES.has(path)) {
            continue;
        }
        const page = { path, text: pageTexts[path], globs: globsOf(pageTexts[path]).patterns, sources: sources.get(path) ?? [] };
        const reasons = new Map();
        for (const [source, matcher] of Object.entries(MATCHERS)) {
            for (const [hit, via] of matcher(page, paths)) {
                reasons.set(JSON.stringify([source, hit, via]), { path: hit, source, via });
            }
        }
        if (reasons.size) {
            selected[path] = [...reasons.values()].sort((a, b) => ORDER.indexOf(a.source) - ORDER.indexOf(b.source) || compare(a.path, b.path) || compare(a.via, b.via));
        }
    }
    const claimed = new Set(Object.values(selected).flatMap((reasons) => reasons.map((reason) => reason.path)));
    const unmatched = paths.filter((path) => path.startsWith('src/main/') && !claimed.has(path));
    return { changed: paths, pages: selected, unmatched, overCap: Object.keys(selected).length > maxPages };
}

export function selectionMarkdown(selection, maxPages) {
    const lines = [`${Object.keys(selection.pages).length} page(s) selected, ${selection.unmatched.length} changed path(s) below src/main/ claimed by no page.`];
    if (selection.overCap) {
        lines.push(`The selection exceeds the cap of ${maxPages} pages. Every candidate is listed; review the scope before verification.`);
    }
    lines.push('');
    for (const [page, reasons] of Object.entries(selection.pages)) {
        lines.push(`* ${code(page)}`);
        for (const source of ORDER) {
            const hits = reasons.filter((reason) => reason.source === source);
            if (hits.length) {
                const listed = hits.slice(0, 5).map((reason) => `${code(reason.path)} (${code(reason.via)})`);
                lines.push(`  * ${source}: ${listed.join(', ')}${hits.length > 5 ? ` and ${hits.length - 5} more` : ''}`);
            }
        }
    }
    if (selection.unmatched.length) {
        lines.push('\nUnclaimed paths:\n');
        const directories = Map.groupBy(selection.unmatched, (path) => path.slice(0, path.lastIndexOf('/')));
        for (const [directory, files] of directories) {
            lines.push(`* ${code(directory + '/')} (${files.length}): ${files.map((file) => code(file.slice(directory.length + 1))).join(', ')}`);
        }
    }
    return lines.join('\n');
}

export function selectionJson(selection, maxPages) {
    const { changed, pages, unmatched, overCap } = selection;
    return JSON.stringify({ changed, max_pages: maxPages, over_cap: overCap, pages, unmatched }, null, 2);
}

/** The pages that the change touched without updating last_reviewed. */
function unreviewed(base, changed, root) {
    git(['rev-parse', '--verify', '--quiet', `${base}^{commit}`], root); // below, git show fails the same way for a new page
    return changed.filter((path) => {
        if (!(path.startsWith('documentation/docs/') && isPage(path) && existsSync(join(root, path)))) {
            return false;
        }
        const before = spawnSync('git', ['show', `${base}:${path}`], { cwd: root, encoding: 'utf8', maxBuffer: 1024 ** 3 });
        if (before.status !== 0) {
            return false; // a new page has to carry a date anyway, and --validate checks it
        }
        const old = reviewedOn(before.stdout.replace(/\r\n?/g, '\n')).date;
        const date = reviewedOn(readText(join(root, path))).date;
        return date !== null && old !== null && date <= old;
    });
}

const USAGE = `usage: check-docs-freshness.mjs (--validate | --stale DAYS | --impact | --unreviewed | --select [--max-pages N] [--json])
                               [--base REV] [--files-from FILE [-z]]

The comment at the top of supporting_scripts/check-docs-freshness.mjs describes every mode.`;

const OPTIONS = {
    help: { type: 'boolean', short: 'h' },
    validate: { type: 'boolean' },
    stale: { type: 'string' },
    impact: { type: 'boolean' },
    unreviewed: { type: 'boolean' },
    select: { type: 'boolean' },
    'max-pages': { type: 'string', default: '8' },
    json: { type: 'boolean' },
    base: { type: 'string', default: 'origin/develop' },
    'files-from': { type: 'string' },
    z: { type: 'boolean', short: 'z' },
};

/** Runs the command line, prints its report and returns the exit code. */
function main(argv) {
    let args;
    try {
        args = parseArgs({ args: argv, options: OPTIONS }).values;
        for (const name of ['stale', 'max-pages']) {
            if (args[name] !== undefined && !/^-?\d+$/.test(args[name])) {
                throw new Error(`--${name} needs a whole number, not '${args[name]}'`);
            }
        }
    } catch (error) {
        process.stderr.write(`${USAGE}\n\nerror: ${error.message}\n`);
        return 2;
    }
    const maxPages = Number(args['max-pages']);
    const change = () => changedFiles({ base: args.base, filesFrom: args['files-from'], z: args.z });
    const out = [];
    let status = 0;
    if (args.help) {
        out.push(USAGE);
    } else if (args.validate) {
        const problems = validate(localToday(), REPO_ROOT);
        out.push(...problems);
        out.push(problems.length ? `\n${problems.length} problem(s) in the front matter of the documentation pages.` : 'Documentation freshness check passed.');
        status = problems.length ? 1 : 0;
    } else if (args.stale !== undefined) {
        const days = Number(args.stale);
        const found = stale(days, localToday(), REPO_ROOT);
        out.push(`${found.length} page(s) were not reviewed for ${days} days or more.\n`);
        if (found.length) {
            // the owners are code spans, so that listing them in an issue does not notify anybody every week
            const file = join(REPO_ROOT, '.github', 'CODEOWNERS');
            const codeowners = existsSync(file) ? readText(file) : '';
            out.push('| Page | Last reviewed | Owner |\n| --- | --- | --- |');
            for (const { date, page } of found) {
                out.push(`| ${code(page)} | ${date ?? 'never'} | ${ownersOf(page, codeowners).map(code).join(' ')} |`);
            }
        }
    } else if (args.impact) {
        const changed = change();
        const found = Object.entries(impact(changed));
        const shots = affectedScreenshots(changed, readManifest().screenshots ?? []);
        out.push(
            found.length
                ? 'These pages mention files or classes that this change touches. Check that they are still correct:\n'
                : 'No other documentation page mentions a changed file or class.',
        );
        for (const [page, hits] of found) {
            out.push(`* ${code(page)} mentions ${hits.slice(0, 5).map(code).join(', ')}${hits.length > 5 ? ' and more' : ''}`);
        }
        if (shots.length) {
            out.push('\nCheck these screenshots against the changed screens or labels. Recapture only if the image is outdated.\n');
            out.push(...shots.map(({ id, pages }) => `* ${code(id)} on ${pages.map(code).join(', ')}`));
        }
    } else if (args.select) {
        const selection = select(change(), maxPages);
        out.push(args.json ? selectionJson(selection, maxPages) : selectionMarkdown(selection, maxPages));
    } else if (args.unreviewed) {
        const found = unreviewed(args.base, change(), REPO_ROOT);
        if (!found.length) {
            out.push('Every changed page carries a newer last_reviewed date.');
        }
        out.push(...found.map((path) => `* ${code(path)} was changed without a newer ${code('last_reviewed')}. Compare it with the code and set the date.`));
    } else {
        out.push(USAGE);
        status = 2;
    }
    process.stdout.write(out.join('\n') + '\n');
    return status;
}

if (import.meta.main) {
    process.exitCode = main(process.argv.slice(2));
}
