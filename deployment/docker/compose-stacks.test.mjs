import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { test } from 'node:test';

const tag = 'sha-' + 'c'.repeat(40);

/** The stacks that administrators start as documented, without further variables. */
for (const stack of ['docker-compose', 'artemis-prod-mysql', 'artemis-prod-postgres']) {
    test(stack + ' resolves and starts the exam PDF renderer with the tag of Artemis', () => {
        const { services } = JSON.parse(
            execFileSync('docker', ['compose', '--env-file', '../../.env', '-f', stack + '.yml', 'config', '--format', 'json'], {
                cwd: import.meta.dirname,
                env: { ...process.env, ARTEMIS_DOCKER_TAG: tag },
                encoding: 'utf8',
            }),
        );
        assert.equal(services['artemis-app'].image, 'ghcr.io/ls1intum/artemis:' + tag);
        assert.equal(services['artemis-app-exam-pdf'].image, 'ghcr.io/ls1intum/artemis-exam-pdf:' + tag);
        assert.equal(services['artemis-app'].environment.ARTEMIS_EXAMPDF_URL, 'http://exam-pdf:8080');
        const math = services['artemis-app-math-renderer'];
        assert.equal(math.image, 'ghcr.io/ls1intum/artemis-math-renderer:' + tag);
        assert.equal(services['artemis-app'].environment.ARTEMIS_MATHRENDERER_URL, 'http://math-renderer:8080');
        assert.deepEqual(Object.keys(math.networks), ['math']);
        assert(Object.hasOwn(services['artemis-app'].networks, 'math'));
        assert.equal(math.ports, undefined);
        const shared = Object.keys(services['artemis-app'].networks).filter((network) => network in services['artemis-app-exam-pdf'].networks);
        assert.equal(shared.length, 1, 'Artemis and the renderer need a common network');
    });
}
