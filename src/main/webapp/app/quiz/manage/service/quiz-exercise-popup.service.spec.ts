import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { Router } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { Subject } from 'rxjs';
import { QuizExercisePopupService } from './quiz-exercise-popup.service';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { Course } from 'app/course/shared/entities/course.model';
import { Component } from '@angular/core';

@Component({ template: '' })
class MockModalComponent {}

describe('QuizExercisePopupService', () => {
    let service: QuizExercisePopupService;
    let dialogService: TumAetUiDialogService;
    let router: Router;

    const course = { id: 123 } as Course;
    const quizExercise: QuizExercise = {
        id: 456,
        title: 'Test Quiz',
        course: course,
        numberOfAssessmentsOfCorrectionRounds: [],
        secondCorrectionEnabled: false,
        studentAssignedTeamIdComputed: false,
    };

    /** Creates a dialog-ref mock backed by a controllable onClose subject. */
    const createDialogRefMock = () => {
        const onClose = new Subject<unknown>();
        return { ref: { onClose } as unknown as TumAetUiDialogRef, onClose };
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [QuizExercisePopupService, MockProvider(TumAetUiDialogService), MockProvider(Router), { provide: TranslateService, useClass: MockTranslateService }],
        });

        service = TestBed.inject(QuizExercisePopupService);
        dialogService = TestBed.inject(TumAetUiDialogService);
        router = TestBed.inject(Router);
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.clearAllMocks();
    });

    it('should be created', () => {
        expect(service).toBeTruthy();
    });

    it('should open the dialog and pass the quiz exercise and files via data', async () => {
        const files = new Map<string, File>();
        files.set('test.png', new File([''], 'test.png'));

        const { ref, onClose } = createDialogRefMock();
        const openSpy = vi.spyOn(dialogService, 'open').mockReturnValue(ref);
        const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

        const result = await service.open(MockModalComponent, quizExercise, files, true);

        expect(result).toBe(ref);
        // Assert the full dialog-option contract: dismissableMask false keeps the dialog open on a backdrop click, and the
        // header-less dialog needs an accessible name.
        expect(openSpy).toHaveBeenCalledWith(MockModalComponent, {
            size: 'medium',
            closeOnEscape: true,
            dismissableMask: false,
            showHeader: false,
            ariaLabel: 'artemisApp.quizExercise.re-evaluate.warning.warning',
            data: { quizExercise, files, includeCategories: true },
        });

        // re-evaluate result navigates to the quiz exercises overview
        onClose.next('re-evaluate');
        expect(navigateSpy).toHaveBeenCalledWith(['/course-management/' + course.id + '/quiz-exercises']);
    });

    it('should navigate to quiz exercises on re-evaluate result', async () => {
        const files = new Map<string, File>();
        const { ref, onClose } = createDialogRefMock();
        vi.spyOn(dialogService, 'open').mockReturnValue(ref);
        const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

        await service.open(MockModalComponent, quizExercise, files, true);

        onClose.next('re-evaluate');
        expect(navigateSpy).toHaveBeenCalledWith(['/course-management/123/quiz-exercises']);
    });

    it('should clear popup outlet on other result', async () => {
        const files = new Map<string, File>();
        const { ref, onClose } = createDialogRefMock();
        vi.spyOn(dialogService, 'open').mockReturnValue(ref);
        const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

        await service.open(MockModalComponent, quizExercise, files, true);

        onClose.next('other');
        expect(navigateSpy).toHaveBeenCalledWith([{ outlets: { popup: null } }], { replaceUrl: true, queryParamsHandling: 'merge' });
    });

    it('should clear popup outlet on dialog dismiss', async () => {
        const files = new Map<string, File>();
        const { ref, onClose } = createDialogRefMock();
        vi.spyOn(dialogService, 'open').mockReturnValue(ref);
        const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

        await service.open(MockModalComponent, quizExercise, files, true);

        onClose.next(undefined);
        expect(navigateSpy).toHaveBeenCalledWith([{ outlets: { popup: null } }], { replaceUrl: true, queryParamsHandling: 'merge' });
    });

    it('should return existing dialog ref if already open', async () => {
        const files = new Map<string, File>();
        const { ref } = createDialogRefMock();

        const openSpy = vi.spyOn(dialogService, 'open').mockReturnValue(ref);

        const firstResult = await service.open(MockModalComponent, quizExercise, files, true);
        const secondResult = await service.open(MockModalComponent, quizExercise, files, true);

        expect(firstResult).toBe(secondResult);
        expect(openSpy).toHaveBeenCalledOnce();
    });

    it('should clear the cached dialog ref on re-evaluate close so a subsequent open creates a new dialog', async () => {
        const files = new Map<string, File>();
        const first = createDialogRefMock();
        const second = createDialogRefMock();

        const openSpy = vi.spyOn(dialogService, 'open').mockReturnValueOnce(first.ref).mockReturnValueOnce(second.ref);
        vi.spyOn(router, 'navigate').mockResolvedValue(true);

        const firstResult = await service.open(MockModalComponent, quizExercise, files, true);
        expect(firstResult).toBe(first.ref);
        expect(openSpy).toHaveBeenCalledOnce();

        // Closing via the 're-evaluate' path must clear the cached singleton ref.
        first.onClose.next('re-evaluate');

        const secondResult = await service.open(MockModalComponent, quizExercise, files, true);
        expect(secondResult).toBe(second.ref);
        expect(secondResult).not.toBe(firstResult);
        expect(openSpy).toHaveBeenCalledTimes(2);
    });
});
