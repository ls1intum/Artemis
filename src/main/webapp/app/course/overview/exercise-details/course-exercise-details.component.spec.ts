import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { PanelDirective, ResizablePanelsComponent } from 'app/shared-ui/components/resizable-panels/resizable-panels.component';
import { ActivatedRoute, Navigation, ParamMap, Router, UrlTree, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { InitializationState, Participation, ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Course } from 'app/course/shared/entities/course.model';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { TeamAssignmentPayload } from 'app/exercise/shared/entities/team/team.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { ProgrammingSubmissionService } from 'app/programming/shared/services/programming-submission.service';
import { ProgrammingExerciseInstructionComponent } from 'app/programming/shared/instructions-render/programming-exercise-instruction.component';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { LiveQuizParticipationStatus, QuizStatus } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { Complaint } from 'app/assessment/shared/entities/complaint.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { HeaderExercisePageWithDetailsComponent } from 'app/exercise/exercise-headers/with-details/header-exercise-page-with-details.component';
import { ExampleSolutionInfo, ExerciseDetailsType, ExerciseService } from 'app/exercise/services/exercise.service';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { RatingComponent } from 'app/exercise/rating/rating.component';
import { ResultComponent } from 'app/exercise/result/result.component';
import { TeamService } from 'app/exercise/team/team.service';
import { CourseExerciseDetailsComponent } from 'app/course/overview/exercise-details/course-exercise-details.component';
import { ExerciseDetailsStudentActionsComponent } from 'app/course/overview/exercise-details/student-actions/exercise-details-student-actions.component';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { SubmissionResultStatusComponent } from 'app/course/overview/submission-result-status/submission-result-status.component';
import { ExerciseActionButtonComponent } from 'app/shared-ui/components/buttons/exercise-action-button/exercise-action-button.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockInstance, MockPipe, MockProvider } from 'ng-mocks';
import { BehaviorSubject, NEVER, Subject, of, throwError } from 'rxjs';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockParticipationWebsocketService } from 'test/helpers/mocks/service/mock-participation-websocket.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ComplaintService, EntityResponseType } from 'app/assessment/shared/services/complaint.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ExtensionPointDirective } from 'app/foundation/extension-point/extension-point.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ComplaintsStudentViewComponent } from 'app/assessment/overview/complaints-for-students/complaints-student-view.component';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { LtiInitializerComponent } from 'app/course/overview/exercise-details/lti-initializer/lti-initializer.component';
import { ModelingEditorComponent } from 'app/modeling/shared/modeling-editor/modeling-editor.component';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { MockCourseManagementService } from 'test/helpers/mocks/service/mock-course-management.service';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { DiscussionSectionComponent } from 'app/communication/shared/discussion-section/discussion-section.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { SubmissionPolicyService } from 'app/programming/manage/services/submission-policy.service';
import { LockRepositoryPolicy } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { AlertService } from 'app/foundation/service/alert.service';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';
import { ProblemStatementComponent } from 'app/course/overview/exercise-details/problem-statement/problem-statement.component';
import { ExerciseInfoComponent } from 'app/exercise/exercise-info/exercise-info.component';
import { ExerciseHeadersInformationComponent } from 'app/exercise/exercise-headers/exercise-headers-information/exercise-headers-information.component';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { MetisService } from 'app/metis/shared/services/metis.service';
import { ScienceService } from 'app/foundation/science/science.service';

import { mockCourseSettings } from 'test/helpers/mocks/iris/mock-settings';
import { MockScienceService } from 'test/helpers/mocks/service/mock-science-service';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { MockCourseConversationsService } from 'test/helpers/mocks/service/mock-course-conversations.service';
import { ScienceEventType } from 'app/foundation/science/science.model';
import { MODULE_FEATURE_IRIS, MODULE_FEATURE_METIS } from 'app/app.constants';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { CourseInformationSharingConfiguration } from 'app/course/shared/entities/course.model';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { ElementRef, signal } from '@angular/core';
import { ResetRepoButtonComponent } from 'app/course/overview/exercise-details/reset-repo-button/reset-repo-button.component';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { deepClone } from 'app/foundation/util/deep-clone.util';

describe('CourseExerciseDetailsComponent', () => {
    let comp: CourseExerciseDetailsComponent;
    let fixture: ComponentFixture<CourseExerciseDetailsComponent>;
    let exerciseService: ExerciseService;
    let teamService: TeamService;
    let participationService: ParticipationService;
    let participationWebsocketService: ParticipationWebsocketService;
    let complaintService: ComplaintService;
    let getExerciseDetailsMock: ReturnType<typeof vi.spyOn>;
    let mergeStudentParticipationMock: ReturnType<typeof vi.spyOn>;
    let subscribeForParticipationChangesMock: ReturnType<typeof vi.spyOn>;
    let participationWebsocketBehaviorSubject: BehaviorSubject<Participation | undefined>;
    let scienceService: ScienceService;
    let logEventStub: ReturnType<typeof vi.spyOn>;

    const exercise = {
        id: 42,
        type: ExerciseType.TEXT,
        studentParticipations: [],
        course: {
            id: 1,
            courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING,
        },
    } as unknown as Exercise;

    const textExercise = {
        id: 24,
        type: ExerciseType.TEXT,
        studentParticipations: [],
        exampleSolution: 'Example<br>Solution',
    } as unknown as TextExercise;

    const plagiarismCaseInfo = { id: 20, verdict: PlagiarismVerdict.WARNING };

    const submissionPolicy = new LockRepositoryPolicy();

    const programmingExercise = {
        id: exercise.id,
        type: ExerciseType.PROGRAMMING,
        studentParticipations: [],
        course: { id: 2 },
        allowComplaintsForAutomaticAssessments: true,
        secondCorrectionEnabled: false,
        studentAssignedTeamIdComputed: true,
        numberOfAssessmentsOfCorrectionRounds: [],
        submissionPolicy: submissionPolicy,
    } as ProgrammingExercise;

    const parentParams = { courseId: 1 };
    const parentRoute = { parent: { params: of(parentParams) } } as any as ActivatedRoute;
    const route = {
        params: of({ exerciseId: exercise.id }),
        parent: parentRoute,
        queryParams: of({ welcome: '' }),
    } as any as ActivatedRoute;

    MockInstance(DiscussionSectionComponent, 'content', signal(new ElementRef(document.createElement('div'))));
    MockInstance(DiscussionSectionComponent, 'messages', signal([new ElementRef(document.createElement('div'))]));
    // @ts-ignore
    MockInstance(DiscussionSectionComponent, 'postCreateEditModal', signal(new ElementRef(document.createElement('div'))));

    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [
                CourseExerciseDetailsComponent,
                MockComponent(DiscussionSectionComponent),
                FaIconComponent,
                MockPipe(ArtemisTranslatePipe),
                MockPipe(ArtemisTimeAgoPipe),
                MockDirective(MarkdownDirective),
                MockComponent(HeaderExercisePageWithDetailsComponent),
                MockComponent(ExerciseDetailsStudentActionsComponent),
                MockComponent(SubmissionResultStatusComponent),
                MockComponent(ExerciseActionButtonComponent),
                MockComponent(ProgrammingExerciseInstructionComponent),
                MockComponent(ResultComponent),
                MockComponent(ComplaintsStudentViewComponent),
                MockComponent(ProgrammingExerciseExampleSolutionRepoDownloadComponent),
                MockComponent(ProblemStatementComponent),
                MockComponent(ResetRepoButtonComponent),
                MockComponent(RatingComponent),
                MockRouterLinkDirective,
                MockDirective(ExtensionPointDirective),
                MockPipe(ArtemisDatePipe),
                MockComponent(LtiInitializerComponent),
                MockComponent(ModelingEditorComponent),
                MockComponent(ExerciseInfoComponent),
                MockComponent(ExerciseHeadersInformationComponent),
            ],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ActivatedRoute, useValue: route },
                { provide: Router, useClass: MockRouter },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                { provide: CourseManagementService, useClass: MockCourseManagementService },
                { provide: ScienceService, useClass: MockScienceService },
                MockProvider(ExerciseService),
                MockProvider(ParticipationService),
                MockProvider(TeamService),
                MockProvider(QuizExerciseService),
                MockProvider(ProgrammingSubmissionService),
                MockProvider(ComplaintService),
                MockProvider(SubmissionPolicyService),
                MockProvider(PlagiarismCasesService),
                MockProvider(AlertService),
                MockProvider(IrisSettingsService),
                { provide: CourseConversationsService, useClass: MockCourseConversationsService },
            ],
        });
        await TestBed.compileComponents();
        fixture = TestBed.createComponent(CourseExerciseDetailsComponent);
        comp = fixture.componentInstance;

        comp.studentParticipations = [];

        // mock exerciseService
        exerciseService = TestBed.inject(ExerciseService);
        getExerciseDetailsMock = vi.spyOn(exerciseService, 'getExerciseDetails');
        getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: exercise } }));

        // mock teamService, needed for team assignment
        teamService = TestBed.inject(TeamService);
        const teamAssignmentPayload = {
            exerciseId: 2,
            teamId: 2,
            studentParticipations: [],
        } as TeamAssignmentPayload;
        vi.spyOn(teamService, 'teamAssignmentUpdates', 'get').mockReturnValue(Promise.resolve(of(teamAssignmentPayload)));

        // mock participationService, needed for team assignment
        participationWebsocketBehaviorSubject = new BehaviorSubject<Participation | undefined>(undefined);
        participationWebsocketService = TestBed.inject(ParticipationWebsocketService);
        subscribeForParticipationChangesMock = vi.spyOn(participationWebsocketService, 'subscribeForParticipationChanges');
        subscribeForParticipationChangesMock.mockReturnValue(participationWebsocketBehaviorSubject);

        complaintService = TestBed.inject(ComplaintService);

        scienceService = TestBed.inject(ScienceService);
        logEventStub = vi.spyOn(scienceService, 'logEvent');

        participationService = TestBed.inject(ParticipationService);
        mergeStudentParticipationMock = vi.spyOn(participationService, 'mergeStudentParticipations');
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('should initialize', async () => {
        vi.useFakeTimers();
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(500);
        expect(comp.exerciseId).toBe(42);
        expect(comp.courseId).toBe(1);
        expect(comp.exercise).toStrictEqual(exercise);
        expect(comp.showMoreResults()).toBe(false);
        comp.ngOnDestroy();
    });

    describe('team assignment updates', () => {
        const oldTeamParticipation = { id: 1, type: ParticipationType.STUDENT, testRun: false, submissions: [] } as unknown as StudentParticipation;
        const practiceParticipation = { id: 2, type: ParticipationType.STUDENT, testRun: true, submissions: [] } as unknown as StudentParticipation;
        const newTeamParticipation = { id: 3, type: ParticipationType.STUDENT, testRun: false, submissions: [] } as unknown as StudentParticipation;

        const subscribeToAssignments = async (teamExercise: Exercise) => {
            const assignments = new Subject<TeamAssignmentPayload>();
            vi.spyOn(teamService, 'teamAssignmentUpdates', 'get').mockReturnValue(Promise.resolve(assignments));
            // the merge is not under test here, so every participation is kept as it is
            mergeStudentParticipationMock.mockImplementation((participations: StudentParticipation[]) => participations);
            comp.exercise = teamExercise;
            await comp.subscribeToTeamAssignmentUpdates();
            return assignments;
        };

        it('should keep the practice participation of the student when the team assignment replaces the team participations', async () => {
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentParticipations: [oldTeamParticipation, practiceParticipation],
            } as Exercise);

            assignments.next({ exerciseId: 42, teamId: 7, studentParticipations: [newTeamParticipation] } as TeamAssignmentPayload);

            expect(comp.exercise?.studentAssignedTeamId).toBe(7);
            // the participations of the team are replaced, the individual practice participation survives
            expect(comp.exercise?.studentParticipations?.map((participation) => participation.id)).toEqual([3, 2]);
            // and both are handed on to the view: one graded and one practice participation
            expect(comp.studentParticipations.map((participation) => participation.id)).toEqual([3, 2]);
            expect(comp.studentParticipations.map((participation) => !!participation.testRun)).toEqual([false, true]);
        });

        it('should not duplicate a practice participation the assignment delivers as well', async () => {
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentParticipations: [oldTeamParticipation, practiceParticipation],
            } as Exercise);

            assignments.next({ exerciseId: 42, teamId: 7, studentParticipations: [newTeamParticipation, practiceParticipation] } as TeamAssignmentPayload);

            expect(comp.exercise?.studentParticipations?.map((participation) => participation.id)).toEqual([3, 2]);
        });

        it('should replace the participations of a student who has not started the practice mode', async () => {
            const assignments = await subscribeToAssignments({ id: 42, type: ExerciseType.TEXT, teamMode: true, studentParticipations: [oldTeamParticipation] } as Exercise);

            assignments.next({ exerciseId: 42, teamId: 7, studentParticipations: [newTeamParticipation] } as TeamAssignmentPayload);

            expect(comp.exercise?.studentParticipations?.map((participation) => participation.id)).toEqual([3]);
        });

        it('should unassign the team and keep the practice participation when the assignment carries no participations', async () => {
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentAssignedTeamId: 7,
                studentParticipations: [oldTeamParticipation, practiceParticipation],
            } as Exercise);

            // The server leaves the empty participation list and the missing team out of the JSON of an unassignment.
            assignments.next({ exerciseId: 42 } as TeamAssignmentPayload);

            expect(comp.exercise?.studentAssignedTeamId).toBeUndefined();
            expect(comp.exercise?.studentParticipations?.map((participation) => participation.id)).toEqual([2]);
        });

        it('should stop showing the participation of the team the student was unassigned from', async () => {
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentAssignedTeamId: 7,
                studentParticipations: [oldTeamParticipation],
            } as Exercise);
            comp.mergeResultsAndSubmissionsForParticipations();
            expect(comp.studentParticipations.map((participation) => participation.id)).toEqual([1]);

            assignments.next({ exerciseId: 42 } as TeamAssignmentPayload);

            // there is no practice participation to show instead, and the merge alone would leave the participation of the old team on the page
            expect(comp.studentParticipations).toEqual([]);
        });

        it('should evict the participations of the team the student left from the cache, but not the practice participation', async () => {
            const removeCachedParticipations = vi.spyOn(participationWebsocketService, 'removeCachedParticipations');
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentAssignedTeamId: 7,
                studentParticipations: [oldTeamParticipation, practiceParticipation],
            } as Exercise);

            assignments.next({ exerciseId: 42 } as TeamAssignmentPayload);

            // a page that opens again seeds itself from the cache, and the server response without participations would not replace what the cache restores
            expect(removeCachedParticipations).toHaveBeenCalledExactlyOnceWith([1]);
        });

        it('should not evict anything when the assignment brings a team without participations', async () => {
            const removeCachedParticipations = vi.spyOn(participationWebsocketService, 'removeCachedParticipations');
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentAssignedTeamId: 7,
                studentParticipations: [oldTeamParticipation],
            } as Exercise);

            assignments.next({ exerciseId: 42, teamId: 8 } as TeamAssignmentPayload);

            expect(removeCachedParticipations).not.toHaveBeenCalled();
        });

        it('should neither replace nor merge the shown participations when the assignment brings a team without participations', async () => {
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentAssignedTeamId: 7,
                studentParticipations: [oldTeamParticipation],
            } as Exercise);
            comp.mergeResultsAndSubmissionsForParticipations();
            // The shown participations are updated by the result handler and can be newer than those of the exercise, so merging them again from the exercise would roll them back.
            const shown = comp.studentParticipations;
            const merge = vi.spyOn(comp, 'mergeResultsAndSubmissionsForParticipations');

            assignments.next({ exerciseId: 42, teamId: 8 } as TeamAssignmentPayload);

            expect(comp.exercise?.studentAssignedTeamId).toBe(8);
            expect(merge).not.toHaveBeenCalled();
            expect(comp.studentParticipations).toBe(shown);
        });

        it('should keep the participations when the assignment brings a team without participations', async () => {
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentAssignedTeamId: 7,
                studentParticipations: [oldTeamParticipation],
            } as Exercise);
            comp.mergeResultsAndSubmissionsForParticipations();

            // the server leaves the empty list of participations of a team that has none out of the JSON, and a message like this can be replayed to a later subscriber
            assignments.next({ exerciseId: 42, teamId: 8 } as TeamAssignmentPayload);

            expect(comp.exercise?.studentAssignedTeamId).toBe(8);
            expect(comp.studentParticipations.map((participation) => participation.id)).toEqual([1]);
        });

        it('should ignore the team assignment of another exercise', async () => {
            const assignments = await subscribeToAssignments({
                id: 42,
                type: ExerciseType.TEXT,
                teamMode: true,
                studentParticipations: [oldTeamParticipation, practiceParticipation],
            } as Exercise);

            assignments.next({ exerciseId: 43, teamId: 7, studentParticipations: [newTeamParticipation] } as TeamAssignmentPayload);

            expect(comp.exercise?.studentAssignedTeamId).toBeUndefined();
            expect(comp.exercise?.studentParticipations?.map((participation) => participation.id)).toEqual([1, 2]);
        });
    });

    it('should have student participations', async () => {
        vi.useFakeTimers();
        const studentParticipation = new StudentParticipation();
        studentParticipation.student = new User(99);
        studentParticipation.testRun = false;
        const result = new Result();
        result.id = 1;
        result.completionDate = dayjs();
        const submission = new TextSubmission();
        submission.results = [result];
        submission.participation = studentParticipation;
        studentParticipation.submissions = [submission];
        studentParticipation.type = ParticipationType.STUDENT;
        studentParticipation.id = 42;

        studentParticipation.exercise = exercise;

        const exerciseDetail = { exercise: { ...exercise, studentParticipations: [studentParticipation] }, plagiarismCaseInfo: plagiarismCaseInfo };
        const exerciseDetailResponse = of({ body: exerciseDetail });

        // return initial participation for websocketService
        vi.spyOn(participationWebsocketService, 'getParticipationsForExercise').mockReturnValue([studentParticipation]);
        vi.spyOn(complaintService, 'findBySubmissionId').mockReturnValue(of({} as EntityResponseType));

        // mock participationService methods
        mergeStudentParticipationMock.mockReturnValue([studentParticipation]);
        const getSpecificMock = vi.spyOn(participationService, 'getSpecificStudentParticipation');
        getSpecificMock.mockImplementation((participations, testRun) => {
            return participations?.find((p) => p.testRun === testRun);
        });

        const changedParticipation = deepClone(studentParticipation);
        const changedResult = { ...result, id: 2 };

        changedParticipation.submissions![0].results = [changedResult];
        subscribeForParticipationChangesMock.mockReturnValue(new BehaviorSubject<Participation | undefined>(changedParticipation));

        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(500);
        await fixture.whenStable();

        // override mock to return exercise with participation
        getExerciseDetailsMock.mockReturnValue(exerciseDetailResponse);
        mergeStudentParticipationMock.mockReturnValue([changedParticipation]);
        comp.loadExercise();
        await vi.advanceTimersByTimeAsync(0);
        await fixture.whenStable();
        fixture.detectChanges();
        expect(comp.courseId).toBe(1);
        expect(comp.studentParticipations?.[0].exercise?.id).toBe(exercise.id);
        expect(comp.exercise!.id).toBe(exercise.id);
        expect(comp.studentParticipations[0].submissions![0].results![0]).toStrictEqual(changedResult);
        expect(comp.plagiarismCaseInfo()).toEqual(plagiarismCaseInfo);
        expect(comp.showMoreResults()).toBe(false);
    });

    it('should not be a quiz exercise', () => {
        comp.exercise = { ...exercise };
        expect(comp.quizExerciseStatus).toBeUndefined();
    });

    it('should configure example solution for exercise', () => {
        const exampleSolutionInfo = {} as ExampleSolutionInfo;
        const exerciseServiceSpy = vi.spyOn(ExerciseService, 'extractExampleSolutionInfo').mockReturnValue(exampleSolutionInfo);

        const artemisMarkdown = TestBed.inject(ArtemisMarkdownService);

        expect(comp.exampleSolutionInfo()).toBeUndefined();
        const newExercise = { ...textExercise };
        comp.showIfExampleSolutionPresent(newExercise);
        expect(comp.exampleSolutionInfo()).toBe(exampleSolutionInfo);
        expect(exerciseServiceSpy).toHaveBeenCalledOnce();
        expect(exerciseServiceSpy).toHaveBeenCalledWith(newExercise, artemisMarkdown);
    });

    it('should sort results by completion date in ascending order', () => {
        const result1 = { completionDate: dayjs().subtract(2, 'days') } as Result;
        const result2 = { completionDate: dayjs().subtract(1, 'day') } as Result;
        const result3 = { completionDate: dayjs() } as Result;

        const results = [result3, result1, result2];
        results.sort((a, b) => comp['resultSortFunction'](a, b));

        expect(results).toEqual([result1, result2, result3]);
    });

    it('should handle results with undefined completion dates', () => {
        const result1 = { completionDate: dayjs().subtract(2, 'days') } as Result;
        const result2 = { completionDate: undefined } as Result;
        const result3 = { completionDate: dayjs() } as Result;

        const results = [result3, result1, result2];
        results.sort((a, b) => comp['resultSortFunction'](a, b));

        expect(results).toEqual([result1, result3, result2]);
    });

    it('should handle empty results array', () => {
        const results: Result[] = [];
        results.sort((a, b) => comp['resultSortFunction'](a, b));

        expect(results).toEqual([]);
    });

    it('should handle results with same completion dates', () => {
        const date = dayjs();
        const result1 = { completionDate: date } as Result;
        const result2 = { completionDate: date } as Result;

        const results = [result2, result1];
        results.sort((a, b) => comp['resultSortFunction'](a, b));

        expect(results).toEqual([result2, result1]);
    });

    describe('live quiz status seeding', () => {
        it.each([
            [{ type: ExerciseType.QUIZ, quizBatches: [{ started: false }] }, LiveQuizParticipationStatus.NOT_STARTED],
            [{ type: ExerciseType.QUIZ, quizBatches: [{ started: true }] }, LiveQuizParticipationStatus.PARTICIPATING],
            [{ type: ExerciseType.QUIZ, quizBatches: [{ started: true }], quizEnded: true }, LiveQuizParticipationStatus.MISSED],
            [{ type: ExerciseType.PROGRAMMING }, undefined],
        ])('should seed the live quiz status from the loaded exercise', (exerciseData, expected) => {
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue(undefined);

            comp.handleNewExercise({ exercise: exerciseData as unknown as Exercise });

            expect(comp.liveQuizStatus()).toBe(expected);
        });

        it('should seed SUBMITTED when the graded participation has a submitted submission', () => {
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue({ submissions: [{ submitted: true }] } as StudentParticipation);

            comp.handleNewExercise({ exercise: { type: ExerciseType.QUIZ, quizBatches: [{ started: true }] } as unknown as Exercise });

            expect(comp.liveQuizStatus()).toBe(LiveQuizParticipationStatus.SUBMITTED);
        });

        it('should not override an ended quiz where the student submitted (results are shown instead)', () => {
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue({ submissions: [{ submitted: true }] } as StudentParticipation);

            comp.handleNewExercise({ exercise: { type: ExerciseType.QUIZ, quizEnded: true } as unknown as Exercise });

            expect(comp.liveQuizStatus()).toBeUndefined();
        });
    });

    it('should handle new programming exercise', () => {
        const courseId = programmingExercise.course!.id!;

        comp.courseId = courseId;

        comp.handleNewExercise({ exercise: programmingExercise });
        expect(comp.baseResource()).toBe(`/course-management/${courseId}/${programmingExercise.type}-exercises/${programmingExercise.id}/`);
        expect(comp.allowComplaintsForAutomaticAssessments()).toBe(true);
        expect(comp.submissionPolicy()).toEqual(submissionPolicy);
    });

    it('should handle error when getting latest rated result', async () => {
        vi.useFakeTimers();
        const alertService = TestBed.inject(AlertService);
        const alertServiceSpy = vi.spyOn(alertService, 'error');
        const error = { message: 'Error msg' };
        const complaintServiceSpy = vi.spyOn(complaintService, 'findBySubmissionId').mockReturnValue(throwError(() => error));

        const submissionId = 55;
        const gradedParticipation = { submissions: [{ id: submissionId }], testRun: false } as StudentParticipation;

        // Mock getSpecificStudentParticipation to return the graded participation
        vi.spyOn(participationService, 'getSpecificStudentParticipation').mockImplementation((participations, testRun) => {
            return participations?.find((p) => p.testRun === testRun);
        });

        comp.studentParticipations = [gradedParticipation];
        comp.sortedHistoryResults = [{ id: 2 }];
        comp.exercise = { ...exercise };

        comp.loadComplaint();
        await vi.advanceTimersByTimeAsync(0);

        expect(complaintServiceSpy).toHaveBeenCalledOnce();
        expect(complaintServiceSpy).toHaveBeenCalledWith(submissionId);

        expect(alertServiceSpy).toHaveBeenCalledOnce();
        expect(alertServiceSpy).toHaveBeenCalledWith(error.message);
    });

    it('should handle participation update', async () => {
        vi.useFakeTimers();
        const submissionId = 55;
        const submission: Submission = { id: submissionId } satisfies Submission;
        const participation = { submissions: [submission], testRun: false } as StudentParticipation;
        comp.studentParticipations = [participation];
        comp.sortedHistoryResults = [{ id: 2 }];
        comp.exercise = { ...programmingExercise };

        comp.courseId = programmingExercise.course!.id!;

        comp.handleNewExercise({ exercise: programmingExercise });
        await vi.advanceTimersByTimeAsync(0);

        const newParticipation = { ...participation, submissions: [submission, { id: submissionId + 1 } satisfies Submission] } satisfies Participation;

        mergeStudentParticipationMock.mockReturnValue([newParticipation]);

        participationWebsocketBehaviorSubject.next({ ...newParticipation, exercise: programmingExercise });
    });

    it('should keep earlier practice submissions when a new practice attempt is emitted', () => {
        const practiceParticipation = { id: 7, testRun: true, submissions: [{ id: 1 }, { id: 2 }] } as StudentParticipation;
        comp.studentParticipations = [practiceParticipation];

        // A freshly submitted practice attempt is emitted carrying only the latest submission.
        comp.onNewParticipation({ id: 7, testRun: true, submissions: [{ id: 3 }] } as StudentParticipation);

        expect(comp.studentParticipations[0].submissions?.map((submission) => submission.id)).toEqual([1, 2, 3]);
        expect(comp.participationMode()).toBe('practice');
    });

    describe('quizSubmitDisabledForMode', () => {
        const quizComponentMode = signal<string | undefined>(undefined);
        const quizSubmitDisabled = signal(true);

        beforeEach(() => {
            quizComponentMode.set(undefined);
            quizSubmitDisabled.set(true);
            // The split panel is the routed child; stand in for the two signals the header binding reads.
            vi.spyOn(comp as unknown as { splitPanel: () => unknown }, 'splitPanel').mockReturnValue({ quizComponentMode, quizSubmitDisabled });
        });

        it('should pass the quiz submit-disabled state through in graded mode', () => {
            quizComponentMode.set('live');

            expect(comp.quizSubmitDisabledForMode()).toBe(true);
        });

        it.each([undefined, 'live'])('should ignore the stale submit-disabled state in practice mode while the quiz component mode is %s', (mode) => {
            comp.participationMode.set('practice');
            quizComponentMode.set(mode);

            expect(comp.quizSubmitDisabledForMode()).toBe(false);
        });

        it('should use the quiz submit-disabled state once the quiz component has switched to practice', () => {
            comp.participationMode.set('practice');
            quizComponentMode.set('practice');

            expect(comp.quizSubmitDisabledForMode()).toBe(true);

            quizSubmitDisabled.set(false);
            expect(comp.quizSubmitDisabledForMode()).toBe(false);
        });
    });

    it('should replace, not duplicate, a re-emitted submission of an existing participation', () => {
        const participation = { id: 8, testRun: false, submissions: [{ id: 1 }, { id: 2 }] } as StudentParticipation;
        comp.studentParticipations = [participation];

        comp.onNewParticipation({ id: 8, testRun: false, submissions: [{ id: 2, submitted: true } as Submission] } as StudentParticipation);

        const submissions = comp.studentParticipations[0].submissions!;
        expect(submissions.map((submission) => submission.id)).toEqual([1, 2]);
        expect(submissions[1].submitted).toBe(true);
    });

    it.each<[string[]]>([[[]], [[MODULE_FEATURE_IRIS]]])('should load iris settings only if module feature iris is active', async (activeModuleFeatures: string[]) => {
        vi.useFakeTimers();
        // Setup
        const submissionPolicy = new LockRepositoryPolicy();
        const programmingExercise = {
            id: 42,
            type: ExerciseType.PROGRAMMING,
            studentParticipations: [],
            course: { id: 1 },
            submissionPolicy: submissionPolicy,
        } as unknown as ProgrammingExercise;

        const fakeSettings = mockCourseSettings(1, true);

        getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: programmingExercise } }));

        const profileService = TestBed.inject(ProfileService);
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeModuleFeatures } as any as ProfileInfo);
        vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(activeModuleFeatures.includes(MODULE_FEATURE_IRIS));

        const irisSettingsService = TestBed.inject(IrisSettingsService);
        const getCourseSettingsSpy = vi.spyOn(irisSettingsService, 'getCourseSettingsWithRateLimit').mockReturnValue(of(fakeSettings));

        // Act
        comp.ngOnInit();
        await vi.advanceTimersByTimeAsync(0);

        if (activeModuleFeatures.includes(MODULE_FEATURE_IRIS)) {
            // Should have called getCourseSettings if 'iris' is active
            expect(getCourseSettingsSpy).toHaveBeenCalledWith(1);
            expect(comp.irisEnabled()).toBe(true);
            expect(comp.irisChatEnabled()).toBe(true);
        } else {
            // Should not have called getCourseSettings if 'iris' is not active
            expect(getCourseSettingsSpy).not.toHaveBeenCalled();
            expect(comp.irisEnabled()).toBe(false);
            expect(comp.irisChatEnabled()).toBe(false);
        }
    });

    it('should load iris settings for text exercise when Iris module feature is active', async () => {
        vi.useFakeTimers();
        const textExerciseWithCourse = {
            id: 42,
            type: ExerciseType.TEXT,
            studentParticipations: [],
            course: { id: 1 },
        } as unknown as TextExercise;

        const fakeSettings = mockCourseSettings(1, true);

        getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: textExerciseWithCourse } }));

        const profileService = TestBed.inject(ProfileService);
        vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(true);

        const irisSettingsService = TestBed.inject(IrisSettingsService);
        const getCourseSettingsSpy = vi.spyOn(irisSettingsService, 'getCourseSettingsWithRateLimit').mockReturnValue(of(fakeSettings));

        comp.ngOnInit();
        await vi.advanceTimersByTimeAsync(0);

        expect(getCourseSettingsSpy).toHaveBeenCalledWith(1);
        expect(comp.irisEnabled()).toBe(true);
        expect(comp.irisChatEnabled()).toBe(true);
    });

    it('should not load iris settings when exercise is in an exam group', async () => {
        vi.useFakeTimers();
        const examExercise = {
            id: 42,
            type: ExerciseType.TEXT,
            studentParticipations: [],
            course: { id: 1 },
            exerciseGroup: { id: 10 },
        } as unknown as TextExercise;

        getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: examExercise } }));

        const profileService = TestBed.inject(ProfileService);
        vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(true);

        const irisSettingsService = TestBed.inject(IrisSettingsService);
        const getCourseSettingsSpy = vi.spyOn(irisSettingsService, 'getCourseSettingsWithRateLimit');

        comp.ngOnInit();
        await vi.advanceTimersByTimeAsync(0);

        expect(getCourseSettingsSpy).not.toHaveBeenCalled();
        expect(comp.irisEnabled()).toBe(false);
        expect(comp.irisChatEnabled()).toBe(false);
    });

    it.each<[string, boolean, boolean]>([
        ['active', false, true],
        ['inactive', false, false],
        ['active', true, false],
    ])('should offer the comprehension check only while the Metis module feature is %s (exam exercise: %s)', async (feature, isExamExercise, expected) => {
        vi.useFakeTimers();
        const metisExercise = {
            id: 42,
            type: ExerciseType.PROGRAMMING,
            studentParticipations: [],
            course: { id: 1 },
            exerciseGroup: isExamExercise ? { id: 10 } : undefined,
        } as unknown as ProgrammingExercise;
        getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: metisExercise } }));

        const profileService = TestBed.inject(ProfileService);
        vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((moduleFeature) => moduleFeature === MODULE_FEATURE_METIS && feature === 'active');
        const metisService = TestBed.inject(MetisService);
        const isEnabledSpy = vi.spyOn(metisService, 'isEnabledForExercise').mockReturnValue(of(true));

        comp.ngOnInit();
        await vi.advanceTimersByTimeAsync(0);

        expect(comp.metisEnabled()).toBe(expected);
        if (expected) {
            expect(isEnabledSpy).toHaveBeenCalledOnce();
            expect(isEnabledSpy).toHaveBeenCalledWith(42);
        } else {
            expect(isEnabledSpy).not.toHaveBeenCalled();
        }
    });

    it.each([
        ['the server reports it disabled', of(false)],
        ['the request fails', throwError(() => new HttpErrorResponse({ status: 500 }))],
    ])('should hide the comprehension check when %s', async (_, status) => {
        vi.useFakeTimers();
        const metisExercise = { id: 42, type: ExerciseType.PROGRAMMING, studentParticipations: [], course: { id: 1 } } as unknown as ProgrammingExercise;
        getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: metisExercise } }));
        vi.spyOn(TestBed.inject(ProfileService), 'isModuleFeatureActive').mockImplementation((moduleFeature) => moduleFeature === MODULE_FEATURE_METIS);
        vi.spyOn(TestBed.inject(MetisService), 'isEnabledForExercise').mockReturnValue(status);

        comp.ngOnInit();
        await vi.advanceTimersByTimeAsync(0);

        expect(comp.metisEnabled()).toBe(false);
    });

    it('should ignore the comprehension check status of an exercise that was left meanwhile', () => {
        const pendingStatus = new Subject<boolean>();
        vi.spyOn(TestBed.inject(ProfileService), 'isModuleFeatureActive').mockImplementation((moduleFeature) => moduleFeature === MODULE_FEATURE_METIS);
        const isEnabledSpy = vi.spyOn(TestBed.inject(MetisService), 'isEnabledForExercise').mockReturnValueOnce(pendingStatus).mockReturnValueOnce(of(false));
        const programmingExercise = (id: number) => ({ id, type: ExerciseType.PROGRAMMING, studentParticipations: [], course: { id: 1 } }) as unknown as ProgrammingExercise;

        comp.handleNewExercise({ exercise: programmingExercise(42) } as ExerciseDetailsType);
        comp.handleNewExercise({ exercise: programmingExercise(43) } as ExerciseDetailsType);
        pendingStatus.next(true);

        expect(isEnabledSpy).toHaveBeenNthCalledWith(1, 42);
        expect(isEnabledSpy).toHaveBeenNthCalledWith(2, 43);
        expect(comp.metisEnabled()).toBe(false);
    });

    it('should log event on init', () => {
        fixture.detectChanges();
        // The course is named rather than left to be inferred from the route: consent is per course, so an event
        // attributed to the wrong one is a consent violation.
        expect(logEventStub).toHaveBeenCalledExactlyOnceWith(ScienceEventType.EXERCISE__OPEN, exercise.id, parentParams.courseId);
    });

    it('should not show discussion section when communication is disabled', async () => {
        const newExercise = {
            ...exercise,
            course: { id: 1, courseInformationSharingConfiguration: CourseInformationSharingConfiguration.DISABLED },
        };
        getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: newExercise } }));

        fixture.detectChanges();
        await fixture.whenStable();

        const discussionSection = fixture.nativeElement.querySelector('jhi-discussion-section');
        expect(discussionSection).toBeFalsy();
    });

    it('should show discussion section when communication is enabled', async () => {
        vi.useFakeTimers();
        fixture.detectChanges();
        // The right-hand group renders only its active tab, and Exercise Details is now the first of them, so the
        // communication tab has to be selected before its content exists.
        const panels = fixture.debugElement.query(By.directive(ResizablePanelsComponent));
        const labels = panels.componentInstance.rightPanels().map((panel: PanelDirective) => panel.label());
        panels.componentInstance.setActiveRight(labels.indexOf('artemisApp.communication.label'));
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(500);

        const discussionSection = fixture.nativeElement.querySelector('jhi-discussion-section');
        expect(discussionSection).toBeTruthy();
    });

    it('should propagate a newly started participation into the cached course so the sidebar updates live', () => {
        const courseStorageService = TestBed.inject(CourseStorageService);
        const cachedExercise = { id: exercise.id, studentParticipations: [] } as unknown as Exercise;
        const cachedCourse = { id: 1, exercises: [cachedExercise] } as unknown as Course;
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue(cachedCourse);
        const updateCourseSpy = vi.spyOn(courseStorageService, 'updateCourse').mockImplementation(() => {});

        comp.courseId = 1;
        comp.exercise = { ...exercise, studentParticipations: [] } as Exercise;
        const newParticipation = { id: 777 } as StudentParticipation;

        comp.onNewParticipation(newParticipation);

        expect(updateCourseSpy).toHaveBeenCalledWith(cachedCourse);
        expect(cachedExercise.studentParticipations).toContain(newParticipation);
    });

    it('should propagate an already-present participation into the cached course (start navigates to the code editor, re-resolving it)', () => {
        // Starting a programming exercise navigates to the code editor, which re-resolves this component with the
        // participation already loaded into _studentParticipations. onNewParticipation then takes the "already present"
        // branch, so the cached-course propagation must still run — otherwise the sidebar card stays at "Not yet started".
        const courseStorageService = TestBed.inject(CourseStorageService);
        const existingParticipation = { id: 778 } as StudentParticipation;
        const cachedExercise = { id: exercise.id, studentParticipations: [] } as unknown as Exercise;
        const cachedCourse = { id: 1, exercises: [cachedExercise] } as unknown as Course;
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue(cachedCourse);
        const updateCourseSpy = vi.spyOn(courseStorageService, 'updateCourse').mockImplementation(() => {});

        comp.courseId = 1;
        comp.exercise = { ...exercise, studentParticipations: [existingParticipation] } as Exercise;
        // The participation is already resolved on this component instance before onNewParticipation fires.
        (comp as unknown as { _studentParticipations: { set: (value: StudentParticipation[]) => void } })._studentParticipations.set([existingParticipation]);

        comp.onNewParticipation(existingParticipation);

        expect(updateCourseSpy).toHaveBeenCalledWith(cachedCourse);
        // onNewParticipation now merges submissions into a fresh participation object (so prior attempts survive and
        // the signal change is detected), so assert by id rather than reference identity.
        expect(cachedExercise.studentParticipations?.some((p) => p.id === existingParticipation.id)).toBe(true);
    });

    it('should preserve prior attempts when onNewParticipation receives a payload carrying only the latest submission', () => {
        // Regression test for #12955 / #12972 (bug 1): a practice submit emits a participation that only carries the
        // latest submission. Replacing the stored participation wholesale dropped every prior attempt from the
        // result-history dropdown until a page refresh. onNewParticipation must merge submissions instead.
        comp.courseId = 1;
        comp.exercise = { ...exercise, studentParticipations: [] } as Exercise;
        const existingParticipation = { id: 555, submissions: [{ id: 1 } as Submission, { id: 2 } as Submission] } as StudentParticipation;
        comp.studentParticipations = [existingParticipation];

        const incomingParticipation = { id: 555, submissions: [{ id: 3 } as Submission] } as StudentParticipation;
        comp.onNewParticipation(incomingParticipation);

        const merged = comp.studentParticipations.find((p) => p.id === 555);
        expect(merged?.submissions?.map((s) => s.id)).toEqual([1, 2, 3]);
    });

    it('should replace a re-sent submission in place without duplicating it (onNewParticipation merge)', () => {
        comp.courseId = 1;
        comp.exercise = { ...exercise, studentParticipations: [] } as Exercise;
        const existingParticipation = { id: 555, submissions: [{ id: 1, submitted: false } as Submission, { id: 2 } as Submission] } as StudentParticipation;
        comp.studentParticipations = [existingParticipation];

        // The incoming payload re-sends submission 1 with an updated field; it must replace, not append.
        const incomingParticipation = { id: 555, submissions: [{ id: 1, submitted: true } as Submission] } as StudentParticipation;
        comp.onNewParticipation(incomingParticipation);

        const merged = comp.studentParticipations.find((p) => p.id === 555);
        expect(merged?.submissions?.map((s) => s.id)).toEqual([1, 2]);
        expect(merged?.submissions?.find((s) => s.id === 1)?.submitted).toBe(true);
    });

    describe('mode of the participation named in the URL', () => {
        const gradedParticipation = { id: 679, testRun: false } as StudentParticipation;
        const practiceParticipation = { id: 680, testRun: true } as StudentParticipation;

        /** The part of the route the component reads, so a change to the stub's shape stays type checked. */
        type RouteWithParticipationChild = { firstChild?: { snapshot: { paramMap: ParamMap } } };

        /** Puts a child route carrying `participationId` under the exercise route, as the embedded editor does. */
        function routeToParticipation(participationId: string | undefined) {
            (route as unknown as RouteWithParticipationChild).firstChild = participationId ? { snapshot: { paramMap: convertToParamMap({ participationId }) } } : undefined;
        }

        beforeEach(() => {
            getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: { ...exercise, studentParticipations: [gradedParticipation, practiceParticipation] } } }));
            mergeStudentParticipationMock.mockReturnValue([gradedParticipation, practiceParticipation]);
            // ParticipationService is mocked for this spec, so the graded/practice split has to behave like the real one.
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockImplementation((participations, testRun) =>
                (participations ?? []).find((participation) => !!participation.testRun === testRun),
            );
        });

        // `route` is shared across the whole spec, unlike the router, which `useClass: MockRouter` re-creates per test.
        afterEach(() => {
            routeToParticipation(undefined);
        });

        it('selects the practice mode when the URL addresses the practice participation', async () => {
            // Reproduces the reload after starting the practice mode: without this the mode fell back to graded and the
            // split panel redirected the editor to the graded participation, whose repository is read-only after the
            // due date.
            routeToParticipation('680');

            comp.loadExercise();

            expect(comp.participationMode()).toBe('practice');
        });

        it('selects the practice mode before the details response arrives', async () => {
            // The split panel routes the embedded editor on the first change detection, so a mode that only became
            // practice once the response landed arrived after that redirect had already put the graded participation
            // back into the URL. The locally known participations have to be enough.
            getExerciseDetailsMock.mockReturnValue(NEVER);
            vi.spyOn(participationWebsocketService, 'getParticipationsForExercise').mockReturnValue([gradedParticipation, practiceParticipation]);
            routeToParticipation('680');

            comp.loadExercise();

            expect(comp.participationMode()).toBe('practice');
        });

        it('selects the practice mode from the running navigation while the child route is not activated yet', async () => {
            // The component is created during the navigation to the editor, when `router.url` still holds the URL being
            // left. Only the navigation in flight names the participation the student is going to.
            getExerciseDetailsMock.mockReturnValue(NEVER);
            vi.spyOn(participationWebsocketService, 'getParticipationsForExercise').mockReturnValue([gradedParticipation, practiceParticipation]);
            const router = TestBed.inject(Router) as unknown as MockRouter;
            router.setUrl('/courses/1/exercises/2');
            // Typed against the real `Navigation`, so a rename of the field the component reads breaks the test.
            const inFlightNavigation: Pick<Navigation, 'finalUrl'> = {
                finalUrl: { toString: () => '/courses/1/exercises/programming-exercises/2/code-editor/680' } as UrlTree,
            };
            router.currentNavigation.mockReturnValue(inFlightNavigation);

            comp.loadExercise();

            expect(comp.participationMode()).toBe('practice');
        });

        it('selects the practice mode from the URL while the child route is not activated yet', async () => {
            // Angular activates the editor's child route only after this component has initialised, so on the first
            // pass the participation is named by the URL alone. Held before the response lands, because that is where
            // the mode has to be settled: the split panel routes the editor on the first change detection.
            getExerciseDetailsMock.mockReturnValue(NEVER);
            vi.spyOn(participationWebsocketService, 'getParticipationsForExercise').mockReturnValue([gradedParticipation, practiceParticipation]);
            (TestBed.inject(Router) as unknown as MockRouter).setUrl('/courses/1/exercises/programming-exercises/2/code-editor/680');

            comp.loadExercise();

            expect(comp.participationMode()).toBe('practice');
        });

        it.each([
            ['679', 680, 'practice'],
            ['680', 679, 'graded'],
        ])('switches from child participation %s to navigation target %s before activation', (previousId, nextId, expectedMode) => {
            // A details response can arrive between NavigationStart and child activation. The outgoing child must
            // not undo the mode the student is navigating to, otherwise the split panel redirects back to it.
            getExerciseDetailsMock.mockReturnValue(NEVER);
            vi.spyOn(participationWebsocketService, 'getParticipationsForExercise').mockReturnValue([gradedParticipation, practiceParticipation]);
            routeToParticipation(previousId);
            const router = TestBed.inject(Router) as unknown as MockRouter;
            const navigation: Pick<Navigation, 'finalUrl'> = {
                finalUrl: { toString: () => `/courses/1/exercises/programming-exercises/2/code-editor/${nextId}` } as UrlTree,
            };
            router.currentNavigation.mockReturnValue(navigation);

            comp.loadExercise();

            expect(comp.participationMode()).toBe(expectedMode);
            expect(comp.activeParticipation()?.id).toBe(nextId);
        });

        it('keeps the graded mode when the URL addresses the graded participation', async () => {
            routeToParticipation('679');

            comp.loadExercise();

            expect(comp.participationMode()).toBe('graded');
        });

        it('follows the routed participation on a navigation that does not reload the exercise', async () => {
            // Switching the mode and going back changes only the child participation, so the exercise is not reloaded
            // and the navigation is the only signal. The mode has to follow the URL both ways, or it goes on describing
            // a participation the editor no longer shows.
            fixture.detectChanges();
            routeToParticipation('680');
            comp.loadExercise();
            expect(comp.participationMode()).toBe('practice');

            routeToParticipation('679');
            (TestBed.inject(Router) as unknown as MockRouter).setUrl('/courses/1/exercises/programming-exercises/2/code-editor/679');

            expect(comp.participationMode()).toBe('graded');
        });

        it('keeps the graded mode when no participation is addressed', async () => {
            comp.loadExercise();

            expect(comp.participationMode()).toBe('graded');
        });
    });

    it('should switch participationMode to practice for a test-run participation', () => {
        comp.courseId = 1;
        comp.exercise = { ...exercise, studentParticipations: [] } as Exercise;
        comp.studentParticipations = [];

        comp.onNewParticipation({ id: 999, testRun: true } as StudentParticipation);

        expect(comp.participationMode()).toBe('practice');
    });

    it('points the URL at a started practice participation, so the mode survives the editor redirect', () => {
        // Setting the mode alone is not enough. The split panel redirects to the code editor as soon as a participation
        // is available, and that crosses a route-config boundary, so this component is destroyed and re-created. The new
        // instance derives the mode from the URL - and if the redirect went out while the practice start was still in
        // flight, the URL names the graded participation and the practice selection is gone. Writing the URL here is
        // what makes the selection outlive the redirect.
        comp.courseId = 1;
        comp.exercise = { ...exercise, type: ExerciseType.PROGRAMMING, allowOnlineEditor: true, studentParticipations: [] } as unknown as Exercise;
        comp.studentParticipations = [];
        const router = TestBed.inject(Router) as unknown as MockRouter;
        const navigateSpy = vi.spyOn(router, 'navigate');

        comp.onNewParticipation({ id: 680, testRun: true } as StudentParticipation);

        expect(comp.participationMode()).toBe('practice');
        expect(navigateSpy).toHaveBeenCalledWith(['programming-exercises', exercise.id, 'code-editor', 680], expect.objectContaining({ replaceUrl: true }));
    });

    describe('continue to latest', () => {
        // Both the flag and the action are owned here rather than delegated to the details panel: that panel is
        // unmounted whenever another tab is shown, which used to leave the header offering an action that did nothing.
        it('should navigate to the latest submission without needing the details panel', () => {
            comp.courseId = 1;
            comp.exercise = { ...exercise, type: ExerciseType.TEXT, course: { id: 1 } } as unknown as Exercise;
            const participation = { id: 42, testRun: false } as StudentParticipation;
            comp.studentParticipations = [participation];
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue(participation);
            const router = TestBed.inject(Router) as unknown as MockRouter;
            const navigateSpy = vi.spyOn(router, 'navigate');

            comp.continueToLatest();

            expect(navigateSpy).toHaveBeenCalledWith(['/courses', 1, 'exercises', 'text-exercises', exercise.id, 'participate', 42]);
        });

        it.each([
            ['/courses/1/exercises/2/participate/3', false],
            ['/courses/1/exercises/2/submission/7', true],
            ['/courses/1/exercises/2/result/9', true],
        ])('should take the viewing-submission state from the route %s', (url, expected) => {
            comp.exercise = { ...exercise, type: ExerciseType.TEXT, course: { id: 1 } } as unknown as Exercise;
            // detectChanges so ngOnInit runs and subscribes; the route sync is wired there.
            fixture.detectChanges();
            const router = TestBed.inject(Router) as unknown as MockRouter;

            router.setUrl(url);

            expect(comp.isViewingSubmission()).toBe(expected);
        });
    });

    it('does not add a history entry when correcting the URL to the practice participation', () => {
        // replaceUrl, because the address being corrected is one the student never chose: a back navigation must not
        // return them to the graded editor they were never shown.
        comp.courseId = 1;
        comp.exercise = { ...exercise, type: ExerciseType.PROGRAMMING, allowOnlineEditor: true, studentParticipations: [] } as unknown as Exercise;
        comp.studentParticipations = [];
        const router = TestBed.inject(Router) as unknown as MockRouter;
        const navigateSpy = vi.spyOn(router, 'navigate');

        comp.onNewParticipation({ id: 680, testRun: true } as StudentParticipation);

        expect(navigateSpy.mock.calls[0][1]).toMatchObject({ replaceUrl: true });
    });

    it('leaves the URL alone when it already names the started practice participation', () => {
        // The split panel may have routed there already; a second navigation to the same place is churn the router has
        // to resolve and would re-trigger the effects that depend on the child route.
        comp.courseId = 1;
        comp.exercise = { ...exercise, type: ExerciseType.PROGRAMMING, allowOnlineEditor: true, studentParticipations: [] } as unknown as Exercise;
        comp.studentParticipations = [];
        const router = TestBed.inject(Router) as unknown as MockRouter;
        router.setUrl('/courses/1/exercises/programming-exercises/42/code-editor/680');
        const navigateSpy = vi.spyOn(router, 'navigate');

        comp.onNewParticipation({ id: 680, testRun: true } as StudentParticipation);

        expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('should merge websocket submission deltas instead of replacing the attempt history (subscribeForNewResults)', () => {
        // Covers the second call site of mergeSubmissions: the participation-change websocket delivers a participation
        // that may only carry the changed/added submission. Prior attempts must be preserved.
        comp.exercise = { ...exercise } as Exercise;
        const existingParticipation = { id: 555, exercise: comp.exercise, submissions: [{ id: 1 } as Submission, { id: 2 } as Submission] } as StudentParticipation;
        comp.studentParticipations = [existingParticipation];

        comp.subscribeForNewResults();

        const changedParticipation = { id: 555, exercise: { id: comp.exercise!.id }, submissions: [{ id: 3 } as Submission] } as StudentParticipation;
        participationWebsocketBehaviorSubject.next(changedParticipation);

        const merged = comp.studentParticipations.find((p) => p.id === 555);
        expect(merged?.submissions?.map((s) => s.id)).toEqual([1, 2, 3]);
    });

    it('should keep submission history while applying a live transition to finished', () => {
        comp.exercise = { ...exercise } as Exercise;
        const existingParticipation = {
            id: 555,
            exercise: comp.exercise,
            initializationState: InitializationState.INITIALIZED,
            submissions: [{ id: 1 } as Submission, { id: 2 } as Submission],
        } as StudentParticipation;
        comp.studentParticipations = [existingParticipation];

        comp.subscribeForNewResults();

        const changedParticipation = {
            id: 555,
            exercise: { id: comp.exercise!.id },
            initializationState: InitializationState.FINISHED,
            submissions: [{ id: 3 } as Submission],
        } as StudentParticipation;
        participationWebsocketBehaviorSubject.next(changedParticipation);

        const merged = comp.studentParticipations.find((p) => p.id === 555);
        expect(merged?.initializationState).toBe(InitializationState.FINISHED);
        expect(merged?.submissions?.map((s) => s.id)).toEqual([1, 2, 3]);
    });

    describe('graded and practice participation', () => {
        const result = (id: number, completionDate: dayjs.Dayjs | undefined, extra: Partial<Result> = {}): Result => ({ id, completionDate, rated: true, ...extra }) as Result;

        const gradedParticipation = () =>
            ({ id: 1, testRun: false, submissions: [{ id: 10, results: [result(100, dayjs().subtract(3, 'hour'))] }] }) as unknown as StudentParticipation;
        const practiceParticipation = () =>
            ({
                id: 2,
                testRun: true,
                submissions: [
                    { id: 20, results: [result(200, dayjs().subtract(2, 'hour'))] },
                    { id: 21, results: [result(201, dayjs().subtract(1, 'hour'))] },
                ],
            }) as unknown as StudentParticipation;

        beforeEach(() => {
            // ParticipationService is mocked for this spec, so the graded/practice split has to behave like the real one.
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockImplementation((participations, testRun) =>
                (participations ?? []).find((participation) => !!participation.testRun === testRun),
            );
        });

        it('should count the results of the practice participation only', () => {
            comp.studentParticipations = [gradedParticipation(), practiceParticipation()];

            expect(comp.numberOfPracticeResults()).toBe(2);
        });

        it('should count no practice results without a practice participation', () => {
            comp.studentParticipations = [gradedParticipation()];

            expect(comp.numberOfPracticeResults()).toBe(0);
        });

        it('should order the results of both participations by completion date and hide failed Athena results', () => {
            const failedAthena = result(300, dayjs().subtract(30, 'minute'), { assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: false });
            const successfulAthena = result(301, dayjs().subtract(20, 'minute'), { assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true });
            const practice = practiceParticipation();
            practice.submissions![1].results!.push(failedAthena, successfulAthena);
            comp.studentParticipations = [practice, gradedParticipation()];

            comp.sortResults();

            expect(comp.sortedHistoryResults.map((sorted) => sorted.id)).toEqual([100, 200, 201, 301]);
            expect(comp.sortedHistoryResults.map((sorted) => sorted.submission?.participation?.id)).toEqual([1, 2, 2, 2]);
        });

        it('should show the practice mode when the student only has a practice participation', () => {
            const practice = practiceParticipation();
            getExerciseDetailsMock.mockReturnValue(of({ body: { exercise: { ...exercise, studentParticipations: [practice] } } }));
            mergeStudentParticipationMock.mockReturnValue([practice]);

            comp.loadExercise();

            expect(comp.gradedStudentParticipation()).toBeUndefined();
            expect(comp.participationMode()).toBe('practice');
        });

        it('should keep the other participation untouched when one of two participations is started again', () => {
            const graded = gradedParticipation();
            comp.exercise = { ...exercise, studentParticipations: [] } as Exercise;
            comp.studentParticipations = [graded, practiceParticipation()];

            comp.onNewParticipation({ id: 2, testRun: true, submissions: [{ id: 22 } as Submission] } as StudentParticipation);

            expect(comp.studentParticipations[0]).toBe(graded);
            expect(comp.studentParticipations[1].submissions?.map((submission) => submission.id)).toEqual([20, 21, 22]);
        });
    });

    describe('explanation that practice of a team exercise is individual', () => {
        const hint = (): HTMLElement | null => fixture.nativeElement.querySelector('[data-testid="team-practice-hint"]');

        const graded = () => ({ id: 1, testRun: false, submissions: [] }) as unknown as StudentParticipation;
        const practice = () => ({ id: 2, testRun: true, submissions: [] }) as unknown as StudentParticipation;

        /** Loads a text exercise whose due date is over, so the student can start practice. */
        const load = async (teamMode: boolean, participations: StudentParticipation[]) => {
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockImplementation((all, testRun) => (all ?? []).find((p) => !!p.testRun === testRun));
            mergeStudentParticipationMock.mockReturnValue(participations);
            getExerciseDetailsMock.mockReturnValue(
                of({ body: { exercise: { ...exercise, teamMode, dueDate: dayjs().subtract(1, 'hour'), studentParticipations: participations } } }),
            );
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        };

        it('should explain in the details of a team exercise that practice is individual', async () => {
            await load(true, [graded()]);

            expect(comp.participationMode()).toBe('graded');
            expect(hint()?.textContent?.trim()).toBe('artemisApp.exerciseActions.practiceMode.teamHint');
        });

        it('should remind the student in the practice view that the practice is their own', async () => {
            await load(true, [graded(), practice()]);
            comp.participationMode.set('practice');
            fixture.detectChanges();

            expect(hint()?.textContent?.trim()).toBe('artemisApp.exerciseActions.practiceMode.teamNote');
        });

        it('should not mention team practice for an individual exercise', async () => {
            await load(false, [graded()]);

            expect(hint()).toBeNull();
            comp.participationMode.set('practice');
            fixture.detectChanges();
            expect(hint()).toBeNull();
        });
    });

    describe('participation changes of the websocket', () => {
        const dueDatePassed = dayjs().subtract(1, 'day');
        const athenaResult = (successful: boolean | undefined, completionDate: dayjs.Dayjs | undefined = dayjs()) =>
            ({ id: 77, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful, completionDate }) as Result;

        const startWith = (participations: StudentParticipation[], exerciseType = ExerciseType.TEXT) => {
            comp.courseId = 1;
            comp.exercise = { id: 42, type: exerciseType, title: 'Essay', dueDate: dueDatePassed, studentParticipations: [] } as unknown as Exercise;
            comp.studentParticipations = participations;
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockImplementation((all, testRun) =>
                (all ?? []).find((participation) => !!participation.testRun === testRun),
            );
            comp.subscribeForNewResults();
        };

        const changed = (results: Result[], extra: Partial<StudentParticipation> = {}) =>
            ({ id: 1, testRun: false, exercise: { id: 42, dueDate: dueDatePassed }, submissions: [{ id: 5, results }], ...extra }) as unknown as StudentParticipation;

        it('should notify the student about a result that arrives after the due date', () => {
            startWith([{ id: 1, testRun: false, submissions: [{ id: 5, results: [] }] } as unknown as StudentParticipation]);
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');

            participationWebsocketBehaviorSubject.next(changed([{ id: 9, completionDate: dayjs(), rated: true } as Result]));

            expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.lateSubmissionResultReceived');
        });

        it.each([ExerciseType.MODELING, ExerciseType.TEXT, ExerciseType.FILE_UPLOAD, ExerciseType.PROGRAMMING])(
            'should offer the rated result of a %s assessment that arrives while the page is open',
            (type) => {
                startWith([{ id: 1, testRun: false, submissions: [{ id: 5, results: [] }] } as unknown as StudentParticipation], type);
                expect(comp.latestRatedResult()).toBeUndefined();

                participationWebsocketBehaviorSubject.next(changed([{ id: 9, completionDate: dayjs(), rated: true, assessmentType: AssessmentType.MANUAL } as Result]));

                expect(comp.latestRatedResult()?.id).toBe(9);
            },
        );

        it('should not notify about a late result of a practice participation', () => {
            startWith([
                { id: 1, testRun: false, submissions: [] } as unknown as StudentParticipation,
                { id: 2, testRun: true, submissions: [{ id: 6, results: [] }] } as unknown as StudentParticipation,
            ]);
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');

            participationWebsocketBehaviorSubject.next(changed([{ id: 9, completionDate: dayjs(), rated: true } as Result], { id: 2, testRun: true }));

            expect(successSpy).not.toHaveBeenCalled();
        });

        it('should alert the successful Athena feedback and open the submission with it', () => {
            startWith([{ id: 1, testRun: false, submissions: [] } as unknown as StudentParticipation]);
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');
            // the exercise has no due date here, so only the Athena feedback is reported
            comp.exercise!.dueDate = undefined;

            participationWebsocketBehaviorSubject.next(changed([athenaResult(true)], { exercise: { id: 42 } as Exercise }));

            expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackSuccessful', { title: 'Essay' });
            expect(navigateSpy).toHaveBeenCalledExactlyOnceWith(['/courses', 1, 'exercises', 'text-exercises', 42, 'participate', 1, 'submission', 5]);
        });

        it('should alert the Athena feedback even when a newer build result arrives with it', () => {
            startWith([changed([athenaResult(undefined, undefined)], { exercise: { id: 42 } as Exercise })]);
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');
            comp.exercise!.dueDate = undefined;
            // The build finished while the feedback was pending, so its result has a higher id than the Athena result.
            const buildResult = { id: 99, assessmentType: AssessmentType.AUTOMATIC, successful: true, completionDate: dayjs() } as Result;

            participationWebsocketBehaviorSubject.next(changed([athenaResult(true), buildResult], { exercise: { id: 42 } as Exercise }));

            expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackSuccessful', { title: 'Essay' });
        });

        it('should not alert an Athena result that was already loaded when the participation is emitted again', () => {
            startWith([changed([athenaResult(true)], { exercise: { id: 42 } as Exercise })]);
            const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');
            comp.exercise!.dueDate = undefined;

            participationWebsocketBehaviorSubject.next(changed([athenaResult(true)], { exercise: { id: 42 } as Exercise }));

            expect(successSpy).not.toHaveBeenCalled();
        });

        it.each([ExerciseType.TEXT, ExerciseType.MODELING].flatMap((type) => [undefined, false].map((successful) => ({ type, successful }))))(
            'does not reopen prior Athena feedback for a $type pending or failed request (successful=$successful)',
            ({ type, successful }) => {
                const previous = { ...athenaResult(true), id: 76 };
                startWith([changed([previous])], type);
                const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');

                participationWebsocketBehaviorSubject.next(changed([previous, athenaResult(successful)]));

                expect(navigateSpy).not.toHaveBeenCalled();
            },
        );

        it.each([ExerciseType.TEXT, ExerciseType.MODELING])('opens the newly completed feedback submission for %s once, preserving earlier feedback', (type) => {
            const previous = { ...athenaResult(true), id: 76 };
            startWith([changed([previous])], type);
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');
            const completed = changed([], {
                submissions: [
                    { id: 5, results: [previous] },
                    { id: 6, results: [athenaResult(true)] },
                ],
            });

            participationWebsocketBehaviorSubject.next(completed);
            participationWebsocketBehaviorSubject.next(completed);

            expect(navigateSpy).toHaveBeenCalledExactlyOnceWith([
                '/courses',
                1,
                'exercises',
                type === ExerciseType.TEXT ? 'text-exercises' : 'modeling-exercises',
                42,
                'participate',
                1,
                'submission',
                6,
            ]);
        });

        it.each([true, false])('reports completion of the persisted pending Athena result once (successful=%s)', (successful) => {
            startWith([changed([athenaResult(undefined, dayjs().add(5, 'minutes'))])]);
            comp.exercise!.dueDate = undefined;
            const alert = TestBed.inject(AlertService);
            const successSpy = vi.spyOn(alert, 'success');
            const errorSpy = vi.spyOn(alert, 'error');

            participationWebsocketBehaviorSubject.next(changed([athenaResult(successful)], { exercise: { id: 42 } as Exercise }));
            participationWebsocketBehaviorSubject.next(changed([athenaResult(successful)], { exercise: { id: 42 } as Exercise }));

            if (successful) {
                expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackSuccessful', { title: 'Essay' });
                expect(errorSpy).not.toHaveBeenCalled();
            } else {
                expect(errorSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackFailed');
                expect(successSpy).not.toHaveBeenCalled();
            }
        });

        it('should open the submission with the Athena feedback of a modeling exercise', () => {
            startWith([{ id: 1, testRun: false, submissions: [] } as unknown as StudentParticipation], ExerciseType.MODELING);
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');

            participationWebsocketBehaviorSubject.next(changed([athenaResult(true)], { exercise: { id: 42 } as Exercise }));

            expect(navigateSpy).toHaveBeenCalledExactlyOnceWith(['/courses', 1, 'exercises', 'modeling-exercises', 42, 'participate', 1, 'submission', 5]);
        });

        it('should alert the failed Athena feedback without opening a submission', () => {
            startWith([{ id: 1, testRun: false, submissions: [] } as unknown as StudentParticipation]);
            const alertService = TestBed.inject(AlertService);
            const errorSpy = vi.spyOn(alertService, 'error');
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');

            participationWebsocketBehaviorSubject.next(changed([athenaResult(false)], { exercise: { id: 42 } as Exercise }));

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackFailed');
            expect(navigateSpy).not.toHaveBeenCalled();
        });

        it('should not open the Athena feedback of a programming exercise', () => {
            startWith([{ id: 1, testRun: false, submissions: [] } as unknown as StudentParticipation], ExerciseType.PROGRAMMING);
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');

            participationWebsocketBehaviorSubject.next(changed([athenaResult(true)], { exercise: { id: 42 } as Exercise }));

            expect(navigateSpy).not.toHaveBeenCalled();
        });

        it('should add a participation that is not known yet and keep the known one', () => {
            const known = { id: 1, testRun: false, submissions: [{ id: 5, results: [] }] } as unknown as StudentParticipation;
            startWith([known]);

            participationWebsocketBehaviorSubject.next(changed([], { id: 2, testRun: true }));

            expect(comp.studentParticipations.map((participation) => participation.id)).toEqual([1, 2]);
            expect(comp.studentParticipations[0]).toBe(known);
        });

        it('should leave the other participation untouched when one of two participations changes', () => {
            const graded = { id: 1, testRun: false, submissions: [{ id: 5, results: [] }] } as unknown as StudentParticipation;
            const practice = { id: 2, testRun: true, submissions: [{ id: 6, results: [] }] } as unknown as StudentParticipation;
            startWith([graded, practice]);

            participationWebsocketBehaviorSubject.next(changed([], { id: 2, testRun: true, submissions: [{ id: 7 } as Submission] }));

            expect(comp.studentParticipations[0]).toBe(graded);
            expect(comp.studentParticipations[1].submissions?.map((submission) => submission.id)).toEqual([6, 7]);
        });
    });

    describe('continue to latest without a target', () => {
        it('should not navigate without a participation', () => {
            comp.exercise = { ...exercise, type: ExerciseType.TEXT } as unknown as Exercise;
            comp.studentParticipations = [];
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');

            comp.continueToLatest();

            expect(navigateSpy).not.toHaveBeenCalled();
        });

        it('should not navigate without an exercise', () => {
            comp.studentParticipations = [{ id: 1, testRun: false } as StudentParticipation];
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue({ id: 1, testRun: false } as StudentParticipation);
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');

            comp.continueToLatest();

            expect(navigateSpy).not.toHaveBeenCalled();
        });

        it('should not navigate when the exercise has no page for the participation', () => {
            comp.exercise = { ...exercise, type: ExerciseType.PROGRAMMING, allowOnlineEditor: false } as unknown as Exercise;
            const participation = { id: 1, testRun: false } as StudentParticipation;
            comp.studentParticipations = [participation];
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue(participation);
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');

            comp.continueToLatest();

            expect(navigateSpy).not.toHaveBeenCalled();
        });
    });

    describe('sidebar toggle', () => {
        it('should offer the toggle only after the sidebar registered it', () => {
            const toggle = vi.fn();
            expect(comp['showSidebarToggle']()).toBe(false);

            comp.setSidebarToggle(true, toggle);
            comp['toggleSidebar']();

            expect(comp['showSidebarToggle']()).toBe(true);
            expect(comp['isSidebarCollapsed']()).toBe(true);
            expect(toggle).toHaveBeenCalledOnce();
        });
    });

    describe('live quiz', () => {
        it('should take over the status reported by the live quiz', () => {
            comp.onLiveQuizStatusChange(LiveQuizParticipationStatus.PARTICIPATING);
            expect(comp.liveQuizStatus()).toBe(LiveQuizParticipationStatus.PARTICIPATING);

            comp.onLiveQuizStatusChange(undefined);
            expect(comp.liveQuizStatus()).toBeUndefined();
        });

        describe('focus mode', () => {
            const runningQuiz = () => {
                vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue(undefined);
                comp.handleNewExercise({ exercise: { type: ExerciseType.QUIZ, quizBatches: [{ started: true }] } as unknown as Exercise });
            };

            it('should not know yet before the exercise has loaded, so the sidebars keep their state', () => {
                expect(comp.focusMode()).toBeUndefined();
            });

            it('should focus while the student takes a running graded quiz', () => {
                runningQuiz();

                expect(comp.liveQuizStatus()).toBe(LiveQuizParticipationStatus.PARTICIPATING);
                expect(comp.focusMode()).toBe(true);
            });

            it.each([LiveQuizParticipationStatus.NOT_STARTED, LiveQuizParticipationStatus.SUBMITTED, LiveQuizParticipationStatus.MISSED, undefined])(
                'should not focus for the live quiz status %s',
                (status) => {
                    runningQuiz();
                    comp.onLiveQuizStatusChange(status);

                    expect(comp.focusMode()).toBe(false);
                },
            );

            it('should not focus in practice mode', () => {
                runningQuiz();
                comp.participationMode.set('practice');

                expect(comp.focusMode()).toBe(false);
            });

            it('should not focus on an exercise that is not a quiz', () => {
                vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue(undefined);
                comp.handleNewExercise({ exercise: { type: ExerciseType.PROGRAMMING } as unknown as Exercise });
                comp.onLiveQuizStatusChange(LiveQuizParticipationStatus.PARTICIPATING);

                expect(comp.focusMode()).toBe(false);
            });
        });

        it('should show the submitted quiz in the graded participation and leave the practice participation alone', () => {
            const graded = { id: 1, testRun: false, submissions: [{ id: 10, submitted: false }] } as unknown as StudentParticipation;
            const practice = { id: 2, testRun: true, submissions: [{ id: 20, submitted: true }] } as unknown as StudentParticipation;
            comp.studentParticipations = [graded, practice];
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockImplementation((all, testRun) =>
                (all ?? []).find((participation) => !!participation.testRun === testRun),
            );

            comp.onQuizSubmitted({ id: 10, submitted: true } as QuizSubmission);

            expect(comp.studentParticipations[0].submissions).toEqual([{ id: 10, submitted: true }]);
            expect(comp.studentParticipations[1]).toBe(practice);
        });

        it('should ignore a submitted quiz without a graded participation', () => {
            const practice = { id: 2, testRun: true, submissions: [] } as unknown as StudentParticipation;
            comp.studentParticipations = [practice];
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockImplementation((all, testRun) =>
                (all ?? []).find((participation) => !!participation.testRun === testRun),
            );

            comp.onQuizSubmitted({ id: 10, submitted: true } as QuizSubmission);

            expect(comp.studentParticipations).toEqual([practice]);
        });
    });

    describe('complaint and latest rated result', () => {
        const gradedWithResults = () =>
            ({
                id: 1,
                testRun: false,
                submissions: [
                    {
                        id: 10,
                        results: [
                            { id: 1, rated: true, completionDate: dayjs().subtract(2, 'hour') },
                            { id: 2, rated: true, completionDate: dayjs().subtract(1, 'hour') },
                            { id: 3, rated: false, completionDate: dayjs() },
                        ],
                    },
                ],
            }) as unknown as StudentParticipation;

        beforeEach(() => {
            const graded = gradedWithResults();
            comp.studentParticipations = [graded];
            comp.sortedHistoryResults = [{ id: 1 }];
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue(graded);
        });

        it('should load the complaint and offer the latest rated result of a programming exercise', () => {
            comp.exercise = { ...exercise, type: ExerciseType.PROGRAMMING } as unknown as Exercise;
            const complaint = { id: 9 } as Complaint;
            vi.spyOn(complaintService, 'findBySubmissionId').mockReturnValue(of({ body: { id: 9 } } as EntityResponseType));
            vi.spyOn(complaintService, 'convertComplaintFromServer').mockReturnValue(complaint);

            comp.loadComplaint();

            expect(comp.complaint()).toBe(complaint);
            expect(comp.latestRatedResult()?.id).toBe(2);
        });

        it('should not set a complaint when the submission has none', () => {
            comp.exercise = { ...exercise, type: ExerciseType.PROGRAMMING } as unknown as Exercise;
            vi.spyOn(complaintService, 'findBySubmissionId').mockReturnValue(of({ body: null } as unknown as EntityResponseType));
            const convertSpy = vi.spyOn(complaintService, 'convertComplaintFromServer');

            comp.loadComplaint();

            expect(convertSpy).not.toHaveBeenCalled();
            expect(comp.complaint()).toBeUndefined();
        });

        it.each([ExerciseType.MODELING, ExerciseType.TEXT, ExerciseType.FILE_UPLOAD])('should offer the latest rated result of a %s exercise to the details panel', (type) => {
            comp.exercise = { ...exercise, type } as unknown as Exercise;

            expect(comp.latestRatedResult()?.id).toBe(2);
        });

        it.each([ExerciseType.TEXT, ExerciseType.FILE_UPLOAD])('should offer the completed tutor assessment of a late %s submission for rating', (type) => {
            const graded = gradedWithResults();
            graded.submissions![0].results = [
                { id: 1, rated: false, completionDate: dayjs().subtract(1, 'hour'), assessmentType: AssessmentType.MANUAL },
                { id: 2, rated: false, completionDate: dayjs(), assessmentType: AssessmentType.AUTOMATIC_ATHENA },
                { id: 3, rated: false, assessmentType: AssessmentType.MANUAL },
            ] as Result[];
            comp.studentParticipations = [graded];
            vi.spyOn(participationService, 'getSpecificStudentParticipation').mockReturnValue(graded);
            comp.exercise = { ...exercise, type } as unknown as Exercise;

            expect(comp.latestTutorAssessment()?.id).toBe(1);
            expect(comp.latestRatedResult()).toBeUndefined();
        });

        it('should load nothing without a graded submission or results to show', () => {
            comp.exercise = { ...exercise, type: ExerciseType.PROGRAMMING } as unknown as Exercise;
            const findSpy = vi.spyOn(complaintService, 'findBySubmissionId');
            comp.sortedHistoryResults = [];

            comp.loadComplaint();

            expect(findSpy).not.toHaveBeenCalled();
        });
    });

    describe('quiz status and result list', () => {
        it('should report the status of a quiz and none for other exercises', () => {
            vi.spyOn(TestBed.inject(QuizExerciseService), 'getStatus').mockReturnValue(QuizStatus.VISIBLE);

            comp.exercise = { id: 5, type: ExerciseType.QUIZ } as unknown as Exercise;
            expect(comp.quizExerciseStatus).toBe(QuizStatus.VISIBLE);

            comp.exercise = { id: 5, type: ExerciseType.TEXT } as unknown as Exercise;
            expect(comp.quizExerciseStatus).toBeUndefined();
        });

        it('should toggle showing more results', () => {
            comp.toggleShowMoreResults();
            expect(comp.showMoreResults()).toBe(true);

            comp.toggleShowMoreResults();
            expect(comp.showMoreResults()).toBe(false);
        });
    });

    describe('instructor actions', () => {
        const actionsOf = (instructorExercise: Partial<Exercise>, status?: QuizStatus) => {
            vi.spyOn(TestBed.inject(QuizExerciseService), 'getStatus').mockReturnValue(status as QuizStatus);
            comp.courseId = 1;
            comp.handleNewExercise({ exercise: { id: 5, studentParticipations: [], ...instructorExercise } as Exercise });
            return comp.instructorActionItems().map((item) => item.routerLink.replace('/course-management/1/', ''));
        };

        it('should offer nothing to a student', () => {
            expect(actionsOf({ type: ExerciseType.TEXT })).toEqual([]);
        });

        it('should offer a tutor to see the exercise and its participations', () => {
            expect(actionsOf({ type: ExerciseType.TEXT, isAtLeastTutor: true })).toEqual(['text-exercises/5/', 'text-exercises/5/participations']);
        });

        it('should offer a tutor the preview and the solution of a quiz', () => {
            expect(actionsOf({ type: ExerciseType.QUIZ, isAtLeastTutor: true })).toEqual([
                'quiz-exercises/5/',
                'quiz-exercises/5/participations',
                'quiz-exercises/5/preview',
                'quiz-exercises/5/solution',
            ]);
        });

        it('should offer an editor the grading of a programming exercise and the statistics of a modeling exercise', () => {
            expect(actionsOf({ type: ExerciseType.PROGRAMMING, isAtLeastEditor: true })).toEqual(['programming-exercises/5/grading/test-cases']);
            expect(actionsOf({ type: ExerciseType.MODELING, isAtLeastEditor: true })).toEqual(['modeling-exercises/5/exercise-statistics']);
        });

        it('should offer an editor to edit a quiz that did not start and an instructor to re-evaluate a quiz that is open for practice', () => {
            expect(actionsOf({ type: ExerciseType.QUIZ, isAtLeastEditor: true }, QuizStatus.INVISIBLE)).toEqual(['quiz-exercises/5/quiz-point-statistic', 'quiz-exercises/5/edit']);
            expect(actionsOf({ type: ExerciseType.QUIZ, isAtLeastEditor: true, isAtLeastInstructor: true }, QuizStatus.OPEN_FOR_PRACTICE)).toEqual([
                'quiz-exercises/5/quiz-point-statistic',
                'quiz-exercises/5/re-evaluate',
            ]);
        });
    });
});
