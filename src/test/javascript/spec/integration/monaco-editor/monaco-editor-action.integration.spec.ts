import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MonacoEditorComponent } from 'app/editor/monaco-editor/monaco-editor.component';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { BoldAction } from 'app/editor/monaco-editor/model/actions/bold.action';
import { TextEditorAction } from 'app/editor/monaco-editor/model/actions/text-editor-action.model';
import { ItalicAction } from 'app/editor/monaco-editor/model/actions/italic.action';
import { CodeAction } from 'app/editor/monaco-editor/model/actions/code.action';
import { ColorAction } from 'app/editor/monaco-editor/model/actions/color.action';
import { UnderlineAction } from 'app/editor/monaco-editor/model/actions/underline.action';
import { CodeBlockAction } from 'app/editor/monaco-editor/model/actions/code-block.action';
import { FormulaAction } from 'app/editor/monaco-editor/model/actions/formula.action';
import { QuoteAction } from 'app/editor/monaco-editor/model/actions/quote.action';
import { FullscreenAction } from 'app/editor/monaco-editor/model/actions/fullscreen.action';
import * as FullscreenUtil from 'app/foundation/util/fullscreen.util';
import { TaskAction } from 'app/editor/monaco-editor/model/actions/task.action';
import { TestCaseAction } from 'app/editor/monaco-editor/model/actions/test-case.action';
import { HeadingAction } from 'app/editor/monaco-editor/model/actions/heading.action';
import { UrlAction } from 'app/editor/monaco-editor/model/actions/url.action';
import { AttachmentAction } from 'app/editor/monaco-editor/model/actions/attachment.action';
import { OrderedListAction } from 'app/editor/monaco-editor/model/actions/ordered-list.action';
import { UnorderedListAction } from 'app/editor/monaco-editor/model/actions/unordered-list.action';
import * as monaco from 'monaco-editor';
import { MockClipboardItem } from 'test/helpers/mocks/service/mock-clipboard-item';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { MockThemeService } from 'test/helpers/mocks/service/mock-theme.service';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

describe('MonacoEditorActionIntegration', () => {
    let fixture: ComponentFixture<MonacoEditorComponent>;
    let comp: MonacoEditorComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [MonacoEditorComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ThemeService, useClass: MockThemeService },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(MonacoEditorComponent);
        comp = fixture.componentInstance;
        global.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;

        Object.assign(navigator, {
            clipboard: {
                read: vi.fn(),
            },
        });

        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should throw when trying to register an action twice', () => {
        const action = new BoldAction();
        comp.registerAction(action);
        const registerAction = () => comp.registerAction(action);
        expect(registerAction).toThrow(Error);
    });

    it.each([
        {
            action: new AttachmentAction(),
            text: 'Attachment',
            url: 'https://test.invalid/img.png',
            defaultText: AttachmentAction.DEFAULT_INSERT_TEXT,
        },
        {
            action: new UrlAction(),
            text: 'Link',
            url: 'https://test.invalid/',
            defaultText: UrlAction.DEFAULT_INSERT_TEXT,
        },
    ])('should insert $text', ({ action, text, url, defaultText }: { action: UrlAction | AttachmentAction; text: string; url: string; defaultText: string }) => {
        const prefix = text === 'Attachment' ? '!' : '';
        comp.registerAction(action);
        action.executeInCurrentEditor({ text, url });
        expect(comp.getText()).toBe(`${prefix}[${text}](${url})`);
        // No arguments -> insert default text
        comp.setText('');
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe(defaultText);
    });

    it('should not access the clipboard if no upload callback is specified', async () => {
        const clipboardReadSpy = vi.spyOn(navigator.clipboard, 'read');
        const addPasteListenerSpy = vi.spyOn(comp['textEditorAdapter'], 'addPasteListener');
        const action = new AttachmentAction();
        comp.registerAction(action);
        // The addPasteListenerSpy should have received a function that does not result in the clipboard being read when called.
        expect(addPasteListenerSpy).toHaveBeenCalled();
        const pasteListener = addPasteListenerSpy.mock.calls[0][0];
        expect(pasteListener).toBeDefined();
        await pasteListener('');
        expect(clipboardReadSpy).not.toHaveBeenCalled();
    });

    it('should process files from the clipboard', async () => {
        const imageBlob = new Blob([]);
        const imageClipboardItem: MockClipboardItem = {
            types: ['image/png'],
            getType: vi.fn().mockResolvedValue(imageBlob),
            presentationStyle: 'inline',
        };

        const nonImageBlob = new Blob(['Sample text content']);
        const textClipboardItem: MockClipboardItem = {
            types: ['text/plain'],
            getType: vi.fn().mockResolvedValue(nonImageBlob),
            presentationStyle: 'inline',
        };

        // Mock the clipboard read function to return the created ClipboardItems
        const clipboardReadSpy = vi.spyOn(navigator.clipboard, 'read').mockResolvedValue([imageClipboardItem, textClipboardItem]);
        const addPasteListenerSpy = vi.spyOn(comp['textEditorAdapter'], 'addPasteListener');
        const uploadCallback = vi.fn();
        const action = new AttachmentAction();
        action.setUploadCallback(uploadCallback);
        comp.registerAction(action);
        const pasteListener = addPasteListenerSpy.mock.calls[0][0];
        expect(pasteListener).toBeDefined();
        await pasteListener('');
        expect(clipboardReadSpy).toHaveBeenCalledOnce();
        expect(uploadCallback).toHaveBeenCalledExactlyOnceWith([new File([imageBlob], 'image.png', { type: 'image/png' })]);
    });

    it('should insert unordered list', () => {
        const action = new UnorderedListAction();
        comp.registerAction(action);
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe('- ');
    });

    it('should toggle unordered list, skipping empty lines', () => {
        const action = new UnorderedListAction();
        comp.registerAction(action);
        const lines = ['One', '', 'Two', 'Three'];
        const bulletedLines = lines.map((line) => (line ? `- ${line}` : ''));
        comp.setText(lines.join('\n'));
        comp.setSelection({
            startLineNumber: 1,
            startColumn: 1,
            endLineNumber: lines.length,
            endColumn: lines[lines.length - 1].length + 1,
        });
        // Introduce list
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe(bulletedLines.join('\n'));
        // Remove list
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe(lines.join('\n'));
    });

    it('should insert ordered list', () => {
        const action = new OrderedListAction();
        comp.registerAction(action);
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe('1. ');
    });

    it.each([1, 2, 3])('Should toggle heading %i on selected line', (headingLevel) => {
        const action = new HeadingAction(headingLevel);
        comp.registerAction(action);
        // No selection -> insert heading
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe(`${'#'.repeat(headingLevel)} Heading ${headingLevel}`);
        // Selection -> toggle heading
        comp.setSelection({ startLineNumber: 1, startColumn: 1, endLineNumber: 1, endColumn: comp.getText().length + 1 });
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe(`Heading ${headingLevel}`);
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe(`${'#'.repeat(headingLevel)} Heading ${headingLevel}`);
    });

    it('should insert test case names', () => {
        const action = new TestCaseAction();
        const testCaseName = 'testCase()';
        action.values = [{ value: testCaseName, id: '1' }];
        // With specified test case
        comp.registerAction(action);
        action.executeInCurrentEditor({ selectedItem: action.values[0] });
        expect(comp.getText()).toBe(testCaseName);
        // Without specified test case
        comp.setText('');
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe(TestCaseAction.DEFAULT_INSERT_TEXT);
    });

    it('should throw when trying to register a completer without a model', () => {
        const action = new TestCaseAction();
        const registerAction = () => comp.registerAction(action);
        // Detach model (should not happen in practice)
        comp['_editor'].setModel(null);
        expect(registerAction).toThrow(Error);
    });

    it('should provide test case completions', async () => {
        comp.changeModel('testCase', 'testC', 'custom-md');
        const model = comp.models[0];
        const action = new TestCaseAction();
        action.values = [
            { value: 'testCase1', id: '1' },
            { value: 'testCase2', id: '2' },
        ];
        const registerCompletionProviderStub = vi.spyOn(monaco.languages, 'registerCompletionItemProvider').mockImplementation(() => ({ dispose: () => {} }));
        comp.registerAction(action);
        expect(registerCompletionProviderStub).toHaveBeenCalledOnce();
        const completionFunction = registerCompletionProviderStub.mock.calls[0][1].provideCompletionItems;
        expect(completionFunction).toBeDefined();
        // We do not use completionContext and cancellationToken, but they are required by the function signature. Therefore, we pass empty objects.
        const completionList = await completionFunction(model, new monaco.Position(1, 6), {} as monaco.languages.CompletionContext, {} as monaco.CancellationToken);
        const suggestions = (completionList as monaco.languages.CompletionList)!.suggestions;
        expect(suggestions).toHaveLength(2);
        expect(suggestions[0].label).toBe(action.values[0].value);
        expect(suggestions[1].label).toBe(action.values[1].value);
        expect(suggestions[0]).toMatchObject({
            kind: monaco.languages.CompletionItemKind.Constant,
            insertText: 'testCase1',
            detail: 'Test',
            range: { startLineNumber: 1, startColumn: 1, endLineNumber: 1, endColumn: 6 },
        });
        expect((completionList as monaco.languages.CompletionList).incomplete).toBe(false);

        // The completion provider should only provide completions for the current model.
        comp.changeModel('other', '', 'custom-md');
        const otherModel = comp.models[1];
        const completionListOther = await completionFunction(otherModel, new monaco.Position(1, 1), {} as monaco.languages.CompletionContext, {} as monaco.CancellationToken);
        expect(completionListOther).toBeUndefined();
    });

    it('should insert tasks', () => {
        const action = new TaskAction();
        comp.registerAction(action);
        action.executeInCurrentEditor();
        expect(comp.getText()).toBe(`[task]${TaskAction.TEXT}`);
    });

    it('should enter fullscreen', () => {
        const action = new FullscreenAction();
        comp.registerAction(action);
        const enterFullscreenStub = vi.spyOn(FullscreenUtil, 'enterFullscreen').mockImplementation(() => {});
        vi.spyOn(FullscreenUtil, 'isFullScreen').mockReturnValue(false);
        const dummyElement = document.createElement('div');
        action.element = dummyElement;
        action.executeInCurrentEditor();
        expect(enterFullscreenStub).toHaveBeenCalledExactlyOnceWith(dummyElement);

        // Without a specified element, it should use the editor's DOM node
        action.element = undefined;
        action.executeInCurrentEditor();
        const editorElement = document.querySelector<HTMLDivElement>('.monaco-editor');
        expect(enterFullscreenStub).toHaveBeenCalledTimes(2);
        expect(enterFullscreenStub).toHaveBeenNthCalledWith(2, editorElement);
    });

    it('should leave fullscreen', () => {
        const action = new FullscreenAction();
        comp.registerAction(action);
        const exitFullscreenStub = vi.spyOn(FullscreenUtil, 'exitFullscreen').mockImplementation(() => {});
        vi.spyOn(FullscreenUtil, 'isFullScreen').mockReturnValue(true);
        action.executeInCurrentEditor();
        expect(exitFullscreenStub).toHaveBeenCalledOnce();
    });

    it.each([
        {
            action: new BoldAction(),
            textWithoutDelimiters: 'Here is some bold text.',
            textWithDelimiters: '**Here is some bold text.**',
        },
        {
            action: new ItalicAction(),
            textWithoutDelimiters: 'Here is some italic text.',
            textWithDelimiters: '*Here is some italic text.*',
        },
        {
            action: new UnderlineAction(),
            textWithoutDelimiters: 'Here is some underlined text.',
            textWithDelimiters: '<ins>Here is some underlined text.</ins>',
        },
        {
            action: new CodeAction(),
            textWithoutDelimiters: 'Here is some code.',
            textWithDelimiters: '`Here is some code.`',
        },
        {
            action: new ColorAction(),
            textWithoutDelimiters: 'Here is some blue.',
            textWithDelimiters: '<span class="blue">Here is some blue.</span>',
            actionArgs: { color: 'blue' },
        },
        {
            action: new ColorAction(),
            textWithoutDelimiters: 'Here is some red.',
            textWithDelimiters: '<span class="red">Here is some red.</span>', // No argument -> default color is red
        },
        {
            action: new CodeBlockAction(),
            textWithoutDelimiters: 'public void main() { }',
            textWithDelimiters: '```\npublic void main() { }\n```',
        },
        {
            action: new CodeBlockAction('java'),
            textWithoutDelimiters: 'public void main() { }',
            textWithDelimiters: '```java\npublic void main() { }\n```',
        },
        {
            action: new QuoteAction(),
            initialText: '> ',
            textToType: 'some quoted text',
            textWithDelimiters: '> some quoted text',
            textWithoutDelimiters: 'some quoted text',
        },
        {
            action: new FormulaAction(),
            initialText: `$$ ${FormulaAction.DEFAULT_FORMULA} $$`,
            textToType: '+ 42x',
            textWithDelimiters: `$$ ${FormulaAction.DEFAULT_FORMULA}+ 42x $$`,
            textWithoutDelimiters: `${FormulaAction.DEFAULT_FORMULA}+ 42x`,
        },
    ])(
        'Delimiter action ($action.id) should insert delimiters at position and toggle around selection',
        ({
            action,
            textWithoutDelimiters,
            textWithDelimiters,
            actionArgs,
            textToType,
            initialText,
        }: {
            action: TextEditorAction;
            textWithoutDelimiters: string;
            textWithDelimiters: string;
            actionArgs?: object;
            textToType?: string;
            initialText?: string;
        }) => {
            testDelimiterAction(action, textWithoutDelimiters, textWithDelimiters, actionArgs, textToType, initialText);
        },
    );

    /**
     * Test the action by inserting delimiters at position and toggling around selection.
     * @param action The action to test
     * @param textWithoutDelimiters The text without delimiters (e.g. 'Here is some bold text.')
     * @param textWithDelimiters The text with delimiters (e.g. '**Here is some bold text.**')
     * @param actionArgs The argument to pass to the action
     * @param textToType The text to type after the action has been triggered without a selection.
     * @param initialText The initial text to expect after the action has been triggered without a selection.
     */
    function testDelimiterAction(
        action: TextEditorAction,
        textWithoutDelimiters: string,
        textWithDelimiters: string,
        actionArgs?: object,
        textToType?: string,
        initialText?: string,
    ): void {
        const runSpy = vi.spyOn(action, 'run');
        comp.registerAction(action);
        // Position
        action.executeInCurrentEditor(actionArgs);
        if (initialText) {
            expect(comp.getText()).toBe(initialText);
        }
        comp.triggerKeySequence(textToType ?? textWithoutDelimiters);
        const text = comp.getText();
        expect(text).toBe(textWithDelimiters);
        // Selection
        const textLines = text.split('\n');
        const fullSelection = {
            startLineNumber: 1,
            startColumn: 1,
            endLineNumber: textLines.length,
            endColumn: textLines[textLines.length - 1].length + 1,
        };
        comp.setSelection(fullSelection);
        // Toggle off
        action.executeInCurrentEditor(actionArgs);
        expect(comp.getText()).toBe(textWithoutDelimiters);
        // Toggle on
        action.executeInCurrentEditor(actionArgs);
        expect(comp.getText()).toBe(textWithDelimiters);
        expect(runSpy).toHaveBeenCalledTimes(3);
    }

    describe('pasting a URL over a selection', () => {
        const url = 'https://docs.artemis.tum.de';

        /**
         * Focuses the editor text and dispatches a paste event on Monaco's own input element, where the browser delivers a real paste.
         * @return whether the event reached that element, i.e. whether Monaco's own paste handling ran.
         */
        function dispatchPaste(editor: monaco.editor.IStandaloneCodeEditor, text: string): boolean {
            const domNode = editor.getDomNode()!;
            const target = domNode.querySelector('textarea') ?? domNode;
            // A browser only delivers a paste to the element that has focus.
            editor.focus();
            let reachedEditorInput = false;
            const inputListener = () => (reachedEditorInput = true);
            target.addEventListener('paste', inputListener);
            const event = new Event('paste', { bubbles: true, cancelable: true });
            Object.defineProperty(event, 'clipboardData', { value: { getData: (type: string) => (type === 'text/plain' ? text : '') } });
            target.dispatchEvent(event);
            target.removeEventListener('paste', inputListener);
            return reachedEditorInput;
        }

        function selectDocs(): void {
            comp.setText('see the docs here');
            comp.setSelection({ startLineNumber: 1, startColumn: 9, endLineNumber: 1, endColumn: 13 });
        }

        it('should replace the selection with a link before the editor pastes the URL', () => {
            const textChangedSpy = vi.fn();
            comp.textChanged.subscribe(textChangedSpy);
            comp.registerAction(new UrlAction());
            selectDocs();

            const reachedEditorInput = dispatchPaste(comp.getActiveEditor(), url);

            const expectedText = `see the [docs](${url}) here`;
            expect(reachedEditorInput).toBe(false);
            expect(comp.getText()).toBe(expectedText);
            expect(comp.getPosition()).toEqual({ lineNumber: 1, column: 9 + `[docs](${url})`.length });
            expect(textChangedSpy).toHaveBeenLastCalledWith({ text: expectedText, fileName: expect.any(String) });
        });

        it('should undo the link in one step without undoing the text typed before', () => {
            comp.registerAction(new UrlAction());
            comp.setText('see the docs');
            comp.setPosition({ lineNumber: 1, column: 13 });
            comp.triggerKeySequence(' here');
            comp.setSelection({ startLineNumber: 1, startColumn: 9, endLineNumber: 1, endColumn: 13 });

            dispatchPaste(comp.getActiveEditor(), url);
            expect(comp.getText()).toBe(`see the [docs](${url}) here`);
            comp.getActiveEditor().trigger('keyboard', 'undo', null);

            expect(comp.getText()).toBe('see the docs here');
        });

        it('should paste the URL into the placeholder the link button selects', () => {
            const action = new UrlAction();
            comp.registerAction(action);
            selectDocs();
            action.executeInCurrentEditor();
            expect(comp.getText()).toBe('see the [docs](https://) here');

            expect(dispatchPaste(comp.getActiveEditor(), url)).toBe(true);

            expect(comp.getText()).toBe(`see the [docs](${url}) here`);
        });

        it('should leave a paste of plain text to the editor', () => {
            comp.registerAction(new UrlAction());
            selectDocs();

            expect(dispatchPaste(comp.getActiveEditor(), 'hello')).toBe(true);

            expect(comp.getText()).toBe('see the hello here');
        });

        it('should not change a read-only editor', () => {
            fixture.componentRef.setInput('readOnly', true);
            fixture.detectChanges();
            comp.registerAction(new UrlAction());
            selectDocs();

            expect(dispatchPaste(comp.getActiveEditor(), url)).toBe(true);

            expect(comp.getText()).toBe('see the docs here');
        });

        it('should leave a paste with several selections to the editor', () => {
            comp.registerAction(new UrlAction());
            comp.setText('see the docs here');
            comp.getActiveEditor().setSelections([new monaco.Selection(1, 1, 1, 4), new monaco.Selection(1, 9, 1, 13)]);

            expect(dispatchPaste(comp.getActiveEditor(), url)).toBe(true);

            expect(comp.getText()).toBe(`${url} the ${url} here`);
        });

        it('should leave the paste to the editor if no link action is registered', () => {
            comp.registerAction(new BoldAction());
            selectDocs();

            expect(dispatchPaste(comp.getActiveEditor(), url)).toBe(true);

            expect(comp.getText()).toBe(`see the ${url} here`);
        });

        it('should stop intercepting pastes once the link action is disposed', () => {
            const action = new UrlAction();
            comp.registerAction(action);
            action.dispose();
            selectDocs();

            expect(dispatchPaste(comp.getActiveEditor(), url)).toBe(true);

            expect(comp.getText()).toBe(`see the ${url} here`);
        });

        it('should leave a paste into an overlay widget such as the find input to the widget', () => {
            comp.registerAction(new UrlAction());
            selectDocs();
            // Monaco's find widget is an overlay widget with its own input inside the editor DOM node.
            const widgetInput = document.createElement('input');
            const widget: monaco.editor.IOverlayWidget = { getId: () => 'test.find-like-widget', getDomNode: () => widgetInput, getPosition: () => null };
            comp.getActiveEditor().addOverlayWidget(widget);
            widgetInput.focus();
            let reachedWidgetInput = false;
            widgetInput.addEventListener('paste', () => (reachedWidgetInput = true), { once: true });
            const event = new Event('paste', { bubbles: true, cancelable: true });
            Object.defineProperty(event, 'clipboardData', { value: { getData: (type: string) => (type === 'text/plain' ? url : '') } });

            widgetInput.dispatchEvent(event);

            expect(comp.getActiveEditor().getDomNode()!.contains(widgetInput)).toBe(true);
            expect(reachedWidgetInput).toBe(true);
            expect(event.defaultPrevented).toBe(false);
            expect(comp.getText()).toBe('see the docs here');
            comp.getActiveEditor().removeOverlayWidget(widget);
        });

        it('should move the interception to the modified editor in diff mode', () => {
            comp.registerAction(new UrlAction());
            const standardEditor = comp.getActiveEditor();

            fixture.componentRef.setInput('mode', 'diff');
            fixture.detectChanges();
            const modifiedEditor = comp.getActiveEditor();
            expect(modifiedEditor).not.toBe(standardEditor);
            selectDocs();

            expect(dispatchPaste(modifiedEditor, url)).toBe(false);
            expect(comp.getText()).toBe(`see the [docs](${url}) here`);

            // The standard editor shares the model, but its paste must no longer be turned into a link.
            standardEditor.setSelection(new monaco.Selection(1, 1, 1, 4));
            expect(dispatchPaste(standardEditor, url)).toBe(true);
            // The standard editor is hidden in diff mode and cannot take focus (jsdom, like a browser, refuses), so Monaco applies the
            // paste to the focused modified editor at its caret behind the link. The URL arrives as plain text, not as a second link.
            expect(standardEditor.getValue()).toBe(`see the [docs](${url})${url} here`);

            // Leave diff mode before the fixture is destroyed, as the diff editor still holds the shared model.
            fixture.componentRef.setInput('mode', 'normal');
            fixture.detectChanges();
        });
    });
});
