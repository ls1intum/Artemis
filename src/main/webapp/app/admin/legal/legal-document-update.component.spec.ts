/**
 * Vitest tests for LegalDocumentUpdateComponent.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, UrlSegment } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';

import { LegalDocumentUpdateComponent } from 'app/admin/legal/legal-document-update.component';
import { LegalDocumentLanguage } from 'app/admin/legal/legal-document.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { JhiLanguageHelper } from 'app/core/language/shared/language.helper';

describe.each([
    { path: 'privacy-statement', type: 'PRIVACY_STATEMENT', translation: 'artemisApp.legal.privacyStatement', title: 'updatePrivacyStatement' },
    { path: 'imprint', type: 'IMPRINT', translation: 'artemisApp.legal.imprint', title: 'updateImprint' },
])('LegalDocumentUpdateComponent for the $path', ({ path, type, translation, title }) => {
    let component: LegalDocumentUpdateComponent;
    let fixture: ComponentFixture<LegalDocumentUpdateComponent>;
    let httpMock: HttpTestingController;

    const expectLoad = (language: string) => httpMock.expectOne({ method: 'GET', url: `/api/admin/${path}-for-update?language=${language}` });

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LegalDocumentUpdateComponent],
            providers: [
                { provide: ActivatedRoute, useValue: { url: of([new UrlSegment(path, {})]) } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: JhiLanguageHelper, useValue: { updateTitle: vi.fn() } },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideTemplate(LegalDocumentUpdateComponent, '')
            .compileComponents();

        fixture = TestBed.createComponent(LegalDocumentUpdateComponent);
        component = fixture.componentInstance;
        httpMock = TestBed.inject(HttpTestingController);
        fixture.detectChanges();
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    it('should load the German document on init', () => {
        expectLoad('de').flush({ type, language: 'GERMAN', text: 'Text' });

        expect(component.titleKey()).toBe(`${translation}.${title}`);
        expect(component.legalDocument()?.text).toBe('Text');
        expect(component.unsavedChanges()).toBe(false);
    });

    it('should not save before the document has been loaded', () => {
        const load = expectLoad('de');
        component.onContentChanged('typed too early');

        component.updateLegalDocument();

        httpMock.expectNone({ method: 'PUT' });
        expect(component.isSaving()).toBe(false);
        load.flush({ type, language: 'GERMAN', text: 'Text' });
    });

    it('should save the trimmed text in the language of the loaded document', () => {
        expectLoad('de').flush({ type, language: 'GERMAN', text: 'Text' });
        component.onLanguageChange(LegalDocumentLanguage.ENGLISH);
        // the server leaves the text out if there is no document in this language
        expectLoad('en').flush({ type, language: 'ENGLISH' });
        expect(component.currentLanguage()).toBe(LegalDocumentLanguage.ENGLISH);
        expect(component.legalDocument()?.text).toBeUndefined();

        component.onContentChanged('  new text  ');
        expect(component.unsavedChanges()).toBe(true);
        component.updateLegalDocument();

        const save = httpMock.expectOne({ method: 'PUT', url: `/api/admin/${path}` });
        expect(save.request.body).toStrictEqual({ type, language: 'ENGLISH', text: 'new text' });
        expect(component.isSaving()).toBe(true);
        save.flush({ type, language: 'ENGLISH', text: 'new text' });
        expect(component.legalDocument()?.text).toBe('new text');
        expect(component.unsavedChanges()).toBe(false);
        expect(component.isSaving()).toBe(false);
    });

    it('should ask before a language change discards unsaved changes', () => {
        expectLoad('de').flush({ type, language: 'GERMAN', text: 'Text' });
        component.onContentChanged('changed text');

        component.onLanguageChange(LegalDocumentLanguage.ENGLISH);

        expect(component.showUnsavedChangesWarning()).toBe(true);
        expect(component.warningTextMessage()).toBe(`${translation}.unsavedChangesWarning`);
        expect(component.currentLanguage()).toBe(LegalDocumentLanguage.GERMAN);

        component.onDiscardChanges();

        expectLoad('en').flush({ type, language: 'ENGLISH', text: 'English text' });
        expect(component.legalDocument()?.text).toBe('English text');
        expect(component.unsavedChanges()).toBe(false);
    });
});
