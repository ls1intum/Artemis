import { globSync, readFileSync, readdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import postcss from 'postcss';
import ts from 'typescript';
import { BindingType, parseTemplate, TmplAstRecursiveVisitor, tmplAstVisitAll } from '@angular/compiler';
import { describe, expect, it } from 'vitest';

// How Artemis integrates TUM AET UI: its templates, styles, theme overrides and translations. The package itself is tested in its own
// repository (ls1intum/tum-aet-ui-angular); what is read from it here comes from the published files of the installed version.
const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
const angularWorkspace = JSON.parse(readFileSync(resolve(repoRoot, 'angular.json'), 'utf8'));
const artemisTranslatorSource = readFileSync(resolve(repoRoot, 'src/main/webapp/app/shared-ui/tum-aet-ui-integration/artemis-tumaet-ui-translator.ts'), 'utf8');
const artemisExternalTemplates = globSync('src/main/webapp/**/*.html', { cwd: repoRoot }).map((file) => ({
    file,
    lineOffset: 0,
    source: readFileSync(resolve(repoRoot, file), 'utf8'),
}));
const packageRoot = resolve(repoRoot, 'node_modules/@tumaet/ui-angular');
const packageManifest = JSON.parse(readFileSync(resolve(packageRoot, 'package.json'), 'utf8'));
const publishedFiles = (directory, extension) =>
    readdirSync(resolve(packageRoot, directory))
        .filter((name) => name.endsWith(extension))
        .map((name) => readFileSync(resolve(packageRoot, directory, name), 'utf8'));
// The complete stylesheet and the component styles, which the partially compiled bundles embed.
const packageStyles = [readFileSync(resolve(packageRoot, 'styles.css'), 'utf8'), ...publishedFiles('fesm2022', '.mjs')].join('\n');
const packageTypes = publishedFiles('types', '.d.ts').join('\n');
const hostTailwind = readFileSync(resolve(repoRoot, 'src/main/webapp/tailwind.css'), 'utf8');
const hostGlobalStyles = globSync('src/main/webapp/content/css/*.css', { cwd: repoRoot })
    .map((file) => readFileSync(resolve(repoRoot, file), 'utf8'))
    .join('\n');

function relativeLuminance(color) {
    const channels = cssColorChannels(color).map((value) => {
        return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
}

function cssColorChannels(color) {
    if (color.startsWith('#')) {
        const normalized = color.length === 4 ? `#${[...color.slice(1)].map((channel) => channel.repeat(2)).join('')}` : color;
        return normalized
            .slice(1)
            .match(/.{2}/g)
            .map((channel) => Number.parseInt(channel, 16) / 255);
    }
    const match = /^rgb\(([\d.]+)%?,\s*([\d.]+)%?,\s*([\d.]+)%?\)$/.exec(color);
    if (!match) {
        throw new Error(`Unsupported CSS color: ${color}`);
    }
    const percentage = color.includes('%');
    return match.slice(1).map((channel) => Number.parseFloat(channel) / (percentage ? 100 : 255));
}

function mixColors(first, second, firstWeight) {
    return cssColorChannels(first).map((channel, index) => channel * firstWeight + cssColorChannels(second)[index] * (1 - firstWeight));
}

function relativeLuminanceChannels(channels) {
    const linear = channels.map((value) => {
        return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2];
}

function contrastRatio(first, second) {
    const firstLuminance = Array.isArray(first) ? relativeLuminanceChannels(first) : relativeLuminance(first);
    const secondLuminance = Array.isArray(second) ? relativeLuminanceChannels(second) : relativeLuminance(second);
    const lighter = Math.max(firstLuminance, secondLuminance);
    const darker = Math.min(firstLuminance, secondLuminance);
    return (lighter + 0.05) / (darker + 0.05);
}

/** The tokens of an Artemis theme as the browser resolves them: light.css, for the dark theme overridden by dark.css. */
function themeProperties(theme) {
    const declared = {};
    for (const file of theme === 'dark' ? ['light.css', 'dark.css'] : ['light.css']) {
        postcss.parse(readFileSync(resolve(repoRoot, 'src/main/webapp/content/css/themes', file), 'utf8')).walkDecls(/^--/, (declaration) => {
            declared[declaration.prop] = declaration.value;
        });
    }
    const resolved = (value, depth = 0) =>
        depth > 20 ? value : value.replace(/var\((--[\w-]+)\)/g, (reference, name) => (name in declared ? resolved(declared[name], depth + 1) : reference));
    return Object.fromEntries(Object.entries(declared).map(([name, value]) => [name, resolved(value)]));
}

function stringRecord(source, variableName) {
    const sourceFile = ts.createSourceFile('source.ts', source, ts.ScriptTarget.Latest, true);
    const declaration = sourceFile.statements
        .filter(ts.isVariableStatement)
        .flatMap((statement) => [...statement.declarationList.declarations])
        .find((candidate) => ts.isIdentifier(candidate.name) && candidate.name.text === variableName);
    let initializer = declaration?.initializer;
    while (initializer && (ts.isAsExpression(initializer) || ts.isSatisfiesExpression(initializer) || ts.isParenthesizedExpression(initializer))) {
        initializer = initializer.expression;
    }
    if (!initializer || !ts.isObjectLiteralExpression(initializer)) {
        throw new Error(`${variableName} must be an object literal`);
    }
    return Object.fromEntries(
        initializer.properties.map((property) => {
            if (!ts.isPropertyAssignment(property) || (!ts.isStringLiteral(property.name) && !ts.isIdentifier(property.name)) || !ts.isStringLiteral(property.initializer)) {
                throw new Error(`${variableName} must contain only string literal entries`);
            }
            return [property.name.text, property.initializer.text];
        }),
    );
}

function hasTranslation(catalog, key) {
    const translation = key.split('.').reduce((value, segment) => value?.[segment], catalog);
    return typeof translation === 'string';
}

function inlineTemplates(file, source) {
    const sourceFile = ts.createSourceFile(file, source, ts.ScriptTarget.Latest, true);
    const templates = [];

    function visit(node) {
        if (ts.isPropertyAssignment(node) && (ts.isIdentifier(node.name) || ts.isStringLiteral(node.name)) && node.name.text === 'template') {
            if (!ts.isStringLiteralLike(node.initializer)) {
                throw new Error(`${file}: inline Angular templates must be static string literals`);
            }
            templates.push({
                file,
                lineOffset: sourceFile.getLineAndCharacterOfPosition(node.initializer.getStart(sourceFile)).line,
                source: node.initializer.text,
            });
        }
        ts.forEachChild(node, visit);
    }

    visit(sourceFile);
    return templates;
}

const artemisInlineTemplates = globSync('src/main/webapp/**/*.ts', { cwd: repoRoot })
    .filter((file) => !file.endsWith('.spec.ts'))
    .flatMap((file) => {
        const source = readFileSync(resolve(repoRoot, file), 'utf8');
        return source.includes('<tumaet-ui-') ? inlineTemplates(file, source) : [];
    });
const artemisTemplates = [...artemisExternalTemplates, ...artemisInlineTemplates].filter(({ source }) => source.includes('<tumaet-ui-'));

const removedOutputBindings = new Set(['completeMethod', 'onSelect', 'onUnselect', 'onChange', 'onRemove', 'parseValidChange', 'onShow', 'onHide', 'onClick']);

class RemovedOutputBindingVisitor extends TmplAstRecursiveVisitor {
    constructor(file, lineOffset, violations) {
        super();
        this.file = file;
        this.lineOffset = lineOffset;
        this.violations = violations;
    }

    visitElement(element) {
        if (element.name.startsWith('tumaet-ui-')) {
            for (const output of element.outputs.filter(({ name }) => removedOutputBindings.has(name))) {
                this.violations.push(`${this.file}:${this.lineOffset + output.sourceSpan.start.line + 1}: ${element.name} (${output.name})`);
            }
        }
        return super.visitElement(element);
    }
}

function removedOutputBindingViolations(templates) {
    const violations = [];
    for (const { file, lineOffset, source } of templates) {
        const parsed = parseTemplate(source, file);
        if (parsed.errors?.length) {
            throw new Error(parsed.errors.map((error) => `${file}: ${error}`).join('\n'));
        }
        tmplAstVisitAll(new RemovedOutputBindingVisitor(file, lineOffset, violations), parsed.nodes);
    }
    return violations;
}

class DialogStyleVisitor extends TmplAstRecursiveVisitor {
    constructor(file, lineOffset, violations) {
        super();
        this.file = file;
        this.lineOffset = lineOffset;
        this.violations = violations;
    }

    visitElement(element) {
        if (element.name === 'tumaet-ui-dialog') {
            for (const attribute of [
                ...element.attributes.filter(({ name }) => name === 'style' || name === 'styleClass'),
                ...element.inputs.filter(({ name, type }) => name === 'style' || name === 'styleClass' || type === BindingType.Style),
            ]) {
                this.violations.push(`${this.file}:${this.lineOffset + attribute.sourceSpan.start.line + 1}: ${attribute.name}`);
            }
        }
        return super.visitElement(element);
    }
}

function dialogStyleViolations(templates) {
    const violations = [];
    for (const { file, lineOffset, source } of templates) {
        const parsed = parseTemplate(source, file);
        if (parsed.errors?.length) {
            throw new Error(parsed.errors.map((error) => `${file}: ${error}`).join('\n'));
        }
        tmplAstVisitAll(new DialogStyleVisitor(file, lineOffset, violations), parsed.nodes);
    }
    return violations;
}

/** The translation keys of the installed package: the keys of its default English catalog, as its type declarations list them. */
function packageTranslationKeys() {
    const catalog = /declare const TUM_AET_UI_DEFAULT_TRANSLATIONS: \{\n(.*?)\n\};/s.exec(packageTypes)?.[1];
    if (!catalog) {
        throw new Error('The installed @tumaet/ui-angular does not declare TUM_AET_UI_DEFAULT_TRANSLATIONS');
    }
    return [...catalog.matchAll(/readonly '(tumAetUi\.[^']+)'/g)].map((match) => match[1]).sort();
}

describe('@tumaet/ui-angular integration contract', () => {
    it('rejects removed package output bindings in Artemis templates', () => {
        expect(removedOutputBindingViolations(artemisTemplates)).toEqual([]);
        expect(removedOutputBindingViolations([{ file: 'fixture.html', lineOffset: 0, source: '<tumaet-ui-checkbox (onChange)="save()" />' }])).toEqual([
            'fixture.html:1: tumaet-ui-checkbox (onChange)',
        ]);
    });

    it('uses semantic dialog sizes instead of host styling', () => {
        expect(dialogStyleViolations(artemisTemplates)).toEqual([]);
        expect(
            dialogStyleViolations([
                { file: 'fixture.html', lineOffset: 0, source: '<tumaet-ui-dialog [style]="{ width: \'40rem\' }" />' },
                { file: 'fixture.html', lineOffset: 1, source: '<tumaet-ui-dialog [style.width]="\'40rem\'" />' },
            ]),
        ).toEqual(['fixture.html:1: style', 'fixture.html:2: width']);
    });

    it('loads the complete package stylesheet after host styles', () => {
        const styles = angularWorkspace.projects.artemis.architect.build.options.styles;
        const packageStylesheet = '@tumaet/ui-angular/styles.css';
        const packageTheme = '@tumaet/ui-angular/themes.css';

        expect(styles.filter((style) => style === packageStylesheet)).toHaveLength(1);
        expect(packageManifest.exports['./styles.css'], 'the installed package must publish the stylesheet that angular.json loads').toBe('./styles.css');
        expect(styles).not.toContain(packageTheme);
        expect(hostTailwind).not.toContain(packageTheme);
        expect(styles.indexOf(packageStylesheet)).toBeGreaterThan(styles.indexOf('src/main/webapp/content/css/application.css'));
        expect(styles.indexOf(packageStylesheet)).toBeGreaterThan(styles.indexOf('src/main/webapp/tailwind.css'));
    });

    it('does not override package table borders globally', () => {
        expect(hostGlobalStyles).not.toMatch(/th\s*{[^}]*border-bottom-color:\s*inherit\s*!important/s);
    });

    it('limits Artemis to intentional overrides of the package theme', () => {
        const packageProperties = [...new Set([...packageStyles.matchAll(/--tumaet-ui-[\w-]+/g)].map((match) => match[0]))].sort();
        const hostPropertyNames = [];
        postcss.parse(hostTailwind).walkDecls(/^--tumaet-ui-/, (declaration) => {
            hostPropertyNames.push(declaration.prop);
        });
        const hostProperties = [...new Set(hostPropertyNames)].sort();

        expect(hostProperties).toEqual(
            [
                '--tumaet-ui-accent-color',
                '--tumaet-ui-button-contrast-foreground',
                '--tumaet-ui-button-focus-color',
                '--tumaet-ui-button-success-background',
                '--tumaet-ui-button-success-contrast',
                '--tumaet-ui-content-background',
                '--tumaet-ui-control-background',
                '--tumaet-ui-control-border-color',
                '--tumaet-ui-control-border-hover-color',
                '--tumaet-ui-contrast-color',
                '--tumaet-ui-disabled-background',
                '--tumaet-ui-disabled-color',
                '--tumaet-ui-focus-color',
                '--tumaet-ui-font-family',
                '--tumaet-ui-font-size-base',
                '--tumaet-ui-font-size-xl',
                '--tumaet-ui-line-height-base',
                '--tumaet-ui-line-height-xl',
                '--tumaet-ui-muted-color',
                '--tumaet-ui-overlay-background',
                '--tumaet-ui-primary-color',
                '--tumaet-ui-primary-contrast-color',
                '--tumaet-ui-state-danger',
                '--tumaet-ui-state-danger-contrast',
                '--tumaet-ui-state-danger-foreground',
                '--tumaet-ui-state-info',
                '--tumaet-ui-state-info-contrast',
                '--tumaet-ui-state-info-foreground',
                '--tumaet-ui-state-success',
                '--tumaet-ui-state-success-contrast',
                '--tumaet-ui-state-success-foreground',
                '--tumaet-ui-state-warning',
                '--tumaet-ui-state-warning-contrast',
                '--tumaet-ui-state-warning-foreground',
                '--tumaet-ui-tooltip-background',
                '--tumaet-ui-tooltip-color',
                '--tumaet-ui-text-color',
            ].sort(),
        );
        expect(
            hostProperties.filter((property) => !packageProperties.includes(property)),
            'Artemis overrides a property that the installed package does not use',
        ).toEqual([]);
        expect(hostTailwind).toMatch(/:root\s*{[^}]*color-scheme:\s*light;/s);
        expect(hostTailwind).toMatch(/\[data-theme='dark']\s*{[^}]*color-scheme:\s*dark;/s);
        expect(hostTailwind).toMatch(/:root\s*{[^}]*--tumaet-ui-state-danger:\s*var\(--danger\)/s);
        expect(hostTailwind).toMatch(/:root\s*{[^}]*--tumaet-ui-state-danger-contrast:\s*var\(--white\)/s);
        expect(hostTailwind).toMatch(/:root\s*{[^}]*--tumaet-ui-state-danger-foreground:\s*var\(--artemis-alert-danger-color\)/s);
        for (const [packageToken, artemisToken] of [
            ['control-background', 'control-background'],
            ['control-border-color', 'control-border'],
            ['control-border-hover-color', 'control-border-hover'],
            ['text-color', 'control-color'],
            ['muted-color', 'control-muted'],
            ['disabled-background', 'control-disabled-background'],
            ['disabled-color', 'control-disabled-color'],
        ]) {
            expect(hostTailwind).toMatch(new RegExp(`:root\\s*\\{[^}]*--tumaet-ui-${packageToken}:\\s*var\\(--artemis-${artemisToken}\\)`, 's'));
        }
        for (const state of ['success', 'warning', 'info']) {
            expect(hostTailwind).toMatch(new RegExp(`:root\\s*\\{[^}]*--tumaet-ui-state-${state}:\\s*var\\(--${state}\\)`, 's'));
            expect(hostTailwind).toMatch(new RegExp(`:root\\s*\\{[^}]*--tumaet-ui-state-${state}-contrast:\\s*var\\(--black\\)`, 's'));
            expect(hostTailwind).toMatch(new RegExp(`:root\\s*\\{[^}]*--tumaet-ui-state-${state}-foreground:\\s*var\\(--artemis-alert-${state}-color\\)`, 's'));
        }
        for (const state of ['danger', 'success', 'warning', 'info']) {
            expect(hostTailwind).toMatch(new RegExp(`\\[data-theme='dark'\\]\\s*\\{[^}]*--tumaet-ui-state-${state}:\\s*var\\(--artemis-alert-${state}-color\\)`, 's'));
            expect(hostTailwind).toMatch(
                new RegExp(`\\[data-theme='dark'\\]\\s*\\{[^}]*--tumaet-ui-state-${state}-contrast:\\s*var\\(--artemis-alert-${state}-background\\)`, 's'),
            );
        }
    });

    it.each(['light', 'dark'])('keeps %s Artemis filled, alert, and tinted state colors readable', (theme) => {
        const properties = themeProperties(theme);

        if (theme === 'light') {
            for (const [state, contrast] of [
                ['danger', '#fff'],
                ['success', '#000'],
                ['warning', '#000'],
                ['info', '#000'],
            ]) {
                expect(contrastRatio(properties[`--${state}`], contrast), `light: filled ${state}`).toBeGreaterThanOrEqual(4.5);
            }
        }

        for (const state of ['danger', 'success', 'warning', 'info']) {
            const color = properties[`--artemis-alert-${state}-color`];
            const contrast = properties[`--artemis-alert-${state}-background`];
            const tagBackground = mixColors(color, properties['--module-bg'], 0.2);
            expect(contrastRatio(color, contrast), `${theme}: filled ${state}`).toBeGreaterThanOrEqual(4.5);
            expect(contrastRatio(color, tagBackground), `${theme}: tinted ${state}`).toBeGreaterThanOrEqual(4.5);
        }
    });

    it('maps every package translation to an existing Artemis translation in each locale', () => {
        const mappings = stringRecord(artemisTranslatorSource, 'ARTEMIS_TRANSLATION_KEYS');
        const missing = ['en', 'de'].flatMap((locale) => {
            const catalogs = globSync(`src/main/webapp/i18n/${locale}/*.json`, { cwd: repoRoot }).map((file) => JSON.parse(readFileSync(resolve(repoRoot, file), 'utf8')));
            return Object.entries(mappings)
                .filter(([, target]) => !catalogs.some((catalog) => hasTranslation(catalog, target)))
                .map(([source, target]) => `${locale}: ${source} -> ${target}`);
        });

        expect(missing).toEqual([]);
        // The type check enforces the same through `satisfies Record<TumAetUiTranslationKey, string>`; this names the missing keys.
        expect(Object.keys(mappings).sort()).toEqual(packageTranslationKeys());
    });
});
