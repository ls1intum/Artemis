import { DOCUMENT } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { createScopedExerciseStatementSheet } from 'app/foundation/util/exercise-statement-styles.util';
import { ExerciseStatementStylesheetPreviewComponent } from './exercise-statement-stylesheet-preview.component';

describe('ExerciseStatementStylesheetPreviewComponent', () => {
    let fixture: ComponentFixture<ExerciseStatementStylesheetPreviewComponent>;
    let root: ShadowRoot;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideTranslateService()] });
        fixture = TestBed.createComponent(ExerciseStatementStylesheetPreviewComponent);
        root = fixture.nativeElement.shadowRoot;
    });

    afterEach(() => Reflect.deleteProperty(TestBed.inject(DOCUMENT), 'adoptedStyleSheets'));

    it('applies the draft to the shadow sample alone and removes old draft rules', () => {
        const doc = TestBed.inject(DOCUMENT);
        const existing = new CSSStyleSheet();
        Object.defineProperty(doc, 'adoptedStyleSheets', { value: [existing], configurable: true });
        Object.defineProperty(root, 'adoptedStyleSheets', { value: [], writable: true, configurable: true });
        const sheet = createScopedExerciseStatementSheet('p { color: blue; }');
        fixture.componentRef.setInput('preview', [sheet]);
        fixture.detectChanges();
        expect(root.querySelector('[artemis-exercise-statement] .exercise-hint')).toBeTruthy();
        expect(root.adoptedStyleSheets).toHaveLength(1);
        expect(root.adoptedStyleSheets[0]).toBe(sheet);
        fixture.componentRef.setInput('preview', []);
        fixture.detectChanges();
        expect(root.adoptedStyleSheets).toHaveLength(0);
        expect(doc.adoptedStyleSheets).toEqual([existing]);
    });
});
