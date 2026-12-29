import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { provideArtemisTumAetUiTranslator } from 'app/shared-ui/tum-aet-ui-integration/artemis-tumaet-ui-translator';
import { QuizAiGenerationModalComponent } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation-modal.component';
import { QuizAiGenerationService } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.service';

describe('QuizAiGenerationModalComponent', () => {
    let fixture: ComponentFixture<QuizAiGenerationModalComponent>;
    let component: QuizAiGenerationModalComponent;

    const competency = (id: number, title: string) => ({ id, title }) as CourseCompetency;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [QuizAiGenerationModalComponent],
            providers: [
                provideTranslateService(),
                provideArtemisTumAetUiTranslator(),
                { provide: AlertService, useValue: { error: vi.fn() } },
                { provide: QuizAiGenerationService, useValue: { generateQuestions: vi.fn() } },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(QuizAiGenerationModalComponent);
        fixture.componentRef.setInput('visible', false);
        fixture.componentRef.setInput('courseId', 1);
        fixture.detectChanges();
        component = fixture.componentInstance;
    });

    describe('competency loading', () => {
        const listRequest = { method: 'GET', url: '/api/atlas/courses/1/course-competencies' };
        let httpTesting: HttpTestingController;

        beforeEach(() => {
            httpTesting = TestBed.inject(HttpTestingController);
            fixture.componentRef.setInput('visible', true);
            fixture.detectChanges();
        });

        it('loads the competencies of the course once when the dialog opens', () => {
            expect(component.isLoadingCompetencies()).toBe(true);
            httpTesting.expectOne(listRequest).flush([{ id: 7, title: 'Recursion', type: 'competency', masteryThreshold: 100, optional: false, generatedByAi: false }]);
            fixture.detectChanges();

            expect(component.courseCompetencies().map(({ id, title }) => [id, title])).toEqual([[7, 'Recursion']]);
            expect(component.isLoadingCompetencies()).toBe(false);
            httpTesting.verify();
        });

        it('shows an error and does not retry when the competencies fail to load', () => {
            httpTesting.expectOne(listRequest).flush(null, { status: 500, statusText: 'Server Error' });
            fixture.detectChanges();

            expect(TestBed.inject(AlertService).error).toHaveBeenCalledExactlyOnceWith('artemisApp.quizExercise.aiGeneration.errors.competencyLoadFailed');
            expect(component.isLoadingCompetencies()).toBe(false);
            httpTesting.verify();
        });
    });

    describe('competency selection', () => {
        beforeEach(() => {
            component.courseCompetencies.set([competency(1, 'Recursion'), competency(2, 'Sorting'), competency(3, 'Graphs')]);
        });

        it('selects the competencies of the chosen ids and ignores unknown ids', () => {
            component.onCompetencySelectionChange([3, 1, 99]);

            expect(component.selectedCompetencies().map((selected) => selected.id)).toEqual([1, 3]);
            expect(component.selectedCompetencyIds()).toEqual([1, 3]);
        });

        it('clears the selection when no id is chosen', () => {
            component.onCompetencySelectionChange([2]);
            expect(component.selectedCompetencyIds()).toEqual([2]);

            component.onCompetencySelectionChange([]);

            expect(component.selectedCompetencies()).toEqual([]);
            expect(component.selectedCompetencyIds()).toEqual([]);
        });

        it('keeps the selection by id when the competency list is loaded again', () => {
            component.onCompetencySelectionChange([2]);

            // a reload delivers new objects for the same competencies
            component.courseCompetencies.set([competency(1, 'Recursion'), competency(2, 'Sorting'), competency(3, 'Graphs')]);

            expect(component.selectedCompetencyIds()).toEqual([2]);
        });

        it('can only generate in competency mode once a competency is selected', () => {
            component.selectMode('competency-graph');
            expect(component.canGenerate()).toBe(false);

            component.onCompetencySelectionChange([1]);

            expect(component.canGenerate()).toBe(true);
        });
    });
});
