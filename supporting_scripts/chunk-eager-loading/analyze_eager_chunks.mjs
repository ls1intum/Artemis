#!/usr/bin/env node
/**
 * Computes, for every lazy-loaded route component discovered by discover_route_entries.mjs, the set of output chunks that
 * download EAGERLY the instant that route's own chunk loads -- i.e. everything reachable by
 * following only static ("import-statement") edges in the esbuild build graph, stopping at
 * "dynamic-import" (Angular loadComponent()/import()) and "url-token" (asset reference) edges.
 *
 * This is the automated form of the manual DevTools chunk-count check that caught PR #13027's
 * bug: a component statically importing another component it ALSO declares as a lazy route
 * silently pulls that component's whole subtree into the eager chunk graph.
 *
 * Input is the esbuild metafile of the browser bundle (`browser-stats.json`, written by the
 * angular.json "statsJson": true build option), which has the shape
 * { inputs: {...}, outputs: { [chunkFile]: { bytes, entryPoint?, imports: [{path, kind}] } } }.
 *
 * Usage:
 *   node analyze_eager_chunks.mjs <path-to-browser-stats.json> [--out <report.json>]
 */

import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { discoverRouteEntries } from './discover_route_entries.mjs';

const EAGER_KIND = 'import-statement';

// Bumped whenever the report layout changes, so a diff against a report from an older layout says so instead of misreading it.
const REPORT_FORMAT_VERSION = 2;

function parseArgs(argv) {
    const args = argv.slice(2);
    let statsPathArg, outPathArg;
    for (let i = 0; i < args.length; i++) {
        if (args[i] === '--out') outPathArg = args[++i];
        else if (!args[i].startsWith('--') && !statsPathArg) statsPathArg = args[i];
    }
    return {
        statsPath: statsPathArg ? resolve(statsPathArg) : null,
        outPath: outPathArg ? resolve(outPathArg) : null,
    };
}

function loadMetafile(statsPath) {
    const raw = readFileSync(statsPath, 'utf8');
    return JSON.parse(raw);
}

/**
 * Finds the output chunk that contains the given source file. Prefers `entryPoint` match when
 * present (some build configs emit it), but falls back to scanning each chunk's `inputs` map --
 * `entryPoint` isn't reliably present across esbuild/Angular versions, `inputs` always is.
 * If multiple chunks contain the source (unexpected but possible), picks the smallest -- the
 * dedicated per-component chunk, not an accidental merge into something larger like main.js.
 */
function findEntryChunk(outputs, entrySourcePath) {
    const byEntryPoint = Object.entries(outputs).find(([file, out]) => file.endsWith('.js') && out.entryPoint === entrySourcePath);
    if (byEntryPoint) return byEntryPoint;

    const candidates = Object.entries(outputs).filter(([file, out]) => file.endsWith('.js') && out.inputs && Object.prototype.hasOwnProperty.call(out.inputs, entrySourcePath));
    if (candidates.length === 0) return undefined;
    candidates.sort((a, b) => a[1].bytes - b[1].bytes);
    return candidates[0];
}

/** BFS over static-only edges starting at `startChunk`. Returns the reachable chunk file names (including start). */
function computeEagerSet(outputs, startChunk) {
    const visited = new Set([startChunk]);
    const queue = [startChunk];

    while (queue.length > 0) {
        const current = queue.shift();
        const out = outputs[current];
        if (!out || !out.imports) continue;

        for (const imp of out.imports) {
            if (imp.kind !== EAGER_KIND) continue; // stop at dynamic-import / url-token boundaries
            if (visited.has(imp.path)) continue;
            if (!outputs[imp.path]) continue; // import target isn't a tracked output (e.g. external)
            visited.add(imp.path);
            queue.push(imp.path);
        }
    }

    return visited;
}

const APP_PREFIX = 'src/main/webapp/app/';

/** Readable owner of one metafile input: the npm package for vendor code, the bare file name for app code. */
function ownerOf(inputPath) {
    const normalized = inputPath.replaceAll('\\', '/');
    const pkg = normalized.match(/.*node_modules\/((?:@[^/]+\/)?[^/]+)/);
    if (pkg) return { name: pkg[1], app: false };
    return normalized.startsWith(APP_PREFIX) ? { name: normalized.slice(normalized.lastIndexOf('/') + 1), app: true } : { name: normalized, app: false };
}

/**
 * Every module of a chunk with the bytes it contributes to the built output, largest first. A module
 * is an npm package (summed over all its files) or one of the project's own files, so a reader can
 * tell WHY a chunk is in a route's eager set: a content-hashed filename like chunk-PSZYCLZY.js says
 * nothing, "hls.js" does. Stored as [name, bytes] pairs, plus a trailing 1 for project files.
 */
function modulesOf(inputs) {
    const byName = new Map();
    for (const [path, info] of Object.entries(inputs ?? {})) {
        const owner = ownerOf(path);
        const entry = byName.get(owner.name) ?? { bytes: 0, app: owner.app };
        entry.bytes += info.bytesInOutput ?? 0;
        byName.set(owner.name, entry);
    }
    return [...byName.entries()].sort((a, b) => b[1].bytes - a[1].bytes).map(([name, { bytes, app }]) => (app ? [name, bytes, 1] : [name, bytes]));
}

/** Stable identity of a chunk across builds: output filenames are content-hashed and change on every commit even for logically unchanged chunks, the set of source inputs does not. Stored as a hash, the diff only compares keys for equality. */
function moduleKeyOf(inputs) {
    return createHash('sha1')
        .update(
            Object.keys(inputs ?? {})
                .sort()
                .join('|'),
        )
        .digest('hex');
}

function analyzeRoute(outputs, routeName, entrySourcePath) {
    const match = findEntryChunk(outputs, entrySourcePath);
    if (!match) {
        return { route: routeName, entrySourcePath, error: 'entry chunk not found in metafile' };
    }
    const [entryChunk] = match;
    const eagerSet = computeEagerSet(outputs, entryChunk);
    const chunks = [...eagerSet].sort((a, b) => outputs[b].bytes - outputs[a].bytes);

    return {
        route: routeName,
        entrySourcePath,
        entryChunk,
        eagerChunkCount: chunks.length,
        eagerBytes: chunks.reduce((sum, file) => sum + outputs[file].bytes, 0),
        chunks,
    };
}

/**
 * Every chunk that is eager for at least one route, stored once (the routes only name them). A chunk
 * records the static imports to other tracked chunks, which is what lets the diff tell the chunk a
 * change was introduced through from the dependency tree it dragged in behind it.
 */
function buildChunkTable(outputs, routes) {
    const used = new Set(routes.flatMap((route) => route.chunks ?? []));
    return Object.fromEntries(
        [...used].map((file) => [
            file,
            {
                bytes: outputs[file].bytes,
                moduleKey: moduleKeyOf(outputs[file].inputs),
                imports: (outputs[file].imports ?? []).filter((imp) => imp.kind === EAGER_KIND && outputs[imp.path]).map((imp) => imp.path),
                modules: modulesOf(outputs[file].inputs),
            },
        ]),
    );
}

function gitFallback(args) {
    try {
        return execFileSync('git', args, { encoding: 'utf8' }).trim();
    } catch {
        return null;
    }
}

/**
 * Every report embeds provenance -- which commit/branch it was built from -- because any report
 * this script produces might later be used as another run's baseline (see ci-quality.yml's
 * chunk-eager-quality job: it diffs a PR's report against whatever develop's last report was).
 *
 * For `pull_request`-triggered runs, GITHUB_SHA/GITHUB_REF_NAME are NOT the PR's real head commit
 * or branch -- GitHub Actions checks out a synthetic merge commit for that event and sets those
 * two vars to describe *it* (ref name literally becomes "<pr-number>/merge"), confirmed by
 * inspecting a real run's uploaded artifact. CHUNK_REPORT_SHA/CHUNK_REPORT_BRANCH are explicit
 * overrides set by ci-quality.yml's "Generate eager-chunk loading report" step (from
 * `inputs.commit_sha` / `github.head_ref`, which resolve correctly); GITHUB_SHA/GITHUB_REF_NAME
 * remain the fallback for push-triggered (develop) runs, which have no such synthetic ref.
 */
// `??` only falls through on null/undefined -- ci-quality.yml sets CHUNK_REPORT_BRANCH from
// `github.head_ref`, which GitHub Actions evaluates to an empty string (not unset) on
// push-triggered runs, so a plain `??` chain would silently pick '' over the real fallback.
function firstNonEmpty(...values) {
    return values.find((v) => v != null && v !== '') ?? 'unknown';
}

function resolveMeta() {
    return {
        sourceCommit: firstNonEmpty(process.env.CHUNK_REPORT_SHA, process.env.GITHUB_SHA, gitFallback(['rev-parse', 'HEAD'])),
        sourceBranch: firstNonEmpty(process.env.CHUNK_REPORT_BRANCH, process.env.GITHUB_REF_NAME, gitFallback(['rev-parse', '--abbrev-ref', 'HEAD'])),
    };
}

function main() {
    const { statsPath, outPath } = parseArgs(process.argv);
    if (!statsPath) {
        console.error('Usage: node analyze_eager_chunks.mjs <path-to-browser-stats.json> [--out <report.json>]');
        process.exit(1);
    }

    const metafile = loadMetafile(statsPath);
    const routeEntries = discoverRouteEntries();
    console.error(`Analyzing ${Object.keys(routeEntries).length} auto-discovered lazy-loaded routes.`);
    const routes = Object.entries(routeEntries).map(([routeName, entrySourcePath]) => analyzeRoute(metafile.outputs, routeName, entrySourcePath));

    const report = {
        formatVersion: REPORT_FORMAT_VERSION,
        generatedAt: new Date().toISOString(),
        source: statsPath,
        meta: resolveMeta(),
        chunks: buildChunkTable(metafile.outputs, routes),
        routes,
    };

    const json = JSON.stringify(report);
    if (outPath) {
        writeFileSync(outPath, json);
        console.log(`Report written to ${outPath}`);
    } else {
        console.log(json);
    }

    for (const r of routes) {
        if (r.error) {
            console.log(`\n[${r.route}] ERROR: ${r.error}`);
            continue;
        }
        console.log(`\n[${r.route}] eager chunks: ${r.eagerChunkCount}, eager bytes: ${(r.eagerBytes / 1024).toFixed(1)} KB`);
    }
}

main();
