import { dirname, relative, resolve, sep } from 'node:path';

const APP_FOLDER = `${sep}src${sep}main${sep}webapp${sep}app`;
const basketRoute = 'sharing-basket.route';
const routeImports = new Map([
    ['app.routes', new Set(['sharing/sharing.routes', basketRoute])],
    [basketRoute, new Set(['sharing/sharing.component', 'sharing/sharing-course'])],
]);

// The application folder that contains the linted file, so the rule does not depend on where the repository is checked out.
function appFolder(filename) {
    const index = resolve(filename).lastIndexOf(APP_FOLDER + sep);
    return index < 0 ? resolve(import.meta.dirname, '../../../src/main/webapp/app') : resolve(filename).slice(0, index + APP_FOLDER.length);
}

// Compare destinations, so aliases and relative paths enforce the same boundary.
function appPath(app, filename) {
    return relative(app, filename)
        .split(sep)
        .join('/')
        .replace(/\.[cm]?[jt]s$/, '');
}

function importPath(app, specifier, filename) {
    if (specifier.startsWith('app/')) return appPath(app, resolve(app, specifier.slice(4)));
    if (specifier.startsWith('src/')) return appPath(app, resolve(app, '../../..', specifier.slice(4)));
    if (specifier.startsWith('.') || specifier.startsWith('/')) return appPath(app, resolve(dirname(filename), specifier));
    return undefined;
}

export default {
    meta: {
        type: 'problem',
        schema: [],
        messages: {
            endpoint: 'Sharing owns requests to its CodeAbility endpoints. Use the optional action supplied by the application routes.',
            incoming: 'Only the application routes may wire the optional sharing feature. Consume a programming API extension point instead.',
            outgoing: 'Sharing may import its own code, the public programming API, and shared application infrastructure.',
        },
    },
    create(context) {
        const app = appFolder(context.filename);
        const source = appPath(app, context.filename);
        const inSharing = source.startsWith('sharing/');
        function check(node) {
            const specifier = node?.type === 'TemplateLiteral' && node.expressions.length === 0 ? node.quasis[0].value.cooked : node?.value;
            if (typeof specifier !== 'string') return;
            const target = importPath(app, specifier, context.filename);
            if (target === undefined) return;
            if (inSharing) {
                if (
                    target.startsWith('sharing/') ||
                    target.startsWith('programming/api/') ||
                    target.startsWith('foundation/') ||
                    target === 'app.constants' ||
                    target === 'core/layouts/profiles/shared/profile.service'
                ) {
                    return;
                }
                context.report({ node, messageId: 'outgoing' });
            } else if ((target === 'sharing' || target.startsWith('sharing/') || target === basketRoute) && !routeImports.get(source)?.has(target)) {
                context.report({ node, messageId: 'incoming' });
            }
        }
        function checkEndpoint(node, value) {
            if (!inSharing && typeof value === 'string' && /^\/?api\/(?:core|programming)\/sharing(?:[/?#]|$)/.test(value)) {
                context.report({ node, messageId: 'endpoint' });
            }
        }
        return {
            Literal: (node) => checkEndpoint(node, node.value),
            TemplateElement: (node) => checkEndpoint(node, node.value.cooked),
            'ImportDeclaration, ExportAllDeclaration, ExportNamedDeclaration, ImportExpression, TSImportType': (node) => check(node.source),
            TSExternalModuleReference: (node) => check(node.expression),
            'CallExpression[callee.name="require"]': (node) => check(node.arguments[0]),
        };
    },
};
