import { Service, effect, inject } from '@angular/core';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';
import { CUSTOM_MARKDOWN_CONFIG, CUSTOM_MARKDOWN_LANGUAGE, CUSTOM_MARKDOWN_LANGUAGE_ID } from 'app/editor/monaco-editor/model/languages/monaco-custom-markdown.language';
import { MONACO_DARK_THEME_DEFINITION } from 'app/editor/monaco-editor/model/themes/monaco-dark.theme';
import { MonacoEditorTheme } from 'app/editor/monaco-editor/model/themes/monaco-editor-theme.model';
import { MONACO_LIGHT_THEME_DEFINITION } from 'app/editor/monaco-editor/model/themes/monaco-light.theme';
import * as monaco from 'monaco-editor';

/**
 * Service providing shared functionality for the Monaco editor.
 * This service is intended to be used by components that need to create and manage Monaco editors.
 * It also ensures that the editor's theme matches the current theme of Artemis.
 */
@Service()
export class MonacoEditorService {
    private readonly themeService: ThemeService = inject(ThemeService);
    private readonly currentTheme = this.themeService.currentTheme;

    private lightTheme!: MonacoEditorTheme; // assigned in registerCustomThemes(), called from the constructor
    private darkTheme!: MonacoEditorTheme; // assigned in registerCustomThemes(), called from the constructor

    constructor() {
        this.registerCustomThemes();
        this.registerCustomMarkdownLanguage();

        // Expose Monaco globally for testing frameworks like Playwright
        (window as Window & { monaco?: typeof monaco }).monaco = monaco;

        effect(() => {
            this.applyTheme(this.currentTheme());
        });
    }

    private registerCustomThemes(): void {
        this.lightTheme = new MonacoEditorTheme(MONACO_LIGHT_THEME_DEFINITION);
        this.darkTheme = new MonacoEditorTheme(MONACO_DARK_THEME_DEFINITION);
        this.lightTheme.register();
        this.darkTheme.register();
    }

    private registerCustomMarkdownLanguage(): void {
        monaco.languages.register({ id: CUSTOM_MARKDOWN_LANGUAGE_ID });
        monaco.languages.setLanguageConfiguration(CUSTOM_MARKDOWN_LANGUAGE_ID, CUSTOM_MARKDOWN_CONFIG);
        monaco.languages.setMonarchTokensProvider(CUSTOM_MARKDOWN_LANGUAGE_ID, CUSTOM_MARKDOWN_LANGUAGE);
    }

    /**
     * Applies the given theme to the Monaco editor.
     * @param artemisTheme The theme to apply.
     * @private
     */
    private applyTheme(artemisTheme: Theme): void {
        monaco.editor.setTheme(artemisTheme === Theme.LIGHT ? this.lightTheme.getId() : this.darkTheme.getId());
    }

    /**
     * Creates a standalone code editor (see {@link MonacoEditorComponent}) with sensible default settings and inserts it into the given DOM element.
     * @param domElement The DOM element to insert the editor into.
     */
    createStandaloneCodeEditor(domElement: HTMLElement): monaco.editor.IStandaloneCodeEditor {
        const editor = monaco.editor.create(domElement, {
            value: '',
            glyphMargin: true,
            minimap: { enabled: false },
            lineNumbersMinChars: 4,
            scrollBeyondLastLine: false,
            lineHeight: 16,
            scrollbar: {
                alwaysConsumeMouseWheel: false, // Prevents the editor from consuming the mouse wheel event, allowing the parent element to scroll.
            },
        });
        editor.getModel()?.setEOL(monaco.editor.EndOfLineSequence.LF);
        return editor;
    }

    /**
     * Creates a standalone diff editor (see {@link MonacoDiffEditorComponent}) with sensible default settings and inserts it into the given DOM element.
     * @param domElement The DOM element to insert the editor into.
     * @param readOnly Whether the editor should be read-only. Defaults to true.
     */
    createStandaloneDiffEditor(domElement: HTMLElement, readOnly: boolean = true): monaco.editor.IStandaloneDiffEditor {
        return monaco.editor.createDiffEditor(domElement, {
            automaticLayout: true,
            glyphMargin: true,
            minimap: { enabled: false },
            readOnly,
            renderSideBySide: true,
            scrollBeyondLastLine: false,
            lineHeight: 16,
            stickyScroll: {
                enabled: false,
            },
            renderOverviewRuler: false,
            scrollbar: {
                vertical: 'hidden',
                handleMouseWheel: true,
                alwaysConsumeMouseWheel: false,
            },
            hideUnchangedRegions: {
                enabled: true,
            },
            guides: {
                indentation: false,
            },
            renderLineHighlight: 'none',
            // oxlint-disable-next-line localRules/enforce-text-and-button-sizes -- Monaco takes a number, this is the size of text-xs
            fontSize: 12,
        });
    }
}
