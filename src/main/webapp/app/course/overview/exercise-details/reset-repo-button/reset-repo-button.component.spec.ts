import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { ExerciseActionButtonComponent } from 'app/shared-ui/components/buttons/exercise-action-button/exercise-action-button.component';
import { MockFeatureToggleService } from 'test/helpers/mocks/service/mock-feature-toggle.service';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { Subject } from 'rxjs';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { MockParticipationService } from 'test/helpers/mocks/service/mock-participation.service';
import { InitializationState } from 'app/exercise/shared/entities/participation/participation.model';
import dayjs from 'dayjs/esm';
import { By } from '@angular/platform-browser';
import { provideHttpClient } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ResetRepoButtonComponent } from 'app/course/overview/exercise-details/reset-repo-button/reset-repo-button.component';
import { of } from 'rxjs';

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

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ResetRepoButtonComponent, MockComponent(ExerciseActionButtonComponent), MockPipe(ArtemisTranslatePipe), MockDirective(FeatureToggleDirective)],
            providers: [
                { provide: ParticipationService, useClass: MockParticipationService },
                { provide: FeatureToggleService, useClass: MockFeatureToggleServiceWithPluralMethod },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ResetRepoButtonComponent);
        comp = fixture.componentInstance;
        const programmingExerciseParticipationService = TestBed.inject(ProgrammingExerciseParticipationService);

        resetRepositoryStub = vi.spyOn(programmingExerciseParticipationService, 'resetRepository');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize correctly', () => {
        fixture.componentRef.setInput('exercise', { numberOfAssessmentsOfCorrectionRounds: [], secondCorrectionEnabled: false, studentAssignedTeamIdComputed: false });
        fixture.componentRef.setInput('participations', [gradedParticipation, practiceParticipation]);
        fixture.componentRef.setInput('smallButtons', false);
        TestBed.tick();

        expect(comp.gradedParticipation()).toEqual(gradedParticipation);
        expect(comp.practiceParticipation()).toEqual(practiceParticipation);
    });

    it.each([
        { participations: [{ testRun: false, initializationState: InitializationState.INITIALIZED }], exercise: {}, shouldShowButton: true },
        { participations: [{ testRun: false, initializationState: InitializationState.INITIALIZED }], exercise: { dueDate: dayjs().add(1, 'day') }, shouldShowButton: true },
        { participations: [{ testRun: false, initializationState: InitializationState.INITIALIZED }], exercise: { dueDate: dayjs().subtract(1, 'day') }, shouldShowButton: false },
        { participations: [{ testRun: false, initializationState: InitializationState.INACTIVE }], exercise: { dueDate: dayjs().add(1, 'day') }, shouldShowButton: false },
        {
            participations: [{ testRun: false, initializationState: InitializationState.INITIALIZED, individualDueDate: dayjs().add(1, 'day') }],
            exercise: { dueDate: dayjs().subtract(1, 'day') },
            shouldShowButton: true,
        },
        {
            participations: [
                { testRun: false, initializationState: InitializationState.INACTIVE },
                { testRun: true, initializationState: InitializationState.INITIALIZED },
            ],
            exercise: { dueDate: dayjs().subtract(1, 'day') },
            shouldShowButton: true,
        },
        {
            participations: [{ testRun: true, initializationState: InitializationState.INITIALIZED }],
            exercise: { course: { endDate: dayjs().subtract(1, 'day') }, dueDate: dayjs().subtract(2, 'days') },
            shouldShowButton: false,
        },
        {
            participations: [{ testRun: false, initializationState: InitializationState.INITIALIZED }],
            exercise: { course: { endDate: dayjs().subtract(1, 'day') } },
            shouldShowButton: false,
        },
    ])('should show button for correct configurations', ({ participations, exercise, shouldShowButton }) => {
        fixture.componentRef.setInput('exercise', exercise as ProgrammingExercise);
        fixture.componentRef.setInput('participations', participations);
        fixture.componentRef.setInput('smallButtons', false);

        TestBed.tick();
        fixture.detectChanges();

        const resetButton = fixture.debugElement.query(By.css('[data-testid="reset-repository-action"]'));
        expect(!!resetButton).toEqual(shouldShowButton);
    });

    it.each([
        { participations: [gradedParticipation, practiceParticipation], expectedResetId: practiceParticipation.id, gradedParticipationId: gradedParticipation.id },
        { participations: [gradedParticipation, practiceParticipation], expectedResetId: practiceParticipation.id },
        { participations: [practiceParticipation], expectedResetId: practiceParticipation.id },
        { participations: [gradedParticipation], expectedResetId: gradedParticipation.id },
    ])('should reset repository correctly', ({ participations, expectedResetId, gradedParticipationId }) => {
        const resetSubject = new Subject<void>();

        fixture.componentRef.setInput('participations', participations);
        fixture.componentRef.setInput('exercise', { id: 3, dueDate: participations.includes(gradedParticipation) ? undefined : dayjs().subtract(1, 'day') });
        fixture.componentRef.setInput('smallButtons', false);
        TestBed.tick();

        resetRepositoryStub.mockReturnValue(resetSubject);
        comp.resetRepository(gradedParticipationId);
        expect(comp.isLoading()).toBe(true);
        resetSubject.next();

        expect(resetRepositoryStub).toHaveBeenCalledWith(expectedResetId, gradedParticipationId);
    });

    it('blocks both resets when an individual extension outlasts the course', () => {
        fixture.componentRef.setInput('exercise', { course: { endDate: dayjs().subtract(1, 'day') }, dueDate: dayjs().subtract(2, 'days') });
        fixture.componentRef.setInput('participations', [
            { ...gradedParticipation, initializationState: InitializationState.INITIALIZED, individualDueDate: dayjs().add(1, 'day') },
            { ...practiceParticipation, initializationState: InitializationState.INITIALIZED },
        ]);
        fixture.componentRef.setInput('smallButtons', false);
        TestBed.tick();
        fixture.detectChanges();

        expect(fixture.debugElement.query(By.css('[data-testid="reset-repository-action"]'))).toBeNull();
        comp.resetRepository();

        expect(resetRepositoryStub).not.toHaveBeenCalled();
    });

    it.each(['course ends', 'practice participation is removed'])('requires fresh confirmation when the %s', async (change) => {
        const exercise = { id: 3, title: 'Programming', course: { endDate: dayjs().add(1, 'day') } };
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('participations', [
            { ...gradedParticipation, initializationState: InitializationState.INITIALIZED, individualDueDate: dayjs().add(1, 'day') },
            { ...practiceParticipation, initializationState: InitializationState.INITIALIZED },
        ]);
        fixture.componentRef.setInput('smallButtons', false);
        await fixture.whenStable();

        const popover = comp.popover()!;
        const openConfirmation = async () => {
            popover.open(fixture.nativeElement.querySelector('button'));
            await fixture.whenStable();
        };
        const resetButton = () => document.body.querySelector<HTMLButtonElement>('button[type="submit"][data-button-intent="destructive"]')!;
        await openConfirmation();
        const confirmation = document.body.querySelector<HTMLInputElement>('#confirm-entity-name')!;
        confirmation.value = exercise.title;
        confirmation.dispatchEvent(new Event('input'));
        await fixture.whenStable();
        expect(resetButton().disabled).toBe(false);

        if (change === 'course ends') {
            const clock = vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockReturnValue(exercise.course.endDate.add(1, 'second'));
            comp.resetRepository();
            expect(resetRepositoryStub).not.toHaveBeenCalled();
            await vi.waitFor(() => expect(popover.isOpen()).toBe(false), { timeout: 5000 });
            expect(fixture.nativeElement.querySelector('[data-testid="reset-repository-action"]')).toBeNull();
            clock.mockRestore();
            fixture.componentRef.setInput('exercise', { ...exercise, course: { endDate: dayjs().add(3, 'days') } });
        } else {
            fixture.componentRef.setInput('participations', [gradedParticipation]);
        }
        await fixture.whenStable();
        expect(popover.isOpen()).toBe(false);
        expect(resetRepositoryStub).not.toHaveBeenCalled();

        await openConfirmation();
        expect(resetButton().disabled).toBe(true);
        popover.close();
    });

    it('should ignore a second reset while a reset is in flight and allow a new one afterwards', () => {
        const resetSubject = new Subject<void>();

        fixture.componentRef.setInput('participations', [gradedParticipation, practiceParticipation]);
        fixture.componentRef.setInput('exercise', { id: 3 } as ProgrammingExercise);
        fixture.componentRef.setInput('smallButtons', false);
        TestBed.tick();

        resetRepositoryStub.mockReturnValue(resetSubject);
        comp.resetRepository();
        comp.resetRepository(gradedParticipation.id);

        expect(resetRepositoryStub).toHaveBeenCalledOnce();
        expect(comp.isLoading()).toBe(true);

        resetSubject.complete();
        expect(comp.isLoading()).toBe(false);

        resetRepositoryStub.mockReturnValue(of(undefined));
        comp.resetRepository();
        expect(resetRepositoryStub).toHaveBeenCalledTimes(2);
    });

    it('should disable the confirm buttons while a reset is in flight', async () => {
        const resetSubject = new Subject<void>();

        fixture.componentRef.setInput('participations', [
            { ...gradedParticipation, initializationState: InitializationState.INITIALIZED },
            { ...practiceParticipation, initializationState: InitializationState.INITIALIZED },
        ]);
        fixture.componentRef.setInput('exercise', { id: 3 } as ProgrammingExercise);
        fixture.componentRef.setInput('smallButtons', false);
        TestBed.tick();
        fixture.detectChanges();

        comp.popover()!.open(fixture.nativeElement.querySelector('button'));
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const confirmButtons = (): HTMLButtonElement[] => Array.from(document.body.querySelectorAll<HTMLButtonElement>('.button-footer button[type="submit"]'));
        expect(confirmButtons()).toHaveLength(2);
        confirmButtons().forEach((button) => expect(button.disabled).toBe(false));

        resetRepositoryStub.mockReturnValue(resetSubject);
        confirmButtons()[0].click();
        fixture.detectChanges();

        expect(comp.isLoading()).toBe(true);
        confirmButtons().forEach((button) => expect(button.disabled).toBe(true));
        confirmButtons()[1].click();
        expect(resetRepositoryStub).toHaveBeenCalledOnce();

        resetSubject.complete();
        expect(comp.isLoading()).toBe(false);
    });
});
