import { afterEach, describe, expect, it } from 'vitest';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const script = fileURLToPath(new URL('../pull-through-registry-proxy.sh', import.meta.url));
const prePull = fileURLToPath(new URL('./prepull-exercise-images.sh', import.meta.url));
const proxy = 'registry.example/hub-cache';
const directories = [];
afterEach(() => {
    for (const directory of directories.splice(0)) rmSync(directory, { recursive: true, force: true });
});

/**
 * Runs the helper against a stub `docker` that records its calls.
 *
 * @param images the images to make available
 * @param options `present` lists images that already exist, `failing` lists references whose pull fails, `pullsWaitForEachOther` lets a pull end only once that
 *     many pulls have started
 */
function run(images, { command = script, present = [], failing = [], refresh = false, proxyReachable = true, timeoutAvailable = true, pullsWaitForEachOther = 0, env = {} } = {}) {
    const directory = mkdtempSync(join(tmpdir(), 'artemis registry proxy '));
    directories.push(directory);
    const calls = join(directory, 'docker-calls');
    writeFileSync(calls, '');
    const matches = (references) => references.map((reference) => `"${reference}"`).join('|') || '""';
    writeFileSync(
        join(directory, 'docker'),
        `#!/bin/sh
echo "$*" >> "$TEST_DOCKER_CALLS"
case "$1" in
  image) case "$3" in ${matches(present)}) exit 0 ;; *) exit 1 ;; esac ;;
  pull)
    tries=0
    while [ "$(grep -c '^pull' "$TEST_DOCKER_CALLS")" -lt ${pullsWaitForEachOther} ]; do
      tries=$((tries + 1)); [ "$tries" -gt 50 ] && exit 1; sleep 0.1
    done
    for last; do :; done; case "$last" in ${matches(failing)}) exit 1 ;; *) exit 0 ;; esac ;;
esac
exit 0
`,
        { mode: 0o700 },
    );
    // The reachability probe is stubbed as well, so no test depends on the network.
    writeFileSync(join(directory, 'curl'), `#!/bin/sh\nexit ${proxyReachable ? 0 : 7}\n`, { mode: 0o700 });
    // `timeout` is replaced by a pass-through, so the stub decides the outcome of a pull on every platform.
    if (timeoutAvailable) writeFileSync(join(directory, 'timeout'), '#!/bin/sh\nshift 2\nexec "$@"\n', { mode: 0o700 });
    // Without a timeout utility the PATH holds only the stubs, so neither `timeout` nor `gtimeout` can be found.
    const result = spawnSync(timeoutAvailable ? 'bash' : '/bin/bash', [command, ...(refresh ? ['--refresh'] : []), ...images], {
        encoding: 'utf8',
        env: { ...process.env, PATH: timeoutAvailable ? `${directory}:${process.env.PATH}` : directory, TEST_DOCKER_CALLS: calls, DOCKER_HUB_PROXY: proxy, ...env },
    });
    return { ...result, calls: readFileSync(calls, 'utf8').trim().split('\n').filter(Boolean) };
}

describe('pull-through-registry-proxy.sh', () => {
    it('provisions the prepared Gradle image alongside the configured Java image', () => {
        const { status, calls } = run([], { command: prePull });
        expect(status).toBe(0);
        const regular = calls.find((call) => call.startsWith(`pull --quiet ${proxy}/ls1tum/artemis-maven-template:`) && !call.endsWith('-gradle'));
        expect(regular).toBeDefined();
        expect(calls).toContain(`${regular}-gradle`);
    });

    it('leaves an image alone that is already present', () => {
        const { status, calls } = run(['alpine:3'], { present: ['alpine:3'] });
        expect(status).toBe(0);
        expect(calls).toEqual(['image inspect alpine:3']);
    });

    it.each([
        ['alpine:3', 'library/alpine:3'],
        ['docker.io/library/postgres:18', 'library/postgres:18'],
        ['docker.io/nginx:1', 'library/nginx:1'],
        ['ls1tum/artemis-maven-template:java25-10', 'ls1tum/artemis-maven-template:java25-10'],
        ['index.docker.io/valkey/valkey:9', 'valkey/valkey:9'],
    ])('pulls the Docker Hub image %s through the proxy and gives it its own name', (image, path) => {
        const { status, calls } = run([image]);
        expect(status).toBe(0);
        expect(calls).toEqual([`image inspect ${image}`, `pull --quiet ${proxy}/${path}`, `tag ${proxy}/${path} ${image}`, `rmi ${proxy}/${path}`]);
    });

    it.each(['ghcr.io/ls1intum/artemis:latest', 'quay.io/keycloak/keycloak:26', 'localhost:5000/image:1', 'cr.weaviate.io/semitechnologies/weaviate:1'])(
        'pulls %s from its own registry',
        (image) => {
            const { status, calls } = run([image]);
            expect(status).toBe(0);
            expect(calls).toEqual([`image inspect ${image}`, `pull --quiet ${image}`]);
        },
    );

    it('never falls back to Docker Hub when the proxy cannot serve the image', () => {
        const { status, calls, stdout } = run(['alpine:3'], { failing: [`${proxy}/library/alpine:3`] });
        expect(status).toBe(1);
        expect(calls).toEqual(['image inspect alpine:3', `pull --quiet ${proxy}/library/alpine:3`]);
        expect(stdout).toContain('::error title=Could not pull images::alpine:3');
    });

    it('fails after one probe when the proxy does not answer, without trying a pull', () => {
        const { status, calls, stdout } = run(['alpine:3', 'busybox:1'], { proxyReachable: false });
        expect(status).toBe(1);
        expect(calls).toEqual(['image inspect alpine:3']);
        expect(stdout).toContain('::error title=Registry proxy unreachable::registry.example did not answer');
    });

    it('does not need the proxy for an image that is present or comes from another registry', () => {
        const { status, calls } = run(['alpine:3', 'ghcr.io/ls1intum/artemis:latest'], { present: ['alpine:3'], proxyReachable: false });
        expect(status).toBe(0);
        expect(calls).toEqual(['image inspect alpine:3', 'image inspect ghcr.io/ls1intum/artemis:latest', 'pull --quiet ghcr.io/ls1intum/artemis:latest']);
    });

    it('pulls a present image again with --refresh', () => {
        const { status, calls } = run(['alpine:3', 'ghcr.io/ls1intum/artemis:latest'], { present: ['alpine:3', 'ghcr.io/ls1intum/artemis:latest'], refresh: true });
        expect(status).toBe(0);
        // The pulls run at the same time, so only the calls for one image have a fixed order.
        expect(calls.filter((call) => call.includes('alpine'))).toEqual([
            `pull --quiet ${proxy}/library/alpine:3`,
            `tag ${proxy}/library/alpine:3 alpine:3`,
            `rmi ${proxy}/library/alpine:3`,
        ]);
        expect(calls.filter((call) => !call.includes('alpine'))).toEqual(['pull --quiet ghcr.io/ls1intum/artemis:latest']);
    });

    it('starts every pull without waiting for the one before', () => {
        // Each stubbed pull ends only once the other one has started, so pulls that run one after the other fail.
        const { status, calls } = run(['alpine:3', 'busybox:1'], { pullsWaitForEachOther: 2 });
        expect(status).toBe(0);
        expect(calls.filter((call) => call.startsWith('pull'))).toHaveLength(2);
    });

    it('does not start any pull when the proxy is unreachable', () => {
        const { status, calls } = run(['ghcr.io/ls1intum/artemis:latest', 'alpine:3'], { proxyReachable: false });
        expect(status).toBe(1);
        expect(calls.some((call) => call.startsWith('pull'))).toBe(false);
    });

    it('uses the default Harbor cache when no proxy is configured', () => {
        const { status, calls } = run(['alpine:3'], { env: { DOCKER_HUB_PROXY: '' } });
        expect(status).toBe(0);
        expect(calls[1]).toBe('pull --quiet harbor.aet.cit.tum.de/dockerhub-ghr-proxy/library/alpine:3');
    });

    it('fails when an image cannot be pulled, after trying the remaining images', () => {
        const { status, stdout, calls } = run(['alpine:3', 'busybox:1'], { failing: [`${proxy}/library/alpine:3`] });
        expect(status).toBe(1);
        expect(stdout).toContain('::error title=Could not pull images::alpine:3');
        expect(calls).toContain(`tag ${proxy}/library/busybox:1 busybox:1`);
    });

    it('refuses a pull it cannot bound when neither timeout nor gtimeout exists', () => {
        const { status, calls, stdout } = run(['alpine:3', 'ghcr.io/ls1intum/artemis:latest'], { timeoutAvailable: false });
        expect(status).toBe(1);
        expect(calls.some((call) => call.startsWith('pull'))).toBe(false);
        expect(stdout).toContain('::error title=Cannot bound the image pull::');
        expect(stdout).toContain("neither 'timeout' nor 'gtimeout' is available");
    });

    it('does not need a timeout utility when every image is present', () => {
        const { status, calls } = run(['alpine:3'], { present: ['alpine:3'], timeoutAvailable: false });
        expect(status).toBe(0);
        expect(calls).toEqual(['image inspect alpine:3']);
    });

    it('explains its usage when called without an image', () => {
        expect(run([]).status).toBe(2);
    });
});
