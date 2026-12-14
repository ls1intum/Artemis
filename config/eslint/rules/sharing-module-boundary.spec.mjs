import path from 'node:path';
import { beforeAll, describe, expect, it } from 'vitest';
import { lintWithOxlint } from './lint-with-oxlint.mjs';

const ruleId = 'localRules/sharing-module-boundary';
const appRoot = 'src/main/webapp/app';
const repositoryPath = (file) => path.posix.join(appRoot, file);
const editor = 'programming/manage/update/programming-exercise-update.component.ts';
const connector = 'sharing/sharing.routes.ts';

const incomingDependencies = [
    [editor, "import type { SharingInfo } from 'app/sharing/sharing.model';"],
    [editor, "export * from '../../../sharing/sharing.model';"],
    [editor, "export { SharingComponent } from 'src/main/webapp/app/sharing/sharing.component';"],
    [editor, "const load = () => import('app/sharing-basket.route');"],
    [editor, "type Model = import('app/sharing/sharing.model').SharingInfo;"],
    ['app.routes.ts', "import 'app/sharing/programming-exercise-sharing.service';"],
    ['core/about-us/about-us-data.ts', 'const load = () => import(`../../sharing/sharing.component`);'],
    // Outside the application folder, which the rule takes from the checkout that is linted rather than from the path of the file.
    ['../../../../packages/tum-aet-ui/src/lib/probe/probe.ts', "import '../../../../../src/main/webapp/app/sharing/sharing.model';"],
];
const directRequests = ["http.get('api/core/sharing/config/is-enabled');", 'http.post(`/api/programming/sharing/export?exerciseId=${id}`, callback);'];
const outgoingDependencies = [
    "import { Course } from '../course/shared/entities/course.model';",
    "import 'app/programming/api/../manage/programming-exercise-shared.route';",
    "export * from 'app/exercise/shared/routes/exercise-update-route';",
    "const load = () => import('src/main/webapp/app/admin/features/admin-feature-toggle.component');",
    "import service = require('app/programming/manage/services/programming-exercise.service');",
    "const service = require('app/core/auth/user-route-access-service');",
];
const allowedDependencies = [
    ['app.routes.ts', "import './sharing/sharing.routes';"],
    ['app.routes.ts', "const load = () => import('./sharing-basket.route');"],
    ['sharing-basket.route.ts', "import 'app/sharing/sharing.component';"],
    ['sharing-basket.route.ts', "import 'app/sharing/sharing-course';"],
    [connector, "export type { ProgrammingExerciseImport } from '../programming/api/programming-exercise-extensions';"],
    [connector, "const load = () => import('./sharing-import.route');"],
    [connector, "import 'app/app.constants'; import 'app/foundation/service/alert.service'; import 'app/core/layouts/profiles/shared/profile.service';"],
    [connector, "import { inject } from '@angular/core';"],
];

const cases = [
    ...incomingDependencies,
    ...directRequests.flatMap((source) => [
        [editor, source],
        [connector, source],
    ]),
    ...outgoingDependencies.map((source) => [connector, source]),
    ...allowedDependencies,
].map(([file, source]) => ({ filePath: repositoryPath(file), source }));

// Linted once with the repository's effective configuration, so disabling or overriding the rule also fails these tests.
let results;
beforeAll(() => {
    const diagnostics = lintWithOxlint(cases);
    results = new Map(cases.map(({ filePath, source }, index) => [`${filePath}\n${source}`, diagnostics[index]]));
}, 120_000);

function boundaryErrors(file, code) {
    const diagnostics = results.get(`${repositoryPath(file)}\n${code}`);
    if (!diagnostics) {
        throw new Error(`Add the case to \`cases\`: ${file}: ${code}`);
    }
    // lintWithOxlint fails on a parse error, so every diagnostic here has a rule.
    return diagnostics.filter((diagnostic) => diagnostic.ruleId === ruleId).map((diagnostic) => diagnostic.messageId);
}

describe('optional sharing module boundary', () => {
    it.each(incomingDependencies)('rejects an incoming dependency in %s: %s', (file, source) => {
        expect(boundaryErrors(file, source)).toEqual(['incoming']);
    });

    it.each(directRequests)('rejects a direct request that bypasses the sharing module: %s', (source) => {
        expect(boundaryErrors(editor, source)).toEqual(['endpoint']);
        expect(boundaryErrors(connector, source)).toEqual([]);
    });

    it.each(outgoingDependencies)('rejects a private or unrelated dependency from sharing: %s', (source) => {
        expect(boundaryErrors(connector, source)).toEqual(['outgoing']);
    });

    it.each(allowedDependencies)('allows the public API, shared infrastructure and route wiring in %s: %s', (file, source) => {
        expect(boundaryErrors(file, source)).toEqual([]);
    });
});
