/**
 * Test suite for TextEditorComponent.
 * Tests text submission, participation management, and editor functionality.
 */
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import dayjs from 'dayjs/esm';
import { ActivatedRoute, Params, RouterModule, convertToParamMap } from '@angular/router';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateService } from '@ngx-translate/core';
import { MockTextEditorService } from 'test/helpers/mocks/service/mock-text-editor.service';
import { TextEditorService } from 'app/text/overview/service/text-editor.service';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { TextResultComponent } from 'app/text/overview/text-result/text-result.component';
import { SubmissionResultStatusComponent } from 'app/course/overview/submission-result-status/submission-result-status.component';
import { TextEditorComponent } from 'app/text/overview/text-editor/text-editor.component';
import { textEditorRoute } from 'app/text/overview/text-editor.route';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ComplaintsFormComponent } from 'app/assessment/overview/complaint-form/complaints-form.component';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { TextSubmissionService } from 'app/text/overview/service/text-submission.service';
import { MockTextSubmissionService } from 'test/helpers/mocks/service/mock-text-submission.service';
import { Language } from 'app/course/shared/entities/course.model';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { ResizeableContainerComponent } from 'app/shared-ui/resizeable-container/resizeable-container.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TeamParticipateInfoBoxComponent } from 'app/exercise/team/team-participate/team-participate-info-box.component';
import { TeamSubmissionSyncComponent } from 'app/exercise/team-submission-sync/team-submission-sync.component';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { RatingComponent } from 'app/exercise/rating/rating.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { By } from '@angular/platform-browser';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { RequestFeedbackButtonComponent } from 'app/course/overview/exercise-details/request-feedback-button/request-feedback-button.component';
import { FormsModule } from '@angular/forms';
import { Component, input } from '@angular/core';
import { FeedbackService } from 'app/exercise/feedback/services/feedback.service';

// Mock components to avoid complex dependencies
@Component({ selector: 'jhi-request-feedback-button', template: '', standalone: true })
class MockRequestFeedbackButtonComponent {
    exercise = input<any>();
    pendingChanges = input<any>();
    hasAthenaResultForLatestSubmission = input<any>();
    isSubmitted = input<any>();
}

describe('TextEditorComponent', () => {
    let comp: TextEditorComponent;
    let fixture: ComponentFixture<TextEditorComponent>;
    let textService: TextEditorService;
    let textSubmissionService: TextSubmissionService;
    let getTextForParticipationStub: any;

    const route = { snapshot: { paramMap: convertToParamMap({ participationId: 42 }) } } as ActivatedRoute;
    const textExercise = { id: 1 } as TextExercise;
    const participation = new StudentParticipation();
    const result = new Result();

    beforeAll(() => {
        participation.id = 42;
        participation.exercise = textExercise;
        participation.submissions = [new TextSubmission()];
        result.id = 1;
    });

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                RouterModule.forRoot([textEditorRoute[0]]),
                FaIconComponent,
                TextEditorComponent,
                MockComponent(SubmissionResultStatusComponent),
                MockComponent(ButtonComponent),
                MockComponent(TextResultComponent),
                MockComponent(ComplaintsFormComponent),
                MockDirective(MarkdownDirective),
                MockPipe(ArtemisTranslatePipe),
                MockComponent(ResizeableContainerComponent),
                MockComponent(TeamParticipateInfoBoxComponent),
                MockComponent(TeamSubmissionSyncComponent),
                MockComponent(UnifiedFeedbackComponent),
                MockComponent(RatingComponent),
                MockDirective(TranslateDirective),
            ],
            providers: [
                AlertService,
                { provide: ActivatedRoute, useValue: route },
                { provide: TextEditorService, useClass: MockTextEditorService },
                LocalStorageService,
                SessionStorageService,
                { provide: TextSubmissionService, useClass: MockTextSubmissionService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(TextEditorComponent, {
                remove: {
                    imports: [RequestFeedbackButtonComponent, TeamParticipateInfoBoxComponent, TeamSubmissionSyncComponent],
                },
                add: {
                    imports: [MockRequestFeedbackButtonComponent, FormsModule, MockComponent(TeamParticipateInfoBoxComponent), MockComponent(TeamSubmissionSyncComponent)],
                },
            })
            .compileComponents();
        fixture = TestBed.createComponent(TextEditorComponent);
        comp = fixture.componentInstance;
        textService = TestBed.inject(TextEditorService);
        textSubmissionService = TestBed.inject(TextSubmissionService);
        getTextForParticipationStub = vi.spyOn(textService, 'get');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should use inputValues if present instead of loading new details', async () => {
        fixture.componentRef.setInput('inputExercise', textExercise);
        fixture.componentRef.setInput('inputParticipation', participation);
        fixture.componentRef.setInput('inputSubmission', { id: 1, text: 'test' });
        // @ts-ignore updateParticipation is private
        const updateParticipationSpy = vi.spyOn(comp, 'updateParticipation');
        // @ts-ignore setupComponentWithInputValuesSpy is private
        const setupComponentWithInputValuesSpy = vi.spyOn(comp, 'setupComponentWithInputValues');

        fixture.detectChanges();

        expect(getTextForParticipationStub).not.toHaveBeenCalled();
        expect(updateParticipationSpy).not.toHaveBeenCalled();
        expect(setupComponentWithInputValuesSpy).toHaveBeenCalled();
        expect(comp.answer()).toBeDefined();
    });

    it('should ignore participation changes that belong to a different participation', () => {
        // Regression test: subscribeForParticipationChanges() is backed by a single app-wide BehaviorSubject.
        // When several text editors are rendered together (e.g. multiple text exercises in the exam summary),
        // an emission for another participation must not overwrite this instance's state.
        fixture.componentRef.setInput('inputExercise', textExercise);
        fixture.componentRef.setInput('inputParticipation', participation);
        fixture.componentRef.setInput('inputSubmission', { id: 1, text: 'test' });
        fixture.detectChanges();

        // @ts-ignore updateParticipation is private
        const updateParticipationSpy = vi.spyOn(comp, 'updateParticipation').mockImplementation(() => {});
        const participationSubject = TestBed.inject(ParticipationWebsocketService).subscribeForParticipationChanges();

        const otherParticipation = new StudentParticipation();
        otherParticipation.id = 99;
        otherParticipation.exercise = { id: 2 } as TextExercise;
        otherParticipation.submissions = [new TextSubmission()];
        participationSubject.next(otherParticipation);

        expect(updateParticipationSpy).not.toHaveBeenCalled();

        // an emission for our own participation must still be applied
        participationSubject.next(participation);
        expect(updateParticipationSpy).toHaveBeenCalledExactlyOnceWith(participation, undefined, undefined);

        fixture.destroy();
    });

    it('should not be overwritten by a sibling text editor for a different participation (multi-instance)', () => {
        // The actual reported bug: several text editors render together in the exam summary and share the app-wide
        // participation-change subject. When a sibling editor initializes (addParticipation), its emission must not
        // overwrite this editor's exercise/submission.
        fixture.componentRef.setInput('inputExercise', textExercise);
        fixture.componentRef.setInput('inputParticipation', participation);
        fixture.componentRef.setInput('inputSubmission', { id: 1, text: 'A' });
        fixture.detectChanges();
        expect(comp.textExercise().id).toBe(1);
        expect(comp.submission().id).toBe(1);

        // A second editor for a DIFFERENT text exercise/participation initializes and pushes its participation.
        const fixture2 = TestBed.createComponent(TextEditorComponent);
        const otherExercise = { id: 2 } as TextExercise;
        const otherParticipation = new StudentParticipation();
        otherParticipation.id = 99;
        otherParticipation.exercise = otherExercise;
        otherParticipation.submissions = [{ id: 5, text: 'B' } as TextSubmission];
        fixture2.componentRef.setInput('inputExercise', otherExercise);
        fixture2.componentRef.setInput('inputParticipation', otherParticipation);
        fixture2.componentRef.setInput('inputSubmission', { id: 5, text: 'B' });
        fixture2.detectChanges();

        // This editor must still show its own exercise/submission, not the sibling's.
        expect(comp.textExercise().id).toBe(1);
        expect(comp.submission().id).toBe(1);

        fixture2.destroy();
        fixture.destroy();
    });

    it('should apply a participation-change emission with the same id but a different object reference', () => {
        // Real result updates arrive as a different object (the cached clone) with the same participation id. The guard
        // must compare by id, not by reference, so such own-participation updates are still applied.
        fixture.componentRef.setInput('inputExercise', textExercise);
        fixture.componentRef.setInput('inputParticipation', participation);
        fixture.componentRef.setInput('inputSubmission', { id: 1, text: 'test' });
        fixture.detectChanges();

        // @ts-ignore updateParticipation is private
        const updateParticipationSpy = vi.spyOn(comp, 'updateParticipation').mockImplementation(() => {});
        const participationSubject = TestBed.inject(ParticipationWebsocketService).subscribeForParticipationChanges();

        const sameIdDifferentObject = new StudentParticipation();
        sameIdDifferentObject.id = participation.id; // 42 - same participation, different object
        sameIdDifferentObject.exercise = textExercise;
        sameIdDifferentObject.submissions = [new TextSubmission()];
        participationSubject.next(sameIdDifferentObject);

        expect(updateParticipationSpy).toHaveBeenCalledExactlyOnceWith(sameIdDifferentObject, undefined, undefined);

        fixture.destroy();
    });

    it('should not allow to submit after the due date if there is no due date', async () => {
        const participationSubject = new BehaviorSubject<StudentParticipation>(participation);
        getTextForParticipationStub.mockReturnValue(participationSubject);
        comp.textExercise.set(textExercise);

        // @ts-ignore updateParticipation is private
        comp.updateParticipation(participation);

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.isAllowedToSubmitAfterDueDate()).toBeFalsy();

        fixture.destroy();
    });

    it('should not allow to submit after the due date if the initialization date is before the due date', async () => {
        participation.initializationDate = dayjs();
        textExercise.dueDate = dayjs().add(1, 'days');
        const participationSubject = new BehaviorSubject<StudentParticipation>(participation);
        getTextForParticipationStub.mockReturnValue(participationSubject);
        comp.textExercise.set(textExercise);

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.isAllowedToSubmitAfterDueDate()).toBeFalsy();

        fixture.destroy();
    });

    it('should allow to submit after the due date if the initialization date is after the due date', async () => {
        participation.initializationDate = dayjs().add(1, 'days');
        textExercise.dueDate = dayjs();
        const participationSubject = new BehaviorSubject<StudentParticipation>(participation);
        getTextForParticipationStub.mockReturnValue(participationSubject);
        comp.textExercise.set(textExercise);
        // @ts-ignore updateParticipation is private
        comp.updateParticipation(participation);

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.isAllowedToSubmitAfterDueDate()).toBeTruthy();

        fixture.destroy();
    });

    it('should get inactive as soon as the due date passes the current date', async () => {
        const participationSubject = new BehaviorSubject<StudentParticipation>(participation);
        getTextForParticipationStub.mockReturnValue(participationSubject);
        textExercise.dueDate = dayjs().add(1, 'days');
        participation.initializationDate = dayjs();
        // @ts-ignore updateParticipation is private
        comp.updateParticipation(participation);

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.isActive).toBeTruthy();

        comp.textExercise().dueDate = dayjs().subtract(1, 'days');

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.isActive).toBeFalsy();

        fixture.destroy();
    });

    it('should not submit while saving', () => {
        comp.isSaving.set(true);
        vi.spyOn(textSubmissionService, 'update');
        comp.submitExercise();
        expect(textSubmissionService.update).not.toHaveBeenCalled();
    });

    it('should not submit without submission', () => {
        comp.submission.set(undefined!);
        vi.spyOn(textSubmissionService, 'update');
        comp.submitExercise();
        expect(textSubmissionService.update).not.toHaveBeenCalled();
    });

    it('should submit', () => {
        comp.participation.set({ id: 1 });
        comp.submission.set({ id: 1, participation: { id: 1 } as Participation } as TextSubmission);
        comp.textExercise.set({ id: 1 } as TextExercise);
        comp.answer.set('abc');
        vi.spyOn(textSubmissionService, 'update');
        comp.submitExercise();
        expect(textSubmissionService.update).toHaveBeenCalledOnce();
        expect(comp.isSaving()).toBeFalsy();
    });

    it('should alert successful on submit if not isAllowedToSubmitAfterDueDate', () => {
        const alertService = TestBed.inject(AlertService);
        const alertServiceSpy = vi.spyOn(alertService, 'success');
        comp.participation.set({ id: 1 });
        comp.submission.set({ id: 1, participation: { id: 1 } as Participation } as TextSubmission);
        comp.textExercise.set({ id: 1 } as TextExercise);
        comp.answer.set('abc');
        comp.isAllowedToSubmitAfterDueDate.set(false);
        vi.spyOn(textSubmissionService, 'update');
        comp.submitExercise();
        expect(textSubmissionService.update).toHaveBeenCalledOnce();
        expect(alertServiceSpy).toHaveBeenCalledOnce();
    });

    it('should warn alert on submit if submitDueDateMissedAlert', () => {
        const alertService = TestBed.inject(AlertService);
        const alertServiceSpy = vi.spyOn(alertService, 'warning');
        comp.participation.set({ id: 1 });
        comp.submission.set({ id: 1, participation: { id: 1 } as Participation } as TextSubmission);
        comp.textExercise.set({ id: 1 } as TextExercise);
        comp.answer.set('abc');
        comp.isAllowedToSubmitAfterDueDate.set(true);
        vi.spyOn(textSubmissionService, 'update');
        comp.submitExercise();
        expect(textSubmissionService.update).toHaveBeenCalledOnce();
        expect(alertServiceSpy).toHaveBeenCalledOnce();
    });

    it('should return submission for answer', () => {
        vi.spyOn(textService, 'predictLanguage');
        const submissionForAnswer = comp['submissionForAnswer']('abc');
        expect(submissionForAnswer.text).toBe('abc');
        expect(submissionForAnswer.language).toEqual(Language.ENGLISH);
    });

    it('should return unreferenced feedback', () => {
        comp.result.set({
            id: 1,
            feedbacks: [
                {
                    id: 1,
                    reference: undefined,
                    type: FeedbackType.MANUAL_UNREFERENCED,
                } as Feedback,
            ],
        } as Result);
        TestBed.tick();
        const unreferencedFeedback = comp.unreferencedFeedback;
        expect(unreferencedFeedback?.length).toBe(1);
    });

    describe('long feedback', () => {
        const preview: Feedback = { id: 7, text: 'Title', detailText: 'preview [...]', hasLongFeedbackText: true, type: FeedbackType.AUTOMATIC };
        const full: Feedback = { id: 7, text: 'Title', detailText: 'the full text', hasLongFeedbackText: false, type: FeedbackType.AUTOMATIC };

        it('should show the full text of long feedback and keep the result as the server sent it', async () => {
            const loadLongFeedbackTexts = vi.spyOn(TestBed.inject(FeedbackService), 'loadLongFeedbackTexts').mockResolvedValue([full]);
            const athenaResult = { id: 3, feedbacks: [preview] } as Result;

            comp.result.set(athenaResult);
            TestBed.tick();
            expect(comp.displayedResult()).toBe(athenaResult);
            await fixture.whenStable();

            expect(loadLongFeedbackTexts).toHaveBeenCalledWith([preview]);
            expect(comp.displayedResult()?.id).toBe(3);
            expect(comp.displayedResult()?.feedbacks).toEqual([full]);
            expect(comp.unreferencedFeedback).toEqual([full]);
            expect(comp.result()).toBe(athenaResult);
            expect(athenaResult.feedbacks).toEqual([preview]);
        });

        it('should not show the full text for a result that has been replaced while it loaded', async () => {
            let resolveLoad!: (feedbacks: Feedback[]) => void;
            vi.spyOn(TestBed.inject(FeedbackService), 'loadLongFeedbackTexts').mockReturnValueOnce(new Promise((resolve) => (resolveLoad = resolve)));
            comp.result.set({ id: 3, feedbacks: [preview] } as Result);
            TestBed.tick();

            const newerResult = { id: 4, feedbacks: [] } as Result;
            comp.result.set(newerResult);
            TestBed.tick();
            resolveLoad([full]);
            await fixture.whenStable();

            expect(comp.displayedResult()).toBe(newerResult);
        });

        it('should keep the preview when the full text cannot be loaded', async () => {
            vi.spyOn(TestBed.inject(FeedbackService), 'loadLongFeedbackTexts').mockRejectedValue(new HttpErrorResponse({ status: 404 }));
            const athenaResult = { id: 3, feedbacks: [preview] } as Result;

            comp.result.set(athenaResult);
            TestBed.tick();
            await fixture.whenStable();

            expect(comp.displayedResult()).toBe(athenaResult);
        });
    });

    describe('result without feedback', () => {
        const renderReadOnly = (shownResult: Result) => {
            comp.textExercise.set(textExercise);
            comp.result.set(shownResult);
            fixture.componentRef.setInput('isExamSummary', true);
            fixture.changeDetectorRef.detectChanges();
        };

        it('should tell that AI feedback without comments is complete instead of showing it as pending', () => {
            renderReadOnly({ id: 5, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, feedbacks: [] } as Result);

            expect(comp.isAthenaResultWithoutFeedback).toBe(true);
            expect(fixture.debugElement.query(By.css('[data-testid="athena-result-without-feedback"]'))).not.toBeNull();
        });

        it('should still show a manual result without feedback as pending', () => {
            renderReadOnly({ id: 6, assessmentType: AssessmentType.MANUAL, feedbacks: [] } as Result);

            expect(comp.isAthenaResultWithoutFeedback).toBe(false);
            expect(fixture.debugElement.query(By.css('[data-testid="athena-result-without-feedback"]'))).toBeNull();
        });
    });

    it('should receive submission from team', () => {
        comp.participation.set({ id: 1, team: { id: 1 } } as StudentParticipation);
        comp.textExercise.set({
            id: 1,
            studentParticipations: [] as StudentParticipation[],
        } as TextExercise);
        const submission = {
            id: 1,
            participation: {
                id: 1,
                exercise: { id: 1 } as Exercise,
                submissions: [] as Submission[],
            } as Participation,
            text: 'abc',
        } as TextSubmission;
        // @ts-ignore
        vi.spyOn(comp, 'updateParticipation');
        comp.onReceiveSubmissionFromTeam(submission);
        expect(comp['updateParticipation']).toHaveBeenCalledOnce();
        expect(comp.answer()).toBe('abc');
    });

    it('should receive empty submission from team', () => {
        comp.participation.set({ id: 1, team: { id: 1 } } as StudentParticipation);
        comp.textExercise.set({
            id: 1,
            studentParticipations: [] as StudentParticipation[],
        } as TextExercise);
        const submission = {
            id: 1,
            participation: {
                id: 1,
                exercise: { id: 1 } as Exercise,
                submissions: [] as Submission[],
            } as Participation,
        } as TextSubmission;
        // @ts-ignore
        vi.spyOn(comp, 'updateParticipation');
        comp.onReceiveSubmissionFromTeam(submission);
        expect(comp['updateParticipation']).toHaveBeenCalledOnce();
        expect(comp.answer()).toBe('');
    });

    it('should set latest submission if submissionId is undefined in updateParticipation', () => {
        const submissionList = [{ id: 1 }, { id: 2 }, { id: 3 }];

        const exGroup = {
            id: 1,
        };
        const textExercise = {
            type: ExerciseType.TEXT,
            dueDate: dayjs().add(5, 'minutes'),
            exerciseGroup: exGroup,
        } as TextExercise;
        comp.participation.set({
            id: 2,
            submissions: submissionList,
            exercise: textExercise,
        } as StudentParticipation);
        comp['updateParticipation'](comp.participation(), undefined);
        expect(comp.submission().id).toEqual(submissionList[submissionList.length - 1].id);
    });

    it('should set the correct submission if updateParticipation is called with submission id', () => {
        const submissionList = [{ id: 1 }, { id: 2 }, { id: 3 }];

        const exGroup = {
            id: 1,
        };
        const textExercise = {
            type: ExerciseType.TEXT,
            dueDate: dayjs().add(5, 'minutes'),
            exerciseGroup: exGroup,
        } as TextExercise;
        comp.participation.set({
            id: 2,
            submissions: submissionList,
            exercise: textExercise,
        } as StudentParticipation);
        comp['updateParticipation'](comp.participation(), 2);
        expect(comp.submission().id).toBe(2);
    });

    it('should set the correct result when updateParticipation is called with resultId', () => {
        const manualResult = { id: 99, assessmentType: AssessmentType.MANUAL, score: 85, completionDate: dayjs() } as Result;
        const athenaResult = { id: 100, assessmentType: AssessmentType.AUTOMATIC_ATHENA, score: 75, completionDate: dayjs() } as Result;
        const submissionList = [{ id: 2, results: [manualResult, athenaResult], latestResult: athenaResult }];

        const textExercise = {
            type: ExerciseType.TEXT,
            dueDate: dayjs().add(5, 'minutes'),
            course: { id: 1 },
            assessmentDueDate: dayjs().add(6, 'minutes'),
        } as TextExercise;
        comp.participation.set({
            id: 2,
            submissions: submissionList,
            exercise: textExercise,
        } as StudentParticipation);

        // Call with submissionId and resultId to select specific manual result
        comp['updateParticipation'](comp.participation(), 2, 99);

        expect(comp.submission().id).toBe(2);
        expect(comp.result()?.id).toBe(99);
        expect(comp.result()?.assessmentType).toBe(AssessmentType.MANUAL);
        expect(comp.result()?.score).toBe(85);
    });

    describe('assessment selection after reloading Athena requests', () => {
        const loadedParticipation = (results: Result[]) => {
            const loaded = new StudentParticipation();
            loaded.id = 42;
            loaded.exercise = { id: 1, type: ExerciseType.TEXT, course: { id: 3 } } as TextExercise;
            const submission = new TextSubmission();
            submission.id = 7;
            submission.text = 'answer';
            submission.submitted = true;
            submission.results = results;
            loaded.submissions = [submission];
            return loaded;
        };

        const releasedManual = () =>
            ({
                id: 20,
                assessmentType: AssessmentType.MANUAL,
                score: 80,
                completionDate: dayjs().subtract(1, 'hour'),
                feedbacks: [{ detailText: 'Released manual feedback' }],
            }) as Result;

        it.each([
            { state: 'pending', successful: undefined, completionDate: dayjs().add(5, 'minutes') },
            { state: 'failed', successful: false, completionDate: dayjs().subtract(5, 'minutes') },
            { state: 'expired', successful: undefined, completionDate: dayjs().subtract(5, 'minutes') },
        ])('keeps released manual feedback visible with a newer $state request', ({ successful, completionDate }) => {
            const manual = releasedManual();
            const request = { id: 30, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful, completionDate } as Result;
            const loaded = loadedParticipation([request, manual]);

            comp['updateParticipation'](loaded);

            expect(comp.result()).toBe(manual);
            expect(comp.result().feedbacks?.[0].detailText).toBe('Released manual feedback');
            expect(comp.sortedHistoryResults().map((result) => result.id)).toEqual([20]);
            expect(comp.submission().latestResult).toBe(request);
            expect(comp.submission().results).toEqual([request, manual]);
            expect(comp.hasAthenaResultForLatestSubmission).toBe(false);
        });

        it('keeps successful Athena history available while a newer request is pending', () => {
            const successful = { id: 10, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, completionDate: dayjs().subtract(2, 'hours') } as Result;
            const manual = releasedManual();
            const pending = { id: 30, assessmentType: AssessmentType.AUTOMATIC_ATHENA, completionDate: dayjs().add(5, 'minutes') } as Result;

            comp['updateParticipation'](loadedParticipation([pending, successful, manual]));

            expect(comp.result()).toBe(manual);
            expect(comp.sortedHistoryResults().map((result) => result.id)).toEqual([10, 20]);
            expect(comp.hasAthenaResultForLatestSubmission).toBe(true);
            expect(comp.submission().results).toHaveLength(3);
        });

        it('keeps a pending-only submission without displaying the request as an assessment', () => {
            const pending = { id: 30, assessmentType: AssessmentType.AUTOMATIC_ATHENA, completionDate: dayjs().add(5, 'minutes') } as Result;

            comp['updateParticipation'](loadedParticipation([pending]));

            expect(comp.result()).toBeUndefined();
            expect(comp.sortedHistoryResults()).toEqual([]);
            expect(comp.submission().latestResult).toBe(pending);
            expect(comp.submission().results).toEqual([pending]);
            expect(comp.hasAthenaResultForLatestSubmission).toBe(false);
        });

        it('preserves explicit manual result selection alongside successful and pending Athena requests', () => {
            const manual = releasedManual();
            const successful = { id: 25, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, completionDate: dayjs().subtract(30, 'minutes') } as Result;
            const pending = { id: 30, assessmentType: AssessmentType.AUTOMATIC_ATHENA, completionDate: dayjs().add(5, 'minutes') } as Result;

            comp['updateParticipation'](loadedParticipation([successful, pending, manual]), 7, 20);

            expect(comp.result()).toBe(manual);
            expect(comp.submission().latestResult).toBe(pending);
            expect(comp.submission().results).toHaveLength(3);
        });
    });

    it('should set the latest submission if updateParticipation is called with submission id that does not exist', () => {
        const submissionList = [{ id: 1 }, { id: 3 }, { id: 4, results: [{ id: 1, assessmentType: AssessmentType.MANUAL }] }];

        const exGroup = {
            id: 1,
        };
        const textExercise = {
            type: ExerciseType.TEXT,
            dueDate: dayjs().add(5, 'minutes'),
            exerciseGroup: exGroup,
            course: { id: 1 },
            assessmentDueDate: dayjs().add(6, 'minutes'),
        } as TextExercise;
        comp.participation.set({
            id: 2,
            submissions: submissionList,
            exercise: textExercise,
            results: [{ id: 1 }, { id: 2 }],
        } as StudentParticipation);
        comp['updateParticipation'](comp.participation(), 2);
        expect(comp.submission().id).toBe(4);
    });

    it('should render the rating of an exam summary without an alert box', () => {
        comp.textExercise.set(textExercise);
        comp.result.set({ id: 1, assessmentType: AssessmentType.MANUAL, feedbacks: [{ id: 1, text: 'Good' }] } as Result);
        comp.isOwnerOfParticipation.set(true);
        fixture.componentRef.setInput('isExamSummary', true);
        fixture.changeDetectorRef.detectChanges();

        const rating: HTMLElement = fixture.nativeElement.querySelector('jhi-rating');
        expect(rating).toBeTruthy();
        expect(rating.classList).not.toContain('alert');
        expect(rating.classList).not.toContain('alert-info');
    });

    it('should hide the textarea when there is an Athena result and isExamSummary is true', () => {
        comp.textExercise.set(textExercise);
        comp.result.set({ id: 1, assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);
        fixture.componentRef.setInput('isExamSummary', true);
        fixture.changeDetectorRef.detectChanges();

        const textarea = fixture.debugElement.query(By.css('#text-editor'));
        expect(textarea).toBeFalsy();
    });

    it('should render the textarea when there is an Athena result and isExamSummary is false', () => {
        comp.textExercise.set(textExercise);
        // writing stays open until the due date
        textExercise.dueDate = dayjs().add(1, 'days');
        comp.result.set({ id: 1, assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);
        fixture.componentRef.setInput('isExamSummary', false);
        fixture.changeDetectorRef.detectChanges();

        const textarea = fixture.debugElement.query(By.css('#text-editor'));
        expect(textarea).toBeTruthy();
    });

    it('should still show the box to write in before the due date, whatever result exists', () => {
        textExercise.dueDate = dayjs().add(1, 'days');
        comp.textExercise.set(textExercise);
        comp.result.set({ id: 1, assessmentType: AssessmentType.SEMI_AUTOMATIC } as Result);
        fixture.componentRef.setInput('isExamSummary', false);
        fixture.changeDetectorRef.detectChanges();

        expect(fixture.debugElement.query(By.css('#text-editor'))).toBeTruthy();
        expect(fixture.debugElement.query(By.css('[data-testid="assessment-pending"]')).nativeElement.hidden).toBe(true);
    });

    it('should lock the latest submission, not the one of the latest result, once the due date has passed', () => {
        textExercise.dueDate = dayjs().subtract(1, 'days');
        comp.textExercise.set(textExercise);
        const latest = { id: 2, text: 'the latest text' } as TextSubmission;
        comp.submission.set(latest);
        comp.answer.set('the latest text');
        comp.result.set({ id: 1, assessmentType: AssessmentType.AUTOMATIC_ATHENA, submission: { id: 1, text: 'an older text' } } as Result);
        fixture.componentRef.setInput('isExamSummary', false);
        fixture.changeDetectorRef.detectChanges();

        const locked = fixture.debugElement.query(By.css('[data-testid="text-locked-submission"]')).nativeElement as HTMLElement;
        expect(locked.textContent).toContain('the latest text');
        expect(locked.textContent).not.toContain('an older text');
    });

    it('should show the submission read-only with the pending tag once the due date has passed', () => {
        textExercise.dueDate = dayjs().subtract(1, 'days');
        comp.textExercise.set(textExercise);
        fixture.componentRef.setInput('isExamSummary', false);
        fixture.changeDetectorRef.detectChanges();

        expect(fixture.debugElement.query(By.css('#text-editor'))).toBeFalsy();
        expect(fixture.debugElement.query(By.css('[data-testid="assessment-pending"]')).nativeElement.hidden).toBe(false);
    });

    describe('team collaboration', () => {
        const teamExercise = { id: 1, teamMode: true, dueDate: dayjs().add(1, 'day') } as TextExercise;

        const setUp = (testRun: boolean) => {
            const teamParticipation = { id: 42, testRun, exercise: teamExercise, submissions: [new TextSubmission()] } as StudentParticipation;
            comp.textExercise.set(teamExercise);
            comp.participation.set(teamParticipation);
        };

        it('should collaborate with the team in the graded participation of a team exercise', () => {
            setUp(false);

            expect(comp.teamCollaborationEnabled()).toBe(true);
        });

        // positive control of the practice test below: the same exercise, state and rendering show both team components for the graded participation
        it('should show the team info box and synchronize with the team for the graded participation of a team exercise', () => {
            setUp(false);
            fixture.changeDetectorRef.detectChanges();

            expect(fixture.debugElement.query(By.css('jhi-team-participate-info-box'))).toBeTruthy();
            expect(fixture.debugElement.query(By.css('jhi-team-submission-sync'))).toBeTruthy();
            expect(fixture.debugElement.query(By.css('#text-editor'))).toBeTruthy();
        });

        it('should not show the team components in an individual exercise', () => {
            comp.textExercise.set({ id: 1, teamMode: false, dueDate: dayjs().add(1, 'day') } as TextExercise);
            comp.participation.set({ id: 42, testRun: false, submissions: [new TextSubmission()] } as StudentParticipation);
            fixture.changeDetectorRef.detectChanges();

            expect(fixture.debugElement.query(By.css('jhi-team-participate-info-box'))).toBeFalsy();
            expect(fixture.debugElement.query(By.css('jhi-team-submission-sync'))).toBeFalsy();
            expect(fixture.debugElement.query(By.css('#text-editor'))).toBeTruthy();
        });

        it('should neither show the team info box nor synchronize with the team for the individual practice participation of a team exercise', () => {
            setUp(true);
            fixture.changeDetectorRef.detectChanges();

            expect(comp.teamCollaborationEnabled()).toBe(false);
            expect(fixture.debugElement.query(By.css('jhi-team-participate-info-box'))).toBeFalsy();
            expect(fixture.debugElement.query(By.css('jhi-team-submission-sync'))).toBeFalsy();
            // the editor itself is rendered, the practice participation is edited alone
            expect(fixture.debugElement.query(By.css('#text-editor'))).toBeTruthy();
        });

        it('should not collaborate with a team in an individual exercise', () => {
            comp.textExercise.set({ id: 1, teamMode: false } as TextExercise);
            comp.participation.set({ id: 42, testRun: false } as StudentParticipation);

            expect(comp.teamCollaborationEnabled()).toBe(false);
        });
    });

    describe('card layout', () => {
        const getLeftBody = (): HTMLElement => fixture.nativeElement.querySelector('[left-body]');

        it('should let the submission panel fill the left body on the participation page', () => {
            comp.textExercise.set(textExercise);
            fixture.componentRef.setInput('isExamSummary', false);
            fixture.changeDetectorRef.detectChanges();

            expect(getLeftBody().classList).not.toContain('ps-2');
            expect(getLeftBody().querySelector('jhi-assessment-submission-panel')).not.toBeNull();
        });
    });

    describe('preliminary feedback', () => {
        const preliminaryTag = (): HTMLElement => fixture.nativeElement.querySelector('[data-testid="preliminary-feedback"]');
        const render = (assessmentType: AssessmentType, isExamSummary = true) => {
            comp.textExercise.set(textExercise);
            comp.result.set({ id: 1, assessmentType, feedbacks: [{ id: 1, type: FeedbackType.AUTOMATIC, detailText: 'Cite a source.', credits: 1 }] } as Result);
            fixture.componentRef.setInput('isExamSummary', isExamSummary);
            fixture.changeDetectorRef.detectChanges();
        };

        it('should mark assessed AI feedback as preliminary', () => {
            render(AssessmentType.AUTOMATIC_ATHENA);

            expect(preliminaryTag().hidden).toBe(false);
        });

        it('should not mark a manual assessment as preliminary', () => {
            render(AssessmentType.MANUAL);

            expect(preliminaryTag().hidden).toBe(true);
        });

        it.each([
            { assessmentType: AssessmentType.AUTOMATIC_ATHENA, offered: true },
            { assessmentType: AssessmentType.MANUAL, offered: false },
        ])('should offer the rating of a $assessmentType result in a course next to the submission: $offered', ({ assessmentType, offered }) => {
            render(assessmentType, false);
            // The first rendering takes both from the route and the participation
            comp.isOwnerOfParticipation.set(true);
            comp.isReadOnlyWithShowResult.set(true);
            fixture.changeDetectorRef.detectChanges();

            expect(fixture.nativeElement.querySelector('jhi-rating') !== null).toBe(offered);
        });
    });

    describe('general feedback panel', () => {
        const generalFeedback = { id: 1, type: FeedbackType.MANUAL_UNREFERENCED, detailText: 'Well structured.', credits: 2 } as Feedback;
        const referencedFeedback = { id: 2, type: FeedbackType.MANUAL, reference: 'text:1', detailText: 'Cite a source.', credits: -1 } as Feedback;

        const render = (feedbacks: Feedback[], isExamSummary = false) => {
            comp.textExercise.set(textExercise);
            comp.result.set({ id: 1, assessmentType: AssessmentType.MANUAL, feedbacks } as Result);
            fixture.componentRef.setInput('isExamSummary', isExamSummary);
            fixture.changeDetectorRef.detectChanges();
        };
        const panel = (): HTMLElement | null => fixture.nativeElement.querySelector('[data-testid="text-general-feedback-panel"]');
        const generalFeedbackElement = (): HTMLElement | null => fixture.nativeElement.querySelector('jhi-general-feedback');

        it('should show the general feedback in a panel under the submission, as the code editor does', () => {
            render([generalFeedback, referencedFeedback]);

            expect(comp.showsGeneralFeedbackPanel).toBe(true);
            expect(panel()).not.toBeNull();
            expect(panel()!.querySelector('[data-testid="feedback-bottom-panel-count"]')!.textContent!.trim()).toBe('1');
            // The feedback is in the panel only, not once more inside the submission panel
            expect(fixture.nativeElement.querySelectorAll('jhi-general-feedback')).toHaveLength(1);
            expect(panel()!.contains(generalFeedbackElement())).toBe(true);
            expect(fixture.nativeElement.querySelector('[data-testid="text-assessed-submission"]')!.contains(generalFeedbackElement())).toBe(false);
        });

        it('should keep the general feedback below the submission in an exam summary, which is one long page', () => {
            render([generalFeedback], true);

            expect(comp.showsGeneralFeedbackPanel).toBe(false);
            expect(panel()).toBeNull();
            expect(fixture.nativeElement.querySelector('[data-testid="text-assessed-submission"]')!.contains(generalFeedbackElement())).toBe(true);
        });

        it('should show no panel when the assessment has no general feedback', () => {
            render([referencedFeedback]);

            expect(comp.showsGeneralFeedbackPanel).toBe(false);
            expect(panel()).toBeNull();
            // The inline component stays in the page but has nothing to draw
            expect(fixture.nativeElement.querySelector('[data-testid="general-feedback"]')).toBeNull();
        });

        it('should collapse and expand the panel from its header button', () => {
            render([generalFeedback]);
            const content = (): HTMLElement => panel()!.querySelector('.feedback-bottom-panel__content')!;
            expect(content().hidden).toBe(false);

            (panel()!.querySelector('[data-testid="feedback-bottom-panel-toggle"]') as HTMLButtonElement).click();
            fixture.changeDetectorRef.detectChanges();
            expect(comp.generalFeedbackExpanded()).toBe(false);
            expect(content().hidden).toBe(true);

            (panel()!.querySelector('[data-testid="feedback-bottom-panel-toggle"]') as HTMLButtonElement).click();
            fixture.changeDetectorRef.detectChanges();
            expect(content().hidden).toBe(false);
        });
    });

    it('should destroy', () => {
        comp.submission.set({ text: 'abc' } as TextSubmission);
        comp.answer.set('def');
        comp.textExercise.set({ id: 1 } as TextExercise);
        vi.spyOn(textSubmissionService, 'update');
        comp.ngOnDestroy();
        expect(textSubmissionService.update).not.toHaveBeenCalled();
    });

    it('should destroy and call submission service when submission id', () => {
        comp.submission.set({ id: 1, text: 'abc' } as TextSubmission);
        comp.answer.set('def');
        comp.textExercise.set({ id: 1 } as TextExercise);
        vi.spyOn(textSubmissionService, 'update');
        comp.ngOnDestroy();
        expect(textSubmissionService.update).toHaveBeenCalled();
    });

    it('should not auto-save on destroy when the submission has no text and the answer is empty', () => {
        // an empty answer is normalised to '' while the submission of an untouched exercise has no text at all
        comp.submission.set({ id: 1 } as TextSubmission);
        comp.answer.set('');
        comp.textExercise.set({ id: 1 } as TextExercise);
        vi.spyOn(textSubmissionService, 'update');

        expect(comp.canDeactivate()).toBe(true);
        comp.ngOnDestroy();

        expect(textSubmissionService.update).not.toHaveBeenCalled();
    });

    it('isAutomaticResult reflects automatic Athena result', () => {
        comp.result.set({ assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);
        expect(comp.isAutomaticResult).toBe(true);
        comp.result.set({ assessmentType: AssessmentType.MANUAL } as Result);
        expect(comp.isAutomaticResult).toBe(false);
    });

    it('frames only an assessed submission with feedback in the submission panel', () => {
        comp.result.set({ assessmentType: AssessmentType.MANUAL, feedbacks: [] } as unknown as Result);
        expect(comp.showsAssessedSubmission).toBe(false);

        comp.result.set({ assessmentType: AssessmentType.MANUAL, feedbacks: [{ credits: 2 }] } as unknown as Result);
        expect(comp.showsAssessedSubmission).toBe(true);

        // Preliminary AI feedback leaves the editor open, unless the student reads it in an exam summary or a fixed submission
        comp.result.set({ assessmentType: AssessmentType.AUTOMATIC_ATHENA, feedbacks: [{ credits: 2 }] } as unknown as Result);
        expect(comp.showsAssessedSubmission).toBe(false);
        comp.isReadOnlyWithShowResult.set(true);
        expect(comp.showsAssessedSubmission).toBe(true);
    });

    it('canDeactivate true when no submission or unchanged; false when changed', () => {
        // no submission
        comp.submission.set(undefined!);
        expect(comp.canDeactivate()).toBe(true);
        // unchanged
        comp.submission.set({ text: 'same' } as TextSubmission);
        comp.answer.set('same');
        expect(comp.canDeactivate()).toBe(true);
        // changed
        comp.answer.set('different');
        expect(comp.canDeactivate()).toBe(false);
        // cleanup to avoid ngOnDestroy side-effects
        comp.submission.set(undefined as any);
    });

    it('unloadNotification returns translation key when there are unsaved changes', () => {
        const translate = TestBed.inject(TranslateService) as any;
        vi.spyOn(translate, 'instant');
        comp.submission.set({ text: 'before' } as TextSubmission);
        comp.answer.set('after');
        const event = new Event('beforeunload') as unknown as BeforeUnloadEvent;
        const res = comp.unloadNotification(event);
        expect(translate.instant).toHaveBeenCalledWith('pendingChanges');
        expect(res).toBe('pendingChanges');
        // cleanup to avoid ngOnDestroy side-effects
        comp.submission.set(undefined as any);
    });

    it('unloadNotification does not block leaving the page without unsaved changes', () => {
        comp.submission.set({ text: 'same' } as TextSubmission);
        comp.answer.set('same');
        const event = new Event('beforeunload') as unknown as BeforeUnloadEvent;
        const preventDefaultSpy = vi.spyOn(event, 'preventDefault');

        expect(comp.unloadNotification(event)).toBe(true);
        expect(preventDefaultSpy).not.toHaveBeenCalled();
        // cleanup to avoid ngOnDestroy side-effects
        comp.submission.set(undefined as any);
    });

    describe('loading the participation', () => {
        const originalSnapshot = route.snapshot;
        let routeParams: Subject<Params>;

        /** A fresh participation per test, because the component writes into the exercise and the participation it receives. */
        const loadedParticipation = (id = 42, submissions: TextSubmission[] = [{ id: 7, text: 'saved text' } as TextSubmission]) =>
            ({ id, testRun: true, exercise: { id: 1, type: ExerciseType.TEXT, course: { id: 3 } } as TextExercise, submissions }) as StudentParticipation;

        const setRouteParams = (paramMap: Record<string, string>) => {
            (route as { snapshot: unknown }).snapshot = { paramMap: convertToParamMap(paramMap) };
        };

        beforeEach(() => {
            routeParams = new Subject<Params>();
            (route as { params?: unknown }).params = routeParams;
        });

        afterEach(() => {
            (route as { snapshot: unknown }).snapshot = originalSnapshot;
            delete (route as { params?: unknown }).params;
        });

        it('should alert an error and load nothing when the participation id of the route is not a number', () => {
            setRouteParams({ participationId: 'abc' });
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

            fixture.detectChanges();

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.textExercise.error');
            expect(getTextForParticipationStub).not.toHaveBeenCalled();
        });

        it('should load the participation of the input directly and show a selected submission read-only', () => {
            setRouteParams({ participationId: '42', submissionId: '7' });
            const loaded = loadedParticipation();
            getTextForParticipationStub.mockReturnValue(of(loaded));
            const addParticipationSpy = vi.spyOn(TestBed.inject(ParticipationWebsocketService), 'addParticipation');
            fixture.componentRef.setInput('participationId', 42);

            fixture.detectChanges();

            expect(getTextForParticipationStub).toHaveBeenCalledExactlyOnceWith(42, undefined, 'owner');
            expect(comp.participation()).toBe(loaded);
            expect(comp.submission().id).toBe(7);
            expect(comp.answer()).toBe('saved text');
            expect(comp.isReadOnlyWithShowResult()).toBe(true);
            expect(addParticipationSpy).toHaveBeenCalledOnce();
        });

        it('should not show the input participation read-only without a selected submission', () => {
            getTextForParticipationStub.mockReturnValue(of(loadedParticipation()));
            fixture.componentRef.setInput('participationId', 42);

            fixture.detectChanges();

            expect(comp.isReadOnlyWithShowResult()).toBe(false);
        });

        it('should alert when the participation of the input cannot be loaded', () => {
            getTextForParticipationStub.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            fixture.componentRef.setInput('participationId', 42);

            fixture.detectChanges();

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.http.404');
        });

        it('should load the participation of the route and reload it only when the participation, submission or result changes', () => {
            setRouteParams({ participationId: '42' });
            getTextForParticipationStub.mockImplementation((id: number) => of(loadedParticipation(id)));
            fixture.detectChanges();

            routeParams.next({ participationId: '42' });
            expect(getTextForParticipationStub).toHaveBeenCalledExactlyOnceWith(42, undefined, 'owner');
            expect(comp.participation().id).toBe(42);
            expect(comp.isReadOnlyWithShowResult()).toBe(false);

            // the same route again is applied to the participation that is already loaded
            routeParams.next({ participationId: '42' });
            expect(getTextForParticipationStub).toHaveBeenCalledOnce();

            // another participation
            routeParams.next({ participationId: '43' });
            expect(getTextForParticipationStub).toHaveBeenLastCalledWith(43, undefined, 'owner');
            expect(comp.participation().id).toBe(43);

            // a selected submission
            setRouteParams({ participationId: '43', submissionId: '7' });
            routeParams.next({ participationId: '43' });
            expect(getTextForParticipationStub).toHaveBeenCalledTimes(3);
            expect(comp.isReadOnlyWithShowResult()).toBe(true);

            // a selected result
            setRouteParams({ participationId: '43', submissionId: '7', resultId: '5' });
            routeParams.next({ participationId: '43' });
            expect(getTextForParticipationStub).toHaveBeenLastCalledWith(43, 5, 'owner');
        });

        it('should reload the loaded participation when the route changes the submission without a participation id', () => {
            setRouteParams({ participationId: '42' });
            getTextForParticipationStub.mockImplementation((id: number) => of(loadedParticipation(id)));
            fixture.detectChanges();
            routeParams.next({ participationId: '42' });
            getTextForParticipationStub.mockClear();

            setRouteParams({ submissionId: '7' });
            routeParams.next({});

            expect(getTextForParticipationStub).toHaveBeenCalledExactlyOnceWith(42, undefined, 'owner');
        });

        it('should load nothing when the route changes the submission but no participation is known', () => {
            setRouteParams({ participationId: '42' });
            fixture.detectChanges();

            setRouteParams({ submissionId: '7' });
            routeParams.next({});

            expect(getTextForParticipationStub).not.toHaveBeenCalled();
            expect(comp.participation()).toBeUndefined();
        });

        it('should alert when the participation of the route cannot be loaded', () => {
            setRouteParams({ participationId: '42' });
            getTextForParticipationStub.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            fixture.detectChanges();

            routeParams.next({ participationId: '42' });

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.http.403');
        });

        it('should keep the state when an update without a participation arrives', () => {
            setRouteParams({ participationId: '42' });
            getTextForParticipationStub.mockReturnValue(of(loadedParticipation()));
            fixture.detectChanges();
            routeParams.next({ participationId: '42' });
            const loaded = comp.participation();

            comp['updateParticipation'](undefined as unknown as StudentParticipation);

            expect(comp.participation()).toBe(loaded);
        });
    });

    describe('participation changes of the websocket', () => {
        const athenaResult = (successful: boolean | undefined) =>
            ({ id: 5, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful, completionDate: dayjs().subtract(1, 'minute') }) as Result;

        const withResults = (results: Result[]) =>
            ({
                id: 42,
                testRun: false,
                exercise: { id: 1, title: 'Essay', type: ExerciseType.TEXT, course: { id: 3 } } as TextExercise,
                submissions: [{ id: 7, text: 'answer', results }],
            }) as unknown as StudentParticipation;

        const openWithParticipation = (initial: StudentParticipation, isExamSummary = false) => {
            fixture.componentRef.setInput('inputExercise', initial.exercise);
            fixture.componentRef.setInput('inputParticipation', initial);
            fixture.componentRef.setInput('isExamSummary', isExamSummary);
            fixture.detectChanges();
            return TestBed.inject(ParticipationWebsocketService).subscribeForParticipationChanges();
        };

        it('should ignore an emission without a participation', () => {
            const participationSubject = openWithParticipation(withResults([]));
            const updateParticipationSpy = vi.spyOn(comp, 'updateParticipation' as never);

            participationSubject.next(undefined);

            expect(updateParticipationSpy).not.toHaveBeenCalled();
        });

        it('should alert a failed Athena feedback request and still apply the participation', () => {
            const participationSubject = openWithParticipation(withResults([]));
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

            participationSubject.next(withResults([athenaResult(false)]));

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackFailed');
            expect(comp.result()).toBeUndefined();
            expect(comp.submission().results?.[0].id).toBe(5);
            expect(comp.hasAthenaResultForLatestSubmission).toBe(false);
        });

        it('should alert a successful Athena feedback request and remember that the latest submission has feedback', () => {
            const participationSubject = openWithParticipation(withResults([]));
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');
            comp.hasAthenaResultForLatestSubmission = false;

            participationSubject.next(withResults([athenaResult(true)]));

            expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackSuccessful', { title: 'Essay' });
            expect(comp.hasAthenaResultForLatestSubmission).toBe(true);
            expect(comp.result().id).toBe(5);
        });

        it('should alert the Athena feedback even when a newer result of another kind arrives with it', () => {
            const participationSubject = openWithParticipation(withResults([athenaResult(undefined)]));
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');
            const manualResult = { id: 9, assessmentType: AssessmentType.MANUAL, completionDate: dayjs() } as Result;

            participationSubject.next(withResults([athenaResult(true), manualResult]));

            expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackSuccessful', { title: 'Essay' });
        });

        it('should not alert an Athena result that was already loaded when the participation is emitted again', () => {
            const participationSubject = openWithParticipation(withResults([athenaResult(true)]));
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');

            participationSubject.next(withResults([athenaResult(true)]));

            expect(successSpy).not.toHaveBeenCalled();
        });

        it.each([true, false])('reports a same-id persisted pending completion once (successful=%s)', (successful) => {
            const pending = athenaResult(undefined);
            pending.completionDate = dayjs().add(5, 'minutes');
            const participationSubject = openWithParticipation(withResults([pending]));
            const alert = TestBed.inject(AlertService);
            const successSpy = vi.spyOn(alert, 'success');
            const errorSpy = vi.spyOn(alert, 'error');

            participationSubject.next(withResults([athenaResult(successful)]));
            participationSubject.next(withResults([athenaResult(successful)]));

            if (successful) {
                expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackSuccessful', { title: 'Essay' });
                expect(errorSpy).not.toHaveBeenCalled();
            } else {
                expect(errorSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackFailed');
                expect(successSpy).not.toHaveBeenCalled();
            }
        });

        it('should reload the participation with the Athena result in the exam summary', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            const reloaded = withResults([athenaResult(true)]);
            getTextForParticipationStub.mockReturnValue(of(reloaded));

            participationSubject.next(withResults([athenaResult(true)]));

            expect(getTextForParticipationStub).toHaveBeenCalledExactlyOnceWith(42, 5, 'owner');
            expect(comp.participation()).toBe(reloaded);
        });

        it('should alert every new Athena result of one update and reload the exam summary once', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            const reloaded = withResults([athenaResult(true)]);
            getTextForParticipationStub.mockReturnValue(of(reloaded));
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');
            const update = withResults([athenaResult(true)]);
            update.submissions!.push({ id: 8, text: 'answer', results: [{ ...athenaResult(true), id: 6 }] } as TextSubmission);

            participationSubject.next(update);

            expect(successSpy).toHaveBeenCalledTimes(2);
            expect(getTextForParticipationStub).toHaveBeenCalledExactlyOnceWith(42, 6, 'owner');
            expect(comp.participation()).toBe(reloaded);
        });

        it('should reload the exam summary with the newest Athena result when the submissions hold them in reverse order', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            getTextForParticipationStub.mockReturnValue(of(withResults([athenaResult(true)])));
            const update = withResults([{ ...athenaResult(true), id: 6 }]);
            update.submissions!.push({ id: 8, text: 'answer', results: [athenaResult(true)] } as TextSubmission);

            participationSubject.next(update);

            expect(getTextForParticipationStub).toHaveBeenCalledExactlyOnceWith(42, 6, 'owner');
        });

        it('should keep reloading the exam summary with the newest Athena result when an older one completes later', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            const newerReload = new Subject<StudentParticipation>();
            getTextForParticipationStub.mockReturnValueOnce(newerReload.asObservable());
            const olderCompleted = withResults([{ ...athenaResult(true), id: 6 }]);
            olderCompleted.submissions!.push({ id: 8, text: 'answer', results: [athenaResult(true)] } as TextSubmission);

            participationSubject.next(withResults([{ ...athenaResult(true), id: 6 }]));
            participationSubject.next(olderCompleted);

            expect(getTextForParticipationStub).toHaveBeenCalledExactlyOnceWith(42, 6, 'owner');
            expect(newerReload.observed).toBe(true);
        });

        it('should drop the answer of an exam summary reload that a newer one replaced', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            const firstReload = new Subject<StudentParticipation>();
            const secondReload = new Subject<StudentParticipation>();
            getTextForParticipationStub.mockReturnValueOnce(firstReload.asObservable()).mockReturnValueOnce(secondReload.asObservable());
            const update = withResults([athenaResult(true)]);
            update.submissions!.push({ id: 8, text: 'answer', results: [{ ...athenaResult(true), id: 6 }] } as TextSubmission);

            participationSubject.next(withResults([athenaResult(true)]));
            participationSubject.next(update);
            const newest = withResults([athenaResult(true)]);
            secondReload.next(newest);
            firstReload.next(withResults([]));

            expect(comp.participation()).toBe(newest);
        });

        it('should stop an exam summary reload when the component is destroyed', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            const reload = new Subject<StudentParticipation>();
            getTextForParticipationStub.mockReturnValue(reload.asObservable());

            participationSubject.next(withResults([athenaResult(true)]));
            expect(reload.observed).toBe(true);

            fixture.destroy();

            expect(reload.observed).toBe(false);
        });

        it('should alert when the participation with the Athena result cannot be reloaded in the exam summary', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            getTextForParticipationStub.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

            participationSubject.next(withResults([athenaResult(true)]));

            expect(errorSpy).toHaveBeenCalledWith('error.http.403');
        });

        it('should apply the update and retry a failed exam summary reload when the same result is emitted again', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            const reloaded = withResults([athenaResult(true)]);
            getTextForParticipationStub.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValueOnce(of(reloaded));
            const update = withResults([athenaResult(true)]);

            participationSubject.next(update);
            expect(comp.participation()).toBe(update);

            participationSubject.next(withResults([athenaResult(true)]));

            expect(getTextForParticipationStub).toHaveBeenCalledTimes(2);
            expect(getTextForParticipationStub).toHaveBeenLastCalledWith(42, 5, 'owner');
            expect(comp.participation()).toBe(reloaded);
        });

        it('should not let a later update retry a failed exam summary reload that a newer reload superseded', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            const newerReload = new Subject<StudentParticipation>();
            getTextForParticipationStub.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValueOnce(newerReload.asObservable());

            participationSubject.next(withResults([athenaResult(true)]));
            participationSubject.next(withResults([{ ...athenaResult(true), id: 6 }]));
            participationSubject.next(withResults([{ ...athenaResult(true), id: 6 }]));

            expect(getTextForParticipationStub).toHaveBeenCalledTimes(2);
            expect(getTextForParticipationStub).toHaveBeenLastCalledWith(42, 6, 'owner');
            expect(newerReload.observed).toBe(true);
            const newest = withResults([{ ...athenaResult(true), id: 6 }]);
            newerReload.next(newest);
            expect(comp.participation()).toBe(newest);
        });

        it('should keep the reloaded exam summary when a later update brings no newer result', () => {
            const participationSubject = openWithParticipation(withResults([]), true);
            const reloaded = withResults([{ ...athenaResult(true), id: 6 }]);
            getTextForParticipationStub.mockReturnValue(of(reloaded));

            participationSubject.next(withResults([{ ...athenaResult(true), id: 6 }]));
            expect(comp.participation()).toBe(reloaded);

            const olderUpdate = withResults([{ ...athenaResult(true), id: 6 }]);
            olderUpdate.submissions!.push({ id: 8, text: 'answer', results: [athenaResult(true)] } as TextSubmission);
            participationSubject.next(olderUpdate);

            expect(getTextForParticipationStub).toHaveBeenCalledOnce();
            expect(comp.participation()).toBe(reloaded);

            const newerUpdate = withResults([{ id: 9, assessmentType: AssessmentType.MANUAL, completionDate: dayjs() } as Result]);
            participationSubject.next(newerUpdate);

            expect(comp.participation()).toBe(newerUpdate);
        });

        it('should not treat an unfinished Athena request as new feedback', () => {
            const participationSubject = openWithParticipation(withResults([]));
            const alertService = TestBed.inject(AlertService);
            const successSpy = vi.spyOn(alertService, 'success');
            const errorSpy = vi.spyOn(alertService, 'error');

            participationSubject.next(withResults([athenaResult(undefined)]));

            expect(successSpy).not.toHaveBeenCalled();
            expect(errorSpy).not.toHaveBeenCalled();
        });
    });

    describe('submitting', () => {
        const prepareSubmission = (submission: TextSubmission, participation: StudentParticipation = { id: 1 } as StudentParticipation) => {
            comp.participation.set(participation);
            comp.submission.set(submission);
            comp.textExercise.set({ id: 1 } as TextExercise);
            comp.answer.set('abc');
        };

        it('should submit as a new submission without results when the latest submission already has Athena feedback', () => {
            prepareSubmission({
                id: 3,
                results: [{ id: 5, assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result],
                participation: { id: 1 } as Participation,
            } as TextSubmission);
            comp.hasAthenaResultForLatestSubmission = true;
            const updateSpy = vi.spyOn(textSubmissionService, 'update');

            comp.submitExercise();

            const submitted = updateSpy.mock.calls[0][0];
            expect(submitted.id).toBeUndefined();
            expect(submitted.results).toBeUndefined();
            expect(submitted.text).toBe('abc');
            expect(comp.hasAthenaResultForLatestSubmission).toBe(false);
        });

        it('should keep the id and the results of the submission without Athena feedback', () => {
            prepareSubmission({ id: 3, results: [{ id: 5, assessmentType: AssessmentType.MANUAL } as Result], participation: { id: 1 } as Participation } as TextSubmission);
            const updateSpy = vi.spyOn(textSubmissionService, 'update');

            comp.submitExercise();

            expect(updateSpy.mock.calls[0][0].id).toBe(3);
            expect(updateSpy.mock.calls[0][0].results).toHaveLength(1);
        });

        it('should not lose the team of the participation when the server answers without it', () => {
            const team = { id: 9 } as Team;
            prepareSubmission({ id: 3, participation: { id: 1 } as Participation } as TextSubmission, { id: 1, team } as StudentParticipation);

            comp.submitExercise();

            expect(comp.participation().team).toBe(team);
        });

        it('should alert the message of the server and allow submitting again when the submission fails', () => {
            prepareSubmission({ id: 3, participation: { id: 1 } as Participation } as TextSubmission);
            vi.spyOn(textSubmissionService, 'update').mockReturnValue(throwError(() => ({ error: { message: 'submission failed' } })));
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

            comp.submitExercise();

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('submission failed');
            expect(comp.isSaving()).toBe(false);
        });
    });

    describe('typing', () => {
        afterEach(() => {
            vi.useRealTimers();
        });

        it('should emit the submission with the typed text after the debounce time', () => {
            vi.useFakeTimers();
            comp.textExercise.set({ id: 1 } as TextExercise);
            comp.submission.set(new TextSubmission());
            const emitted: TextSubmission[] = [];
            const subscription = comp.submissionObservable.subscribe((submission) => emitted.push(submission));

            comp.onTextEditorInput({ target: { value: 'first' } } as unknown as Event);
            comp.onTextEditorInput({ target: { value: 'second' } } as unknown as Event);
            vi.advanceTimersByTime(1999);
            expect(emitted).toHaveLength(0);
            vi.advanceTimersByTime(1);

            expect(emitted).toHaveLength(1);
            expect(emitted[0].text).toBe('second');
            expect(emitted[0].language).toBe(Language.ENGLISH);
            subscription.unsubscribe();
        });
    });
    it.each(['owner', 'staff-preview'] as const)('dispatches the explicit %s editor purpose', (purpose) => {
        fixture.componentRef.setInput('participationId', 42);
        fixture.componentRef.setInput('viewingPurpose', purpose);
        getTextForParticipationStub.mockReturnValue(of({ id: 42, exercise: textExercise, submissions: [{ id: 1, results: [{ id: 1 }] }] }));
        fixture.detectChanges();
        expect(getTextForParticipationStub).toHaveBeenCalledWith(42, undefined, purpose);
    });
});
