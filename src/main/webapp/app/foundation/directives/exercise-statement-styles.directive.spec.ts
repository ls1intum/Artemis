import { DOCUMENT, ErrorHandler, inputBinding, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ExerciseStatementStylesDirective } from './exercise-statement-styles.directive';

describe('ExerciseStatementStylesDirective', () => {
    const asset = 'public/exercise-statement.css';
    const marker = 'artemis-exercise-statement';

    afterEach(() => {
        Reflect.deleteProperty(TestBed.inject(DOCUMENT), 'adoptedStyleSheets');
        vi.unstubAllGlobals();
    });

    function setup(css: string) {
        const doc = TestBed.inject(DOCUMENT);
        // jsdom supports CSSScopeRule but does not implement the document's adopted stylesheets.
        Object.defineProperty(doc, 'adoptedStyleSheets', { configurable: true, value: [], writable: true });
        const request = vi.fn().mockResolvedValue(new Response(css, { headers: { 'Content-Type': 'text/css' } }));
        vi.stubGlobal('fetch', request);
        return { doc, request };
    }

    it('loads a single deployment stylesheet for multiple statements and confines every selector to the statement scope', async () => {
        const { doc, request } = setup('.hint::before { content: "Hint"; } div + p { display: inline; }');
        const existing = new CSSStyleSheet();
        doc.adoptedStyleSheets.push(existing);
        const enabled = signal(false);
        const first = TestBed.createDirective(ExerciseStatementStylesDirective, { tagName: 'div', bindings: [inputBinding('jhiExerciseStatement', enabled)] });
        first.detectChanges();
        expect(first.nativeElement.hasAttribute(marker)).toBe(false);
        expect(request).not.toHaveBeenCalled();

        enabled.set(true);
        first.detectChanges();
        const second = TestBed.createDirective(ExerciseStatementStylesDirective, { tagName: 'div' });
        second.detectChanges();
        await vi.waitFor(() => expect(doc.adoptedStyleSheets).toHaveLength(2));
        expect(request).toHaveBeenCalledExactlyOnceWith(asset, expect.objectContaining({ mode: 'same-origin', cache: 'no-cache' }));
        expect(first.nativeElement.hasAttribute(marker)).toBe(true);
        expect(second.nativeElement.hasAttribute(marker)).toBe(true);
        expect(doc.adoptedStyleSheets[0]).toBe(existing);
        const rules = doc.adoptedStyleSheets[1].cssRules;
        expect(rules).toHaveLength(1);
        expect(rules[0].cssText).toContain('@scope ([artemis-exercise-statement])');
        expect((rules[0] as CSSGroupingRule).cssRules).toHaveLength(2);

        enabled.set(false);
        first.detectChanges();
        expect(first.nativeElement.hasAttribute(marker)).toBe(false);
    });

    it('retains conditional selectors but discards global definitions even inside a media query', async () => {
        const { doc } = setup('@media all { @keyframes pulse { to { opacity: 0; } } .hint { font-weight: bold; } }');
        TestBed.createDirective(ExerciseStatementStylesDirective, { tagName: 'div' }).detectChanges();
        await vi.waitFor(() => expect(doc.adoptedStyleSheets).toHaveLength(1));
        const scope = doc.adoptedStyleSheets[0].cssRules[0] as CSSScopeRule;
        const media = scope.cssRules[0] as CSSMediaRule;
        expect(media.cssRules).toHaveLength(1);
        expect((media.cssRules[0] as CSSStyleRule).selectorText).toBe('.hint');
    });

    it('falls back on a failed load and retries for the next statement', async () => {
        const { doc, request } = setup('p { font-weight: bold; }');
        request.mockResolvedValueOnce(new Response('<html></html>', { headers: { 'Content-Type': 'text/html' } }));
        const errors = vi.spyOn(TestBed.inject(ErrorHandler), 'handleError').mockImplementation(() => {});
        TestBed.createDirective(ExerciseStatementStylesDirective, { tagName: 'div' }).detectChanges();
        await vi.waitFor(() => expect(errors).toHaveBeenCalledOnce());
        expect(doc.adoptedStyleSheets).toHaveLength(0);

        TestBed.createDirective(ExerciseStatementStylesDirective, { tagName: 'div' }).detectChanges();
        await vi.waitFor(() => expect(doc.adoptedStyleSheets).toHaveLength(1));
        expect(request).toHaveBeenCalledTimes(2);
    });

    it('keeps the default presentation with an empty deployment stylesheet', async () => {
        const { doc, request } = setup('');
        TestBed.createDirective(ExerciseStatementStylesDirective, { tagName: 'div' }).detectChanges();
        await vi.waitFor(() => expect(request).toHaveBeenCalledOnce());
        expect(doc.adoptedStyleSheets).toHaveLength(0);
    });
});
