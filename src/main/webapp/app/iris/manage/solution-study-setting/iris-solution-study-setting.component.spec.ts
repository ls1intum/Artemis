import { describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { ExerciseMode } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { IrisSolutionStudySettingComponent } from 'app/iris/manage/solution-study-setting/iris-solution-study-setting.component';
import { MockJhiTranslateDirective } from 'test/helpers/mocks/directive/mock-jhi-translate-directive.directive';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('IrisSolutionStudySettingComponent', () => {
    let fixture: ComponentFixture<IrisSolutionStudySettingComponent>;
    function render(exerciseId: number | undefined, isInstructor = true) {
        TestBed.configureTestingModule({
            imports: [IrisSolutionStudySettingComponent, MockJhiTranslateDirective],
            providers: [
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => true } },
                { provide: AccountService, useValue: { isAtLeastInstructorInCourseWithId: () => isInstructor } },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        fixture = TestBed.createComponent(IrisSolutionStudySettingComponent);
        fixture.componentRef.setInput('exerciseId', exerciseId);
        fixture.componentRef.setInput('inStudy', exerciseId === 7);
        fixture.componentRef.setInput('courseId', 1);
        fixture.detectChanges();
    }

    const element = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);

    it('renders nothing for a user below instructor', () => {
        render(undefined, false);
        expect(element('iris-solution-study-setting')).toBeNull();
    });

    it('adds a new exercise to the study only when the box is checked', () => {
        render(undefined);
        expect(fixture.componentInstance.startStudy()).toBe(false);
        fixture.componentInstance['included'].set(true);
        expect(fixture.componentInstance.startStudy()).toBe(true);
    });

    it('only shows the choice for a saved exercise', () => {
        render(7);
        expect(element('iris-solution-study-setting').querySelector('input').disabled).toBe(true);
        expect(fixture.componentInstance['included']()).toBe(true);
    });

    it('blocks a team exercise and drops a box checked before the switch to team', () => {
        render(undefined);
        fixture.componentInstance['included'].set(true);
        fixture.componentRef.setInput('exerciseMode', ExerciseMode.TEAM);
        fixture.detectChanges();
        expect(element('iris-solution-study-setting').querySelector('input').disabled).toBe(true);
        expect(element('iris-solution-study-team-hint')).not.toBeNull();
        expect(fixture.componentInstance['included']()).toBe(false);
        fixture.componentRef.setInput('exerciseMode', ExerciseMode.INDIVIDUAL);
        fixture.detectChanges();
        expect(fixture.componentInstance.startStudy()).toBe(false);
    });

    it('reads the course id of an import route, which arrives as text', () => {
        render(undefined);
        fixture.componentRef.setInput('courseId', '3');
        fixture.detectChanges();
        expect(fixture.componentInstance.courseId()).toBe(3);
    });
});
