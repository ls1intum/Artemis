/**
 * Forbids calling a method named `addCommand`, which in the client is Monaco's `editor.addCommand`.
 *
 * `editor.addCommand` registers the command in Monaco's process-global CommandsRegistry, whose handler keeps a reference to the
 * editor. Disposing the editor does not remove it, so the editor and its whole DOM subtree leak (see PR #12976). Use
 * `editor.addAction`, which returns a disposable: store it and dispose it on destroy.
 */
export default {
    meta: {
        type: 'problem',
        docs: { description: 'Forbid Monaco editor.addCommand, which leaks the editor through the process-global command registry.' },
        messages: {
            noAddCommand:
                'Do not use editor.addCommand (it leaks the editor via Monaco’s process-global command registry). Use editor.addAction, store the returned disposable, and dispose it on destroy.',
        },
        schema: [],
    },
    create(context) {
        return {
            CallExpression(node) {
                const callee = node.callee;
                if (callee.type === 'MemberExpression' && callee.property.type === 'Identifier' && callee.property.name === 'addCommand') {
                    context.report({ node, messageId: 'noAddCommand' });
                }
            },
        };
    },
};
