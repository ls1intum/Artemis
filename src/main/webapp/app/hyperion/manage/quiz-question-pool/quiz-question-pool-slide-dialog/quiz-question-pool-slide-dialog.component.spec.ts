import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { getDebugNode } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent } from 'ng-mocks';
import { of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FileService } from 'app/foundation/service/file.service';
import { PdfViewerComponent } from 'app/lecture/shared/pdf-viewer/pdf-viewer.component';
import { PoolQuestion } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';
import { QuizQuestionPoolSlideDialogComponent } from './quiz-question-pool-slide-dialog.component';

describe('QuizQuestionPoolSlideDialogComponent', () => {
    let fixture: ComponentFixture<QuizQuestionPoolSlideDialogComponent>;
    let component: QuizQuestionPoolSlideDialogComponent;
    let fileService: FileService;

    const slidesUrl = 'api/core/files/attachments/attachment-video-units/4/Loops.pdf?version=2';

    function question(overrides: Partial<PoolQuestion> = {}): PoolQuestion {
        return {
            id: 7,
            competencies: [],
            lectureUnitId: 4,
            lectureUnitName: 'Loops',
            language: 'en',
            questionType: 'single-choice',
            difficulty: 'MEDIUM',
            reviewState: 'PENDING',
            onFigureDescription: false,
            updatedAt: '2026-12-06T10:00:00Z',
            version: 2,
            lectureId: 3,
            lectureTitle: 'Lecture 3',
            testedPages: [50],
            slidesLink: 'attachments/attachment-video-units/4/Loops.pdf',
            slidesVersion: 2,
            ...overrides,
        };
    }

    function setup(shown: PoolQuestion = question()): void {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] }).overrideComponent(QuizQuestionPoolSlideDialogComponent, {
            remove: { imports: [PdfViewerComponent] },
            add: { imports: [MockComponent(PdfViewerComponent)] },
        });
        // The slides count is translated with the pages it names.
        vi.spyOn(TestBed.inject(TranslateService), 'instant').mockImplementation((key: string | string[], params?: object) => {
            const pages = (params as { pages?: string } | undefined)?.pages;
            return pages === undefined ? key.toString() : `${key.toString().split('.').pop()} ${pages}`;
        });
        fileService = TestBed.inject(FileService);
        fixture = TestBed.createComponent(QuizQuestionPoolSlideDialogComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('visible', true);
        fixture.componentRef.setInput('question', shown);
        fixture.detectChanges();
    }

    /** The mocked viewer the dialog renders in its overlay, if any. */
    function viewer(): PdfViewerComponent | undefined {
        const element = document.querySelector('jhi-pdf-viewer');
        return element ? (getDebugNode(element)?.componentInstance as PdfViewerComponent) : undefined;
    }

    beforeEach(() => {
        URL.createObjectURL = vi.fn(() => 'blob:slides');
        URL.revokeObjectURL = vi.fn();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should name the lecture, the lecture unit and the slide, open the PDF at the page the question tests and download it on request', () => {
        setup();
        const downloadSpy = vi.spyOn(fileService, 'downloadFile').mockReturnValue(null);

        expect(component.header()).toBe('Lecture 3 · Loops · slide 50');
        expect(document.querySelector('.tumaet-ui-dialog-title')?.textContent?.trim()).toBe('Lecture 3 · Loops · slide 50');
        expect(viewer()?.pdfUrl()).toBe(slidesUrl);
        expect(viewer()?.initialPage()).toBe(50);
        expect(document.querySelector('[data-testid="pool-slide-outdated"]')).toBeNull();

        viewer()!.downloadRequested.emit();
        expect(downloadSpy).toHaveBeenCalledWith(slidesUrl);
    });

    it('should name every slide a question tests and open the first', () => {
        setup(question({ testedPages: [50, 53] }));

        expect(component.header()).toBe('Lecture 3 · Loops · slides 50, 53');
        expect(viewer()?.initialPage()).toBe(50);
    });

    it('should name the slides in the current language', () => {
        setup();
        const translateService = TestBed.inject(TranslateService);
        vi.mocked(translateService.instant).mockImplementation((key: string | string[], params?: object) => {
            const pages = (params as { pages?: string } | undefined)?.pages;
            return `${translateService.getCurrentLang() === 'de' ? 'Folie' : 'slide'} ${pages}`;
        });

        translateService.use('de');

        expect(component.header()).toBe('Lecture 3 · Loops · Folie 50');
    });

    it('should say that the slides changed since an outdated question was written', () => {
        setup(question({ materialChanged: true }));

        expect(document.querySelector('[data-testid="pool-slide-outdated"]')?.textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.slideOutdated');
    });

    it('should load the PDF as a blob when loading it by its link fails, as the lecture page does, and say so when that fails too', () => {
        setup();
        const blobSpy = vi.spyOn(fileService, 'getBlobFromUrl').mockReturnValue(of(new Blob(['%PDF'])));

        viewer()!.loadError.emit({ pdfUrl: slidesUrl });
        fixture.detectChanges();

        expect(blobSpy).toHaveBeenCalledWith(slidesUrl);
        expect(viewer()?.pdfUrl()).toBe('blob:slides');

        viewer()!.loadError.emit({ pdfUrl: 'blob:slides' });
        fixture.detectChanges();

        expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:slides');
        expect(viewer()).toBeUndefined();
        expect(document.querySelector('[data-testid="pool-slide-load-failed"]')).not.toBeNull();
    });

    it('should say that the PDF cannot be loaded when the blob fails as well', () => {
        setup();
        vi.spyOn(fileService, 'getBlobFromUrl').mockReturnValue(throwError(() => new Error('gone')));

        viewer()!.loadError.emit({ pdfUrl: slidesUrl });
        fixture.detectChanges();

        expect(component.loadFailed()).toBe(true);
        expect(document.querySelector('[data-testid="pool-slide-load-failed"]')).not.toBeNull();
    });
});
