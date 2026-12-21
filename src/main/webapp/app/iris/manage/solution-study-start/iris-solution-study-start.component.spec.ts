import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpResponse } from '@angular/common/http';
import { MockPipe, MockProvider } from 'ng-mocks';
import { of } from 'rxjs';
import { User } from 'app/account/user/user.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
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
    const searchStudents = vi.fn().mockReturnValue(of(new HttpResponse({ body: [{ id: 3, login: 'student1', name: 'Student One' } as User] })));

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
                { provide: CourseManagementService, useValue: { searchStudents } },
                { provide: CourseExerciseService, useValue: { startExerciseForStudent } },
                MockProvider(AlertService),
            ],
        });
        fixture = TestBed.createComponent(IrisSolutionStudyStartComponent);
        fixture.componentRef.setInput('exercise', { id: 5, course: { id: 1 } } as Exercise);
        fixture.detectChanges();
    }

    const element = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);

    beforeEach(() => {
        vi.useFakeTimers();
        startExerciseForStudent.mockClear();
        searchStudents.mockClear();
    });

    afterEach(() => vi.useRealTimers());

    it('renders nothing for an exercise outside the study', () => {
        render([7]);
        expect(element('iris-solution-study-search')).toBeNull();
    });

    it('finds a student and starts the exercise for them', () => {
        render([5]);
        const started = vi.fn();
        fixture.componentInstance.started.subscribe(started);

        const input = element('iris-solution-study-search') as HTMLInputElement;
        input.value = 'stu';
        input.dispatchEvent(new Event('input'));
        vi.advanceTimersByTime(200);
        fixture.detectChanges();
        expect(searchStudents).toHaveBeenCalledExactlyOnceWith(1, 'stu', 0, 25);

        (element('iris-solution-study-start-student1') as HTMLButtonElement).click();
        fixture.detectChanges();

        expect(startExerciseForStudent).toHaveBeenCalledExactlyOnceWith(5, 'student1');
        expect(started).toHaveBeenCalledOnce();
        expect(element('iris-solution-study-start-student1')).toBeNull();
    });
});
