import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DebugElement } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router } from '@angular/router';
import { User } from 'app/account/user/user.model';
import { Exercise, ExerciseMode, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { InitializationState } from 'app/exercise/shared/entities/participation/participation.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { QuizBatch, QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { ExerciseDetailsStudentActionsComponent } from 'app/course/overview/exercise-details/student-actions/exercise-details-student-actions.component';
import { CodeButtonComponent } from 'app/shared-ui/components/buttons/code-button/code-button.component';
import { ExerciseActionButtonComponent } from 'app/shared-ui/components/buttons/exercise-action-button/exercise-action-button.component';
import { ExtensionPointDirective } from 'app/foundation/extension-point/extension-point.directive';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { Subject, of } from 'rxjs';
import { MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockCourseExerciseService } from 'test/helpers/mocks/service/mock-course-exercise.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { StartPracticeModeButtonComponent } from 'app/course/overview/exercise-details/start-practice-mode-button/start-practice-mode-button.component';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { MODULE_FEATURE_ATHENA, MODULE_FEATURE_TEXT } from 'app/app.constants';
import { RequestFeedbackButtonComponent } from 'app/course/overview/exercise-details/request-feedback-button/request-feedback-button.component';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';

describe('ExerciseDetailsStudentActionsComponent', () => {
    let comp: ExerciseDetailsStudentActionsComponent;
    let fixture: ComponentFixture<ExerciseDetailsStudentActionsComponent>;
    let debugElement: DebugElement;
    let courseExerciseService: CourseExerciseService;
    let profileService: ProfileService;
    let startExerciseStub: ReturnType<typeof vi.spyOn>;
    let resumeStub: ReturnType<typeof vi.spyOn>;
    let getProfileInfoSub: ReturnType<typeof vi.spyOn>;
    let router: MockRouter;

    const team = { id: 1, students: [{ id: 99 } as User] } as Team;
    const exercise: Exercise = {
        id: 42,
        type: ExerciseType.PROGRAMMING,
        studentParticipations: [],
        numberOfAssessmentsOfCorrectionRounds: [],
        secondCorrectionEnabled: false,
        studentAssignedTeamIdComputed: false,
    };

    const teamExerciseWithoutTeamAssigned: Exercise = {
        ...exercise,
        mode: ExerciseMode.TEAM,
        teamMode: true,
        studentAssignedTeamIdComputed: true,
    };
    const teamExerciseWithTeamAssigned = { ...teamExerciseWithoutTeamAssigned, studentAssignedTeamId: team.id, allowOfflineIde: true } as ProgrammingExercise;

    const testRunParticipation = { id: 2, initializationState: InitializationState.INITIALIZED, testRun: true } as ProgrammingExerciseStudentParticipation;

    const testRunExercise = {
        id: 45,
        type: ExerciseType.PROGRAMMING,
        allowOfflineIde: true,
        studentParticipations: [testRunParticipation],
        exerciseGroup: {},
    } as ProgrammingExercise;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                ExerciseDetailsStudentActionsComponent,
                MockComponent(ExerciseActionButtonComponent),
                MockComponent(CodeButtonComponent),
                MockComponent(StartPracticeModeButtonComponent),
                MockPipe(ArtemisTranslatePipe, (query: any, args?: any) => query + (args ? args : '')),
                MockDirective(FeatureToggleDirective),
                ExtensionPointDirective,
                MockRouterLinkDirective,
            ],
            providers: [
                MockProvider(FeatureToggleService, { getFeatureTogglesActive: () => of(true) }),
                { provide: CourseExerciseService, useClass: MockCourseExerciseService },
                { provide: Router, useClass: MockRouter },
                MockProvider(HttpClient),
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                { provide: ProfileService, useClass: MockProfileService },
            ],
        })
            .overrideComponent(ExerciseDetailsStudentActionsComponent, {
                remove: { imports: [CodeButtonComponent, RequestFeedbackButtonComponent] },
                add: { imports: [MockComponent(CodeButtonComponent), MockComponent(RequestFeedbackButtonComponent)] },
            })
            .compileComponents();
        courseExerciseService = TestBed.inject(CourseExerciseService);
        profileService = TestBed.inject(ProfileService);
        getProfileInfoSub = vi.spyOn(profileService, 'getProfileInfo');
        // Set up before createComponent: ExerciseDetailsStudentActionsComponent.athenaEnabled reads this at construction time, not reactively.
        getProfileInfoSub.mockReturnValue({
            sshCloneURLTemplate: 'ssh://git@testserver.com:1234/',
            activeModuleFeatures: [MODULE_FEATURE_TEXT, MODULE_FEATURE_ATHENA],
        } as unknown as ProfileInfo);
        fixture = TestBed.createComponent(ExerciseDetailsStudentActionsComponent);
        comp = fixture.componentInstance;
        debugElement = fixture.debugElement;
        router = TestBed.inject(Router) as unknown as MockRouter;
        startExerciseStub = vi.spyOn(courseExerciseService, 'startExercise');
        resumeStub = vi.spyOn(courseExerciseService, 'resumeProgrammingExercise');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it.each([ExerciseType.MODELING, ExerciseType.FILE_UPLOAD, ExerciseType.PROGRAMMING, ExerciseType.TEXT])(
        'should not show the buttons "Team" and "Start exercise" for a team exercise when not assigned to a team yet',
        async (exerciseType: ExerciseType) => {
            fixture.componentRef.setInput('courseId', 1);
            fixture.componentRef.setInput('exercise', { ...teamExerciseWithoutTeamAssigned, type: exerciseType });
            TestBed.tick();
            fixture.detectChanges();
            await fixture.whenStable();

            const viewTeamButton = fixture.debugElement.query(By.css('.view-team'));
            expect(viewTeamButton).toBeNull();

            const startExerciseButton = fixture.debugElement.query(By.css('.start-exercise'));
            expect(startExerciseButton).toBeNull();
        },
    );

    it.each([ExerciseType.TEXT, ExerciseType.MODELING, ExerciseType.FILE_UPLOAD, ExerciseType.PROGRAMMING])(
        'should show the buttons "Team" and "Start exercise" for a team exercise for a student to view their team when assigned to a team',
        async (exerciseType: ExerciseType) => {
            fixture.componentRef.setInput('courseId', 1);
            fixture.componentRef.setInput('exercise', { ...teamExerciseWithTeamAssigned, type: exerciseType });
            TestBed.tick();
            fixture.detectChanges();
            await fixture.whenStable();

            const viewTeamButton = fixture.debugElement.query(By.css('.view-team'));
            expect(viewTeamButton).not.toBeNull();
            const startExerciseButton = fixture.debugElement.query(By.css('.start-exercise'));
            expect(startExerciseButton).not.toBeNull();
        },
    );

    it('should create the correct repository URL for missing exerciseID in URL', () => {
        // Set up necessary data for the test
        const courseId = 123; // Example course ID
        const exerciseId = 456; // Example exercise ID
        const repositoryUrl = `/courses/${courseId}/exercises`;
        router.setUrl(repositoryUrl);

        // Assign the courseId and exerciseId to the component's input properties
        fixture.componentRef.setInput('courseId', courseId);
        fixture.componentRef.setInput('exercise', { id: exerciseId } as Exercise);
        TestBed.tick();
    });

    it('should create the correct repository URL for exam exercises', () => {
        // Set up necessary data for the test
        const courseId = 123; // Example course ID
        const exerciseId = 456; // Example exercise ID
        const examId = 789; // Example exam ID
        const repositoryUrl = `/courses/${courseId}/exams/${examId}`;
        router.setUrl(repositoryUrl);

        // Assign the courseId and exerciseId to the component's input properties
        fixture.componentRef.setInput('courseId', courseId);
        fixture.componentRef.setInput('exercise', { id: exerciseId } as Exercise);
        TestBed.tick();

        // Assert that the repositoryLink property is set correctly
    });

    it('should reflect the correct participation state when team exercise was started', async () => {
        const inactivePart = { id: 2, initializationState: InitializationState.UNINITIALIZED } as StudentParticipation;
        const initPart = { id: 2, initializationState: InitializationState.INITIALIZED } as StudentParticipation;
        const participationSubject = new Subject<StudentParticipation>();

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', teamExerciseWithTeamAssigned);
        TestBed.tick();
        startExerciseStub.mockReturnValue(participationSubject);
        comp.startExercise();
        participationSubject.next(inactivePart);

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.gradedParticipation()?.initializationState).toEqual(InitializationState.UNINITIALIZED);

        expect(startExerciseStub).toHaveBeenCalledOnce();
        participationSubject.next(initPart);

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.gradedParticipation()?.initializationState).toEqual(InitializationState.INITIALIZED);

        // Check that button "Start exercise" is no longer shown
        const startExerciseButton = fixture.debugElement.query(By.css('.start-exercise'));
        expect(startExerciseButton).toBeNull();

        // Check that button "Code" is not shown (repo_url is null)
        const codeButton = fixture.debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).toBeNull();

        fixture.destroy();
    });

    it.each([
        {
            outcome: 'success',
            finish: (subject: Subject<StudentParticipation>) => {
                subject.next({ id: 3, initializationState: InitializationState.UNINITIALIZED });
                subject.complete();
            },
        },
        { outcome: 'error', finish: (subject: Subject<StudentParticipation>) => subject.error(new HttpErrorResponse({ status: 500 })) },
    ])('should keep the start exercise button disabled while the request is pending and enable it again after $outcome', async ({ finish }) => {
        const participationSubject = new Subject<StudentParticipation>();
        startExerciseStub.mockReturnValue(participationSubject);

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', { ...exercise, studentParticipations: [] });
        TestBed.tick();
        fixture.detectChanges();
        await fixture.whenStable();

        const startExerciseButton = () => debugElement.query(By.css('button.start-exercise'));
        expect(startExerciseButton().componentInstance.buttonLoading()).toBe(false);

        startExerciseButton().nativeElement.click();
        fixture.detectChanges();

        expect(comp.isLoading()).toBe(true);
        expect(startExerciseButton().componentInstance.buttonLoading()).toBe(true);

        // A second click before the button is rendered as disabled must not send a second request
        comp.startExercise();
        expect(startExerciseStub).toHaveBeenCalledOnce();

        finish(participationSubject);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(comp.isLoading()).toBe(false);
        expect(startExerciseButton().componentInstance.buttonLoading()).toBe(false);
    });

    it('hides practice even after the due date while a solution study is active', async () => {
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', {
            id: 43,
            type: ExerciseType.PROGRAMMING,
            solutionStudyStatus: 'ACTIVE',
            dueDate: dayjs().subtract(5, 'minutes'),
            allowOfflineIde: true,
            studentParticipations: [],
        } satisfies Partial<ProgrammingExercise>);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(comp.isStartPracticeAvailable()).toBe(false);
        expect(fixture.debugElement.query(By.css('jhi-start-practice-mode-button'))).toBeNull();
    });

    it('should reflect the correct participation state for practice mode', async () => {
        const exerciseData = {
            id: 43,
            type: ExerciseType.PROGRAMMING,
            dueDate: dayjs().subtract(5, 'minutes'),
            allowOfflineIde: true,
            studentParticipations: [] as StudentParticipation[],
        } as ProgrammingExercise;
        const initPart = { id: 2, initializationState: InitializationState.INITIALIZED, testRun: true } as StudentParticipation;

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', exerciseData);
        TestBed.tick();

        fixture.detectChanges();
        await fixture.whenStable();

        let startPracticeButton = fixture.debugElement.query(By.css('jhi-start-practice-mode-button'));
        expect(startPracticeButton).not.toBeNull();

        let codeButton = fixture.debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).toBeNull();

        // Update participations via the component's public method
        comp.receiveNewParticipation(initPart);

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        startPracticeButton = fixture.debugElement.query(By.css('jhi-start-practice-mode-button'));
        expect(startPracticeButton).toBeNull();

        codeButton = fixture.debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).toBeNull();

        fixture.destroy();
    });

    it.each([ExerciseType.PROGRAMMING, ExerciseType.TEXT, ExerciseType.MODELING])('should offer practice mode for a team %s exercise after the due date', async (type) => {
        const teamParticipation = { id: 1, initializationState: InitializationState.FINISHED, testRun: false } as StudentParticipation;
        const teamExerciseAfterDueDate = {
            ...teamExerciseWithTeamAssigned,
            id: 46,
            type,
            dueDate: dayjs().subtract(5, 'minutes'),
            studentParticipations: [teamParticipation],
        } as Exercise;

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', teamExerciseAfterDueDate);
        TestBed.tick();
        fixture.detectChanges();
        await fixture.whenStable();

        // the graded participation belongs to the team, practice is the student's own participation
        expect(comp.practiceParticipation()).toBeUndefined();
        expect(comp.isStartPracticeAvailable()).toBe(true);
        // only the programming exercise offers the button here, the text and modeling exercises start practice from the header
        expect(fixture.debugElement.query(By.css('jhi-start-practice-mode-button')) !== null).toBe(type === ExerciseType.PROGRAMMING);

        comp.receiveNewParticipation({ id: 2, initializationState: InitializationState.INITIALIZED, testRun: true } as StudentParticipation);
        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.practiceParticipation()?.id).toBe(2);
        expect(comp.gradedParticipation()?.id).toBe(1);
        expect(comp.isStartPracticeAvailable()).toBe(false);

        fixture.destroy();
    });

    it.each([ExerciseType.PROGRAMMING, ExerciseType.TEXT, ExerciseType.MODELING])(
        'should not offer practice mode for a team %s exercise while an extension of the team is running',
        async (type) => {
            const teamParticipation = {
                id: 1,
                initializationState: InitializationState.FINISHED,
                testRun: false,
                individualDueDate: dayjs().add(1, 'hour'),
            } as StudentParticipation;
            const teamExercise = {
                ...teamExerciseWithTeamAssigned,
                id: 47,
                type,
                dueDate: dayjs().subtract(1, 'day'),
                studentParticipations: [teamParticipation],
            } as Exercise;

            fixture.componentRef.setInput('courseId', 1);
            fixture.componentRef.setInput('exercise', teamExercise);
            TestBed.tick();
            fixture.detectChanges();
            await fixture.whenStable();

            expect(comp.gradedParticipation()?.id).toBe(1);
            expect(comp.isStartPracticeAvailable()).toBe(false);
            expect(fixture.debugElement.query(By.css('jhi-start-practice-mode-button'))).toBeNull();

            // once the extension has passed, the practice mode is offered
            const finishedExtension = { ...teamExercise, studentParticipations: [{ ...teamParticipation, individualDueDate: dayjs().subtract(1, 'minute') }] } as Exercise;
            fixture.componentRef.setInput('exercise', finishedExtension);
            TestBed.tick();
            fixture.detectChanges();
            await fixture.whenStable();

            expect(comp.isStartPracticeAvailable()).toBe(true);

            fixture.destroy();
        },
    );

    it('should not offer practice mode for a student exercise while an extension is running', async () => {
        const graded = { id: 5, initializationState: InitializationState.FINISHED, testRun: false, individualDueDate: dayjs().add(1, 'hour') } as StudentParticipation;
        const exerciseWithExtension = {
            ...teamExerciseWithTeamAssigned,
            id: 48,
            teamMode: false,
            type: ExerciseType.TEXT,
            dueDate: dayjs().subtract(1, 'day'),
            studentParticipations: [graded],
        } as Exercise;

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', exerciseWithExtension);
        TestBed.tick();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(comp.isStartPracticeAvailable()).toBe(false);

        fixture.destroy();
    });

    it('should correctly not show the Code button for exam test runs', async () => {
        testRunParticipation.repositoryUri = undefined;
        testRunExercise.studentParticipations = [testRunParticipation];

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('examMode', true);
        fixture.componentRef.setInput('exercise', testRunExercise);
        TestBed.tick();

        fixture.detectChanges();
        await fixture.whenStable();

        const startPracticeButton = fixture.debugElement.query(By.css('jhi-start-practice-mode-button'));
        expect(startPracticeButton).toBeNull();

        const codeButton = fixture.debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).toBeNull();

        fixture.destroy();
    });

    it('should correctly show the Code button for exam test runs', async () => {
        testRunParticipation.repositoryUri = 'https://clone-me.git';
        testRunExercise.studentParticipations = [testRunParticipation];

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('examMode', true);
        fixture.componentRef.setInput('exercise', testRunExercise);
        TestBed.tick();

        fixture.detectChanges();
        await fixture.whenStable();

        const startPracticeButton = fixture.debugElement.query(By.css('jhi-start-practice-mode-button'));
        expect(startPracticeButton).toBeNull();

        const codeButton = fixture.debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).not.toBeNull();

        fixture.destroy();
    });

    it('should correctly resume programming participation', () => {
        const inactiveParticipation: ProgrammingExerciseStudentParticipation = { id: 1, initializationState: InitializationState.INACTIVE };
        const activeParticipation: ProgrammingExerciseStudentParticipation = { id: 1, initializationState: InitializationState.INITIALIZED };
        const practiceParticipation: ProgrammingExerciseStudentParticipation = { id: 2, testRun: true, initializationState: InitializationState.INACTIVE };
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', { id: 3, studentParticipations: [inactiveParticipation, practiceParticipation] } as ProgrammingExercise);
        TestBed.tick();
        comp.updateParticipations();

        resumeStub.mockReturnValue(of(activeParticipation));

        comp.resumeProgrammingExercise(false);

        expect(comp.studentParticipations()).toEqual([activeParticipation, practiceParticipation]);
    });

    it('should pass the graded participation and any submitted submission to the programming feedback button', async () => {
        const gradedParticipation = {
            id: 7,
            testRun: false,
            initializationState: InitializationState.INITIALIZED,
            repositoryUri: 'https://clone-me.git',
            submissions: [{ submitted: true }, { submitted: false }],
        } as ProgrammingExerciseStudentParticipation;
        const exerciseData = {
            id: 3,
            type: ExerciseType.PROGRAMMING,
            course: { athenaFormativeFeedbackEnabled: true },
            assessmentType: AssessmentType.SEMI_AUTOMATIC,
            allowOfflineIde: true,
            studentParticipations: [gradedParticipation],
        } as ProgrammingExercise;
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', exerciseData);
        TestBed.tick();
        fixture.detectChanges();
        await fixture.whenStable();

        const feedbackButton = debugElement.query(By.css('jhi-request-feedback-button'));
        expect(feedbackButton).not.toBeNull();
        expect(feedbackButton.componentInstance.isSubmitted()).toBe(true);
        expect(feedbackButton.componentInstance.participationId()).toBe(gradedParticipation.id);
    });

    it('should show correct buttons in exam mode', async () => {
        const exerciseData = { type: ExerciseType.PROGRAMMING, allowOfflineIde: false, allowOnlineEditor: true } as ProgrammingExercise;
        exerciseData.studentParticipations = [{ initializationState: InitializationState.INITIALIZED } as StudentParticipation];
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', exerciseData);
        fixture.componentRef.setInput('examMode', true);
        TestBed.tick();
        comp.updateParticipations();

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        let startExerciseButton = debugElement.query(By.css('button.start-exercise'));
        expect(startExerciseButton).toBeNull();
        let codeEditorButton = debugElement.query(By.css('jhi-open-code-editor-button'));
        expect(codeEditorButton).toBeNull();
        let codeButton = debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).toBeNull();

        exerciseData.allowOfflineIde = true;

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        startExerciseButton = debugElement.query(By.css('button.start-exercise'));
        expect(startExerciseButton).toBeNull();
        codeEditorButton = debugElement.query(By.css('jhi-open-code-editor-button'));
        expect(codeEditorButton).toBeNull();
        codeButton = debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).toBeNull();
    });

    it('should show correct buttons in exam mode, including code button', async () => {
        const exerciseData = { type: ExerciseType.PROGRAMMING, allowOfflineIde: false, allowOnlineEditor: true } as ProgrammingExercise;
        exerciseData.studentParticipations = [
            { initializationState: InitializationState.INITIALIZED, repositoryUri: 'https://clone-me.git' } as ProgrammingExerciseStudentParticipation,
        ];
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', exerciseData);
        fixture.componentRef.setInput('examMode', true);
        TestBed.tick();
        comp.updateParticipations();

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        let startExerciseButton = debugElement.query(By.css('button.start-exercise'));
        expect(startExerciseButton).toBeNull();
        let codeEditorButton = debugElement.query(By.css('jhi-open-code-editor-button'));
        expect(codeEditorButton).toBeNull();
        let codeButton = debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).toBeNull();

        exerciseData.allowOfflineIde = true;

        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        startExerciseButton = debugElement.query(By.css('button.start-exercise'));
        expect(startExerciseButton).toBeNull();
        codeEditorButton = debugElement.query(By.css('jhi-open-code-editor-button'));
        expect(codeEditorButton).toBeNull();
        codeButton = debugElement.query(By.css('jhi-code-button'));
        expect(codeButton).not.toBeNull();
    });

    // Quiz not supported yet
    it.each([ExerciseType.PROGRAMMING, ExerciseType.MODELING, ExerciseType.TEXT, ExerciseType.FILE_UPLOAD])(
        'should disable start exercise button before start date %s',
        async (type: ExerciseType) => {
            fixture.componentRef.setInput('courseId', 1);
            fixture.componentRef.setInput('exercise', { type, releaseDate: dayjs().subtract(1, 'hour'), startDate: dayjs().add(1, 'hour') } as ProgrammingExercise);
            TestBed.tick();

            fixture.changeDetectorRef.detectChanges();
            await fixture.whenStable();

            const startExerciseButton = debugElement.query(By.css('button.start-exercise'));
            expect(startExerciseButton).not.toBeNull();
            expect(startExerciseButton.componentInstance.forceDisabled()).toBe(true);
        },
    );

    it.each([
        { status: 'ACTIVE', isAtLeastTutor: false, disabled: true },
        { status: undefined, isAtLeastTutor: false, disabled: false },
        { status: 'ENDED', isAtLeastTutor: false, disabled: false },
        { status: 'ACTIVE', isAtLeastTutor: true, disabled: false },
    ] as const)('disables the start of a running Iris solution study exercise for a student only: %o', async ({ status, isAtLeastTutor, disabled }) => {
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', {
            id: 7,
            type: ExerciseType.PROGRAMMING,
            course: { id: 1 },
            isAtLeastTutor,
            solutionStudyStatus: status,
            allowOnlineEditor: true,
        } as ProgrammingExercise);
        TestBed.tick();
        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();

        expect(comp.startedByTutor()).toBe(disabled);
        expect(debugElement.query(By.css('button.start-exercise')).componentInstance.forceDisabled()).toBe(disabled);
    });

    describe('assignedTeamId', () => {
        it('should fall back to the exercise when the participation carries no team', () => {
            // The course overview projects participations without their team, so branching on the participation
            // produced undefined and the view-team link became /teams/undefined
            fixture.componentRef.setInput('courseId', 1);
            const exercise = { ...teamExerciseWithTeamAssigned, studentParticipations: [{ id: 7 } as StudentParticipation] };
            fixture.componentRef.setInput('exercise', exercise);
            fixture.detectChanges();

            expect(comp.assignedTeamId).toBe(team.id);
        });

        it('should prefer the team on the participation when it has one', () => {
            fixture.componentRef.setInput('courseId', 1);
            const exercise = { ...teamExerciseWithTeamAssigned, studentParticipations: [{ id: 7, team: { id: 99 } } as StudentParticipation] };
            fixture.componentRef.setInput('exercise', exercise);
            fixture.detectChanges();

            expect(comp.assignedTeamId).toBe(99);
        });
    });

    describe('effect on input changes', () => {
        it.each([
            [{ type: ExerciseType.QUIZ, quizBatches: [{ started: false }, { started: true }] } as QuizExercise, true],
            [{ type: ExerciseType.QUIZ, quizBatches: [] as QuizBatch[] } as QuizExercise, false],
            [{ type: ExerciseType.TEXT } as TextExercise, false],
        ])('should determine if it is an uninitialized quiz', (exerciseData: Exercise, expected: boolean) => {
            fixture.componentRef.setInput('courseId', 1);
            fixture.componentRef.setInput('exercise', exerciseData);
            TestBed.tick();
            expect(comp.uninitializedQuiz()).toBe(expected);
        });

        it.each([
            [{ type: ExerciseType.QUIZ, quizBatches: [] as QuizBatch[] } as QuizExercise, true],
            [{ type: ExerciseType.QUIZ, quizBatches: [{ started: true }], studentParticipations: [] as StudentParticipation[] } as QuizExercise, false],
            [
                { type: ExerciseType.QUIZ, quizBatches: [{ started: true }], studentParticipations: [{ initializationState: InitializationState.UNINITIALIZED }] } as QuizExercise,
                false,
            ],
            [{ type: ExerciseType.QUIZ, quizBatches: [{ started: true }], studentParticipations: [{ initializationState: InitializationState.FINISHED }] } as QuizExercise, false],
        ])('should determine if quiz is not started', (exerciseData: Exercise, expected: boolean) => {
            fixture.componentRef.setInput('courseId', 1);
            fixture.componentRef.setInput('exercise', exerciseData);
            TestBed.tick();
            expect(comp.quizNotStarted()).toBe(expected);
        });
    });

    it('effect on input changes should determine participations', () => {
        const gradedParticipation = { id: 42 };
        const practiceParticipation = { id: 43, testRun: true };

        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('exercise', { studentParticipations: [gradedParticipation, practiceParticipation] } as Exercise);
        TestBed.tick();
        expect(comp.gradedParticipation()).toEqual(gradedParticipation);
        expect(comp.practiceParticipation()).toEqual(practiceParticipation);
    });

    it.each([
        [
            { studentParticipations: [{ initializationState: InitializationState.INITIALIZED }], type: ExerciseType.TEXT, dueDate: dayjs().add(1, 'day') } as Exercise,
            true,
            'openTextEditor',
            false,
        ],
        [
            { studentParticipations: [{ initializationState: InitializationState.INITIALIZED }], type: ExerciseType.TEXT, dueDate: dayjs().subtract(1, 'day') } as Exercise,
            false,
            undefined,
            undefined,
        ],
        [
            { studentParticipations: [{ initializationState: InitializationState.INITIALIZED }], type: ExerciseType.TEXT, dueDate: undefined } as Exercise,
            true,
            'openTextEditor',
            false,
        ],
        [
            { studentParticipations: [{ initializationState: InitializationState.FINISHED }], type: ExerciseType.TEXT, dueDate: dayjs().add(1, 'day') } as Exercise,
            true,
            'openTextEditor',
            false,
        ],
        [
            { studentParticipations: [{ initializationState: InitializationState.FINISHED }], type: ExerciseType.TEXT, dueDate: dayjs().subtract(1, 'day') } as Exercise,
            true,
            'viewSubmissions',
            true,
        ],
        [
            { studentParticipations: [{ initializationState: InitializationState.FINISHED }], type: ExerciseType.TEXT, dueDate: undefined } as Exercise,
            true,
            'openTextEditor',
            false,
        ],
        [
            {
                studentParticipations: [
                    {
                        initializationState: InitializationState.FINISHED,
                        submissions: [
                            {
                                results: [{ rated: true }],
                            },
                        ],
                    },
                ],
                type: ExerciseType.TEXT,
                dueDate: dayjs().subtract(1, 'day'),
            } as Exercise,
            true,
            'viewResults',
            true,
        ],
        [
            {
                studentParticipations: [{ initializationState: InitializationState.FINISHED, submissions: [{ results: [{ rated: true }] }] }],
                type: ExerciseType.TEXT,
                dueDate: undefined,
            } as Exercise,
            true,
            'viewResults',
            true,
        ],
    ])(
        'should show correct open exercise button for text exercises',
        async (exerciseData: Exercise, shouldShowButton: boolean, expectedLabel: string | undefined, shouldBeOutlined: boolean | undefined) => {
            fixture.componentRef.setInput('courseId', 1);
            fixture.componentRef.setInput('exercise', exerciseData);
            TestBed.tick();

            fixture.changeDetectorRef.detectChanges();
            await fixture.whenStable();

            const button = debugElement.query(By.css('button.open-exercise'));

            if (shouldShowButton) {
                expect(button).not.toBeNull();
                expect(button.componentInstance.buttonLabel()).toBe('artemisApp.exerciseActions.' + expectedLabel);
                expect(button.componentInstance.outlined()).toBe(shouldBeOutlined);
            } else {
                expect(button).toBeNull();
            }
        },
    );
});
