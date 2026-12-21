import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockPipe, MockProvider } from 'ng-mocks';
import { of } from 'rxjs';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { IrisCourseSettingsWithRateLimitDTO } from 'app/iris/shared/entities/settings/iris-course-settings.model';
import { IrisSolutionStudyStartComponent } from 'app/iris/manage/solution-study-start/iris-solution-study-start.component';
import { MockJhiTranslateDirective } from 'test/helpers/mocks/directive/mock-jhi-translate-directive.directive';

describe('IrisSolutionStudyStartComponent', () => {
    let fixture: ComponentFixture<IrisSolutionStudyStartComponent>;
    const startExerciseForStudent = vi.fn().mockReturnValue(of(undefined));
    const getStudentsWithoutParticipation = vi.fn().mockReturnValue(
        of([
            { login: 'student1', name: 'Ada Lovelace' },
            { login: 'student2', name: 'Alan Turing' },
        ]),
    );

    const settings = (solutionStudyExerciseIds: number[]) =>
        ({
            courseId: 1,
            settings: { enabled: true, variant: 'default', solutionStudyExerciseIds },
            effectiveRateLimit: {},
            applicationRateLimitDefaults: {},
        }) as IrisCourseSettingsWithRateLimitDTO;

    function render(studyExerciseIds: number[]) {
        TestBed.configureTestingModule({
            imports: [IrisSolutionStudyStartComponent, MockPipe(ArtemisTranslatePipe), MockJhiTranslateDirective],
            providers: [
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => true } },
                { provide: IrisSettingsService, useValue: { getCourseSettingsWithRateLimit: () => of(settings(studyExerciseIds)) } },
                { provide: CourseExerciseService, useValue: { startExerciseForStudent, getStudentsWithoutParticipation } },
                MockProvider(AlertService),
            ],
        });
        fixture = TestBed.createComponent(IrisSolutionStudyStartComponent);
        fixture.componentRef.setInput('exercise', { id: 5, course: { id: 1 } } as Exercise);
        fixture.detectChanges();
    }

    const element = (testId: string): HTMLElement | null => document.querySelector(`[data-testid="${testId}"]`);

    beforeEach(() => {
        startExerciseForStudent.mockClear();
        getStudentsWithoutParticipation.mockClear();
    });

    it('renders nothing for an exercise outside the study', () => {
        render([7]);
        expect(element('iris-solution-study-open')).toBeNull();
    });

    it('lists the students who have not started, filters them and starts one', async () => {
        render([5]);
        const started = vi.fn();
        fixture.componentInstance.started.subscribe(started);

        element('iris-solution-study-open')!.click();
        fixture.detectChanges();
        await fixture.whenStable();
        expect(getStudentsWithoutParticipation).toHaveBeenCalledExactlyOnceWith(5);
        expect(element('iris-solution-study-start-student1')).not.toBeNull();

        fixture.componentInstance['filter'].set('turing');
        fixture.detectChanges();
        expect(element('iris-solution-study-start-student1')).toBeNull();

        element('iris-solution-study-start-student2')!.click();
        fixture.detectChanges();

        expect(startExerciseForStudent).toHaveBeenCalledExactlyOnceWith(5, 'student2');
        expect(started).toHaveBeenCalledOnce();
        expect(element('iris-solution-study-start-student2')).toBeNull();
    });
});
