import { describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizQuestionPoolCreateQuizDialogComponent } from './quiz-question-pool-create-quiz-dialog.component';
import { PoolLectureUnit, PoolSelectionCandidate, PoolSelectionRequest } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

describe('QuizQuestionPoolCreateQuizDialogComponent', () => {
    let fixture: ComponentFixture<QuizQuestionPoolCreateQuizDialogComponent>;
    let component: QuizQuestionPoolCreateQuizDialogComponent;

    const competencies = [
        { id: 9, title: 'Arrays' },
        { id: 10, title: 'Loops' },
    ];

    function unit(competencyId: number, lectureUnitId: number, name: string): PoolLectureUnit {
        return {
            competencyId,
            competencyTitle: 'C',
            lectureUnitId,
            lectureUnitName: name,
            lectureTitle: 'Lecture 1',
            excluded: false,
            questionCount: 1,
        };
    }

    function candidate(questionId: number, competencyId: number, lectureUnitId: number, overrides: Partial<PoolSelectionCandidate> = {}): PoolSelectionCandidate {
        return { questionId, competencyId, lectureUnitId, questionType: 'single-choice', difficulty: 'MEDIUM', ...overrides };
    }

    const lectureUnits = [unit(9, 90, 'Unit 9'), unit(10, 100, 'Unit 10'), unit(10, 110, 'Unit 11')];
    const candidates = [candidate(1, 9, 90), candidate(2, 9, 90, { questionType: 'multiple-choice', difficulty: 'HARD' }), candidate(3, 10, 100), candidate(4, 10, 100)];

    function setup(initialCompetencyIds: number[] = []): void {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(QuizQuestionPoolCreateQuizDialogComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('visible', true);
        fixture.componentRef.setInput('competencies', competencies);
        fixture.componentRef.setInput('lectureUnits', lectureUnits);
        fixture.componentRef.setInput('candidates', candidates);
        fixture.componentRef.setInput('initialCompetencyIds', initialCompetencyIds);
        fixture.detectChanges();
    }

    it('should start from every competency with all units, types and difficulties and count the matching questions', () => {
        setup();

        expect(component.selectedCompetencyIds()).toEqual([9, 10]);
        expect(component.selectedLectureUnitIds()).toEqual([]);
        expect(component.count()).toBe(10);
        expect(component.unitOptions().map((option) => option.value)).toEqual([90, 100, 110]);
        expect(component.typeOptions().map((option) => option.value)).toEqual(['single-choice', 'multiple-choice']);
        expect(component.difficultyOptions().map((option) => option.value)).toEqual(['MEDIUM', 'HARD']);
        expect(component.availableCount()).toBe(4);
        expect(component.isValid()).toBe(true);
    });

    it('should count a question that counts for several chosen competencies once', () => {
        setup();
        fixture.componentRef.setInput('candidates', [candidate(1, 9, 90), candidate(1, 10, 90), candidate(2, 10, 100)]);

        expect(component.availableCount()).toBe(2);
    });

    it.each([
        ['pool-quiz-competencies', 'competencies'],
        ['pool-quiz-lecture-units', 'lectureUnits'],
        ['pool-quiz-count', 'count'],
        ['pool-quiz-types', 'questionTypes'],
        ['pool-quiz-difficulties', 'difficulties'],
    ])('should label the field %s through a shared form field', (controlId, labelKey) => {
        setup();
        const label = document.querySelector(`tumaet-ui-form-field label[for="${controlId}"]`);

        expect(label?.textContent?.trim()).toBe(`artemisApp.hyperion.quizQuestionPool.createQuiz.${labelKey}`);
    });

    it('should name the question types and difficulties as the AI generation dialog does, in the current language', () => {
        setup();
        const translateService = TestBed.inject(TranslateService);
        vi.spyOn(translateService, 'instant').mockImplementation((key: string | string[]) => `${translateService.getCurrentLang() ?? 'en'}:${key.toString()}`);
        // A new list of candidates recomputes the labels in the current language.
        fixture.componentRef.setInput('candidates', [...candidates]);
        expect(component.typeOptions().map((option) => option.label)).toEqual([
            'en:artemisApp.quizExercise.aiGeneration.types.single-choice',
            'en:artemisApp.quizExercise.aiGeneration.types.multiple-choice',
        ]);
        expect(component.difficultyOptions().map((option) => option.label)).toEqual([
            'en:artemisApp.quizExercise.aiGeneration.configuration.difficultyLevels.medium',
            'en:artemisApp.quizExercise.aiGeneration.configuration.difficultyLevels.hard',
        ]);

        translateService.use('de');

        expect(component.typeOptions()[0].label).toBe('de:artemisApp.quizExercise.aiGeneration.types.single-choice');
        expect(component.difficultyOptions()[0].label).toBe('de:artemisApp.quizExercise.aiGeneration.configuration.difficultyLevels.medium');
    });

    it('should start from the competencies the page filters by that it offers', () => {
        setup([10, 42]);

        expect(component.selectedCompetencyIds()).toEqual([10]);
        expect(component.unitOptions().map((option) => option.value)).toEqual([100, 110]);
        expect(component.availableCount()).toBe(2);
    });

    it('should drop lecture units that no longer belong to a chosen competency and narrow the count by the choices', () => {
        setup();
        component.selectedLectureUnitIds.set([90, 100]);

        component.setCompetencies([9]);

        expect(component.selectedLectureUnitIds()).toEqual([90]);
        component.selectedTypes.set(['multiple-choice']);
        expect(component.availableCount()).toBe(1);
        component.selectedDifficulties.set(['MEDIUM']);
        expect(component.availableCount()).toBe(0);
    });

    it('should emit the request with absent filters for unrestricted dimensions', () => {
        setup();
        const requests: PoolSelectionRequest[] = [];
        component.create.subscribe((request) => requests.push(request));
        component.count.set(4);

        component.submit();

        expect(requests).toEqual([{ competencyIds: [9, 10], lectureUnitIds: undefined, count: 4, questionTypes: undefined, difficulties: undefined }]);
    });

    it('should emit the chosen filters and refuse an invalid request', () => {
        setup();
        const requests: PoolSelectionRequest[] = [];
        component.create.subscribe((request) => requests.push(request));
        component.setCompetencies([9]);
        component.selectedLectureUnitIds.set([90]);
        component.selectedTypes.set(['single-choice']);
        component.selectedDifficulties.set(['MEDIUM']);

        component.submit();
        expect(requests).toEqual([{ competencyIds: [9], lectureUnitIds: [90], count: 10, questionTypes: ['single-choice'], difficulties: ['MEDIUM'] }]);

        component.count.set(0);
        expect(component.isValid()).toBe(false);
        component.submit();
        expect(requests).toHaveLength(1);
    });

    it('should close on cancel and reset when reopened', () => {
        setup();
        const visibleSpy = vi.fn();
        component.visible.subscribe(visibleSpy);
        component.setCompetencies([9]);
        component.count.set(3);

        component.cancel();
        expect(visibleSpy).toHaveBeenCalledWith(false);

        fixture.componentRef.setInput('visible', false);
        fixture.detectChanges();
        fixture.componentRef.setInput('visible', true);
        fixture.detectChanges();

        expect(component.selectedCompetencyIds()).toEqual([9, 10]);
        expect(component.count()).toBe(10);
    });
});
