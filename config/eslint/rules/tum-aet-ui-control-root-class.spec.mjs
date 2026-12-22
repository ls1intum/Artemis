import { describe, it, expect } from 'vitest';
import { readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join, resolve } from 'node:path';
import ts from 'typescript';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
// The published files of the installed package: the partially compiled bundles and their type declarations.
const packageRoot = resolve(repoRoot, 'node_modules/@tumaet/ui-angular');

function packageFiles(directory, extension) {
    return readdirSync(resolve(packageRoot, directory))
        .filter((name) => name.endsWith(extension))
        .map((name) => join(packageRoot, directory, name));
}

function propertyOf(objectLiteral, name) {
    return objectLiteral.properties.find((property) => ts.isPropertyAssignment(property) && property.name.getText() === name)?.initializer;
}

// The metadata of every component as the Angular linker reads it: `ɵɵngDeclareComponent({ type, selector, host, providers, ... })`.
function componentDeclarations() {
    return packageFiles('fesm2022', '.mjs').flatMap((path) => {
        const sourceFile = ts.createSourceFile(path, readFileSync(path, 'utf8'), ts.ScriptTarget.Latest, true, ts.ScriptKind.JS);
        const declarations = [];
        const visit = (node) => {
            if (ts.isCallExpression(node) && node.expression.getText().endsWith('ɵɵngDeclareComponent') && ts.isObjectLiteralExpression(node.arguments[0])) {
                const metadata = node.arguments[0];
                const host = propertyOf(metadata, 'host');
                const classAttribute = host && ts.isObjectLiteralExpression(host) ? propertyOf(host, 'classAttribute') : undefined;
                declarations.push({
                    type: propertyOf(metadata, 'type')?.getText(),
                    selector: propertyOf(metadata, 'selector')?.text,
                    classTokens: new Set((classAttribute?.text ?? '').split(/\s+/).filter(Boolean)),
                    providesValueAccessor: propertyOf(metadata, 'providers')?.getText().includes('NG_VALUE_ACCESSOR') ?? false,
                });
            }
            ts.forEachChild(node, visit);
        };
        visit(sourceFile);
        return declarations;
    });
}

// Classes whose declaration implements a forms control interface: the reactive `ControlValueAccessor` or a signal forms control.
function declaredFormControlClasses() {
    return new Set(
        packageFiles('types', '.d.ts').flatMap((path) =>
            [...readFileSync(path, 'utf8').matchAll(/class (\w+)[^{]*\bimplements\b[^{]*\b(?:ControlValueAccessor|FormValueControl|FormCheckboxControl)\b/g)].map(
                (match) => match[1],
            ),
        ),
    );
}

function formControlComponents() {
    const formControlClasses = declaredFormControlClasses();
    return componentDeclarations().filter((component) => component.providesValueAccessor || formControlClasses.has(component.type));
}

describe('TUM AET UI form controls carry their own root class', () => {
    const controls = formControlComponents();

    it('finds the package form controls', () => {
        expect(controls.length, 'components providing NG_VALUE_ACCESSOR or implementing a forms control interface').toBeGreaterThan(5);
        expect(controls.every((control) => control.selector?.startsWith('tumaet-ui-'))).toBe(true);
    });

    it('is what the application stylesheet excludes the controls by', () => {
        const globalStyles = readFileSync(resolve(repoRoot, 'src/main/webapp/content/css/base.css'), 'utf8');

        expect(globalStyles, 'base.css no longer excludes TUM AET UI controls from the JHipster validity accent').toContain(":not([class*='tumaet-ui-'])");
    });

    it.each(controls)('$selector puts its own class on its host', ({ selector, classTokens }) => {
        expect([...classTokens], `${selector} static host class tokens`).toContain(selector);
    });
});
