import { createAdaptorServer } from '@hono/node-server';
import { Hono } from 'hono';
import { HTTPException } from 'hono/http-exception';
import { bearerAuth } from 'hono/bearer-auth';
import { bodyLimit } from 'hono/body-limit';
import { ApiError } from './dist/src/http/errors.js';
import { ConversionResource } from './dist/src/resources/conversion-resource.js';
import { mountConversionRoutes } from './dist/src/routes/conversion.js';

// Use the editor's importer, limits and bounded worker pool. Do not start the
// standalone application's persistence, collaboration or diagram endpoints.
const app = new Hono();
const pool = new ConversionResource();
app.get('/health', (c) => c.text('OK'));
const token = process.env.ARTEMIS_APOLLON_TOKEN;
if (token) app.use('/api/*', bearerAuth({ token }));

// An Artemis model is a JSON string inside JSON. Allow space for escaping.
app.use('/api/*', bodyLimit({ maxSize: 4 * 1024 * 1024, onError: (c) => c.json({ error: 'BODY_TOO_LARGE' }, 413) }));
app.onError((error, c) => {
    // Never log a submitted model, label, student identifier or access token.
    if (error instanceof HTTPException) return error.getResponse();
    if (error instanceof ApiError) {
        if (error.status === 503) c.header('Retry-After', '2');
        return c.json({ error: error.code }, error.status);
    }
    console.error('Conversion failed', error.name);
    return c.json({ error: 'RENDER_FAILED' }, 500);
});

// Only mount the operations Artemis needs, even when Apollon adds new ones.
app.use('/api/*', (c, next) => {
    const { path, method } = c.req;
    if (method === 'GET' && path === '/api/converter/status') return next();
    if (method === 'POST' && (path === '/api/converter/svg' || path === '/api/converter/pdf')) return next();
    return c.notFound();
});
app.route('/api', mountConversionRoutes({ getResource: () => pool }));

const server = createAdaptorServer({ fetch: app.fetch });
server.requestTimeout = 15000;
server.headersTimeout = 10000;
server.listen(Number(process.env.PORT ?? 8000), '0.0.0.0', () => process.send?.(server.address().port));
process.on('SIGTERM', () => server.close(() => process.exit(0)));
