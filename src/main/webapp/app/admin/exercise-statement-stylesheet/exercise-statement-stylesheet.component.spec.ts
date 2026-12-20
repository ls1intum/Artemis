import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ExerciseStatementStylesheetComponent } from './exercise-statement-stylesheet.component';

describe('ExerciseStatementStylesheetComponent', () => {
    const url = 'api/admin/exercise-statement-stylesheet';
    const savedCss = '.exercise-hint { color: teal; }';
    let fixture: ComponentFixture<ExerciseStatementStylesheetComponent>;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideTranslateService()] });
        fixture = TestBed.createComponent(ExerciseStatementStylesheetComponent);
        http = TestBed.inject(HttpTestingController);
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        http.verify();
    });

    function load(writable = true) {
        http.expectOne({ method: 'GET', url }).flush({ css: savedCss, revision: 'r1', writable });
        fixture.detectChanges();
    }

    const editor = (): HTMLTextAreaElement => fixture.nativeElement.querySelector('textarea');
    const button = (id: string): HTMLButtonElement => fixture.nativeElement.querySelector('[data-testid="stylesheet-' + id + '"]');

    function edit(css: string) {
        editor().value = css;
        editor().dispatchEvent(new Event('input'));
        fixture.detectChanges();
    }

    it('shows a read-only deployment file with no save action', () => {
        load(false);
        expect(editor().value).toBe(savedCss);
        expect(editor().readOnly).toBe(true);
        expect(button('save')).toBeNull();
    });

    it('shows the literal markup for the preview hint even on a read-only deployment', () => {
        load(false);
        const snippet: HTMLElement = fixture.nativeElement.querySelector('[data-testid="stylesheet-usage-example"]');
        expect(snippet).not.toBeNull();
        expect(snippet.textContent).toContain('<div class="exercise-hint">');
        expect(snippet.textContent.trimEnd()).toMatch(/<\/div>$/);
        expect(snippet.querySelector('div')).toBeNull();
    });

    it('protects an unsaved draft when the administrator reloads the browser tab', () => {
        load();
        const unload = () => window.dispatchEvent(new Event('beforeunload', { cancelable: true }));
        expect(unload()).toBe(true);
        edit('p {}');
        expect(unload()).toBe(false);
        button('save').click();
        http.expectOne({ method: 'PUT', url }).flush({ css: 'p {}', revision: 'r2', writable: true });
        expect(unload()).toBe(true);
    });

    it('saves even an empty stylesheet with the loaded revision only after an explicit click', () => {
        load();
        expect(button('save').disabled).toBe(true);
        edit('');
        expect(fixture.componentInstance.canDeactivate()).toBe(false);
        http.expectNone({ method: 'PUT', url });

        button('save').click();
        fixture.detectChanges();
        expect(editor().readOnly).toBe(true);
        const write = http.expectOne({ method: 'PUT', url });
        expect(write.request.body).toEqual({ css: '', revision: 'r1' });
        write.flush({ css: '', revision: 'r2', writable: true });
        fixture.detectChanges();
        expect(fixture.componentInstance.canDeactivate()).toBe(true);
        expect(button('save').disabled).toBe(true);

        edit(savedCss);
        button('save').click();
        const second = http.expectOne({ method: 'PUT', url });
        expect(second.request.body.revision).toBe('r2');
        second.flush({ css: savedCss, revision: 'r3', writable: true });
    });

    it('blocks a rejected draft before the next render and enables saving after correction', () => {
        const insertRule = vi.spyOn(CSSStyleSheet.prototype, 'insertRule');
        Object.defineProperty(ShadowRoot.prototype, 'adoptedStyleSheets', { configurable: true, writable: true, value: [] });
        try {
            load();
            edit('p { color: blue; }');
            const preview: ShadowRoot = fixture.nativeElement.querySelector('[data-testid="stylesheet-preview"]').shadowRoot;
            expect(preview.adoptedStyleSheets).toHaveLength(1);
            expect(button('save').disabled).toBe(false);

            editor().value = '} .another-rule {}';
            editor().dispatchEvent(new Event('input'));
            // Save can run before Angular renders the new disabled state.
            button('save').click();
            http.expectNone({ method: 'PUT', url });
            fixture.detectChanges();
            expect(button('save').disabled).toBe(true);
            expect(preview.querySelector('[role="status"]')?.textContent).toContain('previewInvalid');
            expect(preview.adoptedStyleSheets).toHaveLength(0);

            insertRule.mockClear();
            edit('p { color: teal; }');
            expect(preview.adoptedStyleSheets).toHaveLength(1);
            expect(preview.querySelector('[role="status"]')).toBeNull();
            expect(button('save').disabled).toBe(false);
            button('save').click();
            http.expectOne({ method: 'PUT', url }).flush({ css: editor().value, revision: 'r2', writable: true });
            expect(insertRule).toHaveBeenCalledOnce();
        } finally {
            Reflect.deleteProperty(ShadowRoot.prototype, 'adoptedStyleSheets');
            insertRule.mockRestore();
        }
    });

    it('allows editing and saving when the browser cannot preview CSS', () => {
        vi.stubGlobal('CSSScopeRule', undefined);
        load();
        edit('p {}');
        const preview: ShadowRoot = fixture.nativeElement.querySelector('[data-testid="stylesheet-preview"]').shadowRoot;
        expect(preview.querySelector('[role="status"]')?.textContent).toContain('previewUnavailable');
        expect(button('save').disabled).toBe(false);
        button('save').click();
        const write = http.expectOne({ method: 'PUT', url });
        expect(write.request.body).toEqual({ css: 'p {}', revision: 'r1' });
        write.flush({ css: 'p {}', revision: 'r2', writable: true });
    });

    it('retains the draft through a conflict and failed reload until a successful explicit reload', () => {
        load();
        edit('p {}');
        button('save').click();
        http.expectOne({ method: 'PUT', url }).flush({}, { status: 409, statusText: 'Conflict' });
        fixture.detectChanges();
        expect(editor().value).toBe('p {}');
        expect(button('save').disabled).toBe(true);
        expect(fixture.nativeElement.querySelector('[role="alert"]')).toBeTruthy();
        http.expectNone({ method: 'GET', url });

        button('reload').click();
        http.expectOne({ method: 'GET', url }).flush(null, { status: 503, statusText: 'Unavailable' });
        fixture.detectChanges();
        expect(editor().value).toBe('p {}');
        expect(button('save').disabled).toBe(true);

        button('reload').click();
        http.expectOne({ method: 'GET', url }).flush({ css: 'p { color: blue; }', revision: 'r2', writable: true });
        fixture.detectChanges();
        expect(editor().value).toBe('p { color: blue; }');
        expect(fixture.componentInstance.canDeactivate()).toBe(true);
    });

    it('keeps the draft available to copy when write permission is lost', () => {
        load();
        edit('p {}');
        button('save').click();
        http.expectOne({ method: 'PUT', url }).flush({}, { status: 403, statusText: 'Forbidden' });
        fixture.detectChanges();
        expect(editor().value).toBe('p {}');
        expect(editor().readOnly).toBe(true);
        expect(button('save')).toBeNull();
        expect(fixture.componentInstance.canDeactivate()).toBe(false);
    });

    it('keeps a draft editable after a transient save failure', () => {
        load();
        edit('p {}');
        button('save').click();
        http.expectOne({ method: 'PUT', url }).flush(null, { status: 503, statusText: 'Unavailable' });
        fixture.detectChanges();
        expect(editor().value).toBe('p {}');
        expect(button('save').disabled).toBe(false);
    });

    it('allows retrying an initial load failure', () => {
        http.expectOne({ method: 'GET', url }).flush(null, { status: 503, statusText: 'Unavailable' });
        fixture.detectChanges();
        expect(editor()).toBeNull();
        button('reload').click();
        load(false);
        expect(editor().value).toBe(savedCss);
    });
});
