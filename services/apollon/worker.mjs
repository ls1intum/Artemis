// The DOM and font shims must be installed before loading the editor.
import './dist/src/workers/jsdom-shims.js';
import { execFile } from 'node:child_process';
import { parentPort } from 'node:worker_threads';
import { ConversionService } from './dist/src/services/conversion-service.js';
import { InvalidModelGeometryError } from './dist/src/services/node-geometry.js';
import { RENDER_LIMITS } from './dist/src/services/render-limits.js';

const converter = new ConversionService();
const maxBytes = 16 * 1024 * 1024;

// The upstream importer throws an untyped error for an unknown format. Reject
// non-model JSON as a client error before rendering. The route has already
// bounded nesting depth, including legacy wrappers.
function checkModelShape(model) {
    // Match the importer by checking each diagram before unwrapping a legacy model.
    for (let data = model; data != null; data = data.model) {
        const version = typeof data.version === 'string' ? data.version : '';
        if (version.startsWith('4.') && Array.isArray(data.nodes) && Array.isArray(data.edges)) return;
        if (version.startsWith('3.') && data.elements && data.relationships && typeof data.elements === 'object' && typeof data.relationships === 'object') return;
        if (version.startsWith('2.') && Array.isArray(data.elements) && Array.isArray(data.relationships)) return;
    }
    throw new InvalidModelGeometryError('Unsupported diagram format');
}

function nativePdf(svg) {
    // librsvg uses Cairo's vector PDF surface. Match Apollon's one PDF point per
    // SVG pixel. No filesystem base URL, shell, temporary files or user-supplied flags.
    return new Promise((resolve, reject) => {
        const child = execFile(
            '/usr/bin/rsvg-convert',
            ['--format=pdf', '--dpi-x=72', '--dpi-y=72'],
            { encoding: 'buffer', timeout: 10000, killSignal: 'SIGKILL', maxBuffer: maxBytes },
            (error, stdout) => (error ? reject(error) : resolve(stdout)),
        );
        child.stdin.on('error', reject);
        child.stdin.end(svg);
    });
}

// One job per worker at a time. The upstream pool owns queue limits,
// per-format deadlines, worker replacement and the message protocol.
parentPort.on('message', async ({ id, format, model, embedFonts }) => {
    try {
        checkModelShape(model);
        const { svg, clip } = await converter.convertToSvg(model, format === 'svg' && embedFonts !== false);
        if (!(clip.width > 0 && clip.height > 0 && clip.width * clip.height <= RENDER_LIMITS.maxPixels) || Buffer.byteLength(svg) > maxBytes) {
            throw new InvalidModelGeometryError('Output exceeds the render limits');
        }
        const data = format === 'pdf' ? await nativePdf(svg) : svg;
        parentPort.postMessage({ id, ok: true, mime: format === 'pdf' ? 'application/pdf' : 'image/svg+xml', data });
    } catch (error) {
        parentPort.postMessage({ id, ok: false, code: error.code, error: 'Conversion failed' });
    }
});
