import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { ExerciseReviewApi } from 'app/openapi/api/exercise-review-api';
import { HyperionExerciseGenerationApi } from 'app/openapi/api/hyperion-exercise-generation-api';
import { ProgrammingExerciseGradingService } from 'app/programming/manage/services/programming-exercise-grading.service';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ExerciseReadinessComponent } from './exercise-readiness.component';

describe('ExerciseReadinessComponent', () => {
    async function setup(enabled = true, owner = true) {
        const response = (id: number) =>
            of({
                body: {
                    id,
                    course: { id: 7 },
                    title: 'Parcel ' + id,
                    maxPoints: id,
                    problemStatement: '[task][Compute postage](hidden)',
                    competencyLinks: [{ competency: { title: 'Calculate postage', taxonomy: 'APPLY' } }],
                },
            });
        const api = {
            getExerciseGenerationStatus: vi.fn(() =>
                of({ ownedByCaller: owner, mode: 'GENERATE', input: { prompt: 'Learning goal: Private goal' }, run: { sourceExerciseId: 2 } }),
            ),
            simulateStudent: vi.fn(() => of({ firstStep: 'Read the contract', ambiguity: 'None', shortcut: 'None', workload: '20 min' })),
        };
        const list = vi.fn(() =>
            of({
                body: [
                    { id: 1, title: 'Source' },
                    { id: 2, title: 'Alternative' },
                    { id: 4, title: 'Alternative' },
                    { id: 3, exerciseGroup: {} },
                ],
            }),
        );
        const grading = vi.fn(() => of([]));
        await TestBed.configureTestingModule({
            imports: [ExerciseReadinessComponent],
            providers: [
                provideRouter([]),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => enabled } },
                { provide: CourseExerciseService, useValue: { findAllProgrammingExercisesForCourse: list } },
                { provide: ExerciseReviewApi, useValue: { getThreads: () => of([]) } },
                { provide: HyperionExerciseGenerationApi, useValue: api },
                { provide: ProgrammingExerciseGradingService, useValue: { loadTestCases: grading } },
                {
                    provide: ProgrammingExerciseService,
                    useValue: {
                        find: response,
                        findWithTemplateAndSolutionParticipationAndLatestResults: response,
                        getTemplateRepositoryTestFilesWithContent: () => of(new Map([['task.py', '# TODO']])),
                        getSolutionRepositoryTestFilesWithContent: () => throwError(() => new Error('unavailable')),
                    },
                },
            ],
        }).compileComponents();
        const fixture = TestBed.createComponent(ExerciseReadinessComponent);
        fixture.componentRef.setInput('exerciseId', 1);
        fixture.componentRef.setInput('courseId', 7);
        const render = async () => {
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        };
        await render();
        return { api, list, grading, render, review: fixture.componentInstance };
    }

    it('never sends private goals, solution code or grading evidence to the student walkthrough and clears it on reload', async () => {
        const { review, api, list, grading, render } = await setup();
        expect(review['goals']()).toBe('Calculate postage\nPrivate goal');
        expect(review['teaching']()?.goals[0].level).toBe('APPLY');
        expect(review['current']()?.checks.files).toBe(false);
        expect(api.simulateStudent).not.toHaveBeenCalled();
        expect(list).not.toHaveBeenCalled();
        review['section'].set('student');
        review['simulate']();
        await render();
        expect(api.simulateStudent).toHaveBeenCalledWith(7, { prompt: 'Compute postage\n\ntask.py\n# TODO' });
        expect(review['walkthrough'].value()?.workload).toBe('20 min');
        const counts = vi.fn();
        review.threadCount.subscribe(counts);
        review['refresh']();
        await render();
        expect(counts).toHaveBeenCalledExactlyOnceWith(0);
        expect(review['walkthrough'].value()).toBeUndefined();
        expect(grading).toHaveBeenCalledTimes(2);
    });

    it('compares only another non-exam exercise from this course and ignores a different owner’s prompt', async () => {
        const { review, list, render } = await setup(true, false);
        expect(review['goals']()).toBe('Calculate postage');
        const counts = vi.fn();
        review.threadCount.subscribe(counts);
        review['section'].set('compare');
        await render();
        expect(counts).not.toHaveBeenCalled();
        expect(list).toHaveBeenCalledWith(7);
        expect(review['exercisesForComparison'].value()).toEqual([
            { label: 'Alternative (#2)', value: 2 },
            { label: 'Alternative (#4)', value: 4 },
        ]);
        expect(review['differences']()).toContainEqual({ name: 'points', current: 1, other: 2, different: true });
    });

    it('can review ordinary saved exercise data without generation history or AI calls', async () => {
        const { review, api, render } = await setup(false);
        review['simulate']();
        await render();
        expect(review['current']()?.exercise.title).toBe('Parcel 1');
        expect(api.getExerciseGenerationStatus).not.toHaveBeenCalled();
        expect(api.simulateStudent).not.toHaveBeenCalled();
    });
});
