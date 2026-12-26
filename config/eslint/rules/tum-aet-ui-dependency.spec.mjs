import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import semver from 'semver';
import { afterEach, describe, expect, it } from 'vitest';
import { parse } from 'yaml';

// TUM AET UI is developed and released in its own repository. Artemis consumes a released version from npm, so a change of the kit
// lands there first and arrives here as a version update of `@tumaet/ui-angular`.
const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
const kitPackage = '@tumaet/ui-angular';
const kitSource = 'packages/tum-aet-ui';
const kitRepository = 'https://github.com/ls1intum/tum-aet-ui-angular';

/** The files of the former in-repository kit source that Git tracks. Untracked leftovers of an old checkout are not part of a change. */
function trackedKitSourceFiles(root) {
    return execFileSync('git', ['ls-files', '-z', '--', kitSource], { cwd: root, encoding: 'utf8' }).split('\0').filter(Boolean);
}

/** Why the kit dependency of a root manifest and its pnpm workspace settings do not describe one released version, if they do not. */
function kitVersionProblems(manifest, workspace) {
    const problems = [];
    const version = manifest.dependencies?.[kitPackage];
    if (manifest.devDependencies?.[kitPackage] !== undefined) {
        problems.push(`${kitPackage} ships in the client bundle and belongs to dependencies, not devDependencies`);
    }
    if (version === undefined) {
        problems.push(`${kitPackage} is missing from dependencies`);
    } else if (semver.valid(version) !== version) {
        problems.push(`${kitPackage} must name one exact released version, not "${version}" (no range, tag, workspace:, file:, link: or catalog: specifier)`);
    } else if (semver.prerelease(version)) {
        problems.push(`${kitPackage} must be a stable release, not the prerelease "${version}"; prereleases are for trying a kit change locally`);
    }
    if (workspace?.packages !== undefined) {
        problems.push(`pnpm-workspace.yaml must not declare workspace packages; the kit is developed in ${kitRepository}`);
    }
    for (const name of Object.keys(workspace?.overrides ?? {})) {
        if (name === kitPackage || name.startsWith(`${kitPackage}@`) || name.includes(`>${kitPackage}`)) {
            problems.push(`pnpm-workspace.yaml must not override ${kitPackage} ("${name}"); the version in package.json is the only source`);
        }
    }
    if (workspace?.catalog?.[kitPackage] !== undefined) {
        problems.push(`pnpm-workspace.yaml must not catalog ${kitPackage}; the version in package.json is the only source`);
    }
    return problems;
}

/** The version that Artemis declares for a package, resolving `catalog:` through the pnpm workspace. */
function artemisVersion(manifest, workspace, name) {
    const specifier = manifest.dependencies?.[name] ?? manifest.devDependencies?.[name];
    return specifier === 'catalog:' ? workspace?.catalog?.[name] : specifier;
}

/**
 * Why the installed kit would not share its dependencies with Artemis, if it would not. A dependency of the kit that Artemis also uses must
 * have the version of Artemis, or pnpm installs a second copy: a second dayjs, for example, would not know the plugins and the locale that
 * Artemis configures, and a value of one copy is not an instance of the other. Every peer must accept the version that Artemis installs.
 */
function sharedDependencyProblems(kitManifest, manifest, workspace) {
    const problems = [];
    for (const [name, version] of Object.entries(kitManifest.dependencies ?? {})) {
        const own = artemisVersion(manifest, workspace, name);
        if (own !== undefined && own !== version) {
            problems.push(`${kitPackage} depends on ${name} ${version}, but Artemis installs ${own}; align them so that there is one copy`);
        }
    }
    for (const [name, range] of Object.entries(kitManifest.peerDependencies ?? {})) {
        const own = artemisVersion(manifest, workspace, name);
        if (own === undefined || !semver.satisfies(own, range)) {
            problems.push(`${kitPackage} needs ${name} ${range}, but Artemis declares ${own ?? 'nothing'}`);
        }
    }
    return problems;
}

const temporaryRoots = [];

afterEach(() => {
    for (const root of temporaryRoots.splice(0)) {
        rmSync(root, { recursive: true, force: true });
    }
});

function repositoryWith(files, untracked = {}) {
    const root = mkdtempSync(resolve(tmpdir(), 'artemis-kit-guard-'));
    temporaryRoots.push(root);
    const write = (file, content) => {
        mkdirSync(dirname(resolve(root, file)), { recursive: true });
        writeFileSync(resolve(root, file), content);
    };
    const git = (...args) => execFileSync('git', args, { cwd: root, encoding: 'utf8', env: { ...process.env, GIT_CONFIG_NOSYSTEM: '1' } });
    git('init', '--quiet');
    for (const [file, content] of Object.entries(files)) write(file, content);
    git('add', '--all');
    for (const [file, content] of Object.entries(untracked)) write(file, content);
    return root;
}

describe('TUM AET UI dependency', () => {
    it('keeps the kit source out of the repository', () => {
        expect(trackedKitSourceFiles(repoRoot), `TUM AET UI is developed in ${kitRepository}: change it there and update ${kitPackage} in package.json`).toEqual([]);
        expect(Object.keys(JSON.parse(readFileSync(resolve(repoRoot, 'angular.json'), 'utf8')).projects)).toEqual(['artemis']);
    });

    it('detects kit source files that a change adds back, but not untracked leftovers of an old checkout', () => {
        expect(trackedKitSourceFiles(repositoryWith({ 'README.md': 'fixture\n' }, { [`${kitSource}/dist/styles.css`]: '' }))).toEqual([]);
        expect(trackedKitSourceFiles(repositoryWith({ [`${kitSource}/package.json`]: '{}\n', [`${kitSource}/src/button.ts`]: '' }))).toEqual([
            `${kitSource}/package.json`,
            `${kitSource}/src/button.ts`,
        ]);
    });

    it('pins one released kit version', () => {
        const manifest = JSON.parse(readFileSync(resolve(repoRoot, 'package.json'), 'utf8'));
        const workspace = parse(readFileSync(resolve(repoRoot, 'pnpm-workspace.yaml'), 'utf8'));

        expect(kitVersionProblems(manifest, workspace)).toEqual([]);
    });

    it('shares the dependencies of the installed kit and satisfies its peers', () => {
        const manifest = JSON.parse(readFileSync(resolve(repoRoot, 'package.json'), 'utf8'));
        const workspace = parse(readFileSync(resolve(repoRoot, 'pnpm-workspace.yaml'), 'utf8'));
        const kitManifest = JSON.parse(readFileSync(resolve(repoRoot, 'node_modules', kitPackage, 'package.json'), 'utf8'));

        // The rule tests and the linter read the installed kit; after a version change without `pnpm install` they would check the old one.
        expect(kitManifest.version, `node_modules holds another ${kitPackage} version than package.json: run pnpm install`).toBe(manifest.dependencies[kitPackage]);
        expect(sharedDependencyProblems(kitManifest, manifest, workspace)).toEqual([]);
    });

    it('detects a second copy of a shared dependency and an unsatisfied peer', () => {
        const manifest = { dependencies: { dayjs: 'catalog:', rxjs: '7.8.2', 'only-artemis': '1.0.0' } };
        const workspace = { catalog: { dayjs: '1.11.23' } };

        expect(sharedDependencyProblems({ dependencies: { dayjs: '1.11.23', 'only-kit': '2.0.0' }, peerDependencies: { rxjs: '^7.8.0' } }, manifest, workspace)).toEqual([]);
        expect(sharedDependencyProblems({ dependencies: { dayjs: '1.11.24' } }, manifest, workspace)).toHaveLength(1);
        expect(sharedDependencyProblems({ peerDependencies: { rxjs: '^8.0.0' } }, manifest, workspace)).toHaveLength(1);
        expect(sharedDependencyProblems({ peerDependencies: { '@angular/core': '^22.0.0' } }, manifest, workspace)).toHaveLength(1);
    });

    it('accepts an exact stable version', () => {
        expect(kitVersionProblems({ dependencies: { [kitPackage]: '0.4.0' } }, {})).toEqual([]);
        expect(kitVersionProblems({ dependencies: { [kitPackage]: '12.0.3' } }, { overrides: { 'other-package': '1.0.0' } })).toEqual([]);
    });

    it.each([
        '^0.4.0',
        '~0.4.0',
        '>=0.4.0',
        '0.4',
        '0.4.x',
        '*',
        'latest',
        'next',
        'v0.4.0',
        '0.4.0 || 0.5.0',
        'workspace:*',
        'workspace:^',
        'file:../tumaet-ui-angular-0.4.0.tgz',
        'link:../tum-aet-ui-angular',
        'catalog:',
        'npm:@tumaet/ui-angular@0.4.0',
        'github:ls1intum/tum-aet-ui-angular',
        'https://example.invalid/tumaet-ui-angular-0.4.0.tgz',
        '0.5.0-next.1',
        '1.0.0-rc.0',
    ])('rejects the kit version "%s"', (version) => {
        expect(kitVersionProblems({ dependencies: { [kitPackage]: version } }, {})).toHaveLength(1);
    });

    it('rejects a kit dependency that is missing, in devDependencies, or not decided by package.json alone', () => {
        expect(kitVersionProblems({ dependencies: {} }, {})).toEqual([`${kitPackage} is missing from dependencies`]);
        expect(kitVersionProblems({ dependencies: { [kitPackage]: '0.4.0' }, devDependencies: { [kitPackage]: '0.4.0' } }, {})).toHaveLength(1);
        for (const workspace of [
            { packages: ['packages/*'] },
            { overrides: { [kitPackage]: '0.5.0' } },
            { overrides: { [`${kitPackage}@0.4.0`]: '0.5.0' } },
            { overrides: { [`some-package>${kitPackage}`]: '0.5.0' } },
            { catalog: { [kitPackage]: '0.4.0' } },
        ]) {
            expect(kitVersionProblems({ dependencies: { [kitPackage]: '0.4.0' } }, workspace), JSON.stringify(workspace)).toHaveLength(1);
        }
    });
});
