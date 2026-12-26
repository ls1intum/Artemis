import { describe, it } from 'vitest';
import rule from './no-monaco-add-command.mjs';
import { createTypeScriptRuleTester } from './rule-tester.mjs';

const ruleTester = createTypeScriptRuleTester();

const error = { messageId: 'noAddCommand' };

describe('no-monaco-add-command', () => {
    it('accepts addAction and other calls', () => {
        ruleTester.run('no-monaco-add-command', rule, {
            valid: [
                { code: `this.disposables.push(editor.addAction({ id: 'save', label: 'Save', run: () => this.save() }));` },
                { code: `addCommand(1, () => {});` },
                { code: `editor.addCommands(1); const command = editor.addCommand;` },
            ],
            invalid: [],
        });
    });

    it('rejects editor.addCommand in every call form', () => {
        ruleTester.run('no-monaco-add-command', rule, {
            valid: [],
            invalid: [
                { code: `editor.addCommand(KeyCode.Enter, () => this.submit());`, errors: [error] },
                { code: `this.editor?.addCommand(KeyCode.Enter, () => {});`, errors: [error] },
                { code: `this.getEditor().addCommand(1, run, '');`, errors: [error] },
            ],
        });
    });
});
