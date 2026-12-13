import { beforeAll, describe, expect, it } from 'vitest';
import { lintWithOxlint } from './lint-with-oxlint.mjs';

const picker = 'src/main/webapp/app/iris/overview/context-selection/context-selection.component.ts';
const otherMigratedFiles = [
    'src/main/webapp/app/iris/overview/context-selection/iris-context.util.ts',
    'src/main/webapp/app/iris/overview/context-selection/iris-context-switch-divider.component.ts',
    'src/main/webapp/app/exam/overview/exam-navigation-sidebar/exam-navigation-sidebar.component.ts',
];
const bannedImports = [
    'import * as dependency from "primeng";',
    'import * as dependency from "primeng/button";',
    'import * as dependency from "primeng/select/internal";',
    'import * as dependency from "@ng-bootstrap/ng-bootstrap";',
    'import * as dependency from "bootstrap";',
    'import * as dependency from "bootstrap/js/dist/modal";',
    'import * as dependency from "dayjs";',
    'import * as dependency from "lodash";',
    'import { NgZone } from "@angular/core";',
    'import { cloneDeep } from "lodash-es";',
    'import { cloneDeepWith } from "lodash-es";',
    'import * as dependency from "lodash-es/cloneDeep";',
    'import * as dependency from "@tumaet/ui-angular/internal";',
];

const selectFallback = 'import { SelectModule } from "primeng/select";';
const tumAetUiRootAndUnknownEntryPoints = [
    'import { TumAetUiChipComponent } from "@tumaet/ui-angular";',
    'import { TumAetUiChipComponent } from "@tumaet/ui-angular/chip/index";',
    'import * as dependency from "@tumaet/ui-angular/unknown";',
];
// The foundation/ and shared-ui/ blocks of the configuration override the rule, so each of them has to repeat the restriction.
const iconRestrictedFiles = [
    picker,
    ...otherMigratedFiles,
    'src/main/webapp/app/foundation/service/alert.service.ts',
    'src/main/webapp/app/shared-ui/delete-dialog/service/delete-dialog.service.ts',
    'src/main/webapp/app/core/navbar/navbar.component.ts',
];
const iconPackageRoots = [
    'import { faTrash } from "@fortawesome/free-solid-svg-icons";',
    'import { faCircle } from "@fortawesome/free-regular-svg-icons";',
    'import * as icons from "@fortawesome/free-solid-svg-icons";',
];
const allowedIconImports = [
    'import { faTrash } from "@fortawesome/free-solid-svg-icons/faTrash";',
    'import { faCircle } from "@fortawesome/free-regular-svg-icons/faCircle";',
    'import { IconDefinition } from "@fortawesome/fontawesome-svg-core";',
    'import { FaIconComponent } from "@fortawesome/angular-fontawesome";',
];
const kitSpec = 'packages/tum-aet-ui/src/lib/button/tumaet-ui-button.component.spec.ts';
const kitSpecRestrictedImports = [
    'import * as dependency from "lodash";',
    'import { NgZone } from "@angular/core";',
    'import { TumAetUiButtonComponent } from "@tumaet/ui-angular";',
];
const publicImports = [
    'import { TumAetUiChipComponent } from "@tumaet/ui-angular/chip";',
    'import { Component } from "@angular/core";',
    'import dayjs from "dayjs/esm";',
    'import { debounce } from "lodash-es";',
];

// The layer rules of foundation/ and shared-ui/ must survive the migrated-modules block, which also restricts imports there.
const layeredFiles = {
    'src/main/webapp/app/foundation/util/probe.util.ts': ['import { x } from "app/shared-ui/probe";', 'import { x } from "app/editor/probe";'],
    'src/main/webapp/app/shared-ui/form/title-channel-name/probe.component.ts': ['import { x } from "app/editor/probe";', 'import { x } from "../../../editor/probe";'],
    'src/main/webapp/app/shared-ui/components/probe.component.ts': ['import { x } from "app/editor/probe";'],
};
const layeredLegacyImports = ['import { ButtonModule } from "primeng/button";', 'import { NgbModal } from "@ng-bootstrap/ng-bootstrap";'];
const layeredSpecs = ['src/main/webapp/app/foundation/util/probe.util.spec.ts', 'src/main/webapp/app/shared-ui/components/probe.component.spec.ts'];

const cross = (files, sources) => files.flatMap((filePath) => sources.map((source) => ({ filePath, source })));
const cases = [
    ...cross([picker, ...otherMigratedFiles], [selectFallback, ...bannedImports, ...tumAetUiRootAndUnknownEntryPoints, ...publicImports]),
    ...cross(iconRestrictedFiles, [...iconPackageRoots, ...allowedIconImports]),
    ...cross([kitSpec], ['import { faTrash } from "@fortawesome/free-solid-svg-icons";', ...kitSpecRestrictedImports]),
    ...Object.entries(layeredFiles).flatMap(([filePath, sources]) => cross([filePath], [...sources, ...layeredLegacyImports])),
    ...cross(layeredSpecs, ['import { x } from "app/editor/probe";', ...layeredLegacyImports]),
];

// Linted once with the effective configuration after all overrides; each test reads its cases.
let results;
beforeAll(() => {
    const diagnostics = lintWithOxlint(cases);
    results = new Map(cases.map(({ filePath, source }, index) => [`${filePath}\n${source}`, diagnostics[index].filter(({ ruleId }) => ruleId === 'no-restricted-imports')]));
}, 120_000);

function importErrors(filePath, source) {
    const errors = results.get(`${filePath}\n${source}`);
    if (!errors) {
        throw new Error(`Add the case to \`cases\`: ${filePath}: ${source}`);
    }
    return errors;
}

describe('migrated client import restrictions', () => {
    it('bans the former PrimeNG select fallback in the migrated context picker', () => {
        expect(importErrors(picker, selectFallback)).toHaveLength(1);
    });

    it.each([picker, ...otherMigratedFiles])('retains every other import ban for %s', (filePath) => {
        for (const source of bannedImports) {
            const errors = importErrors(filePath, source);
            expect(errors, `${filePath}: ${source}`).toHaveLength(1);
            expect(errors[0]).toMatchObject({ ruleId: 'no-restricted-imports', severity: 2 });
        }
    });

    it.each(otherMigratedFiles)('does not allow the PrimeNG select fallback in %s', (filePath) => {
        expect(importErrors(filePath, selectFallback)).toHaveLength(1);
    });

    it.each([picker, ...otherMigratedFiles])('rejects the package root and an unknown entry point of TUM AET UI in %s', (filePath) => {
        for (const source of tumAetUiRootAndUnknownEntryPoints) {
            const errors = importErrors(filePath, source);
            expect(errors, `${filePath}: ${source}`).toHaveLength(1);
            expect(errors[0]).toMatchObject({ ruleId: 'no-restricted-imports', severity: 2 });
        }
    });

    it.each(iconRestrictedFiles)('rejects the root of an icon package in %s, where one module per icon is imported', (filePath) => {
        for (const source of iconPackageRoots) {
            const errors = importErrors(filePath, source);
            expect(errors, `${filePath}: ${source}`).toHaveLength(1);
            expect(errors[0]).toMatchObject({ ruleId: 'no-restricted-imports', severity: 2 });
            expect(errors[0].message).toContain('from its own module');
        }
    });

    it('lets the specs of TUM AET UI import icons from the package root, as the kit does, and keeps the other restrictions there', () => {
        expect(importErrors(kitSpec, 'import { faTrash } from "@fortawesome/free-solid-svg-icons";')).toEqual([]);
        for (const source of kitSpecRestrictedImports) {
            expect(importErrors(kitSpec, source), source).toHaveLength(1);
        }
    });

    it.each(iconRestrictedFiles)('allows an icon from its own module and the other FontAwesome packages in %s', (filePath) => {
        for (const source of allowedIconImports) {
            expect(importErrors(filePath, source), `${filePath}: ${source}`).toEqual([]);
        }
    });

    it.each([picker, ...otherMigratedFiles])('keeps supported public imports available in %s', (filePath) => {
        for (const source of publicImports) {
            expect(importErrors(filePath, source)).toEqual([]);
        }
    });

    it.each(Object.keys(layeredFiles))('keeps the layer restrictions and the ban on removed UI libraries in %s', (filePath) => {
        for (const source of [...layeredFiles[filePath], ...layeredLegacyImports]) {
            expect(importErrors(filePath, source), `${filePath}: ${source}`).toHaveLength(1);
        }
    });

    it.each(layeredSpecs)('lets the spec %s import from upper layers but not the removed UI libraries', (filePath) => {
        expect(importErrors(filePath, 'import { x } from "app/editor/probe";')).toEqual([]);
        for (const source of layeredLegacyImports) {
            expect(importErrors(filePath, source), `${filePath}: ${source}`).toHaveLength(1);
        }
    });
});
