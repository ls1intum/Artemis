import assert from 'node:assert/strict';
import { execFileSync, fork } from 'node:child_process';
import { once } from 'node:events';
import { after, before, test } from 'node:test';
import { classDiagram, activityDiagram } from './examples.mjs';

let child;
let base;
before(
    async () => {
        child = fork(new URL('../server.mjs', import.meta.url), [], { env: { ...process.env, PORT: '0' } });
        const [port] = await Promise.race([
            once(child, 'message'),
            once(child, 'exit').then(() => {
                throw Error('server exited during startup');
            }),
        ]);
        base = 'http://127.0.0.1:' + port;
    },
    { timeout: 20000 },
);
after(() => child?.kill());

function request(path, body, headers = {}) {
    return fetch(base + path, {
        method: body === undefined ? 'GET' : 'POST',
        headers: { 'content-type': 'application/json', ...headers },
        body,
        signal: AbortSignal.timeout(Number(process.env.TEST_REQUEST_TIMEOUT_MS ?? 45000)),
    });
}

test('private routes and health', async () => {
    assert.equal((await fetch(base + '/health')).status, 200);
    const response = await request('/api/converter/status');
    assert.equal(response.status, 200);
    const status = await response.json();
    assert.equal(status.status, 'OK');
    assert.match(status.version, /^\d+\.\d+\.\d+/);
    for (const path of ['/api/diagrams', '/api/converter/png', '/embed/example', '/ws']) assert.equal((await request(path, '{}')).status, 404);
});

test('prefers a valid outer diagram over an incidental model field', async () => {
    const diagram = classDiagram(20);
    diagram.model = {};
    const response = await request('/api/converter/svg?embedFonts=false', JSON.stringify({ model: JSON.stringify(diagram) }));
    assert.equal(response.status, 200);
    assert.match(await response.text(), /<path\b/);
});

test('rejects invalid requests and excessive geometry', async () => {
    const post = (body, headers) => request('/api/converter/pdf', body, headers);
    assert.equal((await post('{')).status, 400);
    assert.equal((await post(JSON.stringify({ model: 'not-json' }))).status, 400);
    assert.equal((await post('{}', { 'content-type': 'text/plain' })).status, 415);
    assert.equal((await post(' '.repeat(4 * 1024 * 1024 + 1))).status, 413);
    for (const model of [[], {}, { version: 5 }, { version: '4.1.0' }, { version: '5.0.0' }]) {
        assert.equal((await post(JSON.stringify({ model: JSON.stringify(model) }))).status, 422);
    }
    const diagram = classDiagram(20);
    diagram.nodes[0].width = 0;
    assert.equal((await post(JSON.stringify(diagram))).status, 422);
    diagram.nodes[0].width = 50000;
    assert.equal((await post(JSON.stringify(diagram))).status, 422);
});

for (const diagram of [classDiagram(20), classDiagram(35), classDiagram(50), activityDiagram]) {
    test('SVG and single-page vector PDF for ' + diagram.id, async () => {
        const model = JSON.stringify(diagram);
        const svgResponse = await request('/api/converter/svg?embedFonts=false', model);
        assert.equal(svgResponse.status, 200);
        assert.equal(svgResponse.headers.get('content-type'), 'image/svg+xml');
        const svg = await svgResponse.text();
        assert.match(svg, /<path\b/);
        assert.doesNotMatch(svg, /@font-face/);
        const [, width, height] = svg.match(/^<svg [^>]+width="([.\d]+)" height="([.\d]+)"/);
        // This is the string-valued model field sent by Artemis.
        const res = await request('/api/converter/pdf', JSON.stringify({ model }));
        assert.equal(res.status, 200);
        assert.equal(res.headers.get('cache-control'), 'no-store');
        assert.equal(res.headers.get('content-type'), 'application/pdf');
        const input = Buffer.from(await res.arrayBuffer());
        const info = execFileSync('pdfinfo', ['-'], { input, encoding: 'utf8' });
        assert.match(info, /Pages:\s+1\b/);
        assert.ok(
            info
                .match(/Page size:\s+([.\d]+) x ([.\d]+) pts/)
                .slice(1)
                .every((n, i) => Math.abs(+n - [width, height][i]) < 0.01),
        );
        assert.match(execFileSync('pdffonts', ['-'], { input, encoding: 'utf8' }), /Inter/);
        const text = execFileSync('pdftotext', ['-layout', '-', '-'], { input, encoding: 'utf8' });
        for (const { data } of diagram.nodes) {
            assert.ok(svg.includes(data.name));
            assert.ok(
                text.split(/\s{2,}|\n/).some((label) => label.trim() === data.name),
                data.name,
            );
        }
        if (diagram.type === 'ClassDiagram') {
            assert.equal(text.match(/validate\(\)/g)?.length, diagram.nodes.length);
            assert.equal((svg.match(/class="react-flow__edge-path"/g) ?? []).length, diagram.edges.length);
            // At 72 dpi the first two 215 px boxes start at x=60 and x=370.
            // Verify that the connector survives PDF generation, away from text.
            const image = execFileSync('pdftoppm', ['-singlefile', '-r', '72', '-gray', '-'], { input, maxBuffer: 4 * 1024 * 1024 });
            const start = image.indexOf('\n255\n') + 5;
            assert.ok(start > 4);
            assert.equal(image[start + 125 * width + 320], 0);
            assert.equal(image[start + 115 * width + 320], 255);
        }
    });
}

test('keeps concurrent SVG and PDF exports separate', async () => {
    const jobs = Array.from({ length: 6 }, async (_, i) => {
        const diagram = classDiagram(20);
        const label = 'Concurrent' + i;
        diagram.nodes[0].data.name = label;
        const format = i % 2 ? 'pdf' : 'svg?embedFonts=false';
        const response = await request('/api/converter/' + format, JSON.stringify({ model: JSON.stringify(diagram) }));
        assert.equal(response.status, 200);
        const input = Buffer.from(await response.arrayBuffer());
        const text = i % 2 ? execFileSync('pdftotext', ['-', '-'], { input, encoding: 'utf8' }) : input.toString();
        assert.deepEqual(text.match(/Concurrent\d+/g), [label]);
    });
    await Promise.all(jobs);
});
