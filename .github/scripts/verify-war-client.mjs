/**
 * Verifies the Angular entry point that the deployable WAR serves.
 *
 * The check reads the main script that `index.html` references, requires exactly one archive entry for it and applies a minification heuristic
 * to that entry. It does not look at other `main-*.js` entries: a minified bundle that nothing references must not hide an unminified entry point.
 *
 *   node .github/scripts/verify-war-client.mjs <path to Artemis.war>
 *
 * It also checks the inline scripts that the server will authorize by hash, including the stylesheet loader added by Angular.
 * The script runs in the `Build .war artifact` job, which has installed the dependencies of the workspace.
 */
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import { unzipSync } from 'fflate';
import { parse } from 'parse5';

const STATIC = 'WEB-INF/classes/static/';
const INDEX = `${STATIC}index.html`;
const MAIN_SOURCE = /^(?:\/|\.\/)?(main-[a-zA-Z0-9_-]+\.js)(?:[?#].*)?$/;
const JAVASCRIPT_MIME_TYPE = /^(?:application|text)\/(?:x-)?(?:java|ecma)script$/;
// An optimized main bundle averages several hundred bytes per line and an unoptimized one about 60, so this separates them with a wide margin.
export const MIN_AVERAGE_LINE_BYTES = 200;

// Review the exact script bodies in the packaged index before updating these SHA-256 digests.
// The server independently computes its CSP from the deployed index. These pins are only a build check.
const REVIEWED_SCRIPTS = new Map([
    ['45sEs22AQxB94kcAPTNWO9TiS2Jpl9cHPYs6No3Shz4=', 'landing page poster'],
    ['Sczm2KWjLXWbuWAylZ5qBlrKaHYyWl2lSEK79Z3MZyw=', 'initial theme'],
    ['WIagaSaVuG4Pv+e1bFeu0ZL/jyCP1QbM1ccvS6e9SVc=', 'startup recovery'],
    ['LMY6wYoFV9I4wWzxaq1N/dTpl4iurQktw706UCHK3vM=', 'Angular stylesheet loader'],
]);

/** Match the script types recognized by IndexHtmlInlineScripts. Module-capable browsers also skip classic scripts marked nomodule. */
function isExecutableScript(node) {
    const type = node.attrs
        .find((attribute) => attribute.name === 'type')
        ?.value.trim()
        .toLowerCase();
    if (type === 'module') {
        return true;
    }
    return (!type || JAVASCRIPT_MIME_TYPE.test(type)) && !node.attrs.some((attribute) => attribute.name === 'nomodule');
}

/** Require each reviewed inline script exactly once and collect the referenced main bundles in the same pass. */
function verifyScripts(html) {
    const remaining = new Map(REVIEWED_SCRIPTS);
    const bundles = [];
    const visit = (node) => {
        if (node.tagName === 'script' && isExecutableScript(node)) {
            const source = node.attrs.find((attribute) => attribute.name === 'src');
            if (source) {
                const match = MAIN_SOURCE.exec(source.value);
                if (match) {
                    bundles.push(match[1]);
                }
            } else {
                const body = node.childNodes.map((child) => child.value).join('');
                const digest = createHash('sha256').update(body).digest('base64');
                if (!remaining.delete(digest)) {
                    throw new Error(`Unexpected inline script in index.html (sha256-${digest}). Review the packaged script before updating REVIEWED_SCRIPTS.`);
                }
            }
        }
        // parse5 keeps the contents of a <template> in `node.content`, a fragment that childNodes does not contain, and it stays out of the walk
        for (const child of node.childNodes ?? []) {
            visit(child);
        }
    };
    visit(parse(html));
    if (remaining.size) {
        throw new Error(`Missing inline script in index.html: ${[...remaining.values()].join(', ')}`);
    }
    return bundles;
}

/** The number of lines of the content with the line terminators `\n`, `\r\n` and `\r`; a last line without a terminator counts as well. */
function countLines(content) {
    const lines = Buffer.from(content)
        .toString('latin1')
        .split(/\r\n|\r|\n/);
    if (lines[lines.length - 1] === '') {
        lines.pop();
    }
    return lines.length;
}

/** Reads the entries that the check needs without inflating the rest of the archive, and counts the entries of each name. */
function readArchive(war) {
    const entryCounts = new Map();
    const files = unzipSync(readFileSync(war), {
        filter: ({ name }) => {
            entryCounts.set(name, (entryCounts.get(name) ?? 0) + 1);
            return name === INDEX || (name.startsWith(STATIC) && name.endsWith('.js') && /\/main-[^/]+$/.test(name));
        },
    });
    return { files, entryCounts };
}

/** Throws an `Error` that names the problem when the WAR does not serve a minified Angular client. */
export function verifyWar(war) {
    const { files, entryCounts } = readArchive(war);
    if (entryCounts.get(INDEX) !== 1) {
        throw new Error(`Expected exactly one ${INDEX} in the WAR`);
    }

    const bundles = verifyScripts(Buffer.from(files[INDEX]).toString('utf8'));
    if (bundles.length !== 1) {
        throw new Error(`Expected index.html to reference exactly one main-*.js script, found ${bundles.length}`);
    }

    const bundle = STATIC + bundles[0];
    if (entryCounts.get(bundle) !== 1) {
        throw new Error(`Expected exactly one entry for the main script referenced by index.html (${bundle})`);
    }
    const content = files[bundle];

    const lines = countLines(content);
    if (lines === 0 || content.length < MIN_AVERAGE_LINE_BYTES * lines) {
        throw new Error(`${bundles[0]} is not minified (${content.length} bytes in ${lines} lines). Build the client with 'pnpm run webapp:prod'.`);
    }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
    const war = process.argv[2];
    if (!war) {
        console.error('usage: node .github/scripts/verify-war-client.mjs <path to Artemis.war>');
        process.exit(2);
    }
    try {
        verifyWar(war);
    } catch (error) {
        console.log(`::error::${war}: ${error.message}`);
        process.exit(1);
    }
}
