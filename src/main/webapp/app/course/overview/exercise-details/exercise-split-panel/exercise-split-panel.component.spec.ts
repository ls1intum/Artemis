import { LecturePlaybackService } from 'app/lecture/shared/playback/lecture-playback.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';
import { signal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, ChildrenOutletContexts, Router, RouterOutlet, convertToParamMap } from '@angular/router';
import { BehaviorSubject, Subject, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';
import { QuizParticipationBase } from 'app/quiz/overview/participation/quiz-participation.base';
import { LiveQuizParticipationStatus } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { AccountService } from 'app/core/auth/account.service';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { User } from 'app/account/user/user.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { Course, CourseInformationSharingConfiguration } from 'app/course/shared/entities/course.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { IrisChatService } from 'app/iris/overview/services/iris-chat.service';
import { ExerciseSplitPanelComponent } from 'app/course/overview/exercise-details/exercise-split-panel/exercise-split-panel.component';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { PanelDirective, ResizablePanelsComponent } from 'app/shared-ui/components/resizable-panels/resizable-panels.component';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import dayjs from 'dayjs/esm';
import { RouterLink } from '@angular/router';
import { ExerciseHeadersInformationComponent } from 'app/exercise/exercise-headers/exercise-headers-information/exercise-headers-information.component';
import { ProblemStatementComponent } from 'app/course/overview/exercise-details/problem-statement/problem-statement.component';
import { CompetencyContributionComponent } from 'app/atlas/shared/competency-contribution/competency-contribution.component';
import { IrisBaseChatbotComponent } from 'app/iris/overview/base-chatbot/iris-base-chatbot.component';
import { IrisPanelNotificationsDirective } from 'app/iris/overview/iris-panel-notifications/iris-panel-notifications.directive';
import { IrisLogoComponent } from 'app/iris/overview/iris-logo/iris-logo.component';
import { ResetRepoButtonComponent } from 'app/course/overview/exercise-details/reset-repo-button/reset-repo-button.component';
import { DiscussionSectionComponent } from 'app/communication/shared/discussion-section/discussion-section.component';
import { LtiInitializerComponent } from 'app/course/overview/exercise-details/lti-initializer/lti-initializer.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { RatingComponent } from 'app/exercise/rating/rating.component';
import { TeamPracticeHintComponent } from 'app/course/overview/exercise-details/team-practice-hint/team-practice-hint.component';

class ResizeObserverMock {
    observe = vi.fn();
    unobserve = vi.fn();
    disconnect = vi.fn();
}

/**
 * Stands in for the concrete QuizParticipationComponent, which the split panel must recognise through
 * the {@link QuizParticipationBase} contract alone — it deliberately has no static import of it.
 */
class QuizParticipationStub extends QuizParticipationBase {
    readonly isSubmitDisabled = signal(false);
    readonly submitTitleKey = signal('entity.action.submit');
    readonly liveHeaderInfo = signal(undefined);
    readonly mode = signal('practice');
    readonly practiceAttemptFinished = signal(false);
    readonly restartPractice = vi.fn();
    readonly quizStartedEvent = new Subject<void>();
    readonly quizSubmittedEvent = new Subject<QuizSubmission>();
    readonly liveQuizStatusChange = new Subject<LiveQuizParticipationStatus | undefined>();
    readonly practiceParticipationChanged = new Subject<StudentParticipation>();
    readonly liveQuizResultParticipation = new Subject<StudentParticipation>();
}

/** Attaches a stub component to the split panel's primary child outlet. */
function activatePrimaryOutletWith(component: unknown): void {
    const context = TestBed.inject(ChildrenOutletContexts).getOrCreateContext('primary');
    context.outlet = { isActivated: true, component } as unknown as RouterOutlet;
}

describe('ExerciseSplitPanelComponent', () => {
    let fixture: ComponentFixture<ExerciseSplitPanelComponent>;
    let component: ExerciseSplitPanelComponent;
    let accountService: MockAccountService;
    const current = signal<{ exerciseId: number } | undefined>(undefined);

    beforeEach(async () => {
        current.set(undefined);
        vi.stubGlobal('ResizeObserver', ResizeObserverMock);
        await TestBed.configureTestingModule({
            imports: [ExerciseSplitPanelComponent],
            providers: [
                { provide: LecturePlaybackService, useValue: { current } },
                { provide: AccountService, useClass: MockAccountService },
                { provide: IrisChatService, useValue: { openChat: vi.fn(), newIrisMessage: new BehaviorSubject(undefined), currentSessionId: () => of(undefined) } },
                { provide: Router, useValue: { navigate: vi.fn(), lastSuccessfulNavigation: signal(null) } },
                { provide: ActivatedRoute, useValue: { parent: {}, firstChild: undefined } },
                { provide: TranslateService, useClass: MockTranslateService },
                ChildrenOutletContexts,
            ],
        })
            .overrideComponent(ExerciseSplitPanelComponent, {
                set: {
                    template: `
                        <jhi-resizable-panels [flushLeftPanel]="exercise().type === ExerciseType.MODELING && showEditorPanel()">
                            @if (showEditorPanel()) {
                                <ng-template jhiPanel [label]="editorLabelKey()">Editor</ng-template>
                            }
                            @if (exercise().type !== ExerciseType.QUIZ) {
                                <ng-template jhiPanel [label]="'artemisApp.courseOverview.exerciseDetails.details'">Details + Problem Statement</ng-template>
                            }
                            @if (exercise().type === ExerciseType.QUIZ) {
                                <ng-template jhiPanel [label]="'artemisApp.courseOverview.exerciseDetails.details'">Details</ng-template>
                            }
                            @if (showIris()) {
                                <ng-template jhiPanel [label]="'iris'" [startsCollapsed]="irisPanelStartsCollapsed()">Iris</ng-template>
                            }
                            @if (showMetis()) {
                                <ng-template jhiPanel [label]="'metis'">Metis</ng-template>
                            }
                        </jhi-resizable-panels>
                    `,
                    imports: [ResizablePanelsComponent, PanelDirective],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ExerciseSplitPanelComponent);
        component = fixture.componentInstance;
        accountService = TestBed.inject(AccountService) as unknown as MockAccountService;
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.TEXT } as Exercise);
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('irisEnabled', true);
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.unstubAllGlobals();
    });

    it('should start the Iris panel collapsed for users who opted out of AI', () => {
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.NO_AI } as User);

        expect(component.irisPanelStartsCollapsed()).toBe(true);
    });

    it('should not start the Iris panel collapsed for users who accepted AI', () => {
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as User);

        expect(component.irisPanelStartsCollapsed()).toBe(false);
    });

    it('should not start the Iris panel collapsed before the user made an AI selection', () => {
        accountService.userIdentity.set({ selectedLLMUsage: undefined } as User);

        expect(component.irisPanelStartsCollapsed()).toBe(false);
    });

    it('should make the modeling editor panel full bleed', () => {
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.MODELING } as Exercise);
        fixture.componentRef.setInput('studentParticipation', { id: 5 } as StudentParticipation);
        fixture.detectChanges();

        const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        expect(panels.flushLeftPanel()).toBe(true);
    });

    it('should not make the left panel full bleed while the modeling exercise has no editor panel, so the problem statement keeps its padding', () => {
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.MODELING } as Exercise);
        fixture.componentRef.setInput('studentParticipation', undefined);
        fixture.detectChanges();

        const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        expect(component.showEditorPanel()).toBe(false);
        expect(panels.flushLeftPanel()).toBe(false);
    });

    it('keeps the learning path open and links to the selected editor instead of routing inside the path', () => {
        fixture.componentRef.setInput('learningPathMode', true);
        fixture.componentRef.setInput('exercise', { id: 4, type: ExerciseType.PROGRAMMING, allowOnlineEditor: true });
        fixture.componentRef.setInput('studentParticipation', { id: 5 });
        fixture.detectChanges();

        expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();
        expect(component.showEditorPanel()).toBe(false);
        expect(component.canSubmit()).toBe(false);
        expect(component.learningPathLink()).toEqual(['/courses', 1, 'exercises', 'programming-exercises', 4, 'code-editor', 5]);

        fixture.componentRef.setInput('studentParticipation', { id: 6, testRun: true });
        fixture.componentRef.setInput('participationMode', 'practice');
        fixture.detectChanges();
        expect(component.learningPathLink()?.at(-1)).toBe(6);
    });

    it('links to a live quiz without a participation and resumes only the selected practice attempt', () => {
        fixture.componentRef.setInput('exercise', { id: 4, type: ExerciseType.QUIZ });
        expect(component.learningPathLink()).toBeUndefined();

        fixture.componentRef.setInput('learningPathMode', true);
        const quiz = ['/courses', 1, 'exercises', 'quiz-exercises', 4];
        expect(component.learningPathLink()).toEqual([...quiz, 'live']);

        fixture.componentRef.setInput('participationMode', 'practice');
        expect(component.learningPathLink()).toEqual([...quiz, 'practice']);
        fixture.componentRef.setInput('studentParticipation', { id: 5, testRun: false });
        expect(component.learningPathLink()).toEqual([...quiz, 'practice']);
        fixture.componentRef.setInput('studentParticipation', { id: 6, testRun: true });
        expect(component.learningPathLink()).toEqual([...quiz, 'practice', 6]);

        fixture.componentRef.setInput('participationMode', 'graded');
        expect(component.learningPathLink()).toEqual([...quiz, 'live']);
    });

    it('omits the learning path editor link until the student has a participation', () => {
        fixture.componentRef.setInput('learningPathMode', true);
        fixture.componentRef.setInput('exercise', { id: 4, type: ExerciseType.PROGRAMMING, allowOnlineEditor: true });
        expect(component.learningPathLink()).toBeUndefined();
    });

    it('navigates only when the target route identity changes, not when the participation object is replaced (prevents the navigate-thrash loop on incoming results, #12976)', () => {
        const navigateSpy = vi.mocked(TestBed.inject(Router).navigate);

        // Programming exercise with the online editor: navigating to the code editor is expected on the first run.
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.PROGRAMMING, allowOnlineEditor: true } as unknown as Exercise);
        fixture.componentRef.setInput('studentParticipation', { id: 5 } as StudentParticipation);
        fixture.detectChanges();
        expect(navigateSpy).toHaveBeenCalledWith(['programming-exercises', 1, 'code-editor', 5], expect.anything());

        navigateSpy.mockClear();

        // An incoming result replaces the participation object but keeps its id. This must NOT re-navigate — otherwise
        // navigation thrashes and re-creates the code-editor subtree in a loop, flooding the server with requests.
        fixture.componentRef.setInput('studentParticipation', { id: 5, submissions: [{ id: 9 }] } as StudentParticipation);
        fixture.detectChanges();
        expect(navigateSpy).not.toHaveBeenCalled();

        // A genuine switch to a different participation still navigates.
        fixture.componentRef.setInput('studentParticipation', { id: 6 } as StudentParticipation);
        fixture.detectChanges();
        expect(navigateSpy).toHaveBeenCalledWith(['programming-exercises', 1, 'code-editor', 6], expect.anything());
    });

    it('keeps the explicit start on reload when the lecture session is gone', () => {
        const route = TestBed.inject(ActivatedRoute);
        Object.defineProperty(route, 'snapshot', { value: { queryParamMap: convertToParamMap({ lecturePlayback: 'true' }) }, configurable: true });
        fixture.componentRef.setInput('exercise', { id: 7, type: ExerciseType.QUIZ } as Exercise);
        fixture.detectChanges();
        expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();
        expect(component.showEditorPanel()).toBe(false);
        expect(component.canSubmit()).toBe(false);
    });

    it('requires an explicit action before entering a live quiz from a lecture', () => {
        current.set({ exerciseId: 7 });
        fixture.componentRef.setInput('exercise', { id: 7, type: ExerciseType.QUIZ } as Exercise);
        fixture.detectChanges();
        const router = TestBed.inject(Router);
        expect(router.navigate).not.toHaveBeenCalled();
        expect(component.showEditorPanel()).toBe(false);
        component['openedQuiz'].set(7);
        fixture.detectChanges();
        expect(router.navigate).toHaveBeenCalledWith(['quiz-exercises', 7, 'live'], expect.anything());
    });

    describe('quiz practice navigation', () => {
        let router: Router;
        let route: ActivatedRoute;

        beforeEach(() => {
            router = TestBed.inject(Router);
            route = TestBed.inject(ActivatedRoute);
            (route as unknown as { firstChild: unknown }).firstChild = { snapshot: { url: [{ path: 'live' }], paramMap: convertToParamMap({}) } };
            fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.QUIZ } as Exercise);
            fixture.detectChanges();
            vi.mocked(router.navigate).mockClear();
        });

        it('should show the latest practice result instead of starting a new attempt when toggling to practice', () => {
            fixture.componentRef.setInput('studentParticipation', { id: 7, testRun: true } as StudentParticipation);
            fixture.componentRef.setInput('participationMode', 'practice');
            fixture.detectChanges();

            expect(router.navigate).toHaveBeenCalledWith(['quiz-exercises', 1, 'practice', 7], { relativeTo: route.parent, replaceUrl: false });
        });

        it('should start the first practice attempt when toggling to practice without an existing participation', () => {
            fixture.componentRef.setInput('participationMode', 'practice');
            fixture.detectChanges();

            expect(router.navigate).toHaveBeenCalledWith(['quiz-exercises', 1, 'practice'], { relativeTo: route.parent, replaceUrl: false });
        });

        it('should start a fresh attempt rather than reopen a graded participation surfaced as a fallback', () => {
            // activeParticipation() falls back to the graded participation when no practice attempt exists yet.
            fixture.componentRef.setInput('studentParticipation', { id: 42, testRun: false } as StudentParticipation);
            fixture.componentRef.setInput('participationMode', 'practice');
            fixture.detectChanges();

            expect(router.navigate).toHaveBeenCalledWith(['quiz-exercises', 1, 'practice'], { relativeTo: route.parent, replaceUrl: false });
            expect(router.navigate).not.toHaveBeenCalledWith(['quiz-exercises', 1, 'practice', 42], { relativeTo: route.parent, replaceUrl: false });
        });

        it('should not re-navigate while a fresh practice attempt is in progress (bare practice route)', () => {
            (route as unknown as { firstChild: unknown }).firstChild = { snapshot: { url: [{ path: 'practice' }], paramMap: convertToParamMap({}) } };
            fixture.componentRef.setInput('studentParticipation', { id: 9, testRun: true } as StudentParticipation);
            fixture.componentRef.setInput('participationMode', 'practice');
            fixture.detectChanges();

            expect(router.navigate).not.toHaveBeenCalled();
        });

        it('should not navigate when already viewing a practice result (no reload / no new attempt)', () => {
            (route as unknown as { firstChild: unknown }).firstChild = { snapshot: { url: [{ path: 'practice' }], paramMap: convertToParamMap({ participationId: '7' }) } };
            fixture.componentRef.setInput('studentParticipation', { id: 7, testRun: true } as StudentParticipation);
            fixture.componentRef.setInput('participationMode', 'practice');
            fixture.detectChanges();

            expect(router.navigate).not.toHaveBeenCalled();
        });
    });

    it('should keep the problem statement open for users who opted out of AI when an editor panel is shown', () => {
        accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.NO_AI } as User);
        fixture.componentRef.setInput('studentParticipation', { id: 1 } as StudentParticipation);
        fixture.detectChanges();

        const resizablePanels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;

        expect(component.irisPanelStartsCollapsed()).toBe(false);
        expect(resizablePanels.isRightPanelCollapsed()).toBe(false);
        expect(resizablePanels.activeRightIndex()).toBe(0);
        expect(fixture.nativeElement.querySelector('.collapsed-right-panel')).toBeNull();
        expect(fixture.nativeElement.textContent).toContain('Problem Statement');
    });

    it.each([ExerciseType.PROGRAMMING, ExerciseType.MODELING, ExerciseType.TEXT, ExerciseType.FILE_UPLOAD])(
        'should offer the rating and the complaint below the %s exercise details for a tutor assessment',
        (type) => {
            fixture.componentRef.setInput('exercise', { id: 1, type } as Exercise);
            fixture.componentRef.setInput('gradedStudentParticipation', { id: 5 } as StudentParticipation);
            fixture.componentRef.setInput('latestRatedResult', { id: 3, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result);
            fixture.componentRef.setInput('latestTutorAssessment', { id: 3, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result);

            expect(component.showRating()).toBe(true);
            expect(component.showComplaintView()).toBe(true);
        },
    );

    it('keeps quiz results out of the tutor rating and complaint controls', () => {
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.QUIZ } as Exercise);
        fixture.componentRef.setInput('gradedStudentParticipation', { id: 5 } as StudentParticipation);
        fixture.componentRef.setInput('latestRatedResult', { id: 3, assessmentType: AssessmentType.AUTOMATIC } as Result);
        fixture.componentRef.setInput('allowComplaintsForAutomaticAssessments', true);

        expect(component.showComplaintView()).toBe(false);
    });

    it('should offer the rating, but no complaint, for the assessment of a late submission, which is not rated', () => {
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.TEXT } as Exercise);
        fixture.componentRef.setInput('gradedStudentParticipation', { id: 5 } as StudentParticipation);
        fixture.componentRef.setInput('latestTutorAssessment', { id: 3, rated: false, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result);

        expect(component.showRating()).toBe(true);
        expect(component.showComplaintView()).toBe(false);
    });

    it('keeps an older tutor rating off an automatic programming result', () => {
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.PROGRAMMING } as Exercise);
        fixture.componentRef.setInput('gradedStudentParticipation', { id: 5 } as StudentParticipation);
        const manual = { id: 1, assessmentType: AssessmentType.MANUAL, completionDate: dayjs() } as Result;
        fixture.componentRef.setInput('latestTutorAssessment', manual);
        fixture.componentRef.setInput('latestRatedResult', { id: 2, assessmentType: AssessmentType.AUTOMATIC, completionDate: dayjs() } as Result);

        expect(component.showRating()).toBe(false);
        fixture.componentRef.setInput('latestRatedResult', manual);
        expect(component.assessmentToRate()).toBe(manual);
    });

    it.each([ExerciseType.TEXT, ExerciseType.FILE_UPLOAD, ExerciseType.MODELING])('respects complaint opt-in for a completed unrated %s assessment', (type) => {
        const late = { id: 2, rated: false, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result;
        const displayedResult = signal<Result | undefined>(late);
        fixture.componentRef.setInput('exercise', { id: 1, type, allowComplaintsForAutomaticAssessments: true } as Exercise);
        fixture.componentRef.setInput('gradedStudentParticipation', { id: 5 } as StudentParticipation);
        component.onOutletActivate({ submitExercise: () => {}, displayedResult });

        expect(component.resultToComplainAbout()).toBe(late);
        expect(component.showComplaintView()).toBe(true);
        displayedResult.set({ ...late, completionDate: undefined } as Result);
        expect(component.showComplaintView()).toBe(false);
    });

    it('hides graded assessment actions during modeling practice and restores them in graded mode', () => {
        const graded = { id: 3, rated: true, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result;
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.MODELING } as Exercise);
        fixture.componentRef.setInput('gradedStudentParticipation', { id: 5 } as StudentParticipation);
        fixture.componentRef.setInput('latestTutorAssessment', graded);
        fixture.componentRef.setInput('latestRatedResult', graded);
        fixture.componentRef.setInput('participationMode', 'practice');
        expect(component.showRating()).toBe(false);
        expect(component.showComplaintView()).toBe(false);

        fixture.componentRef.setInput('participationMode', 'graded');
        expect(component.showRating()).toBe(true);
        expect(component.showComplaintView()).toBe(true);
    });

    it.each([ExerciseType.TEXT, ExerciseType.MODELING])('uses the displayed %s assessment for ratings and complaints', (type) => {
        const latest = { id: 3, rated: true, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result;
        const earlier = { id: 2, rated: true, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result;
        const displayedResult = signal<Result | undefined>(earlier);
        fixture.componentRef.setInput('exercise', { id: 1, type } as Exercise);
        fixture.componentRef.setInput('gradedStudentParticipation', { id: 5 } as StudentParticipation);
        fixture.componentRef.setInput('latestTutorAssessment', latest);
        fixture.componentRef.setInput('latestRatedResult', latest);
        expect(component.assessmentToRate()).toBe(latest);
        expect(component.resultToComplainAbout()).toBe(latest);

        component.onOutletActivate({ submitExercise: () => {}, displayedResult });
        expect(component.assessmentToRate()).toBe(earlier);
        expect(component.resultToComplainAbout()).toBe(earlier);

        // An existing complaint on another submission must not replace the assessment on screen.
        fixture.componentRef.setInput('resultWithComplaint', latest);
        expect(component.resultToComplainAbout()).toBe(earlier);

        const late = { ...earlier, rated: false } as Result;
        displayedResult.set(late);
        expect(component.assessmentToRate()).toBe(late);
        expect(component.resultToComplainAbout()).toBeUndefined();
        expect(component.showComplaintView()).toBe(false);

        // Neither an unfinished assessment nor an AI suggestion should offer actions on a different result.
        displayedResult.set({ ...earlier, completionDate: undefined } as Result);
        expect(component.showRating()).toBe(false);
        expect(component.showComplaintView()).toBe(false);

        displayedResult.set({ id: 4, assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result);
        expect(component.showRating()).toBe(false);
        expect(component.showComplaintView()).toBe(false);

        displayedResult.set(earlier);
        expect(component.assessmentToRate()).toBe(earlier);
        expect(component.resultToComplainAbout()).toBe(earlier);
    });

    it('should not offer the rating or the complaint for an automatic result unless complaints about it are allowed', () => {
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.TEXT } as Exercise);
        fixture.componentRef.setInput('gradedStudentParticipation', { id: 5 } as StudentParticipation);
        fixture.componentRef.setInput('latestRatedResult', { id: 3, assessmentType: AssessmentType.AUTOMATIC } as Result);

        expect(component.showRating()).toBe(false);
        expect(component.showComplaintView()).toBe(false);

        fixture.componentRef.setInput('allowComplaintsForAutomaticAssessments', true);
        expect(component.showComplaintView()).toBe(true);
    });

    describe('exercise details panel', () => {
        /**
         * Every type shows its details in one panel labelled "Exercise Details": for a quiz that panel holds only the
         * details, for every other type it also holds the problem statement. It must never be panels()[0], because
         * ResizablePanelsComponent makes the first panel the left pane and the rest the right-hand tabs.
         */
        function panelLabels(): string[] {
            const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance.panels();
            return panels.map((panel: PanelDirective) => panel.label());
        }

        it.each([ExerciseType.TEXT, ExerciseType.MODELING, ExerciseType.FILE_UPLOAD, ExerciseType.PROGRAMMING, ExerciseType.QUIZ])(
            'should render exactly one details panel for %s',
            (type) => {
                fixture.componentRef.setInput('exercise', { id: 1, type } as Exercise);
                fixture.detectChanges();

                const labels = panelLabels();
                expect(labels.filter((label) => label === 'artemisApp.courseOverview.exerciseDetails.details')).toHaveLength(1);
            },
        );

        it('should never make the details panel the left pane', () => {
            fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.MODELING } as Exercise);
            fixture.componentRef.setInput('studentParticipation', { id: 5 } as StudentParticipation);
            fixture.detectChanges();

            expect(panelLabels()[0]).not.toBe('artemisApp.courseOverview.exerciseDetails.details');
        });

        it('should no longer label a panel problem statement', () => {
            fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.TEXT } as Exercise);
            fixture.detectChanges();

            expect(panelLabels()).not.toContain('artemisApp.courseOverview.exerciseDetails.problemStatement');
        });
    });

    describe('comprehension check panel', () => {
        function panelLabels(): string[] {
            const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance.panels();
            return panels.map((panel: PanelDirective) => panel.label());
        }

        it('should hide the Metis tab while the exercise runs no comprehension check', () => {
            fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.PROGRAMMING } as Exercise);
            fixture.detectChanges();

            expect(component.showMetis()).toBe(false);
            expect(panelLabels()).not.toContain('metis');
        });

        it('should show the Metis tab for a programming exercise with a comprehension check', () => {
            fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.PROGRAMMING } as Exercise);
            fixture.componentRef.setInput('metisEnabled', true);
            fixture.detectChanges();

            expect(component.showMetis()).toBe(true);
            expect(panelLabels()).toContain('metis');
        });

        it('should hide the Metis tab for an exam exercise even with a comprehension check', () => {
            fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.PROGRAMMING, exerciseGroup: { id: 3 } } as Exercise);
            fixture.componentRef.setInput('metisEnabled', true);
            fixture.detectChanges();

            expect(component.showMetis()).toBe(false);
            expect(panelLabels()).not.toContain('metis');
        });
    });

    describe('submit dispatch', () => {
        it('should delegate to the participation component activated in the primary outlet', () => {
            const submitExercise = vi.fn();
            activatePrimaryOutletWith({ submitExercise });

            component.submitExercise();

            expect(submitExercise).toHaveBeenCalledOnce();
        });

        it('should do nothing when the activated component does not participate in submission', () => {
            // Guards the ExerciseSubmission contract: every child route currently resolves to a component
            // that implements it, so a future read-only child must stay a no-op rather than throw.
            activatePrimaryOutletWith({});

            expect(() => component.submitExercise()).not.toThrow();
        });

        it('should do nothing when no child route is activated', () => {
            expect(() => component.submitExercise()).not.toThrow();
        });
    });

    describe('quiz participation contract', () => {
        it('should recognise a quiz component through QuizParticipationBase and follow its lifecycle events', () => {
            fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.QUIZ } as Exercise);
            fixture.detectChanges();
            const quizComponent = new QuizParticipationStub();

            component.onOutletActivate(quizComponent);

            // Before the batch starts, a quiz is not submittable.
            expect(component.canSubmit()).toBe(false);

            quizComponent.quizStartedEvent.next();
            expect(component.canSubmit()).toBe(true);

            const submission = { id: 7 } as QuizSubmission;
            const submitted: QuizSubmission[] = [];
            component.quizSubmitted.subscribe((value: QuizSubmission) => submitted.push(value));
            quizComponent.quizSubmittedEvent.next(submission);
            expect(submitted).toEqual([submission]);

            // Practice restart is delegated to the quiz component rather than handled locally.
            expect(component.restartPractice()).toBe(true);
            expect(quizComponent.restartPractice).toHaveBeenCalledOnce();
        });

        it('should ignore an activated component that does not implement QuizParticipationBase', () => {
            component.onOutletActivate({ quizStartedEvent: new Subject<void>() });

            expect(component.restartPractice()).toBe(false);
        });

        it('should expose the quiz component mode and report a finished practice attempt from the quiz component', () => {
            expect(component.quizComponentMode()).toBeUndefined();
            expect(component.quizPracticeAttemptFinished()).toBe(false);

            const quizComponent = new QuizParticipationStub();
            component.onOutletActivate(quizComponent);

            expect(component.quizComponentMode()).toBe('practice');
            expect(component.quizPracticeAttemptFinished()).toBe(false);

            // The quiz component owns the decision, since it also knows about an expired attempt that never submitted.
            quizComponent.practiceAttemptFinished.set(true);
            expect(component.quizPracticeAttemptFinished()).toBe(true);

            // Its state is cached per tick, so a mode that has already moved on wins over it.
            quizComponent.mode.set('live');
            expect(component.quizComponentMode()).toBe('live');
            expect(component.quizPracticeAttemptFinished()).toBe(false);
        });

        describe('restartPractice', () => {
            let router: Router;
            let route: ActivatedRoute;
            let quizComponent: QuizParticipationStub;

            beforeEach(() => {
                router = TestBed.inject(Router);
                route = TestBed.inject(ActivatedRoute);
                fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.QUIZ } as Exercise);
                fixture.detectChanges();
                quizComponent = new QuizParticipationStub();
                component.onOutletActivate(quizComponent);
                vi.mocked(router.navigate).mockClear();
            });

            it('should restart in place on the bare practice route', () => {
                (route as unknown as { firstChild: unknown }).firstChild = { snapshot: { url: [{ path: 'practice' }], paramMap: convertToParamMap({}) } };

                expect(component.restartPractice()).toBe(true);
                expect(quizComponent.restartPractice).toHaveBeenCalledOnce();
                expect(router.navigate).not.toHaveBeenCalled();
            });

            it.each([{ participationId: '7' }, { participationId: '7', submissionId: '9' }])(
                'should leave a practice result behind by routing back to the bare practice route (%o)',
                (params) => {
                    (route as unknown as { firstChild: unknown }).firstChild = { snapshot: { url: [{ path: 'practice' }], paramMap: convertToParamMap(params) } };

                    expect(component.restartPractice()).toBe(true);
                    // The component is re-created on the bare route and starts the attempt itself.
                    expect(quizComponent.restartPractice).not.toHaveBeenCalled();
                    expect(router.navigate).toHaveBeenCalledWith(['quiz-exercises', 1, 'practice'], { relativeTo: route.parent });
                },
            );

            it('should not restart a quiz that is not in practice mode', () => {
                quizComponent.mode.set('live');
                (route as unknown as { firstChild: unknown }).firstChild = { snapshot: { url: [{ path: 'live' }], paramMap: convertToParamMap({}) } };

                expect(component.restartPractice()).toBe(false);
                expect(quizComponent.restartPractice).not.toHaveBeenCalled();
                expect(router.navigate).not.toHaveBeenCalled();
            });
        });
    });
    it('should withdraw submit while the routed participation surface is read-only', () => {
        fixture.componentRef.setInput('exercise', { id: 1, type: ExerciseType.MODELING } as Exercise);
        fixture.componentRef.setInput('studentParticipation', { id: 5 } as StudentParticipation);
        fixture.detectChanges();

        expect(component.canSubmit()).toBe(true);

        const editable = signal(true);
        component.onOutletActivate({ submitExercise: () => {}, canSubmitExercise: editable });
        expect(component.canSubmit()).toBe(true);

        editable.set(false);
        expect(component.canSubmit()).toBe(false);

        component.onOutletDeactivate();
        component.onOutletActivate({ submitExercise: () => {} });
        expect(component.canSubmit()).toBe(true);
    });
});

describe('ExerciseSplitPanelComponent details panel with its real template', () => {
    const TEAM_HINT = 'artemisApp.exerciseActions.practiceMode.teamHint';
    const TEAM_NOTE = 'artemisApp.exerciseActions.practiceMode.teamNote';

    let fixture: ComponentFixture<ExerciseSplitPanelComponent>;

    const pastDueDate = () => dayjs().subtract(1, 'hour');
    const gradedParticipation = { id: 1, testRun: false } as StudentParticipation;
    const practiceParticipation = { id: 2, testRun: true } as StudentParticipation;

    const hint = (): HTMLElement | null => fixture.nativeElement.querySelector('[data-testid="team-practice-hint"]');

    beforeEach(async () => {
        vi.stubGlobal('ResizeObserver', ResizeObserverMock);
        await TestBed.configureTestingModule({
            imports: [ExerciseSplitPanelComponent],
            providers: [
                { provide: AccountService, useClass: MockAccountService },
                { provide: IrisChatService, useValue: { openChat: vi.fn(), newIrisMessage: new BehaviorSubject(undefined), currentSessionId: () => of(undefined) } },
                { provide: Router, useValue: { navigate: vi.fn(), lastSuccessfulNavigation: signal(null) } },
                { provide: ActivatedRoute, useValue: { parent: {}, firstChild: undefined } },
                { provide: TranslateService, useClass: MockTranslateService },
                ChildrenOutletContexts,
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(ExerciseSplitPanelComponent, {
                set: {
                    imports: [
                        RouterOutlet,
                        RouterLink,
                        ResizablePanelsComponent,
                        PanelDirective,
                        IrisPanelNotificationsDirective,
                        TeamPracticeHintComponent,
                        TumAetUiPanelComponent,
                        TumAetUiButtonDirective,
                        TumAetUiTooltipDirective,
                        RatingComponent,
                        MockComponent(ProgrammingExerciseExampleSolutionRepoDownloadComponent),
                        MockComponent(ExerciseHeadersInformationComponent),
                        MockComponent(ProblemStatementComponent),
                        MockComponent(CompetencyContributionComponent),
                        MockComponent(IrisBaseChatbotComponent),
                        MockComponent(IrisLogoComponent),
                        MockComponent(ResetRepoButtonComponent),
                        MockComponent(DiscussionSectionComponent),
                        MockComponent(LtiInitializerComponent),
                        MockDirective(TranslateDirective),
                        MockPipe(ArtemisTranslatePipe, (key: string) => key),
                    ],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ExerciseSplitPanelComponent);
        fixture.componentRef.setInput('courseId', 1);
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        localStorage.clear();
    });

    const render = (exercise: Partial<Exercise>, mode: 'graded' | 'practice', practice?: StudentParticipation) => {
        fixture.componentRef.setInput('exercise', { id: 1, dueDate: pastDueDate(), ...exercise } as Exercise);
        fixture.componentRef.setInput('participationMode', mode);
        fixture.componentRef.setInput('gradedStudentParticipation', gradedParticipation);
        fixture.componentRef.setInput('practiceParticipation', practice);
        fixture.detectChanges();
    };

    it.each([false, true])('restores the saved course panel state %s for Iris', (isCollapsed) => {
        localStorage.setItem('course-side-panel-collapsed-1', String(isCollapsed));
        fixture.componentRef.setInput('irisEnabled', true);
        render({ type: ExerciseType.PROGRAMMING }, 'graded');

        const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        expect(fixture.componentInstance.showIris()).toBe(true);
        expect(panels.collapsedStateStorageKey()).toBe('course-side-panel-collapsed-1');
        expect(panels.isRightPanelCollapsed()).toBe(isCollapsed);
    });

    it('restores the same course preference for Communication when Iris is disabled', () => {
        const course = new Course();
        course.id = 1;
        course.courseInformationSharingConfiguration = CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING;
        localStorage.setItem('course-side-panel-collapsed-1', 'true');
        render({ type: ExerciseType.PROGRAMMING, course }, 'graded');

        const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        expect(fixture.componentInstance.showIris()).toBe(false);
        expect(fixture.componentInstance.showDiscussion()).toBe(true);
        expect(panels.isRightPanelCollapsed()).toBe(true);
    });

    it.each([ExerciseType.PROGRAMMING, ExerciseType.TEXT, ExerciseType.MODELING, ExerciseType.FILE_UPLOAD, ExerciseType.QUIZ])(
        'keeps exercise details visible with a %s editor despite a collapsed course preference',
        (type) => {
            localStorage.setItem('course-side-panel-collapsed-1', 'true');
            fixture.componentRef.setInput('irisEnabled', true);
            fixture.componentRef.setInput('studentParticipation', gradedParticipation);
            const exercise: Partial<ProgrammingExercise> = { type, allowOnlineEditor: true };
            render(exercise, 'graded');

            const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
            const content: HTMLElement = fixture.nativeElement.querySelector('[data-testid="right-panel-content"]');
            expect(fixture.componentInstance.showEditorPanel()).toBe(true);
            expect(panels.isRightPanelCollapsed()).toBe(false);
            expect(content.hidden).toBe(false);
            expect(panels.rightPanels()[0].label()).toBe('artemisApp.courseOverview.exerciseDetails.details');
            if (type !== ExerciseType.QUIZ) {
                expect(content.querySelector('jhi-problem-statement')).not.toBeNull();
            }
        },
    );

    it.each([false, true])('keeps the saved course preference %s unchanged when opening and closing an editor panel', (isCollapsed) => {
        localStorage.setItem('course-side-panel-collapsed-1', String(isCollapsed));
        fixture.componentRef.setInput('studentParticipation', gradedParticipation);
        render({ type: ExerciseType.TEXT }, 'graded');

        const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        panels.collapseRightPanel();
        fixture.detectChanges();
        expect(panels.isRightPanelCollapsed()).toBe(true);
        expect(localStorage.getItem('course-side-panel-collapsed-1')).toBe(String(isCollapsed));

        panels.expandRightPanel();
        fixture.detectChanges();
        expect(panels.isRightPanelCollapsed()).toBe(false);
        expect(localStorage.getItem('course-side-panel-collapsed-1')).toBe(String(isCollapsed));
    });

    it('restores the course preference after switching into and out of an editor in the same instance', () => {
        localStorage.setItem('course-side-panel-collapsed-1', 'true');
        fixture.componentRef.setInput('irisEnabled', true);
        render({ type: ExerciseType.TEXT }, 'graded');
        const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        expect(panels.isRightPanelCollapsed()).toBe(true);

        fixture.componentRef.setInput('studentParticipation', gradedParticipation);
        fixture.detectChanges();
        expect(panels.isRightPanelCollapsed()).toBe(false);

        panels.expandRightPanel();
        fixture.componentRef.setInput('studentParticipation', undefined);
        fixture.detectChanges();
        expect(panels.isRightPanelCollapsed()).toBe(true);
        expect(localStorage.getItem('course-side-panel-collapsed-1')).toBe('true');
    });

    it('keeps the panel choice across exercises and restores the default for a different course', () => {
        fixture.componentRef.setInput('irisEnabled', true);
        render({ type: ExerciseType.PROGRAMMING }, 'graded');
        const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        panels.collapseRightPanel();
        fixture.detectChanges();

        render({ id: 2, type: ExerciseType.PROGRAMMING }, 'graded');
        expect(panels.isRightPanelCollapsed()).toBe(true);
        expect(localStorage.getItem('course-side-panel-collapsed-1')).toBe('true');

        fixture.componentRef.setInput('courseId', 2);
        render({ id: 3, type: ExerciseType.PROGRAMMING }, 'graded');
        expect(panels.collapsedStateStorageKey()).toBe('course-side-panel-collapsed-2');
        expect(panels.isRightPanelCollapsed()).toBe(false);
        expect(localStorage.getItem('course-side-panel-collapsed-2')).toBeNull();
    });

    it.each([false, true])('passes the known course staff purpose %s to both snapshot downloads', (isAtLeastTutor) => {
        fixture.componentRef.setInput('exampleSolutionInfo', {
            exampleSolutionPublished: true,
            programmingExercise: { releaseTestsWithExampleSolution: true },
        });
        render({ type: ExerciseType.PROGRAMMING, isAtLeastTutor }, 'graded');
        const downloads = fixture.debugElement.queryAll(By.directive(ProgrammingExerciseExampleSolutionRepoDownloadComponent));
        expect(downloads).toHaveLength(2);
        for (const download of downloads) {
            expect(download.componentInstance.forStaff()).toBe(isAtLeastTutor);
        }
        expect(downloads[1].componentInstance.includeTests()).toBe(true);
    });

    it('should explain at the top of the details of a team exercise that practice is individual', () => {
        render({ type: ExerciseType.TEXT, teamMode: true }, 'graded');

        expect(hint()).not.toBeNull();
        expect(hint()!.textContent?.trim()).toBe(TEAM_HINT);
        // the hint leads the panel, so it comes before the information about the exercise
        const information = fixture.nativeElement.querySelector('jhi-exercise-headers-information');
        expect(information).not.toBeNull();
        expect(hint()!.compareDocumentPosition(information) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('should share the result selected in the information boxes with the title bar and pass it back to them', () => {
        render({ type: ExerciseType.TEXT }, 'graded');
        const informationElement = fixture.debugElement.query(By.directive(ExerciseHeadersInformationComponent));
        const information = informationElement.componentInstance as ExerciseHeadersInformationComponent;
        const selected = { id: 3 } as Result;

        informationElement.triggerEventHandler('displayedResultChange', selected);
        expect(fixture.componentInstance.displayedResult()).toBe(selected);

        const other = { id: 4 } as Result;
        fixture.componentRef.setInput('displayedResult', other);
        fixture.detectChanges();
        expect(information.displayedResult()).toBe(other);
    });

    it('should save the first rating and its update for the assessment opened from the history, and leave the latest one alone', async () => {
        vi.spyOn(TestBed.inject(AccountService), 'isOwnerOfParticipation').mockReturnValue(true);
        const http = TestBed.inject(HttpTestingController);
        const ratingUrl = (resultId: number) => `/api/assessment/results/${resultId}/rating`;
        const latest = { id: 560, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result;
        const earlier = { id: 559, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result;
        const displayedResult = signal<Result | undefined>(latest);
        const show = (result: Result) => {
            displayedResult.set(result);
            fixture.detectChanges();
        };
        const rate = (newValue: number) => fixture.debugElement.query(By.css('star-rating')).triggerEventHandler('rate', { oldValue: 0, newValue });

        fixture.componentRef.setInput('latestTutorAssessment', latest);
        fixture.componentInstance.onOutletActivate({ submitExercise: () => {}, displayedResult });
        render({ type: ExerciseType.TEXT }, 'graded');
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.debugElement.query(By.directive(RatingComponent))).not.toBeNull();
        });
        http.expectOne({ method: 'GET', url: ratingUrl(560) }).flush(4);

        show(earlier);
        http.expectOne({ method: 'GET', url: ratingUrl(559) }).flush(null);
        rate(1);
        http.expectOne({ method: 'POST', url: `${ratingUrl(559)}/1` }).flush(1);

        show(latest);
        http.expectOne({ method: 'GET', url: ratingUrl(560) }).flush(4);
        show(earlier);
        http.expectOne({ method: 'GET', url: ratingUrl(559) }).flush(1);
        rate(2);
        http.expectOne({ method: 'PUT', url: `${ratingUrl(559)}/2` }).flush(2);
        http.verify();
    });

    it('should remind the student in the practice view of a team exercise that the work is their own', () => {
        render({ type: ExerciseType.TEXT, teamMode: true }, 'practice', practiceParticipation);

        expect(hint()!.textContent?.trim()).toBe(TEAM_NOTE);
    });

    it('should stop offering the hint when the practice participation of the student exists', () => {
        render({ type: ExerciseType.TEXT, teamMode: true }, 'graded', practiceParticipation);

        expect(hint()).toBeNull();
    });

    it.each([ExerciseType.TEXT, ExerciseType.PROGRAMMING, ExerciseType.MODELING])('should not mention team practice for an individual %s exercise', (type) => {
        render({ type, teamMode: false }, 'graded');
        expect(hint()).toBeNull();

        fixture.componentRef.setInput('participationMode', 'practice');
        fixture.componentRef.setInput('practiceParticipation', practiceParticipation);
        fixture.detectChanges();
        expect(hint()).toBeNull();
        expect(fixture.nativeElement.textContent).not.toContain('practiceMode.team');
    });
});
