import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import dayjs from 'dayjs/esm';
import { of, throwError } from 'rxjs';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { downloadFile } from 'app/foundation/util/download.util';
import { IrisSolutionStudyService } from 'app/iris/manage/solution-study/iris-solution-study.service';
import { IrisSolutionStudyEndComponent } from 'app/iris/manage/solution-study-end/iris-solution-study-end.component';
import { MockJhiTranslateDirective } from 'test/helpers/mocks/directive/mock-jhi-translate-directive.directive';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

vi.mock('app/foundation/util/download.util', () => ({ downloadFile: vi.fn() }));

describe('IrisSolutionStudyEndComponent', () => {
    let fixture: ComponentFixture<IrisSolutionStudyEndComponent>;
    const alert = { error: vi.fn() };
    const study = {
        hasData: vi.fn(),
        end: vi.fn(),
        export: vi.fn(),
        deleteData: vi.fn(),
    };

    function render(running: boolean, hasData = false) {
        study.hasData.mockReturnValue(of(hasData));
        study.end.mockReturnValue(of(undefined));
        study.export.mockReturnValue(of(new Blob(['zip'])));
        study.deleteData.mockReturnValue(of(undefined));
        TestBed.configureTestingModule({
            imports: [IrisSolutionStudyEndComponent, MockJhiTranslateDirective],
            providers: [
                { provide: IrisSolutionStudyService, useValue: study },
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => true } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useValue: alert },
            ],
        });
        fixture = TestBed.createComponent(IrisSolutionStudyEndComponent);
        fixture.componentRef.setInput('exerciseId', 7);
        fixture.componentRef.setInput('running', running);
        fixture.detectChanges();
    }

    const element = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);

    function clickAndConfirm(testId: string) {
        const confirm = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
        element(testId).click();
        confirm.mock.calls[0][0].accept();
        fixture.detectChanges();
    }

    beforeEach(() => vi.clearAllMocks());

    it('shows nothing and asks once for an exercise without a study', () => {
        render(false);
        expect(study.hasData).toHaveBeenCalledExactlyOnceWith(7);
        expect(element('iris-solution-study-end-section')).toBeNull();
    });

    it('ends a running study without asking for data, then offers export and deletion', () => {
        render(true);
        expect(study.hasData).not.toHaveBeenCalled();
        expect(element('iris-solution-study-delete')).toBeNull();
        clickAndConfirm('iris-solution-study-end');
        expect(study.end).toHaveBeenCalledExactlyOnceWith(7);
        expect(element('iris-solution-study-end')).toBeNull();
        expect(element('iris-solution-study-delete')).not.toBeNull();
    });

    it('exports through the chosen time as often as needed', () => {
        render(false, true);
        expect(element('iris-solution-study-export').disabled).toBe(true);
        const until = dayjs('2026-12-21T15:00:30');
        fixture.componentInstance['until'].set(until);
        fixture.detectChanges();
        element('iris-solution-study-export').click();
        element('iris-solution-study-export').click();
        expect(study.export).toHaveBeenCalledTimes(2);
        expect(study.export).toHaveBeenCalledWith(7, until.toISOString());
        expect(downloadFile).toHaveBeenCalledWith(expect.any(Blob), 'iris-solution-study-7.zip');
        expect(element('iris-solution-study-end-section')).not.toBeNull();
    });

    it('deletes the data of an ended study and hides the box', () => {
        render(false, true);
        clickAndConfirm('iris-solution-study-delete');
        expect(study.deleteData).toHaveBeenCalledExactlyOnceWith(7);
        expect(element('iris-solution-study-end-section')).toBeNull();
    });

    it('keeps the data and reports a failed request', () => {
        render(false, true);
        study.deleteData.mockReturnValue(throwError(() => new Error('failed')));
        clickAndConfirm('iris-solution-study-delete');
        expect(alert.error).toHaveBeenCalledWith('artemisApp.iris.solutionStudySetting.failed');
        expect(element('iris-solution-study-delete').disabled).toBe(false);
    });
});
