import assert from 'node:assert/strict';
import { writeFile } from 'node:fs/promises';
import { classDiagram } from './examples.mjs';

// Run against an isolated instance. Intentionally refuse to send a token to a public service.
const base = 'http://127.0.0.1:8000';
const headers = { 'Content-Type': 'application/json' };
if (process.env.ARTEMIS_APOLLON_TOKEN) headers.Authorization = 'Bearer ' + process.env.ARTEMIS_APOLLON_TOKEN;
for (const size of [20, 35, 50]) {
    const model = JSON.stringify(classDiagram(size));
    const body = JSON.stringify({ model });
    const times = { svg: [], pdf: [] };
    for (let round = -3; round < 20; round++) {
        for (const format of ['svg', 'pdf']) {
            const path = format === 'svg' ? 'svg?embedFonts=false' : 'pdf';
            const start = performance.now();
            const response = await fetch(base + '/api/converter/' + path, { method: 'POST', headers, body, signal: AbortSignal.timeout(45000) });
            const bytes = Buffer.from(await response.arrayBuffer());
            const elapsed = performance.now() - start;
            assert.equal(response.status, 200);
            assert.ok(
                bytes
                    .subarray(0, 5)
                    .toString()
                    .startsWith(format === 'svg' ? '<svg' : '%PDF-'),
            );
            if (round >= 0) times[format].push(elapsed);
            if (round === 0 && process.env.OUTPUT_DIR) {
                await writeFile(process.env.OUTPUT_DIR + '/' + size + '.' + format, bytes);
                await writeFile(process.env.OUTPUT_DIR + '/' + size + '.json', model);
            }
        }
    }
    for (const [format, ms] of Object.entries(times)) {
        ms.sort((a, b) => a - b);
        console.log(size, format, 'median', ((ms[9] + ms[10]) / 2).toFixed(2), 'ms, p95', ms[18].toFixed(2), 'ms');
    }
}
