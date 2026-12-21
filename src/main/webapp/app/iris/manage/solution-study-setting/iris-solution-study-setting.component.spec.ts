import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { of } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { ExerciseMode } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { downloadFile } from 'app/foundation/util/download.util';
import { IrisSolutionStudyService } from 'app/iris/manage/solution-study/iris-solution-study.service';
import { IrisSolutionStudySettingComponent } from 'app/iris/manage/solution-study-setting/iris-solution-study-setting.component';
import { MockJhiTranslateDirective } from 'test/helpers/mocks/directive/mock-jhi-translate-directive.directive';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

vi.mock('app/foundation/util/download.util', () => ({ downloadFile: vi.fn() }));

describe('IrisSolutionStudySettingComponent', () => {
    let fixture: ComponentFixture<IrisSolutionStudySettingComponent>;
    const study = {
        isStudyExercise: vi.fn(),
        addExercise: vi.fn(),
        export: vi.fn(),
        end: vi.fn(),
    };

    function render(exerciseId: number | undefined, studyExerciseIds: number[] = [7], isInstructor = true) {
        study.isStudyExercise.mockImplementation((id: number) => of(studyExerciseIds.includes(id)));
        study.addExercise.mockReturnValue(of(undefined));
        study.export.mockReturnValue(of(new Blob(['zip'])));
        study.end.mockReturnValue(of(undefined));
        TestBed.configureTestingModule({
            imports: [IrisSolutionStudySettingComponent, MockJhiTranslateDirective],
            providers: [
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => true } },
                { provide: AccountService, useValue: { isAtLeastInstructorInCourseWithId: () => isInstructor } },
                { provide: IrisSolutionStudyService, useValue: study },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useValue: { error: vi.fn() } },
            ],
        });
        fixture = TestBed.createComponent(IrisSolutionStudySettingComponent);
        fixture.componentRef.setInput('exerciseId', exerciseId);
        fixture.componentRef.setInput('courseId', 1);
        fixture.detectChanges();
    }

    const element = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);

    beforeEach(() => vi.clearAllMocks());

    it('renders nothing for a user below instructor', () => {
        render(undefined, [7], false);
        expect(element('iris-solution-study-setting')).toBeNull();
    });

    it('adds a new exercise to the study only when the box is checked', () => {
        render(undefined);
        fixture.componentInstance.addIfChecked(5);
        expect(study.addExercise).not.toHaveBeenCalled();
        fixture.componentInstance['included'].set(true);
        fixture.componentInstance.addIfChecked(5);
        expect(study.addExercise).toHaveBeenCalledExactlyOnceWith(5);
    });

    it('only shows the choice for a saved exercise', () => {
        render(7);
        expect(element('iris-solution-study-setting').querySelector('input').disabled).toBe(true);
        expect(fixture.componentInstance['included']()).toBe(true);
        fixture.componentInstance.addIfChecked(7);
        expect(study.addExercise).not.toHaveBeenCalled();
    });

    it('blocks a team exercise and drops a box checked before the switch to team', () => {
        render(undefined);
        fixture.componentInstance['included'].set(true);
        fixture.componentRef.setInput('exerciseMode', ExerciseMode.TEAM);
        fixture.detectChanges();
        expect(element('iris-solution-study-setting').querySelector('input').disabled).toBe(true);
        expect(element('iris-solution-study-team-hint')).not.toBeNull();
        fixture.componentInstance.addIfChecked(5);
        expect(study.addExercise).not.toHaveBeenCalled();
    });

    it('reads the course id of an import route, which arrives as text', () => {
        render(undefined);
        fixture.componentRef.setInput('courseId', '3');
        fixture.detectChanges();
        expect(fixture.componentInstance.courseId()).toBe(3);
    });

    it('ends the study only after the export and after the instructor confirmed', () => {
        render(7);
        expect(element('iris-solution-study-end').disabled).toBe(true);

        element('iris-solution-study-export').click();
        fixture.detectChanges();
        expect(downloadFile).toHaveBeenCalledWith(expect.any(Blob), 'iris-solution-study-7.zip');
        expect(element('iris-solution-study-end').disabled).toBe(false);

        const confirm = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
        element('iris-solution-study-end').click();
        expect(study.end).not.toHaveBeenCalled();
        confirm.mock.calls[0][0].accept();
        fixture.detectChanges();
        expect(study.end).toHaveBeenCalledExactlyOnceWith(7);
        expect(element('iris-solution-study-end')).toBeNull();
    });
});
