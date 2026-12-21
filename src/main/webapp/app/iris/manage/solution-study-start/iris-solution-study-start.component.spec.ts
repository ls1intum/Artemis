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
                { provide: CourseExerciseService, useValue: { startExerciseForStudent } },
                MockProvider(AlertService),
            ],
        });
        fixture = TestBed.createComponent(IrisSolutionStudyStartComponent);
        fixture.componentRef.setInput('exercise', { id: 5, course: { id: 1 } } as Exercise);
        fixture.detectChanges();
    }

    beforeEach(() => startExerciseForStudent.mockClear());

    it('renders nothing for an exercise outside the study', () => {
        render([7]);
        expect(fixture.nativeElement.querySelector('[data-testid="iris-solution-study-start"]')).toBeNull();
    });

    it('starts the exercise for the entered student and reports it', async () => {
        render([5]);
        const started = vi.fn();
        fixture.componentInstance.started.subscribe(started);
        const input = fixture.nativeElement.querySelector('[data-testid="iris-solution-study-login"]') as HTMLInputElement;
        input.value = ' student1 ';
        input.dispatchEvent(new Event('input'));
        fixture.detectChanges();
        await fixture.whenStable();

        (fixture.nativeElement.querySelector('[data-testid="iris-solution-study-start"]') as HTMLButtonElement).click();

        expect(startExerciseForStudent).toHaveBeenCalledExactlyOnceWith(5, 'student1');
        expect(started).toHaveBeenCalledOnce();
    });
});
