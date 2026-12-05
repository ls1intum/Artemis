import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { ExerciseActionButtonComponent } from 'app/shared-ui/components/buttons/exercise-action-button/exercise-action-button.component';
import { MockFeatureToggleService } from 'test/helpers/mocks/service/mock-feature-toggle.service';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { Subject, of } from 'rxjs';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { InitializationState } from 'app/exercise/shared/entities/participation/participation.model';
import dayjs from 'dayjs/esm';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ResetRepoButtonComponent } from 'app/course/overview/exercise-details/reset-repo-button/reset-repo-button.component';

class MockFeatureToggleServiceWithPluralMethod extends MockFeatureToggleService {
    getFeatureTogglesActive() {
        return of(true);
    }
}

describe('JhiResetRepoButtonComponent', () => {
    let comp: ResetRepoButtonComponent;
    let fixture: ComponentFixture<ResetRepoButtonComponent>;

    let resetRepositoryStub: ReturnType<typeof vi.spyOn>;

    const gradedParticipation: StudentParticipation = { id: 1, testRun: false, initializationState: InitializationState.INITIALIZED };
    const practiceParticipation: StudentParticipation = { id: 2, testRun: true, initializationState: InitializationState.INITIALIZED };

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [ResetRepoButtonComponent, MockComponent(ExerciseActionButtonComponent), MockPipe(ArtemisTranslatePipe), MockDirective(FeatureToggleDirective)],
            providers: [
                { provide: FeatureToggleService, useClass: MockFeatureToggleServiceWithPluralMethod },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ResetRepoButtonComponent);
        comp = fixture.componentInstance;
        const programmingExerciseParticipationService = TestBed.inject(ProgrammingExerciseParticipationService);

        resetRepositoryStub = vi.spyOn(programmingExerciseParticipationService, 'resetRepository').mockReturnValue(of(new HttpResponse<void>()));
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    const trigger = (): HTMLButtonElement | null => fixture.nativeElement.querySelector('[data-testid="reset-repository-action"]');
    const confirmButtons = (): HTMLButtonElement[] => Array.from(document.body.querySelectorAll<HTMLButtonElement>('.button-footer button[type="submit"]'));

    function render(participation: StudentParticipation, exercise: Partial<ProgrammingExercise> = {}, gradedSource?: StudentParticipation) {
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('participation', participation);
        fixture.componentRef.setInput('gradedParticipation', gradedSource);
        fixture.componentRef.setInput('smallButtons', false);
        fixture.detectChanges();
    }

    function openConfirmation() {
        trigger()!.click();
        fixture.detectChanges();
    }

    it('offers reset only for an initialized, open graded repository and follows extensions', () => {
        const past = dayjs().subtract(1, 'day');
        const future = dayjs().add(1, 'day');
        render({ ...gradedParticipation, initializationState: InitializationState.INACTIVE });
        expect(trigger()).toBeNull();
        render(gradedParticipation);
        expect(trigger()).not.toBeNull();
        render(gradedParticipation, { dueDate: past, course: { endDate: future } });
        expect(trigger()).toBeNull();
        render({ ...gradedParticipation, individualDueDate: future }, { dueDate: past, course: { endDate: past } }, gradedParticipation);
        openConfirmation();
        expect(document.body.querySelector('h5')?.textContent).toContain('titleGraded');
        expect(confirmButtons()).toHaveLength(1);
        confirmButtons()[0].click();
        expect(resetRepositoryStub).toHaveBeenCalledWith(gradedParticipation.id, undefined);
    });

    it.each([gradedParticipation, practiceParticipation])('uses the course end and reopens after a course extension for participation $id', (participation) => {
        const dueDate = participation.testRun ? dayjs().subtract(2, 'days') : undefined;
        render(participation, { dueDate, course: { endDate: dayjs().subtract(1, 'day') } });
        expect(trigger()).toBeNull();
        render(participation, { dueDate, course: { endDate: dayjs().add(1, 'day') } });
        expect(trigger()).not.toBeNull();
    });

    it('opens practice only after both the shared deadline and the graded extension pass', () => {
        vi.useFakeTimers();
        const now = dayjs();
        const past = now.subtract(1, 'day');
        const future = now.add(1, 'minute');
        render(practiceParticipation);
        expect(trigger()).toBeNull();
        render(practiceParticipation, { dueDate: future }, { ...gradedParticipation, individualDueDate: past });
        expect(trigger()).toBeNull();
        render(practiceParticipation, { dueDate: past }, { ...gradedParticipation, individualDueDate: future });
        expect(trigger()).toBeNull();
        vi.advanceTimersByTime(60_001);
        fixture.detectChanges();
        expect(trigger()).not.toBeNull();
    });

    it.each([false, true])('resets only the selected practice participation with graded source %s', (useGraded) => {
        render(practiceParticipation, { dueDate: dayjs().subtract(1, 'day') }, gradedParticipation);
        openConfirmation();
        expect(document.body.querySelector('h5')?.textContent).toContain('titlePractice');
        expect(confirmButtons()).toHaveLength(2);
        confirmButtons()[useGraded ? 1 : 0].click();
        expect(resetRepositoryStub).toHaveBeenCalledExactlyOnceWith(practiceParticipation.id, useGraded ? gradedParticipation.id : undefined);
    });

    it('rejects a stale graded source if that participation changes while the practice confirmation is open', () => {
        const exercise = { dueDate: dayjs().subtract(1, 'day') };
        render(practiceParticipation, exercise, gradedParticipation);
        openConfirmation();
        render(practiceParticipation, exercise, { ...gradedParticipation, id: 3 });
        comp.resetRepository(gradedParticipation.id);
        expect(resetRepositoryStub).not.toHaveBeenCalled();
        confirmButtons()[1].click();
        expect(resetRepositoryStub).toHaveBeenCalledExactlyOnceWith(practiceParticipation.id, 3);
    });

    it('closes the previous confirmation on a participation switch and requires a fresh confirmation', () => {
        render(practiceParticipation, { dueDate: dayjs().subtract(1, 'day') }, gradedParticipation);
        openConfirmation();
        render(gradedParticipation, {}, gradedParticipation);
        expect(comp.popover()?.isOpen()).toBe(false);
        comp.resetRepository();
        expect(resetRepositoryStub).not.toHaveBeenCalled();
        openConfirmation();
        expect(confirmButtons()).toHaveLength(1);
        confirmButtons()[0].click();
        expect(resetRepositoryStub).toHaveBeenCalledExactlyOnceWith(gradedParticipation.id, undefined);
    });

    it('rejects a confirmation after course end even before the deadline timer runs, then removes the action', () => {
        vi.useFakeTimers();
        const now = dayjs();
        const endDate = now.add(1, 'minute');
        render(practiceParticipation, { course: { endDate }, dueDate: now.subtract(1, 'day') }, gradedParticipation);
        openConfirmation();
        vi.setSystemTime(endDate.add(1, 'millisecond').toDate());
        confirmButtons()[0].click();
        expect(resetRepositoryStub).not.toHaveBeenCalled();
        vi.advanceTimersByTime(60_001);
        fixture.detectChanges();
        expect(trigger()).toBeNull();
        expect(confirmButtons()).toHaveLength(0);
    });

    it('blocks both reset options during a request and allows another confirmation after completion', () => {
        const reset = new Subject<HttpResponse<void>>();
        resetRepositoryStub.mockReturnValue(reset);
        render(practiceParticipation, { dueDate: dayjs().subtract(1, 'day') }, gradedParticipation);
        openConfirmation();
        const [template, graded] = confirmButtons();
        template.click();
        graded.click();
        expect(resetRepositoryStub).toHaveBeenCalledOnce();
        fixture.detectChanges();
        expect(template.disabled).toBe(true);
        expect(graded.disabled).toBe(true);
        reset.complete();
        fixture.detectChanges();
        expect(comp.isLoading()).toBe(false);
        openConfirmation();
        confirmButtons()[1].click();
        expect(resetRepositoryStub).toHaveBeenCalledTimes(2);
    });
});
