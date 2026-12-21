import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpResponse } from '@angular/common/http';
import { of } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { IrisCourseSettingsWithRateLimitDTO } from 'app/iris/shared/entities/settings/iris-course-settings.model';
import { IrisSolutionStudySettingComponent } from 'app/iris/manage/solution-study-setting/iris-solution-study-setting.component';
import { MockJhiTranslateDirective } from 'test/helpers/mocks/directive/mock-jhi-translate-directive.directive';

describe('IrisSolutionStudySettingComponent', () => {
    let fixture: ComponentFixture<IrisSolutionStudySettingComponent>;
    const updateCourseSettings = vi.fn().mockReturnValue(of(new HttpResponse()));

    const response = (solutionStudyExerciseIds: number[]) =>
        ({
            courseId: 1,
            settings: { enabled: true, variant: 'default', solutionStudyExerciseIds },
            effectiveRateLimit: {},
            applicationRateLimitDefaults: {},
        }) as IrisCourseSettingsWithRateLimitDTO;

    function render(exerciseId: number | undefined, studyExerciseIds: number[] = [7], isInstructor = true) {
        TestBed.configureTestingModule({
            imports: [IrisSolutionStudySettingComponent, MockJhiTranslateDirective],
            providers: [
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => true } },
                { provide: AccountService, useValue: { isAtLeastInstructorInCourseWithId: () => isInstructor } },
                { provide: IrisSettingsService, useValue: { getCourseSettingsWithRateLimit: () => of(response(studyExerciseIds)), updateCourseSettings } },
            ],
        });
        fixture = TestBed.createComponent(IrisSolutionStudySettingComponent);
        fixture.componentRef.setInput('exerciseId', exerciseId);
        fixture.componentRef.setInput('courseId', 1);
        fixture.detectChanges();
    }

    const checkbox = () => fixture.nativeElement.querySelector('[data-testid="iris-solution-study-setting"]');

    beforeEach(() => updateCourseSettings.mockClear());

    it('renders nothing for a user below instructor', () => {
        render(undefined, [7], false);
        expect(checkbox()).toBeNull();
    });

    it('adds a new exercise to the study when the box is checked', () => {
        render(undefined);
        fixture.componentInstance['included'].set(true);
        fixture.componentInstance.addIfChecked(5);
        expect(updateCourseSettings).toHaveBeenCalledWith(1, expect.objectContaining({ solutionStudyExerciseIds: [7, 5] }));
    });

    it('adds nothing when the box of a new exercise stays unchecked', () => {
        render(undefined);
        fixture.componentInstance.addIfChecked(5);
        expect(updateCourseSettings).not.toHaveBeenCalled();
    });

    it('only shows the choice for a saved exercise', () => {
        render(7);
        expect(checkbox().querySelector('input').disabled).toBe(true);
        expect(fixture.componentInstance['included']()).toBe(true);
        fixture.componentInstance.addIfChecked(7);
        expect(updateCourseSettings).not.toHaveBeenCalled();
    });
});
