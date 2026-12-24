import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { Subject, of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { PlagiarismStatus } from 'app/plagiarism/shared/entities/PlagiarismStatus';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { MockDirective } from 'ng-mocks';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { PlagiarismHeaderComponent } from 'app/plagiarism/manage/plagiarism-header/plagiarism-header.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { PlagiarismComparison } from 'app/plagiarism/shared/entities/PlagiarismComparison';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';

describe('Plagiarism Header Component', () => {
    let comp: PlagiarismHeaderComponent;
    let fixture: ComponentFixture<PlagiarismHeaderComponent>;
    let plagiarismCasesService: PlagiarismCasesService;
    const alertServiceMock = { error: vi.fn(), addAlert: vi.fn() };

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [PlagiarismHeaderComponent, MockDirective(TranslateDirective)],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useValue: alertServiceMock },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });

        fixture = TestBed.createComponent(PlagiarismHeaderComponent);
        comp = fixture.componentInstance;

        plagiarismCasesService = TestBed.inject(PlagiarismCasesService);
        fixture.componentRef.setInput('comparison', {
            id: 1,
            submissionA: { studentLogin: 'studentA' },
            submissionB: { studentLogin: 'studentB' },
            status: PlagiarismStatus.NONE,
        } as PlagiarismComparison);
        fixture.componentRef.setInput('exercise', { course: { id: 1 } } as Exercise);
        fixture.componentRef.setInput('splitControlSubject', new Subject<string>());
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should confirm a plagiarism', () => {
        vi.spyOn(comp, 'updatePlagiarismStatus');
        comp.confirmPlagiarism();

        expect(comp.updatePlagiarismStatus).toHaveBeenCalledWith(PlagiarismStatus.CONFIRMED);
        expect(comp.isLoading()).toBe(true);
    });

    it('should deny a plagiarism', () => {
        vi.spyOn(comp, 'updatePlagiarismStatus');
        comp.denyPlagiarism();

        expect(comp.updatePlagiarismStatus).toHaveBeenCalledWith(PlagiarismStatus.DENIED);
        expect(comp.isLoading()).toBe(true);
    });

    it('should disable deny button if plagiarism status is denied or loading', () => {
        fixture.componentRef.setInput('comparison', { ...comp.comparison(), status: PlagiarismStatus.DENIED });
        comp.isLoading.set(true);

        fixture.detectChanges();

        const nativeElement = fixture.nativeElement;
        const button = nativeElement.querySelector("[data-qa='deny-plagiarism-button']") as HTMLButtonElement;

        expect(button).toBeTruthy();
        expect(button.disabled).toBe(true);
    });

    it('should open a confirmation popup to deny a plagiarism if it is changing from confirmed to denied', () => {
        vi.spyOn(comp, 'updatePlagiarismStatus');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        const confirmSpy = vi.spyOn(confirmationService, 'confirm');

        fixture.componentRef.setInput('comparison', { ...comp.comparison(), status: PlagiarismStatus.CONFIRMED });

        comp.denyPlagiarism();

        expect(comp.updatePlagiarismStatus).not.toHaveBeenCalled();
        expect(confirmSpy).toHaveBeenCalledOnce();
        expect(confirmSpy.mock.calls[0][0]).toMatchObject({
            header: 'artemisApp.plagiarism.denyAfterConfirmModalTitle',
            message: 'artemisApp.plagiarism.denyAfterConfirmModalText',
            acceptSeverity: 'danger',
        });
        expect(comp.isLoading()).toBe(true);
    });

    it('should deny the plagiarism when the confirmation dialog is confirmed', () => {
        const updateSpy = vi.spyOn(comp, 'updatePlagiarismStatus').mockImplementation(() => {});
        fixture.componentRef.setInput('comparison', { ...comp.comparison(), status: PlagiarismStatus.CONFIRMED });

        comp.denyPlagiarism();
        fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.accept();

        expect(updateSpy).toHaveBeenCalledWith(PlagiarismStatus.DENIED);
    });

    it('should reset the loading state when the confirmation dialog is dismissed', () => {
        const updateSpy = vi.spyOn(comp, 'updatePlagiarismStatus');
        fixture.componentRef.setInput('comparison', { ...comp.comparison(), status: PlagiarismStatus.CONFIRMED });

        comp.denyPlagiarism();
        fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.reject!();

        expect(updateSpy).not.toHaveBeenCalled();
        expect(comp.isLoading()).toBe(false);
    });

    it('should update the plagiarism status', async () => {
        const updatePlagiarismComparisonStatusStub = vi.spyOn(plagiarismCasesService, 'updatePlagiarismComparisonStatus').mockReturnValue(of(undefined));
        comp.updatePlagiarismStatus(PlagiarismStatus.CONFIRMED);

        await Promise.resolve();

        expect(updatePlagiarismComparisonStatusStub).toHaveBeenCalledOnce();
        expect(comp.comparison()?.status).toEqual(PlagiarismStatus.CONFIRMED);
        expect(comp.isLoading()).toBe(false);
    });

    it('should keep the status and stop loading if the status update fails', () => {
        const previousStatus = comp.comparison()?.status;
        vi.spyOn(plagiarismCasesService, 'updatePlagiarismComparisonStatus').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
        comp.updatePlagiarismStatus(PlagiarismStatus.DENIED);

        expect(comp.comparison()?.status).toEqual(previousStatus);
        expect(comp.isLoading()).toBe(false);
    });

    it('should emit when expanding left split view pane', () => {
        // we set the splitControlSubject in beforeEach, hence we can assume it is defined
        vi.spyOn(comp.splitControlSubject()!, 'next');

        const nativeElement = fixture.nativeElement;
        const splitLeftButton = nativeElement.querySelector("[data-qa='split-view-left']");
        splitLeftButton.dispatchEvent(new Event('click'));

        fixture.detectChanges();

        expect(comp.splitControlSubject()?.next).toHaveBeenCalledWith('left');
    });

    it('should emit when expanding right split view pane', () => {
        // we set the splitControlSubject in beforeEach, hence we can assume it is defined
        vi.spyOn(comp.splitControlSubject()!, 'next');

        const nativeElement = fixture.nativeElement;
        const splitRightButton = nativeElement.querySelector("[data-qa='split-view-right']");
        splitRightButton.dispatchEvent(new Event('click'));

        fixture.detectChanges();

        expect(comp.splitControlSubject()?.next).toHaveBeenCalledWith('right');
    });

    it('should emit when resetting the split panes', () => {
        // we set the splitControlSubject in beforeEach, hence we can assume it is defined
        vi.spyOn(comp.splitControlSubject()!, 'next');

        const nativeElement = fixture.nativeElement;
        const splitHalfButton = nativeElement.querySelector("[data-qa='split-view-even']");
        splitHalfButton.dispatchEvent(new Event('click'));

        fixture.detectChanges();

        expect(comp.splitControlSubject()?.next).toHaveBeenCalledWith('even');
    });

    it('should display team mode disabled help icon when teamMode is enabled', () => {
        fixture.componentRef.setInput('exercise', { ...comp.exercise(), teamMode: true });
        fixture.detectChanges();

        const nativeElement = fixture.nativeElement;
        const helpIcon = nativeElement.querySelector('fa-icon'); // Update to select FontAwesome icon
        const textElement = nativeElement.querySelector('p small'); // Select the text inside the paragraph

        expect(helpIcon).toBeTruthy(); // The icon should be present
        expect(textElement).toBeTruthy();
        expect(textElement.getAttribute('jhiTranslate')).toBe('artemisApp.plagiarism.teamModeDisabled');
    });

    it('should hide team mode disabled help icon when teamMode is disabled', () => {
        fixture.componentRef.setInput('exercise', { ...comp.exercise(), teamMode: false });
        fixture.detectChanges();

        const nativeElement = fixture.nativeElement;
        const helpIcon = nativeElement.querySelector('fa-icon');
        const textElement = nativeElement.querySelector('p small');

        expect(helpIcon).toBeFalsy(); // The icon should not be present
        expect(textElement).toBeFalsy(); // The text should not be present
    });

    it('shows an error and aborts when the course id is missing', () => {
        fixture.componentRef.setInput('comparison', { id: 42 } as any);

        fixture.componentRef.setInput('exercise', undefined);
        fixture.detectChanges();
        const alertSpy = vi.spyOn(alertServiceMock, 'error');
        const updateSpy = vi.spyOn(plagiarismCasesService, 'updatePlagiarismComparisonStatus');

        comp.updatePlagiarismStatus(PlagiarismStatus.CONFIRMED);

        expect(alertSpy).toHaveBeenCalledWith('error.courseIdUndefined');
        expect(alertSpy).toHaveBeenCalledOnce();
        expect(updateSpy).not.toHaveBeenCalled();
        expect(comp.isLoading()).toBe(false);
    });

    describe('status requests', () => {
        it('should offer the verdict buttons while no request is running', () => {
            fixture.detectChanges();

            const confirmButton = fixture.nativeElement.querySelector("[data-qa='confirm-plagiarism-button']") as HTMLButtonElement;
            const denyButton = fixture.nativeElement.querySelector("[data-qa='deny-plagiarism-button']") as HTMLButtonElement;
            expect(confirmButton.disabled).toBe(false);
            expect(denyButton.disabled).toBe(false);
        });

        it('should send the new status for the comparison in the course of the exercise', () => {
            const updateSpy = vi.spyOn(plagiarismCasesService, 'updatePlagiarismComparisonStatus').mockReturnValue(of(undefined));

            comp.updatePlagiarismStatus(PlagiarismStatus.DENIED);

            expect(updateSpy).toHaveBeenCalledExactlyOnceWith(1, 1, PlagiarismStatus.DENIED);
        });

        it('should not send a status for a comparison without id', () => {
            const updateSpy = vi.spyOn(plagiarismCasesService, 'updatePlagiarismComparisonStatus');
            fixture.componentRef.setInput('comparison', { status: PlagiarismStatus.NONE } as PlagiarismComparison);

            comp.updatePlagiarismStatus(PlagiarismStatus.CONFIRMED);

            expect(updateSpy).not.toHaveBeenCalled();
        });

        it('should deny without asking when no comparison is selected', () => {
            const confirmSpy = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
            const updateSpy = vi.spyOn(comp, 'updatePlagiarismStatus');
            fixture.componentRef.setInput('comparison', undefined);

            comp.denyPlagiarism();

            expect(confirmSpy).not.toHaveBeenCalled();
            expect(updateSpy).toHaveBeenCalledWith(PlagiarismStatus.DENIED);
        });

        it('should label the buttons of the deny confirmation', () => {
            const confirmSpy = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
            fixture.componentRef.setInput('comparison', { ...comp.comparison(), status: PlagiarismStatus.CONFIRMED });

            comp.denyPlagiarism();

            expect(confirmSpy.mock.calls[0][0]).toMatchObject({ acceptLabel: 'global.form.confirm', rejectLabel: 'global.form.cancel' });
        });
    });
});
