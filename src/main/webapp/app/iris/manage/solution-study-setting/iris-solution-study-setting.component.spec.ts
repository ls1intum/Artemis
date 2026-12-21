import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { of, throwError } from 'rxjs';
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
        export: vi.fn(),
        end: vi.fn(),
    };

    function render(exerciseId: number | undefined, isInstructor = true) {
        study.end.mockReturnValue(of(undefined));
        study.export.mockReturnValue(of(new Blob(['zip'])));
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
        fixture.componentRef.setInput('inStudy', exerciseId === 7);
        fixture.componentRef.setInput('courseId', 1);
        fixture.detectChanges();
    }

    const element = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);

    beforeEach(() => vi.clearAllMocks());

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

    it('automatically ends the study after receiving the ZIP with a single confirmation', () => {
        render(7);
        expect(element('iris-solution-study-end').disabled).toBe(true);

        const input = element('iris-solution-study-until');
        input.value = '2026-12-21T15:00:30';
        input.dispatchEvent(new Event('input'));
        fixture.detectChanges();
        const confirm = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
        element('iris-solution-study-end').click();
        expect(study.export).not.toHaveBeenCalled();
        confirm.mock.calls[0][0].accept();
        fixture.detectChanges();
        expect(study.export).toHaveBeenCalledExactlyOnceWith(7, new Date('2026-12-21T15:00:30').toISOString());
        expect(downloadFile).toHaveBeenCalledWith(expect.any(Blob), 'iris-solution-study-7.zip');
        expect(study.end).toHaveBeenCalledExactlyOnceWith(7);
        expect(downloadFile).toHaveBeenCalledBefore(study.end);
        expect(element('iris-solution-study-end')).toBeNull();
    });

    it('keeps the assignments when receiving the archive fails', () => {
        render(7);
        study.export.mockReturnValue(throwError(() => new Error('transfer interrupted')));
        fixture.componentInstance['until'].set('2026-12-21T15:00:30');
        fixture.detectChanges();
        const confirm = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
        element('iris-solution-study-end').click();
        confirm.mock.calls[0][0].accept();
        fixture.detectChanges();
        expect(study.end).not.toHaveBeenCalled();
        expect(downloadFile).not.toHaveBeenCalled();
        expect(element('iris-solution-study-end').disabled).toBe(false);
    });
});
