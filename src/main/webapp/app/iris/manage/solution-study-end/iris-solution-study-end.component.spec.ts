import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import dayjs from 'dayjs/esm';
import { of, throwError } from 'rxjs';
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

    it('still says that an ended study with deleted data was a study', () => {
        render(false);
        expect(study.hasData).toHaveBeenCalledExactlyOnceWith(7);
        expect(element('iris-solution-study-deleted')).not.toBeNull();
        expect(element('iris-solution-study-export')).toBeNull();
    });

    it('ends a running study, then asks for its data and offers export and deletion', () => {
        render(true, true);
        expect(study.hasData).not.toHaveBeenCalled();
        expect(element('iris-solution-study-delete')).toBeNull();
        clickAndConfirm('iris-solution-study-end');
        expect(study.end).toHaveBeenCalledExactlyOnceWith(7);
        expect(study.hasData).toHaveBeenCalledExactlyOnceWith(7);
        expect(element('iris-solution-study-end')).toBeNull();
        expect(element('iris-solution-study-delete')).not.toBeNull();
    });

    it('offers no export after ending a study that nobody was started for', () => {
        render(true);
        clickAndConfirm('iris-solution-study-end');
        expect(element('iris-solution-study-export')).toBeNull();
        expect(element('iris-solution-study-deleted')).not.toBeNull();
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

    it('does not export an earlier date while the typed cutoff is invalid', () => {
        render(false, true);
        fixture.componentInstance['until'].set(dayjs('2026-12-21T15:00:30'));
        fixture.componentInstance['untilValid'].set(false);
        fixture.detectChanges();
        expect(element('iris-solution-study-export').disabled).toBe(true);
    });

    it('deletes the data of an ended study and keeps saying that it was a study', () => {
        render(false, true);
        clickAndConfirm('iris-solution-study-delete');
        expect(study.deleteData).toHaveBeenCalledExactlyOnceWith(7);
        expect(element('iris-solution-study-delete')).toBeNull();
        expect(element('iris-solution-study-deleted')).not.toBeNull();
    });

    it('keeps the data and reports a failed request', () => {
        render(false, true);
        study.deleteData.mockReturnValue(throwError(() => new Error('failed')));
        clickAndConfirm('iris-solution-study-delete');
        expect(alert.error).toHaveBeenCalledWith('artemisApp.iris.solutionStudySetting.failed');
        expect(element('iris-solution-study-delete').disabled).toBe(false);
    });
});
