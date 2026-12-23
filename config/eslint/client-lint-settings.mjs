// Settings shared by the client linters: oxlint.config.mts (TypeScript and JavaScript) and eslint.config.mjs (Angular templates).
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { ICON_PACKAGES } from '../../supporting_scripts/client/fontawesome-icons.mjs';

const repositoryRoot = resolve(import.meta.dirname, '../..');

// Builds `no-restricted-imports` patterns that block importing a sibling client layer
// (e.g. `shared-ui` or `editor`) from another layer — covering both the absolute alias path
// (`app/<layer>/...`) and relative parent-traversal paths (`../<layer>/...`, `../../<layer>/...`, …).
//
// Each relative depth is listed explicitly on purpose: ESLint's minimatch wildcard does NOT
// traverse `..` segments, so a single globstar pattern fails to flag nested imports such as
// `../../shared-ui/foo` (verified). Enumerating depths up to 6 covers every realistic file location
// under `app/foundation/` and `app/shared-ui/`.
export const blockLayerImportPatterns = (layer) => [
    `app/${layer}/**`,
    `../${layer}/**`,
    `../../${layer}/**`,
    `../../../${layer}/**`,
    `../../../../${layer}/**`,
    `../../../../../${layer}/**`,
    `../../../../../../${layer}/**`,
];
// The client is zoneless (`provideZonelessChangeDetection()` in app.config.ts). `NgZone` must never be
// reintroduced: under zoneless it is a `NoopNgZone`, so `run`/`runOutsideAngular`/`runGuarded` are no-ops
// that do NOT schedule change detection — using them creates silent stale-render bugs. This restriction is
// added to every `no-restricted-imports` block (the foundation/ and shared-ui/ blocks override the rule, so
// it must be repeated there to stay airtight).
export const noNgZoneImport = {
    name: '@angular/core',
    importNames: ['NgZone'],
    message:
        'NgZone is forbidden: the client is zoneless (provideZonelessChangeDetection). Drive change detection with signals (signal/computed/effect), markForCheck, afterNextRender, or output emits — NgZone.run/runOutsideAngular are no-ops under zoneless.',
};
// Object copying goes through one choke point: `deepClone` / `cloneWith` / `hydrate` in
// `app/foundation/util/deep-clone.util`. Importing lodash's `cloneDeep` directly bypasses it, which splits the
// codebase between two spellings of the same operation and leaves nowhere to change the implementation later.
// The wrapper itself holds the single sanctioned import (line-level disabled). Like `noNgZoneImport`, this must
// be repeated in every `no-restricted-imports` block, because the foundation/ and shared-ui/ blocks override the
// rule rather than extending it. Companion to `localRules/prefer-deep-clone`.
export const noDirectCloneDeepImports = [
    {
        name: 'lodash-es',
        importNames: ['cloneDeep', 'cloneDeepWith'],
        message: "Import deepClone / cloneWith / hydrate from 'app/foundation/util/deep-clone.util' instead of lodash cloneDeep.",
    },
    {
        name: 'lodash-es/cloneDeep',
        message: "Import deepClone / cloneWith / hydrate from 'app/foundation/util/deep-clone.util' instead of lodash cloneDeep.",
    },
];
// `@tumaet/apollon` (the root entry) is the whole modeling editor: React, Base UI, xyflow and the editor code, about 1.3 MB of raw JavaScript in
// the production bundle. A lazy route that imports a single value from the root loads all of it, even if it never shows a diagram. The model
// helpers that do not need the editor live in the light entry `@tumaet/apollon/model` (a few KB). Types are erased at build time and stay free
// to import from the root. Like `noNgZoneImport`, this must be repeated in every `no-restricted-imports` block of the application, because
// the foundation/ and shared-ui/ blocks override the rule rather than extending it.
export const noApollonModelValueImports = {
    name: '@tumaet/apollon',
    importNames: [
        'importDiagram',
        'UMLDiagramType',
        'getAssessmentNameForArtemis',
        'readModelFromYDoc',
        'writeModelToYDoc',
        'hasModelInYDoc',
        'clearModelFromYDoc',
        'MODEL_DOC_ORIGIN',
    ],
    allowTypeImports: true,
    message:
        "Import the model helpers from '@tumaet/apollon/model': the root entry '@tumaet/apollon' is the whole modeling editor and loads about 1.3 MB of JavaScript with the importing chunk.",
};
// The entry points of TUM AET UI: one per component, listed in the `exports` of the installed package. A bundler that splits code per file loads everything
// that a lazy route takes from the package root, so the client imports from the entry point of each component. Both rules follow the `exports`.
const tumAetUiEntryPoints = Object.keys(JSON.parse(readFileSync(resolve(repositoryRoot, 'node_modules/@tumaet/ui-angular/package.json'), 'utf8')).exports)
    .filter((subpath) => subpath !== '.' && subpath !== './package.json')
    .map((subpath) => `@tumaet/ui-angular/${subpath.slice(2)}`);
const tumAetUiConsumerImportPatterns = [
    {
        regex: '^@tumaet/ui-angular$',
        message:
            'Import from the entry point of the component, for example @tumaet/ui-angular/button, not from the package root: the root pulls the code of every component into the bundle.',
    },
    {
        group: ['@tumaet/ui-angular/**', ...tumAetUiEntryPoints.map((entryPoint) => `!${entryPoint}`)],
        message: 'Import from an entry point of TUM AET UI (@tumaet/ui-angular/<component>), not from a package-internal path.',
    },
];
// FontAwesome icons: one module per icon, for the same reason as the entry points of TUM AET UI. The root of an icon package is one file with all icons, so
// everything that any lazy route takes from it is part of the first download. The migration script rewrites the imports; the Angular build maps
// `@fortawesome/<package>/<icon>` to a generated ES module (see supporting_scripts/client/fontawesome-icons.mjs).
const fontAwesomeIconImportPatterns = ICON_PACKAGES.map((packageName) => ({
    regex: `^@fortawesome/${packageName}$`,
    message: `Import an icon from its own module, for example import { faTrash } from '@fortawesome/${packageName}/faTrash', not from the package root. Run node supporting_scripts/client/migrate-fontawesome-imports.mjs to rewrite imports.`,
}));
// The restrictions on packages that every client block repeats (the foundation/ and shared-ui/ blocks override the rule rather than extending it).
export const clientPackageImportPatterns = [...tumAetUiConsumerImportPatterns, ...fontAwesomeIconImportPatterns];
// The client modules, all of which use TUM AET UI and Tailwind. Bootstrap, ng-bootstrap and PrimeNG are removed from the
// client; every lock in oxlint.config.mts and eslint.config.mjs is generated from this list and keeps them out:
// the Bootstrap class rules for external and inline templates, the Bootstrap classes built in code, and the
// ban on importing PrimeNG or ng-bootstrap. config/stylelint/stylelint.config.json names the same modules for SCSS, and
// the `migration-source-coverage` test keeps both lists and the `@source` entries of tailwind.css consistent.
const migratedModules = [
    'account',
    'admin',
    'aiworker',
    'assessment',
    'atlas',
    'calendar',
    'communication',
    'core',
    'course',
    'editor',
    'exam',
    'exercise',
    'fileupload',
    'foundation',
    'hyperion',
    'iris',
    'lecture',
    'localci',
    'localvc',
    'logos',
    'lti',
    'metis',
    'modeling',
    'notification',
    'plagiarism',
    'presentation',
    'programming',
    'quiz',
    'sandbox',
    'shared',
    'shared-ui',
    'sharing',
    'text',
    'tutorialgroup',
    'videosource',
];
// Components that are migrated although the rest of their module is not. They get the same locks as a module.
const migratedComponentFolders = [];
export const migratedFolders = (extension) => [...migratedModules, ...migratedComponentFolders].map((folder) => `src/main/webapp/app/${folder}/**/*.${extension}`);
export const legacyUiLibraryImportPattern = {
    group: ['primeng', 'primeng/**', '@ng-bootstrap/**', 'bootstrap', 'bootstrap/**'],
    message:
        'The client uses TUM AET UI (@tumaet/ui-angular) and Tailwind. PrimeNG, ng-bootstrap and Bootstrap are removed and must not be imported; host dialogs declaratively in tumaet-ui-dialog.',
};
