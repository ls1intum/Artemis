import { By } from '@angular/platform-browser';
import { MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { ActivatedRoute, Router, RouterModule, convertToParamMap } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse, HttpHeaders, HttpResponse, provideHttpClient } from '@angular/common/http';
import { CollapsableAssessmentInstructionsComponent } from 'app/assessment/manage/assessment-instructions/collapsable-assessment-instructions/collapsable-assessment-instructions.component';
import { TutorLeaderboardComponent } from 'app/exercise/dashboards/tutor-leaderboard/tutor-leaderboard.component';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { HeaderExercisePageWithDetailsComponent } from 'app/exercise/exercise-headers/with-details/header-exercise-page-with-details.component';
import { DueDateStat } from 'app/assessment/shared/assessment-dashboard/due-date-stat.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ModelingEditorComponent } from 'app/modeling/shared/modeling-editor/modeling-editor.component';
import { ModelingSubmissionService } from 'app/modeling/overview/modeling-submission/modeling-submission.service';
import { TutorParticipationStatus } from 'app/exercise/shared/entities/participation/tutor-participation.model';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { StructuredGradingInstructionsAssessmentLayoutComponent } from 'app/assessment/manage/structured-grading-instructions-assessment-layout/structured-grading-instructions-assessment-layout.component';
import { StatsForDashboard } from 'app/assessment/shared/assessment-dashboard/stats-for-dashboard.model';
import { TextSubmissionService } from 'app/text/overview/service/text-submission.service';
import { FileUploadSubmissionService } from 'app/fileupload/overview/file-upload-submission.service';
import { FileUploadSubmission } from 'app/fileupload/shared/entities/file-upload-submission.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { ProgrammingSubmissionService } from 'app/programming/shared/services/programming-submission.service';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { Complaint, ComplaintType } from 'app/assessment/shared/entities/complaint.model';
import { Language } from 'app/course/shared/entities/course.model';
import { Submission, getSubmissionResultByCorrectionRound } from 'app/exercise/shared/entities/submission/submission.model';
import { Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { SubmissionService, SubmissionWithComplaintDTO } from 'app/exercise/submission/submission.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ResultComponent } from 'app/exercise/result/result.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ProgrammingExerciseInstructionComponent } from 'app/programming/shared/instructions-render/programming-exercise-instruction.component';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { ExtensionPointDirective } from 'app/foundation/extension-point/extension-point.directive';
import { MockHasAnyAuthorityDirective } from 'test/helpers/mocks/directive/mock-has-any-authority.directive';
import { AssessmentWarningComponent } from 'app/assessment/manage/assessment-warning/assessment-warning.component';
import { ComplaintService } from 'app/assessment/shared/services/complaint.service';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { ArtemisNavigationUtilService, getLinkToSubmissionAssessment } from 'app/foundation/util/navigation.utils';
import { MockTranslateValuesDirective } from 'test/helpers/mocks/directive/mock-translate-values.directive';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { SortService } from 'app/foundation/service/sort.service';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { AccountService } from 'app/core/auth/account.service';
import { TranslateService } from '@ngx-translate/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { User } from 'app/account/user/user.model';
import { TutorLeaderboardElement } from 'app/exercise/dashboards/tutor-leaderboard/tutor-leaderboard.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ExerciseAssessmentDashboardComponent } from 'app/assessment/shared/assessment-dashboard/exercise-dashboard/exercise-assessment-dashboard.component';
import type { TutorParticipation } from 'app/openapi/model/tutor-participation';
import { InfoPanelComponent } from 'app/assessment/shared/info-panel/info-panel.component';
import { SecondCorrectionEnableButtonComponent } from 'app/assessment/shared/assessment-dashboard/exercise-dashboard/second-correction-button/second-correction-enable-button.component';
import { LanguageTableCellComponent } from 'app/assessment/shared/assessment-dashboard/exercise-dashboard/language-table-cell/language-table-cell.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';
import dayjs from 'dayjs/esm';
import { ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING } from 'app/assessment/shared/util/assessment-availability.util';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { AssessmentQueueTeam } from 'app/exercise/team/team-api.mapper';
import { TeamService } from 'app/exercise/team/team.service';

describe('ExerciseAssessmentDashboardComponent', () => {
    let comp: ExerciseAssessmentDashboardComponent;
    let fixture: ComponentFixture<ExerciseAssessmentDashboardComponent>;

    let modelingSubmissionService: ModelingSubmissionService;
    let modelingSubmissionStubWithAssessment: MockInstance;
    let modelingSubmissionStubWithoutAssessment: MockInstance;

    let textSubmissionService: TextSubmissionService;
    let textSubmissionStubWithAssessment: MockInstance;
    let textSubmissionStubWithoutAssessment: MockInstance;

    let fileUploadSubmissionService: FileUploadSubmissionService;
    let fileUploadSubmissionStubWithAssessment: MockInstance;
    let fileUploadSubmissionStubWithoutAssessment: MockInstance;

    let programmingSubmissionService: ProgrammingSubmissionService;
    let programmingSubmissionStubWithAssessment: MockInstance;
    let programmingSubmissionStubWithoutAssessment: MockInstance;

    let exerciseService: ExerciseService;
    let exerciseServiceGetForTutorsStub: MockInstance;
    let exerciseServiceGetStatsForTutorsStub: MockInstance;

    let accountService: AccountService;

    let submissionService: SubmissionService;
    let teamService: TeamService;

    // The correction round is stated explicitly rather than implied by the position in the results array.
    const result1 = { id: 11, correctionRound: 0 } as Result;
    const result2 = { id: 12, correctionRound: 1 } as Result;
    const exam = { id: 13, numberOfCorrectionRoundsInExam: 2 } as Exam;
    const exerciseGroup = { id: 14, exam } as ExerciseGroup;

    const exercise = {
        id: 15,
        exerciseGroup,
        tutorParticipations: [{ status: TutorParticipationStatus.TRAINED }],
        secondCorrectionEnabled: false,
    } as ProgrammingExercise;
    const programmingExercise = {
        id: 16,
        exerciseGroup,
        type: ExerciseType.PROGRAMMING,
        tutorParticipations: [{ status: TutorParticipationStatus.TRAINED }],
        secondCorrectionEnabled: false,
    } as ProgrammingExercise;
    const programmingExerciseWithAutomaticAssessment = {
        id: 16,
        exerciseGroup,
        type: ExerciseType.PROGRAMMING,
        tutorParticipations: [{ status: TutorParticipationStatus.TRAINED }],
        secondCorrectionEnabled: false,
        assessmentType: AssessmentType.AUTOMATIC,
        allowComplaintsForAutomaticAssessments: true,
    } as ProgrammingExercise;
    const modelingExercise = {
        id: 17,
        exerciseGroup,
        type: ExerciseType.MODELING,
        tutorParticipations: [{ status: TutorParticipationStatus.TRAINED }],
        exampleSolutionModel: '{"version": "3.0.0", "elements": {}, "relationships": {}}',
        exampleSolutionExplanation: 'explanation',
    } as ModelingExercise;
    const textExercise = {
        id: 18,
        exerciseGroup,
        type: ExerciseType.TEXT,
        tutorParticipations: [{ status: TutorParticipationStatus.TRAINED }],
        secondCorrectionEnabled: false,
        exampleSubmissions: [
            { id: 1, usedForTutorial: false },
            { id: 2, usedForTutorial: true },
        ],
    } as TextExercise;
    const fileUploadExercise = {
        id: 19,
        exerciseGroup,
        type: ExerciseType.FILE_UPLOAD,
        tutorParticipations: [{ status: TutorParticipationStatus.TRAINED }],
        secondCorrectionEnabled: false,
    } as FileUploadExercise;

    const participation = { id: 20, submissions: [] } as Participation;

    const modelingSubmission = { id: 21 } as ModelingSubmission;
    const fileUploadSubmission = { id: 22 } as FileUploadSubmission;
    const textSubmission = { id: 23, submissionExerciseType: SubmissionExerciseType.TEXT, language: Language.ENGLISH } as TextSubmission;
    const programmingSubmission = { id: 24 } as ProgrammingSubmission;

    const modelingSubmissionAssessed = { id: 25, results: [result1, result2], participation } as ModelingSubmission;
    const fileUploadSubmissionAssessed = { id: 26, results: [result1, result2], participation } as FileUploadSubmission;
    const textSubmissionAssessed = {
        id: 27,
        submissionExerciseType: SubmissionExerciseType.TEXT,
        language: Language.GERMAN,
        results: [result1, result2],
        participation,
    } as TextSubmission;
    const programmingSubmissionAssessed = { id: 28, results: [result1, result2], participation } as ProgrammingSubmission;

    const numberOfAssessmentsOfCorrectionRounds = [
        { inTime: 1, late: 1 },
        { inTime: 8, late: 0 },
    ];
    const numberOfLockedAssessmentByOtherTutorsOfCorrectionRound = [
        { inTime: 2, late: 0 },
        { inTime: 7, late: 0 },
    ];
    const stats = {
        numberOfSubmissions: { inTime: 12, late: 5 },
        totalNumberOfAssessments: 9,
        numberOfAssessmentsOfCorrectionRounds,
        numberOfLockedAssessmentByOtherTutorsOfCorrectionRound,
    } as StatsForDashboard;

    const submissionWithComplaintDTO = {
        submission: {
            id: 23,
            results: [result1],
        },
        complaint: {
            result: result1,
        },
    } as SubmissionWithComplaintDTO;
    const lockLimitErrorResponse = new HttpErrorResponse({ error: { errorKey: 'lockedSubmissionsLimitReached' } });

    let navigateSpy: MockInstance;
    const route = {
        snapshot: {
            paramMap: convertToParamMap({
                courseId: 1,
                examId: 2,
                exerciseId: modelingExercise.id!,
            }),
        },
    } as any as ActivatedRoute;
    const imports = [
        RouterModule.forRoot([]),
        ExerciseAssessmentDashboardComponent,
        FaIconComponent,
        MockComponent(TutorLeaderboardComponent),
        MockComponent(HeaderExercisePageWithDetailsComponent),
        MockComponent(InfoPanelComponent),
        MockComponent(ModelingEditorComponent),
        MockComponent(SecondCorrectionEnableButtonComponent),
        MockComponent(CollapsableAssessmentInstructionsComponent),
        MockComponent(StructuredGradingInstructionsAssessmentLayoutComponent),
        MockComponent(LanguageTableCellComponent),
        MockComponent(ProgrammingExerciseInstructionComponent),
        MockComponent(ButtonComponent),
        MockComponent(ResultComponent),
        MockDirective(ExtensionPointDirective),
        MockHasAnyAuthorityDirective,
        MockTranslateValuesDirective,
        MockComponent(AssessmentWarningComponent),
        MockPipe(ArtemisDatePipe),
        MockPipe(ArtemisTranslatePipe, (key) => key ?? ''),
    ];

    const providers = [
        { provide: TranslateService, useClass: MockTranslateService },
        { provide: AccountService, useClass: MockAccountService },
        { provide: ActivatedRoute, useValue: route },
        LocalStorageService,
        SessionStorageService,
        { provide: ProfileService, useClass: MockProfileService },
        MockProvider(ExerciseService),
        MockProvider(AlertService),
        MockProvider(ArtemisMarkdownService),
        MockProvider(ComplaintService),
        MockProvider(ArtemisDatePipe),
        MockProvider(SortService),
        MockProvider(ArtemisNavigationUtilService),
        { provide: TumAetUiDialogService, useClass: MockDialogService },
        provideHttpClient(),
        provideHttpClientTesting(),
    ];

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports,
            providers,
        })
            .overrideComponent(ExerciseAssessmentDashboardComponent, {
                remove: { imports: [TutorLeaderboardComponent, CollapsableAssessmentInstructionsComponent, ModelingEditorComponent] },
                add: {
                    imports: [MockComponent(TutorLeaderboardComponent), MockComponent(CollapsableAssessmentInstructionsComponent), MockComponent(ModelingEditorComponent)],
                },
            })
            .compileComponents();
        fixture = TestBed.createComponent(ExerciseAssessmentDashboardComponent);
        comp = fixture.componentInstance;
        modelingSubmissionService = TestBed.inject(ModelingSubmissionService);
        textSubmissionService = TestBed.inject(TextSubmissionService);
        fileUploadSubmissionService = TestBed.inject(FileUploadSubmissionService);
        exerciseService = TestBed.inject(ExerciseService);
        programmingSubmissionService = TestBed.inject(ProgrammingSubmissionService);
        submissionService = TestBed.inject(SubmissionService);
        teamService = TestBed.inject(TeamService);
        vi.spyOn(teamService, 'findAssessmentQueueTeams').mockReturnValue(of([]));
        vi.spyOn(submissionService, 'getSubmissionsWithComplaintsForTutor').mockReturnValue(of(new HttpResponse({ body: [] })));
        const router = fixture.debugElement.injector.get(Router);
        navigateSpy = vi.spyOn(router, 'navigate').mockImplementation(() => Promise.resolve(true));
        exerciseServiceGetForTutorsStub = vi.spyOn(exerciseService, 'getForTutors');
        exerciseServiceGetStatsForTutorsStub = vi.spyOn(exerciseService, 'getStatsForTutors');
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: modelingExercise, headers: new HttpHeaders() })));
        exerciseServiceGetStatsForTutorsStub.mockReturnValue(of(new HttpResponse({ body: stats, headers: new HttpHeaders() })));
        comp.exerciseId.set(modelingExercise.id!);
        modelingSubmissionStubWithoutAssessment = vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment');
        modelingSubmissionStubWithAssessment = vi.spyOn(modelingSubmissionService, 'getMyAssessedSubmissions');
        textSubmissionStubWithoutAssessment = vi.spyOn(textSubmissionService, 'getSubmissionWithoutAssessment');
        textSubmissionStubWithAssessment = vi.spyOn(textSubmissionService, 'getMyAssessedSubmissions');
        fileUploadSubmissionStubWithoutAssessment = vi.spyOn(fileUploadSubmissionService, 'getSubmissionWithoutAssessment');
        fileUploadSubmissionStubWithAssessment = vi.spyOn(fileUploadSubmissionService, 'getMyAssessedSubmissions');
        programmingSubmissionStubWithoutAssessment = vi.spyOn(programmingSubmissionService, 'getSubmissionWithoutAssessment');
        programmingSubmissionStubWithAssessment = vi.spyOn(programmingSubmissionService, 'getSubmissions');
        textSubmissionStubWithoutAssessment.mockReturnValue(of(textSubmission));
        textSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [textSubmissionAssessed], headers: new HttpHeaders() })));
        fileUploadSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [fileUploadSubmissionAssessed], headers: new HttpHeaders() })));
        fileUploadSubmissionStubWithoutAssessment.mockReturnValue(of(fileUploadSubmission));
        programmingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [programmingSubmissionAssessed], headers: new HttpHeaders() })));
        programmingSubmissionStubWithoutAssessment.mockReturnValue(of(programmingSubmission));
        modelingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [modelingSubmissionAssessed], headers: new HttpHeaders() })));
        modelingSubmissionStubWithoutAssessment.mockReturnValue(of(modelingSubmission));
        comp.submissionsWithComplaints.set([submissionWithComplaintDTO]);
        accountService = TestBed.inject(AccountService);
        vi.spyOn(accountService, 'isAtLeastInstructorForExercise').mockReturnValue(false);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it.each([false, true])('chooses the complaint queue from known exercise roles, instructor=%s', (isInstructor) => {
        accountService.userIdentity.set({ id: 10, login: isInstructor ? 'instructor1' : 'tutor1' } as User);
        vi.spyOn(accountService, 'isAtLeastInstructorForExercise').mockReturnValue(isInstructor);
        comp.ngOnInit();
        if (isInstructor) {
            const req = TestBed.inject(HttpTestingController).expectOne(`api/exercise/exercises/${modelingExercise.id}/submissions-with-complaints/for-instructor`);
            expect(req.request.method).toBe('GET');
            req.flush([]);
            expect(submissionService.getSubmissionsWithComplaintsForTutor).not.toHaveBeenCalled();
        } else {
            expect(submissionService.getSubmissionsWithComplaintsForTutor).toHaveBeenCalledExactlyOnceWith(modelingExercise.id);
        }
    });

    it('should separate course assessment states and keep exam remaining slots independent of locks', () => {
        comp.numberOfSubmissions.set(Object.assign(new DueDateStat(), { inTime: 4, late: 1 }));
        comp.totalNumberOfAssessments.set(2);
        comp.statsForDashboard.set(Object.assign(new StatsForDashboard(), { totalNumberOfAssessmentLocks: 1 }));
        expect([comp.completedAssessments(), comp.inProgressAssessments(), comp.openAssessments()]).toEqual([2, 1, 2]);

        comp.isExamMode.set(true);
        comp.numberOfAssessmentsOfCorrectionRounds.set([Object.assign(new DueDateStat(), { inTime: 2 }), new DueDateStat()]);
        comp.numberOfLockedAssessmentByOtherTutorsOfCorrectionRound.set([Object.assign(new DueDateStat(), { inTime: 1 }), new DueDateStat()]);
        expect(comp.totalAssessmentSlots()).toBe(10);
        expect(comp.openAssessments()).toBe(8);
    });

    it.each([undefined, TutorParticipationStatus.NOT_PARTICIPATED])('should not show the instructions panel before participation is known (%s)', (status) => {
        fixture.detectChanges();
        comp.tutorParticipationStatus.set(status!);
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.directive(CollapsableAssessmentInstructionsComponent))).toBeNull();
    });

    it.each([TutorParticipationStatus.REVIEWED_INSTRUCTIONS, TutorParticipationStatus.TRAINED, TutorParticipationStatus.COMPLETED])(
        'should keep the instructions checkmark visible when expanded with status %s',
        (status) => {
            fixture.detectChanges();
            comp.tutorParticipationStatus.set(status);
            fixture.detectChanges();
            const instructions = fixture.debugElement.query(By.directive(CollapsableAssessmentInstructionsComponent)).componentInstance;
            expect(instructions.showReadCheckmark()).toBe(true);

            comp.assessmentInstructionsCollapsed.set(false);
            fixture.detectChanges();
            expect(instructions.showReadCheckmark()).toBe(true);
        },
    );

    it.each([TutorParticipationStatus.NOT_PARTICIPATED, TutorParticipationStatus.TRAINED])('should keep test-run instructions available with participation status %s', (status) => {
        fixture.detectChanges();
        comp.isTestRun.set(true);
        comp.tutorParticipationStatus.set(status);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="test-run-instructions"]')).not.toBeNull();
    });

    it('should ignore exam assessment locks when counting remaining work', () => {
        comp.isExamMode.set(true);
        comp.numberOfSubmissions.set(Object.assign(new DueDateStat(), { inTime: 2 }));
        comp.numberOfAssessmentsOfCorrectionRounds.set([new DueDateStat()]);
        comp.numberOfLockedAssessmentByOtherTutorsOfCorrectionRound.set([new DueDateStat()]);
        comp.statsForDashboard.set(Object.assign(new StatsForDashboard(), { totalNumberOfAssessmentLocks: 1 }));
        expect(comp.inProgressAssessments()).toBe(0);
        expect(comp.openAssessments()).toBe(2);

        comp.statsForDashboard.set(Object.assign(new StatsForDashboard(), { totalNumberOfAssessmentLocks: 2 }));
        comp.numberOfLockedAssessmentByOtherTutorsOfCorrectionRound.set([Object.assign(new DueDateStat(), { inTime: 1 })]);
        expect(comp.inProgressAssessments()).toBe(0);
        expect(comp.openAssessments()).toBe(2);
    });

    it.each([false, true])('should show the in-progress category only for ordinary exercises (exam=%s)', (examMode) => {
        fixture.detectChanges();
        comp.isExamMode.set(examMode);
        comp.numberOfSubmissions.set(Object.assign(new DueDateStat(), { inTime: 2 }));
        comp.numberOfAssessmentsOfCorrectionRounds.set([new DueDateStat()]);
        comp.statsForDashboard.set(Object.assign(new StatsForDashboard(), { totalNumberOfAssessmentLocks: 1 }));
        fixture.detectChanges();

        const progress: HTMLElement = fixture.nativeElement.querySelector('[data-testid="exercise-assessment-progress"]');
        expect(progress.querySelector('[jhiTranslate="artemisApp.assessmentDashboard.inProgress"]') !== null).toBe(!examMode);
        expect(progress.querySelector('[jhiTranslate="artemisApp.assessmentDashboard.remaining"]') !== null).toBe(examMode);
        expect(progress.querySelector('[jhiTranslate="artemisApp.assessmentDashboard.open"]') !== null).toBe(!examMode);
    });

    it('should render completed correction rounds in the exam assessment information row', () => {
        fixture.detectChanges();
        comp.isExamMode.set(true);
        comp.totalNumberOfAssessments.set(5);
        comp.numberOfAssessmentsOfCorrectionRounds.set([Object.assign(new DueDateStat(), { inTime: 5 }), Object.assign(new DueDateStat(), { inTime: 5 })]);
        fixture.detectChanges();
        const total = fixture.nativeElement.querySelector('[data-testid="exercise-assessments-row"] td');
        expect(total.textContent.trim()).toBe('10');
        comp.isExamMode.set(false);
        fixture.detectChanges();
        expect(total.textContent.trim()).toBe('5');
    });

    it('should show fully completed progress for a two-round exam', () => {
        comp.isExamMode.set(true);
        comp.numberOfSubmissions.set(Object.assign(new DueDateStat(), { inTime: 5 }));
        comp.totalNumberOfAssessments.set(5);
        comp.numberOfAssessmentsOfCorrectionRounds.set([Object.assign(new DueDateStat(), { inTime: 5 }), Object.assign(new DueDateStat(), { inTime: 5 })]);
        expect(comp.totalAssessmentSlots()).toBe(10);
        expect(comp.completedAssessments()).toBe(10);
        expect(comp.openAssessments()).toBe(0);
    });

    it('should keep progress bounded for empty and fully locked exercises', () => {
        comp.numberOfSubmissions.set(Object.assign(new DueDateStat(), { inTime: 2 }));
        comp.statsForDashboard.set(Object.assign(new StatsForDashboard(), { totalNumberOfAssessmentLocks: 5 }));
        expect(comp.inProgressAssessments()).toBe(2);
        expect(comp.openAssessments()).toBe(0);
    });

    it('should initialize', () => {
        const user = { id: 10, login: 'tutor1' } as User;
        accountService.userIdentity.set(user);
        fixture.detectChanges();

        expect(comp.courseId()).toBe(1);
        expect(comp.examId).toBe(2);
        expect(comp.exerciseId()).toBe(modelingExercise.id);

        expect(comp.tutor()).toEqual(user);
    });

    it.each([
        [false, 'artemisApp.exerciseAssessmentDashboard.yourTeams'],
        [true, 'artemisApp.exerciseAssessmentDashboard.allTeams'],
    ])('shows the correct team queue and links team names to details, instructor=%s', (isInstructor, title) => {
        const teamExercise = { ...modelingExercise, exerciseGroup: undefined, teamMode: true, isAtLeastInstructor: isInstructor } as ModelingExercise;
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: teamExercise, headers: new HttpHeaders() })));
        vi.spyOn(teamService, 'findAssessmentQueueTeams').mockReturnValue(
            of([
                { participationId: 42, id: 32, shortName: 'team-a', submission: { id: 43, participation: { id: 42 }, submissionDate: dayjs() } as Submission },
                { participationId: 44, id: 33, shortName: 'team-b', submission: { id: 45, participation: { id: 44 }, submissionDate: dayjs() } as Submission },
                {
                    participationId: 46,
                    id: 34,
                    shortName: 'team-c',
                    submission: {
                        id: 47,
                        participation: { id: 46 },
                        submissionDate: dayjs(),
                        results: [{ id: 48, correctionRound: 0, assessmentType: AssessmentType.MANUAL, assessor: { id: 12, login: 'other-tutor' } }],
                    } as Submission,
                },
            ]),
        );
        accountService.userIdentity.set({ id: 10, login: isInstructor ? 'instructor1' : 'tutor1' } as User);
        fixture.detectChanges();
        comp.tutorParticipationStatus.set(TutorParticipationStatus.TRAINED);
        comp.numberOfAssessmentsOfCorrectionRounds.update((rounds) => rounds.slice(0, 1));
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="assessment-queue-title"]').textContent.trim()).toBe(title);
        const teamLink = fixture.nativeElement.querySelector('[data-testid="assessment-queue-team"]') as HTMLAnchorElement;
        expect(teamLink.textContent.trim()).toBe('team-a');
        expect(teamLink.getAttribute('href')).toBe('/course-management/1/exercises/17/teams/32');
        const startLinks = [...fixture.nativeElement.querySelectorAll('[data-testid="start-new-assessment"]')] as HTMLAnchorElement[];
        expect(startLinks).toHaveLength(2);
        expect(startLinks[0].getAttribute('href')).toContain('/submissions/43/assessment');
        expect(startLinks[1].getAttribute('href')).toContain('/submissions/45/assessment');
        // only instructors may continue a draft that another tutor holds
        const continueLink = fixture.nativeElement.querySelector('#continue-assessment') as HTMLAnchorElement | null;
        if (isInstructor) {
            expect(continueLink!.getAttribute('href')).toContain('/submissions/47/assessment');
        } else {
            expect(continueLink).toBeNull();
        }
        expect(fixture.nativeElement.querySelector('[data-testid="assessment-queue-assessor"]').textContent).toContain('other-tutor');
        expect(modelingSubmissionStubWithoutAssessment).not.toHaveBeenCalled();
    });

    it.each(['failure', 'empty', 'replacement'])('keeps the team queue snapshot during refresh: %s', (outcome) => {
        const exercise = deepClone(modelingExercise);
        exercise.exerciseGroup = undefined;
        exercise.teamMode = true;
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: exercise })));
        const teams: AssessmentQueueTeam[] = [
            { participationId: 42, id: 32, shortName: 'team-a', submission: { id: 43, participation: { id: 42 } } },
            {
                participationId: 44,
                id: 33,
                shortName: 'team-b',
                submission: { id: 45, participation: { id: 44 }, results: [{ id: 46, correctionRound: 0, assessmentType: AssessmentType.MANUAL }] },
            },
        ];
        const queueSpy = vi.mocked(teamService.findAssessmentQueueTeams).mockReturnValue(of(teams));
        comp.loadAll();
        const knownTeams = comp.assessmentQueueTeams();
        const assessed = comp.assessedSubmissionsByRound();
        const unassessed = comp.teamUnassessedSubmissionsByRound();
        expect(assessed[0].map((submission) => submission.id)).toEqual([45]);
        expect(unassessed[0].map((submission) => submission.id)).toEqual([43]);

        const refresh = new Subject<AssessmentQueueTeam[]>();
        queueSpy.mockReturnValue(refresh);
        comp.loadAll();
        expect(comp.assessmentQueueTeams()).toBe(knownTeams);
        expect(comp.assessedSubmissionsByRound()).toBe(assessed);
        expect(comp.teamUnassessedSubmissionsByRound()).toBe(unassessed);

        if (outcome === 'failure') {
            const alertSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            refresh.error(new HttpErrorResponse({ status: 400, error: { detail: 'Queue refresh failed' } }));
            expect(alertSpy).toHaveBeenCalledWith('error.http.400');
            expect(comp.assessmentQueueTeams()).toBe(knownTeams);
            expect(comp.assessedSubmissionsByRound()).toBe(assessed);
            expect(comp.teamUnassessedSubmissionsByRound()).toBe(unassessed);
            queueSpy.mockReturnValue(of([]));
            comp.loadAll();
        } else {
            refresh.next(outcome === 'empty' ? [] : [teams[1]]);
            refresh.complete();
        }

        expect([...comp.assessmentQueueTeams().keys()]).toEqual(outcome === 'replacement' ? [44] : []);
        expect(comp.assessedSubmissionsByRound()[0].map((submission) => submission.id)).toEqual(outcome === 'replacement' ? [45] : []);
        expect(comp.teamUnassessedSubmissionsByRound()[0]).toEqual([]);
    });

    it.each(
        [ExerciseType.TEXT, ExerciseType.MODELING].flatMap((type) =>
            [
                [false, 12, false, 0],
                [false, 10, false, 1],
                [false, undefined, false, 1],
                [true, 12, false, 1],
                [false, 12, true, 0],
            ].map((row) => [type, ...row] as [ExerciseType, boolean, number | undefined, boolean, number]),
        ),
    )('matches team draft Continue and Open access: type=%s, instructor=%s, assessor=%s, completed=%s', (type, isInstructor, assessorId, completed, expectedLinks) => {
        const exercise = deepClone(modelingExercise) as TextExercise;
        exercise.type = type;
        exercise.teamMode = true;
        exercise.exerciseGroup = undefined;
        exercise.isAtLeastInstructor = isInstructor;
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: exercise, headers: new HttpHeaders() })));
        vi.spyOn(teamService, 'findAssessmentQueueTeams').mockReturnValue(
            of([
                {
                    participationId: 42,
                    id: 32,
                    shortName: 'team-a',
                    submission: {
                        id: 43,
                        participation: { id: 42 },
                        results: [
                            {
                                id: 44,
                                correctionRound: 0,
                                assessmentType: AssessmentType.MANUAL,
                                assessor: assessorId === undefined ? undefined : { id: assessorId, login: 'reviewer' },
                                completionDate: completed ? dayjs() : undefined,
                            },
                        ],
                    } as Submission,
                },
            ]),
        );
        accountService.userIdentity.set({ id: 10, login: 'tutor1' } as User);
        fixture.detectChanges();
        comp.tutorParticipationStatus.set(TutorParticipationStatus.TRAINED);
        comp.numberOfAssessmentsOfCorrectionRounds.update((rounds) => rounds.slice(0, 1));
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelectorAll('#continue-assessment')).toHaveLength(expectedLinks);
        // a draft that another user holds can still be opened to view it, except in the text editor, which refuses to load it
        const expectedOpenLinks = expectedLinks === 0 && (completed || type !== ExerciseType.TEXT) ? 1 : 0;
        expect(fixture.nativeElement.querySelectorAll('[data-testid="open-assessment"]')).toHaveLength(expectedOpenLinks);
        expect(!!fixture.nativeElement.querySelector('[data-testid="assessment-queue-assessor"]')).toBe(assessorId !== undefined);
    });

    it('should hide the complaint links when the course has complaints disabled', () => {
        accountService.userIdentity.set({ id: 10, login: 'tutor1' } as User);
        exerciseServiceGetStatsForTutorsStub.mockReturnValue(
            of(new HttpResponse({ body: { ...stats, complaintsEnabled: false } as StatsForDashboard, headers: new HttpHeaders() })),
        );

        fixture.detectChanges();

        expect(comp.complaintsEnabled()).toBe(false);
        expect(fixture.nativeElement.querySelector('[data-testid="exercise-complaints-total"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="exercise-complaints-tutor"]')).toBeNull();
    });

    it('should show the complaint links when the course has complaints enabled', () => {
        accountService.userIdentity.set({ id: 10, login: 'tutor1' } as User);
        exerciseServiceGetStatsForTutorsStub.mockReturnValue(
            of(new HttpResponse({ body: { ...stats, complaintsEnabled: true } as StatsForDashboard, headers: new HttpHeaders() })),
        );

        const instructorExercise = deepClone(modelingExercise);
        instructorExercise.isAtLeastInstructor = true;
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: instructorExercise })));
        fixture.detectChanges();

        expect(comp.complaintsEnabled()).toBe(true);
        const totalLink = fixture.nativeElement.querySelector('[data-testid="exercise-complaints-total"]') as HTMLAnchorElement;
        const tutorLink = fixture.nativeElement.querySelector('[data-testid="exercise-complaints-tutor"]') as HTMLAnchorElement;
        expect(totalLink.getAttribute('href')).toBe('/course-management/1/modeling-exercises/17/complaints');
        expect(tutorLink.getAttribute('href')).toBe('/course-management/1/modeling-exercises/17/complaints?tutorId=10');
    });

    it.each([
        ['while submissions are listed', true],
        ['when no submission is listed', false],
    ])('should point tutors of a team exercise to the teams page of the exercise once, %s', (_situation, hasSubmissions) => {
        // The teams page is a second way to start an assessment, so the link must not depend on whether the team queue lists submissions.
        accountService.userIdentity.set({ id: 10, login: 'tutor1' } as User);
        const teamExercise = { ...modelingExercise, teamMode: true } as ModelingExercise;
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: teamExercise, headers: new HttpHeaders() })));
        if (hasSubmissions) {
            vi.mocked(teamService.findAssessmentQueueTeams).mockReturnValue(
                of([{ participationId: 42, id: 32, shortName: 'team-a', submission: { id: 43, participation: { id: 42 }, submissionDate: dayjs() } as Submission }]),
            );
        }
        comp.exerciseId.set(teamExercise.id!);
        fixture.detectChanges();
        expect(comp.showSubmissionsForRound(0)).toBe(hasSubmissions);

        // one link in total, even though the dashboard renders one block per correction round
        const teamPagesLinks = fixture.nativeElement.querySelectorAll('[data-testid="team-pages-link"]');
        expect(teamPagesLinks).toHaveLength(1);
        expect(teamPagesLinks[0].getAttribute('href')).toBe(`/course-management/${comp.courseId()}/exercises/${teamExercise.id}/teams`);
        expect(teamPagesLinks[0].closest('tumaet-ui-message')?.getAttribute('severity')).toBe('info');
        expect(fixture.nativeElement.querySelector('[data-testid="team-pages-hint"]').textContent).not.toContain('BeforeInstructions');
    });

    it.each([
        ['an instructor, who assesses teams without starting a participation', true, 1],
        ['a tutor, who first has to start the participation', false, 0],
    ])('should handle the teams link of a team exercise for %s that has not participated yet', (_role, isAtLeastInstructor, expectedLinks) => {
        accountService.userIdentity.set({ id: 10, login: 'tutor1' } as User);
        const teamExercise = {
            ...modelingExercise,
            teamMode: true,
            isAtLeastInstructor,
            tutorParticipations: [{ status: TutorParticipationStatus.NOT_PARTICIPATED }],
        } as ModelingExercise;
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: teamExercise, headers: new HttpHeaders() })));
        comp.exerciseId.set(teamExercise.id!);

        fixture.detectChanges();

        expect(comp.tutorParticipationStatus()).toBe(TutorParticipationStatus.NOT_PARTICIPATED);
        expect(fixture.nativeElement.querySelectorAll('[data-testid="team-pages-link"]')).toHaveLength(expectedLinks);
        if (expectedLinks) {
            // the queue is only shown after the instructions are confirmed, so the note must not point below
            expect(fixture.nativeElement.querySelector('[data-testid="team-pages-hint"]').textContent).toContain(
                'artemisApp.exerciseAssessmentDashboard.startAssessmentFromTeamPagesBeforeInstructions',
            );
        }
    });

    it('should not point tutors of an individual exercise to a teams page', () => {
        accountService.userIdentity.set({ id: 10, login: 'tutor1' } as User);

        fixture.detectChanges();

        expect(comp.exercise().teamMode).toBeFalsy();
        expect(fixture.nativeElement.querySelector('[data-testid="team-pages-hint"]')).toBeNull();
    });

    it.each([
        [AssessmentType.SEMI_AUTOMATIC, true, undefined],
        [AssessmentType.AUTOMATIC, false, 'artemisApp.assessmentUpload.notPossible.automaticAssessment'],
    ])('should enable the manual assessment upload only when %s allows it', (assessmentType, expectedEnabled, expectedReason) => {
        // The upload creates and overwrites manual assessments, so it is allowed under the same condition the assessment editor is. It stays visible when it is not allowed,
        // with the reason, rather than disappearing without explanation.
        setUpProgrammingExerciseForUpload({ assessmentType, dueDate: dayjs().subtract(1, 'day') });

        fixture.detectChanges();

        expect(comp.canOfferManualAssessmentUpload()).toBe(true);
        expect(comp.canUploadManualAssessments()).toBe(expectedEnabled);
        expect(comp.manualAssessmentUploadDisabledReason()).toBe(expectedReason);
        expect(fixture.nativeElement.querySelector('[data-testid="open-assessment-upload"]')).not.toBeNull();
    });

    it('should disable the manual assessment upload until the due date has passed, naming that reason', () => {
        setUpProgrammingExerciseForUpload({ assessmentType: AssessmentType.SEMI_AUTOMATIC, dueDate: dayjs().add(1, 'day') });

        fixture.detectChanges();

        expect(comp.canUploadManualAssessments()).toBe(false);
        expect(comp.manualAssessmentUploadDisabledReason()).toBe('artemisApp.assessmentUpload.notPossible.beforeDueDate');
    });

    it('should not open the upload dialog when the upload is not allowed', () => {
        // The disabled button is the only way in, but re-enabling it in the browser must not open a dialog the server would reject anyway.
        setUpProgrammingExerciseForUpload({ assessmentType: AssessmentType.AUTOMATIC, dueDate: dayjs().subtract(1, 'day') });
        fixture.detectChanges();

        comp.openAssessmentUpload();

        expect(comp['uploadDialogVisible']()).toBe(false);
    });

    function setUpProgrammingExerciseForUpload(overrides: Partial<ProgrammingExercise>): void {
        const exerciseForUpload = { ...programmingExercise, isAtLeastInstructor: true, ...overrides } as ProgrammingExercise;
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: exerciseForUpload, headers: new HttpHeaders() })));
        comp.exerciseId.set(exerciseForUpload.id!);
    }

    it('should open the manual assessment upload dialog', () => {
        setUpProgrammingExerciseForUpload({ assessmentType: AssessmentType.SEMI_AUTOMATIC, dueDate: dayjs().subtract(1, 'day') });
        fixture.detectChanges();
        expect(comp['uploadDialogVisible']()).toBe(false);

        comp.openAssessmentUpload();

        expect(comp['uploadDialogVisible']()).toBe(true);
    });

    it('should reload the dashboard data after manual assessments were uploaded', () => {
        const loadAllSpy = vi.spyOn(comp, 'loadAll').mockImplementation(() => {});

        comp.onAssessmentsUploaded();

        expect(loadAllSpy).toHaveBeenCalledOnce();
    });

    it('should initialize with tutor leaderboard entry', () => {
        const tutor = { id: 10, login: 'tutor1' } as User;
        accountService.userIdentity.set(tutor);
        const tutorLeaderBoardEntry = {
            userId: tutor.id!,
            numberOfAssessments: 3,
            numberOfTutorComplaints: 2,
            numberOfTutorMoreFeedbackRequests: 1,
            numberOfTutorRatings: 4,
        } as TutorLeaderboardElement;

        const statsWithTutor = {
            ...stats,
            tutorLeaderboardEntries: [tutorLeaderBoardEntry],
        } as StatsForDashboard;

        exerciseServiceGetStatsForTutorsStub.mockReturnValue(of(new HttpResponse({ body: statsWithTutor, headers: new HttpHeaders() })));

        fixture.detectChanges();

        expect(comp.numberOfTutorAssessments()).toBe(tutorLeaderBoardEntry.numberOfAssessments);
        expect(comp.complaintsDashboardInfo().tutor).toBe(tutorLeaderBoardEntry.numberOfTutorComplaints);
        expect(comp.moreFeedbackRequestsDashboardInfo().tutor).toBe(tutorLeaderBoardEntry.numberOfTutorMoreFeedbackRequests);
        expect(comp.ratingsDashboardInfo().tutor).toBe(tutorLeaderBoardEntry.numberOfTutorRatings);
    });

    it('should set unassessedSubmission if lock limit is not reached', () => {
        modelingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [], headers: new HttpHeaders() })));

        comp.loadAll();

        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenCalledTimes(2);
        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenNthCalledWith(1, modelingExercise.id, undefined, 0);
        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenNthCalledWith(2, modelingExercise.id, undefined, 1);

        expect(comp.unassessedSubmissionByRound()[0]).toEqual(modelingSubmission);
        expect(comp.unassessedSubmissionByRound()[0]?.latestResult).toBeUndefined();
        expect(comp.submissionLockLimitReached()).toBe(false);
        expect(comp.assessedSubmissionsByRound()[0]).toHaveLength(0);
    });

    it('should not set unassessedSubmission if lock limit is reached', () => {
        modelingSubmissionStubWithoutAssessment.mockReturnValue(throwError(() => lockLimitErrorResponse));
        modelingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [], headers: new HttpHeaders() })));

        comp.loadAll();

        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenCalledTimes(2);
        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenNthCalledWith(1, modelingExercise.id, undefined, 0);
        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenNthCalledWith(2, modelingExercise.id, undefined, 1);

        expect(comp.unassessedSubmissionByRound()[1]).toBeUndefined();
        expect(comp.submissionLockLimitReached()).toBe(true);
        expect(comp.assessedSubmissionsByRound()[1]).toHaveLength(0);
    });

    it('should handle if no more submissions are assessable', () => {
        comp.unassessedSubmissionByRound.set([]);
        comp.unassessedSubmissionByRound.set([modelingSubmission, modelingSubmission]);

        modelingSubmissionStubWithoutAssessment.mockReturnValue(of(undefined));

        comp.loadAll();

        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenCalledTimes(2);
        expect(comp.unassessedSubmissionByRound()[0]).toBeUndefined();
        expect(comp.unassessedSubmissionByRound()[1]).toBeUndefined();
    });

    it('should handle generic error', () => {
        const error = { errorKey: 'mock', detail: 'Mock error' };
        const errorResponse = new HttpErrorResponse({ error });

        const alertService = TestBed.inject(AlertService);
        const alertServiceSpy = vi.spyOn(alertService, 'error');

        modelingSubmissionStubWithoutAssessment.mockReturnValue(throwError(() => errorResponse));
        modelingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [], headers: new HttpHeaders() })));

        comp.loadAll();

        expect(alertServiceSpy).toHaveBeenCalledTimes(2);
        expect(alertServiceSpy).toHaveBeenNthCalledWith(1, error.detail);
        expect(alertServiceSpy).toHaveBeenNthCalledWith(2, error.detail);
    });

    it('should have correct percentages calculated', () => {
        modelingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [], headers: new HttpHeaders() })));

        comp.loadAll();

        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenNthCalledWith(1, modelingExercise.id, undefined, 0);
        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenNthCalledWith(2, modelingExercise.id, undefined, 1);

        expect(comp.numberOfAssessmentsOfCorrectionRounds()[0].inTime).toBe(1);
        expect(comp.numberOfAssessmentsOfCorrectionRounds()[1].inTime).toBe(8);
        expect(comp.numberOfLockedAssessmentByOtherTutorsOfCorrectionRound()[0].inTime).toBe(2);
        expect(comp.numberOfLockedAssessmentByOtherTutorsOfCorrectionRound()[1].inTime).toBe(7);
        expect(comp.assessedSubmissionsByRound()[1]).toHaveLength(0);
    });

    it('should  set assessed Submission and latest result', () => {
        comp.loadAll();

        expect(modelingSubmissionStubWithoutAssessment).toHaveBeenCalledTimes(2);
        expect(comp.assessedSubmissionsByRound()[1]![0]).toEqual(modelingSubmissionAssessed);
        expect(comp.assessedSubmissionsByRound()[1]![0]?.participation!.submissions![0]).toEqual(comp.assessedSubmissionsByRound()[1]![0]);
        expect(comp.assessedSubmissionsByRound()[1]![0]?.latestResult).toEqual(result2);
    });

    it('reconnects an older manual result when a newer automatic result exists', () => {
        const manualResult = { id: 10, assessmentType: AssessmentType.MANUAL, correctionRound: 0 } as Result;
        const automaticResult = { id: 11, assessmentType: AssessmentType.AUTOMATIC } as Result;
        const submission = { id: 42, commitHash: 'abc123', results: [automaticResult, manualResult] } as ProgrammingSubmission;

        comp['reconnectEntities']([submission]);

        expect(submission.latestResult).toBe(automaticResult);
        expect(automaticResult.submission).toBe(submission);
        const roundResult = getSubmissionResultByCorrectionRound(submission, 0);
        expect(roundResult).toBe(manualResult);
        expect(roundResult?.submission).toBe(submission);
        expect((roundResult!.submission as ProgrammingSubmission).commitHash).toBe('abc123');
    });

    it('should set exam and stats properties', () => {
        expect(comp.exam()).toBeUndefined();

        comp.loadAll();
        expect(comp.exercise().id).toBe(modelingExercise.id);
        expect(comp.exam()).toEqual(exam);
        expect(comp.exam()?.numberOfCorrectionRoundsInExam).toBe(numberOfAssessmentsOfCorrectionRounds.length);
        expect(comp.numberOfAssessmentsOfCorrectionRounds()).toEqual(numberOfAssessmentsOfCorrectionRounds);
    });

    it('should explain how many submissions are open, locked by others and assessed by the tutor in the first round', () => {
        exerciseServiceGetStatsForTutorsStub.mockReturnValue(
            of(
                new HttpResponse({
                    body: {
                        ...stats,
                        numberOfSubmissions: { inTime: 10, late: 0 },
                        numberOfAssessmentsOfCorrectionRounds: [
                            { inTime: 10, late: 0 },
                            { inTime: 4, late: 0 },
                        ],
                        numberOfLockedAssessmentByOtherTutorsOfCorrectionRound: [
                            { inTime: 0, late: 0 },
                            { inTime: 3, late: 0 },
                        ],
                    } as StatsForDashboard,
                }),
            ),
        );

        comp.loadAll();

        expect(comp.notYetAssessed).toEqual([0, 6]);
        expect(comp.lockedSubmissionsByOtherTutor).toEqual([0, 3]);
        expect(comp.firstRoundAssessments()).toBe(3);
    });

    it('should calculateStatus DRAFT', () => {
        expect(modelingSubmission.latestResult).toBeUndefined();
        expect(comp.calculateSubmissionStatusIsDraft(modelingSubmission)).toBe(true);
    });

    it('should call hasBeenCompletedByTutor', () => {
        comp.exampleSubmissionsCompletedByTutor.set([{ id: 1 }, { id: 2 }]);
        expect(comp.hasBeenCompletedByTutor(1)).toBe(true);
    });

    it('counts completed submissions when the second correction round loads first', () => {
        const firstRound = new Subject<HttpResponse<ModelingSubmission[]>>();
        const secondSubmission = { id: 42, participation: {}, results: [{ correctionRound: 1, completionDate: dayjs() }] } as ModelingSubmission;
        modelingSubmissionStubWithAssessment.mockReturnValueOnce(firstRound).mockReturnValueOnce(of(new HttpResponse({ body: [secondSubmission] })));

        comp.loadAll();
        expect(comp.numberOfTutorAssessedSubmissions()).toBe(1);

        const firstSubmission = { id: 41, participation: {}, results: [{ correctionRound: 0, completionDate: dayjs() }] } as ModelingSubmission;
        firstRound.next(new HttpResponse({ body: [firstSubmission] }));
        expect(comp.numberOfTutorAssessedSubmissions()).toBe(2);
    });

    it('should count a completed submission only once across correction rounds', () => {
        const submission = {
            id: 42,
            results: [
                { correctionRound: 0, completionDate: dayjs() },
                { correctionRound: 1, completionDate: dayjs() },
            ],
        };
        comp.assessedSubmissionsByRound.set([[submission], [submission]]);
        comp.numberOfSubmissions.set({ total: 2, inTime: 2, late: 0 });
        expect(comp.numberOfTutorAssessedSubmissions()).toBe(1);
        expect(comp.tutorSubmissionPercentage()).toBe(50);
    });

    it.each([
        { assessmentType: AssessmentType.AUTOMATIC, expected: [5, 3, 2] },
        { assessmentType: AssessmentType.SEMI_AUTOMATIC, expected: [4, 0, 4] },
    ])('should count complaints only for automatically assessed programming exercises ($assessmentType)', ({ assessmentType, expected }) => {
        const exercise = deepClone(modelingExercise);
        exercise.type = ExerciseType.PROGRAMMING;
        exercise.assessmentType = assessmentType;
        exercise.allowComplaintsForAutomaticAssessments = true;
        comp.exercise.set(exercise);
        comp.numberOfSubmissions.set(Object.assign(new DueDateStat(), { inTime: 4 }));
        comp.totalNumberOfAssessments.set(0);
        comp.statsForDashboard.update((stats) => {
            stats.numberOfComplaints = 5;
            stats.numberOfOpenComplaints = 2;
            stats.totalNumberOfAssessmentLocks = 0;
            return stats;
        });
        expect([comp.totalAssessmentSlots(), comp.completedAssessments(), comp.openAssessments()]).toEqual(expected);
    });

    it('should call readInstruction', () => {
        const dto: TutorParticipation = {
            id: 1,
            exerciseId: comp.exerciseId(),
            tutorId: 2,
            status: 'REVIEWED_INSTRUCTIONS',
            trainedExampleSubmissions: [{ id: 5, usedForTutorial: false }],
        };
        const http = TestBed.inject(HttpTestingController);

        expect(comp.tutorParticipation()).toBeUndefined();
        expect(comp.isLoading()).toBe(false);

        expect(comp.assessmentInstructionsCollapsed()).toBe(true);
        comp.readInstruction();

        expect(comp.isLoading()).toBe(true);
        const request = http.expectOne(`/api/assessment/exercises/${comp.exerciseId()}/tutor-participations`);
        expect(request.request.method).toBe('POST');
        request.flush(dto);
        expect(comp.assessmentInstructionsCollapsed()).toBe(true);

        expect(comp.isLoading()).toBe(false);

        expect(comp.tutorParticipation()).toEqual({
            id: 1,
            status: TutorParticipationStatus.REVIEWED_INSTRUCTIONS,
            trainedExampleSubmissions: [{ id: 5, usedForTutorial: false, assessmentExplanation: undefined }],
        });
        expect(comp.tutorParticipationStatus()).toEqual(TutorParticipationStatus.REVIEWED_INSTRUCTIONS);
    });

    it('starts a fresh tutor participation whose response has no trained example submissions', () => {
        const alertService = TestBed.inject(AlertService);
        const successSpy = vi.spyOn(alertService, 'success');
        const http = TestBed.inject(HttpTestingController);

        comp.readInstruction();

        const request = http.expectOne(`/api/assessment/exercises/${comp.exerciseId()}/tutor-participations`);
        expect(request.request.method).toBe('POST');
        request.flush({ id: 3, exerciseId: comp.exerciseId(), tutorId: 2, status: 'REVIEWED_INSTRUCTIONS' });

        expect(comp.tutorParticipation()).toEqual({ id: 3, status: TutorParticipationStatus.REVIEWED_INSTRUCTIONS, trainedExampleSubmissions: undefined });
        expect(comp.tutorParticipationStatus()).toEqual(TutorParticipationStatus.REVIEWED_INSTRUCTIONS);
        expect(successSpy).toHaveBeenCalledWith('artemisApp.exerciseAssessmentDashboard.participation.instructionsReviewed');
        expect(comp.isLoading()).toBe(false);
    });

    describe('test calls for all exercise types', () => {
        it.each([
            ['text', () => textExercise, () => textSubmissionService, () => textSubmissionAssessed],
            ['modeling', () => modelingExercise, () => modelingSubmissionService, () => modelingSubmissionAssessed],
            ['fileupload', () => fileUploadExercise, () => fileUploadSubmissionService, () => fileUploadSubmissionAssessed],
        ] as const)('uses the instructor self filter for %s instructors', (_type, getExercise, getService, getSubmission) => {
            vi.mocked(accountService.isAtLeastInstructorForExercise).mockReturnValue(true);
            const listSpy = vi.spyOn(getService(), 'getSubmissions').mockReturnValue(of(new HttpResponse({ body: [getSubmission()] })));
            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: getExercise() })));

            comp.loadAll();

            expect(listSpy).toHaveBeenCalledWith(comp.exerciseId(), { assessedByMe: true }, 0);
            expect(listSpy).toHaveBeenCalledWith(comp.exerciseId(), { assessedByMe: true }, 1);
        });

        it('fileuploadSubmission', () => {
            modelingSubmissionStubWithoutAssessment.mockReturnValue(throwError(() => lockLimitErrorResponse));
            modelingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [], headers: new HttpHeaders() })));

            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: fileUploadExercise, headers: new HttpHeaders() })));

            comp.loadAll();

            expect(fileUploadSubmissionStubWithAssessment).toHaveBeenCalledTimes(2);
            expect(fileUploadSubmissionStubWithoutAssessment).toHaveBeenCalledTimes(2);
        });

        it('textSubmission', () => {
            modelingSubmissionStubWithoutAssessment.mockReturnValue(throwError(() => lockLimitErrorResponse));

            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: textExercise, headers: new HttpHeaders() })));

            comp.loadAll();

            expect(textSubmissionStubWithoutAssessment).toHaveBeenCalledTimes(2);
            expect(textSubmissionStubWithAssessment).toHaveBeenCalledTimes(2);

            expect(comp.exampleSubmissionsToReview()).toHaveLength(1);
            expect(comp.exampleSubmissionsToReview()[0]).toEqual(textExercise.exampleSubmissions![0]);

            expect(comp.exampleSubmissionsToAssess()).toHaveLength(1);
            expect(comp.exampleSubmissionsToAssess()[0]).toEqual(textExercise.exampleSubmissions![1]);
        });

        it('programmingSubmission', () => {
            modelingSubmissionStubWithoutAssessment.mockReturnValue(throwError(() => lockLimitErrorResponse));

            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: programmingExercise, headers: new HttpHeaders() })));

            comp.loadAll();

            expect(programmingSubmissionStubWithAssessment).toHaveBeenCalledTimes(2);
            expect(programmingSubmissionStubWithoutAssessment).toHaveBeenCalledTimes(2);
        });

        it('programmingSubmission with automatic assessment', () => {
            modelingSubmissionStubWithoutAssessment.mockReturnValue(throwError(() => lockLimitErrorResponse));

            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: programmingExerciseWithAutomaticAssessment, headers: new HttpHeaders() })));

            comp.loadAll();

            expect(programmingSubmissionStubWithAssessment).toHaveBeenCalledTimes(2);
            expect(programmingSubmissionStubWithoutAssessment).toHaveBeenCalledTimes(2);
        });
    });

    describe('getAssessmentLink', () => {
        const fakeExerciseType = ExerciseType.TEXT;
        const fakeCourseId = 42;
        const fakeExerciseId = 1337;
        const fakeExamId = 69;
        const fakeExerciseGroupId = 27;
        it('Expect new submission to delegate correct link', () => {
            const submission = 'new';
            initComponent();
            const expectedParticipationId = undefined;
            const expectedSubmissionUrlParameter = 'new';
            testLink(expectedParticipationId, expectedSubmissionUrlParameter, submission);
        });

        it('Expect existing submission without participation to delegate correct link', () => {
            const submission = { id: 42 };
            initComponent();
            const expectedParticipationId = undefined;
            const expectedSubmissionUrlParameter = 42;
            testLink(expectedParticipationId, expectedSubmissionUrlParameter, submission);
        });

        it('Expect existing submission with participation to delegate correct link', () => {
            const submission = { id: 42, participation: { id: 1337 } };
            initComponent();
            const expectedParticipationId = 1337;
            const expectedSubmissionUrlParameter = 42;
            testLink(expectedParticipationId, expectedSubmissionUrlParameter, submission);
        });

        function initComponent() {
            comp.exercise.set({
                type: fakeExerciseType,
                numberOfAssessmentsOfCorrectionRounds: [],
                studentAssignedTeamIdComputed: false,
                secondCorrectionEnabled: false,
            });
            comp.courseId.set(fakeCourseId);
            comp.exerciseId.set(fakeExerciseId);
            comp.examId = fakeExamId;
            comp.exerciseGroupId = fakeExerciseGroupId;
        }

        function testLink(expectedParticipationId: number | undefined, expectedSubmissionUrlParameter: number | 'new', submission: Submission | 'new') {
            const expectedLink = getLinkToSubmissionAssessment(
                fakeExerciseType,
                fakeCourseId,
                fakeExerciseId,
                expectedParticipationId,
                expectedSubmissionUrlParameter,
                fakeExamId,
                fakeExerciseGroupId,
            );

            const link = comp.getAssessmentLink(submission);

            expect(link).toEqual(expectedLink);
        }
    });

    describe('getComplaintQueryParams', () => {
        it('Expect more feedback request to delegate the correct query', () => {
            const moreFeedbackComplaint = { complaintType: ComplaintType.MORE_FEEDBACK };
            const arrayLength = 42;
            comp.numberOfAssessmentsOfCorrectionRounds.set(new Array(arrayLength));
            const complaintQuery = comp.getComplaintQueryParams(moreFeedbackComplaint);

            expect(complaintQuery).toEqual(comp.getAssessmentQueryParams(arrayLength - 1));
        });

        it('Expect complaint with not present submission to resolve undefined', () => {
            const submission = {
                id: 8,
            };
            const complaintComplaint = {
                complaintType: ComplaintType.COMPLAINT,
                result: { submission },
            };
            const complaintQuery = comp.getComplaintQueryParams(complaintComplaint);

            expect(complaintQuery).toBeUndefined();
        });

        it('Expect present complaint to delegate the correct query', () => {
            const fakeResults = [
                { assessmentType: AssessmentType.MANUAL },
                { assessmentType: AssessmentType.SEMI_AUTOMATIC },
                { assessmentType: AssessmentType.SEMI_AUTOMATIC },
                { assessmentType: AssessmentType.MANUAL },
            ];
            const submission = {
                id: 8,
                results: fakeResults,
            };
            const complaintComplaint = {
                complaintType: ComplaintType.COMPLAINT,
                result: { submission },
            };
            comp.submissionsWithComplaints.set([{ submission, complaint: complaintComplaint }]);
            const complaintQuery = comp.getComplaintQueryParams(complaintComplaint);

            expect(complaintQuery).toEqual(comp.getAssessmentQueryParams(fakeResults.length - 1));
        });
    });

    describe('getSubmissionToViewFromComplaintSubmission', () => {
        it('Expect not present submission to resolve undefined', () => {
            const fakeDTOList: SubmissionWithComplaintDTO[] = [];
            const inputSubmission = { id: 1 };
            comp.submissionsWithComplaints.set(fakeDTOList);
            const submissionToView = comp.getSubmissionToViewFromComplaintSubmission(inputSubmission);

            expect(submissionToView).toBeUndefined();
        });

        it('Expect submission without results to gain an empty list', () => {
            const fakeDTOList: SubmissionWithComplaintDTO[] = [{ submission: { id: 1 }, complaint: {} }];
            const expectedSubmission = { id: 1, results: [] };
            const inputSubmission = { id: 1 };
            comp.submissionsWithComplaints.set(fakeDTOList);
            const submissionToView = comp.getSubmissionToViewFromComplaintSubmission(inputSubmission);

            expect(submissionToView).toEqual(expectedSubmission);
        });

        it('Expect only non automatic results to be returned', () => {
            const fakeResults = [
                { assessmentType: AssessmentType.MANUAL },
                { assessmentType: AssessmentType.AUTOMATIC },
                { assessmentType: AssessmentType.SEMI_AUTOMATIC },
                { assessmentType: AssessmentType.AUTOMATIC },
            ];
            const fakeDTOList: SubmissionWithComplaintDTO[] = [{ submission: { id: 1, results: fakeResults }, complaint: {} }];
            const expectedSubmissionToView = { id: 1, results: [{ assessmentType: AssessmentType.MANUAL }, { assessmentType: AssessmentType.SEMI_AUTOMATIC }] };
            const inputSubmission = { id: 1 };
            comp.submissionsWithComplaints.set(fakeDTOList);
            const submissionToView = comp.getSubmissionToViewFromComplaintSubmission(inputSubmission);

            expect(submissionToView).toEqual(expectedSubmissionToView);
        });
    });

    it('keeps locked complaint and feedback evaluation links out of keyboard navigation until unlocked', () => {
        accountService.userIdentity.set({ id: 10, login: 'tutor1' } as User);
        fixture.detectChanges();
        comp.isExamMode.set(false);
        const submission = { id: 123, participation: { id: 456 }, results: [{ assessmentType: AssessmentType.MANUAL }] } as Submission;
        const complaint = { result: { submission }, complaintType: ComplaintType.COMPLAINT } as Complaint;
        comp.submissionsWithComplaints.set([{ submission, complaint }]);
        comp.submissionsWithMoreFeedbackRequests.set([{ submission, complaint: { ...complaint, complaintType: ComplaintType.MORE_FEEDBACK } }]);
        const lockedSpy = vi.spyOn(comp, 'isComplaintLocked').mockReturnValue(true);
        fixture.detectChanges();

        const links = Array.from(fixture.nativeElement.querySelectorAll('a.pointer-events-none')) as HTMLAnchorElement[];
        expect(links).toHaveLength(2);
        for (const link of links) {
            expect(link.getAttribute('href')).toBeNull();
            expect(link.getAttribute('aria-disabled')).toBe('true');
            expect(link.tabIndex).toBe(-1);
        }

        lockedSpy.mockReturnValue(false);
        comp.exercise.set(deepClone(comp.exercise()));
        fixture.changeDetectorRef.markForCheck();
        fixture.detectChanges();
        for (const link of links) {
            expect(link.getAttribute('href')).toContain('/submissions/123/assessment');
            expect(link.getAttribute('aria-disabled')).toBeNull();
            expect(link.tabIndex).toBe(0);
        }
    });

    describe('missing assessment training', () => {
        const query = (testId: string) => fixture.debugElement.query(By.css(`[data-testid="${testId}"]`));

        function showExercise(exercise: Exercise, isAtLeastEditor: boolean) {
            const shown = deepClone(exercise);
            shown.isAtLeastEditor = isAtLeastEditor;
            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: shown, headers: new HttpHeaders() })));
            comp.loadAll();
            comp.exercise.set(shown);
            fixture.detectChanges();
        }

        it('should tell tutors that the training is missing', () => {
            showExercise(modelingExercise, false);
            expect(query('assessment-training-missing')).not.toBeNull();
            expect(query('set-up-assessment-training')).toBeNull();
        });

        it('should lead editors to the page where they set it up', () => {
            showExercise(modelingExercise, true);
            expect(query('set-up-assessment-training')).not.toBeNull();
            expect(comp['exampleSubmissionsRoute']()).toMatch(/\/modeling-exercises\/\d+\/example-submissions$/);
        });

        it('should stay silent if there are examples or the exercise type has none', () => {
            showExercise(textExercise, true);
            expect(comp.isAssessmentTrainingMissing()).toBe(false);
            comp.exampleSubmissionsToReview.set([]);
            comp.exampleSubmissionsToAssess.set([]);
            expect(comp.isAssessmentTrainingMissing()).toBe(true);
            comp.exercise.set(fileUploadExercise);
            expect(comp.isAssessmentTrainingMissing()).toBe(false);
        });
    });

    describe('openExampleSubmission', () => {
        const courseId = 4;

        it('should not openExampleSubmission', () => {
            const submission = { id: 8 };
            comp.openExampleSubmission(submission!.id);
            expect(navigateSpy).not.toHaveBeenCalled();
        });

        it('should carry the known exam source into the training route', () => {
            comp.exercise.set({ ...exercise, type: ExerciseType.TEXT, exerciseGroup: { id: 8, exam: { id: 9, course: { id: courseId } } } });
            comp.courseId.set(courseId);
            comp.openExampleSubmission(12, false, true);
            expect(navigateSpy).toHaveBeenCalledWith([`/course-management/${courseId}/exams/9/exercise-groups/8/text-exercises/${exercise.id}/example-submissions/12`], {
                queryParams: { toComplete: true },
            });
        });

        it('should preserve the course source for course training', () => {
            comp.exercise.set({ ...exercise, type: ExerciseType.TEXT, exerciseGroup: undefined });
            comp.courseId.set(courseId);
            comp.openExampleSubmission(12, true, false);
            expect(navigateSpy).toHaveBeenCalledWith([`/course-management/${courseId}/text-exercises/${exercise.id}/example-submissions/12`], { queryParams: { readOnly: true } });
        });

        it('should openExampleSubmission', () => {
            comp.exercise.set(exercise);
            comp.exercise().type = ExerciseType.PROGRAMMING;
            comp.courseId.set(4);
            comp.exercise.set(exercise);
            const submission = { id: 8 };
            comp.openExampleSubmission(submission!.id, true, true);
            expect(navigateSpy).toHaveBeenCalledWith(
                [
                    `/course-management/${courseId}/exams/${exerciseGroup.exam!.id}/exercise-groups/${exerciseGroup.id}/${exercise.type}-exercises/${exercise.id}/example-submissions/${submission.id}`,
                ],
                {
                    queryParams: { readOnly: true, toComplete: true },
                },
            );
        });
    });

    it('generate exercise detail link of a course exercise', () => {
        comp.exercise.set({ ...modelingExercise, exerciseGroup: undefined });
        comp.courseId.set(4);
        const exerciseDetailsLink = comp.exerciseDetailsLink();
        expect(exerciseDetailsLink).toEqual(['/course-management', 4, ExerciseType.MODELING + '-exercises', modelingExercise.id]);
    });

    it('generates the exercise detail link of an exam exercise below its exam', () => {
        comp.exercise.set({ ...exercise, type: ExerciseType.PROGRAMMING, id: 7, exerciseGroup: { id: 8, exam: { id: 9 } } as ExerciseGroup });
        comp.courseId.set(4);
        expect(comp.exerciseDetailsLink()).toEqual(['/course-management', 4, 'exams', 9, 'exercise-groups', 8, 'programming-exercises', 7]);
    });

    it.each([
        { description: 'a tutor of an exam programming exercise', editor: false, group: true, type: ExerciseType.PROGRAMMING, expected: false },
        { description: 'an editor of an exam programming exercise', editor: true, group: true, type: ExerciseType.PROGRAMMING, expected: true },
        { description: 'a tutor of an exam modeling exercise, which the server gives to tutors', editor: false, group: true, type: ExerciseType.MODELING, expected: true },
        { description: 'a tutor of a course exercise', editor: false, group: false, type: ExerciseType.PROGRAMMING, expected: true },
    ])('should offer the exercise details to $description: $expected', ({ editor, group, type, expected }) => {
        vi.spyOn(accountService, 'isAtLeastEditorInCourseWithId').mockReturnValue(editor);
        comp.courseId.set(4);
        comp.exercise.set({ ...exercise, type, exerciseGroup: group ? ({ id: 8, exam: { id: 9 } } as ExerciseGroup) : undefined });

        expect(comp.canOpenExerciseDetails()).toBe(expected);
    });

    it('should toggle second correction', () => {
        comp.exercise.set(exercise);
        comp.exercise().type = ExerciseType.TEXT;

        const secondCorrectionEnabled = true;
        vi.spyOn(exerciseService, 'toggleSecondCorrection').mockImplementation((exerciseId) => {
            expect(comp.togglingSecondCorrectionButton()).toBe(secondCorrectionEnabled);

            expect(exerciseId).toBe(comp.exerciseId());
            return of(secondCorrectionEnabled);
        });

        comp.toggleSecondCorrection();

        expect(comp.togglingSecondCorrectionButton()).toBe(false);
        expect(comp.secondCorrectionEnabled()).toBe(secondCorrectionEnabled);
        expect(comp.numberOfCorrectionRoundsEnabled()).toBe(2);
    });

    it('should place the second correction toggle in the second correction round', () => {
        const instructorExercise = deepClone(modelingExercise);
        instructorExercise.isAtLeastInstructor = true;
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: instructorExercise, headers: new HttpHeaders() })));

        fixture.detectChanges();
        comp.numberOfAssessmentsOfCorrectionRounds.update((correctionRounds) => correctionRounds.slice(0, 1));
        fixture.detectChanges();

        const firstCorrectionRound = fixture.nativeElement.querySelector('[data-testid="correction-round-0"]');
        const secondCorrectionRound = fixture.nativeElement.querySelector('[data-testid="correction-round-1"]');
        const secondCorrectionToggles = fixture.nativeElement.querySelectorAll('[data-testid="toggle-second-correction"]');

        expect(firstCorrectionRound.querySelector('[data-testid="toggle-second-correction"]')).toBeNull();
        expect(secondCorrectionToggles).toHaveLength(1);
        expect(secondCorrectionRound.querySelector('[data-testid="toggle-second-correction"]')).toBe(secondCorrectionToggles[0]);
        const header = secondCorrectionRound.querySelector('[data-testid="correction-round-header"]');
        expect(header?.contains(secondCorrectionToggles[0])).toBe(true);
    });

    it('should show the second correction toggle before the instructor participates', () => {
        const instructorExercise = deepClone(modelingExercise);
        instructorExercise.isAtLeastInstructor = true;
        instructorExercise.tutorParticipations = [{ status: TutorParticipationStatus.NOT_PARTICIPATED }];
        exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: instructorExercise, headers: new HttpHeaders() })));

        fixture.detectChanges();

        const secondCorrectionRound = fixture.nativeElement.querySelector('[data-testid="correction-round-1"]');

        expect(secondCorrectionRound.querySelector('[data-testid="toggle-second-correction"]')).not.toBeNull();
    });

    it('should not add configured correction rounds to test runs', () => {
        comp.exam.set(exam);
        comp.numberOfAssessmentsOfCorrectionRounds.update((correctionRounds) => correctionRounds.slice(0, 1));

        expect(comp.correctionRoundIndices()).toEqual([0, 1]);

        comp.isTestRun.set(true);

        expect(comp.correctionRoundIndices()).toEqual([0]);
    });

    it('should check if complaint locked', () => {
        comp.exercise.set(exercise);
        const complaintService = TestBed.inject(ComplaintService);
        const complaintServiceSpy = vi.spyOn(complaintService, 'isComplaintLockedForLoggedInUser');

        const complaint: Complaint = { id: 20 };
        comp.isComplaintLocked(complaint);

        expect(complaintServiceSpy).toHaveBeenCalledWith(complaint, exercise);
    });

    it('should get submissions with more feedback requests for tutor', () => {
        const submissionServiceSpy = vi.spyOn(submissionService, 'getSubmissionsWithMoreFeedbackRequestsForTutor');
        submissionServiceSpy.mockReturnValue(of(new HttpResponse({ body: [] })));

        const sortMoreFeedbackRowsSpy = vi.spyOn(comp, 'sortMoreFeedbackRows');

        fixture.detectChanges();

        expect(sortMoreFeedbackRowsSpy).toHaveBeenCalledTimes(1);

        submissionServiceSpy.mockReturnValue(throwError(() => errorResponse));

        const errorStatus = 400;
        const errorResponse = new HttpErrorResponse({ status: errorStatus });

        const alertService = TestBed.inject(AlertService);
        const alertServiceSpy = vi.spyOn(alertService, 'error');

        comp.loadAll();

        expect(alertServiceSpy).toHaveBeenCalledTimes(1);
        expect(alertServiceSpy).toHaveBeenCalledWith('error.http.400');
    });

    it('should sort more feedback rows', () => {
        const sortService = TestBed.inject(SortService);
        const sortServicePropertySpy = vi.spyOn(sortService, 'sortByProperty');

        comp.sortMoreFeedbackRows();

        expect(sortServicePropertySpy).toHaveBeenCalledTimes(2);
        expect(sortServicePropertySpy).toHaveBeenNthCalledWith(1, comp.submissionsWithMoreFeedbackRequests(), 'complaint.submittedTime', true);
        expect(sortServicePropertySpy).toHaveBeenNthCalledWith(2, comp.submissionsWithMoreFeedbackRequests(), 'complaint.accepted', false);

        comp.sortPredicates[2] = 'responseTime';
        const sortServiceFunctionSpy = vi.spyOn(sortService, 'sortByFunction');

        comp.sortMoreFeedbackRows();

        expect(sortServiceFunctionSpy).toHaveBeenCalledWith(comp.submissionsWithMoreFeedbackRequests(), expect.any(Function), false);
    });

    it('should apply a column header sort of the assessed submissions of a correction round', () => {
        comp.exercise.set(modelingExercise);
        const sortService = TestBed.inject(SortService);
        const sortByPropertySpy = vi.spyOn(sortService, 'sortByProperty');
        const firstSubmission = { id: 2 } as Submission;
        const secondSubmission = { id: 1 } as Submission;
        comp.assessedSubmissionsByRound.set([[], [firstSubmission, secondSubmission]]);

        comp['onSubmissionSort'](1, { field: 'id', order: 1 });

        expect(comp.sortPredicates[0]).toBe('id');
        expect(comp.reverseOrders[0]).toBe(true);
        expect(sortByPropertySpy).toHaveBeenCalledExactlyOnceWith(expect.any(Array), 'id', true);
        // Only the rows of the given correction round are re-sorted (on a copy).
        expect(sortByPropertySpy.mock.calls[0][0]).toEqual([firstSubmission, secondSubmission]);
        expect(comp.assessedSubmissionsByRound()[0]).toEqual([]);

        comp['onSubmissionSort'](1, { field: 'id', order: -1 });

        expect(comp.reverseOrders[0]).toBe(false);
        expect(sortByPropertySpy).toHaveBeenLastCalledWith(expect.any(Array), 'id', false);
        expect(sortByPropertySpy).toHaveBeenCalledTimes(2);
    });

    it('should apply a column header sort of the complaints', () => {
        const sortService = TestBed.inject(SortService);
        const sortByPropertySpy = vi.spyOn(sortService, 'sortByProperty');
        const sortByFunctionSpy = vi.spyOn(sortService, 'sortByFunction');

        comp['onComplaintSort']({ field: 'complaint.submittedTime', order: -1 });

        expect(comp.sortPredicates[1]).toBe('complaint.submittedTime');
        expect(comp.reverseOrders[1]).toBe(false);
        expect(sortByPropertySpy).toHaveBeenLastCalledWith(comp.submissionsWithComplaints(), 'complaint.submittedTime', false);

        comp['onComplaintSort']({ field: 'responseTime', order: 1 });

        expect(comp.sortPredicates[1]).toBe('responseTime');
        expect(comp.reverseOrders[1]).toBe(true);
        expect(sortByFunctionSpy).toHaveBeenCalledWith(comp.submissionsWithComplaints(), expect.any(Function), true);
        // The other tables keep their own sort state.
        expect(comp.sortPredicates[2]).toBe('complaint.accepted');
        expect(comp.reverseOrders[2]).toBe(false);
    });

    it('should apply a column header sort of the more feedback requests', () => {
        const sortService = TestBed.inject(SortService);
        const sortByPropertySpy = vi.spyOn(sortService, 'sortByProperty');
        const sortByFunctionSpy = vi.spyOn(sortService, 'sortByFunction');

        comp['onMoreFeedbackSort']({ field: 'complaint.accepted', order: 1 });

        expect(comp.sortPredicates[2]).toBe('complaint.accepted');
        expect(comp.reverseOrders[2]).toBe(true);
        expect(sortByPropertySpy).toHaveBeenLastCalledWith(comp.submissionsWithMoreFeedbackRequests(), 'complaint.accepted', true);

        comp['onMoreFeedbackSort']({ field: 'responseTime', order: -1 });

        expect(comp.sortPredicates[2]).toBe('responseTime');
        expect(comp.reverseOrders[2]).toBe(false);
        expect(sortByFunctionSpy).toHaveBeenCalledWith(comp.submissionsWithMoreFeedbackRequests(), expect.any(Function), false);
        expect(comp.sortPredicates[1]).toBe('complaint.accepted');
    });

    it('should return submission language', () => {
        expect(comp.language(textSubmission)).toBe(textSubmission.language);
        const unkownLanguage = 'UNKNOWN';
        const textSubmissionWithoutLanguage = {
            id: 23,
            submissionExerciseType: SubmissionExerciseType.TEXT,
        };
        expect(comp.language(textSubmissionWithoutLanguage)).toBe(unkownLanguage);
        expect(comp.language(programmingSubmission)).toBe(unkownLanguage);
    });

    describe('assessment not possible yet', () => {
        const exerciseWithRunningExam = {
            ...modelingExercise,
            latestExamEndDate: dayjs().add(1, 'hour'),
            assessmentPossibleFrom: dayjs().add(1, 'hour'),
        } as ModelingExercise;

        it('should explain why assessment is not possible yet while the exam is still running', () => {
            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: exerciseWithRunningExam, headers: new HttpHeaders() })));

            comp.loadAll();

            expect(comp.assessmentNotPossibleYetReason()).toEqual({
                translationKey: `error.${ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING}`,
                date: exerciseWithRunningExam.latestExamEndDate,
                assessmentPossibleFrom: exerciseWithRunningExam.assessmentPossibleFrom,
            });
        });

        it('should keep test runs assessable, because they happen before the exam starts', () => {
            comp.exercise.set(exerciseWithRunningExam);

            expect(comp.assessmentNotPossibleYetReason()).toBeDefined();

            comp.isTestRun.set(true);

            expect(comp.assessmentNotPossibleYetReason()).toBeUndefined();
            expect(comp.assessmentNotPossibleYetTooltip()).toBe('');
        });

        it('should re-enable assessment once the moment it becomes possible has passed, without a page reload', () => {
            vi.useFakeTimers();
            try {
                const assessmentPossibleFrom = dayjs().add(5, 'minutes');
                exerciseServiceGetForTutorsStub.mockReturnValue(
                    of(new HttpResponse({ body: { ...modelingExercise, latestExamEndDate: assessmentPossibleFrom, assessmentPossibleFrom } as ModelingExercise })),
                );

                comp.loadAll();
                expect(comp.assessmentNotPossibleYetReason()).toBeDefined();
                expect(modelingSubmissionStubWithoutAssessment).not.toHaveBeenCalled();

                vi.advanceTimersByTime(5 * 60 * 1000 + 2000);

                expect(comp.assessmentNotPossibleYetReason()).toBeUndefined();
                // the submissions that could not be fetched while assessment was blocked are fetched now
                expect(modelingSubmissionStubWithoutAssessment).toHaveBeenCalled();
            } finally {
                vi.useRealTimers();
            }
        });

        it('should not ask the server for submissions to assess while the exam is still running', () => {
            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: exerciseWithRunningExam, headers: new HttpHeaders() })));

            comp.loadAll();

            expect(modelingSubmissionStubWithoutAssessment).not.toHaveBeenCalled();
        });

        const notPossibleYetError = () =>
            new HttpErrorResponse({
                error: { errorKey: ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING, params: { date: dayjs().add(1, 'hour').toISOString() } },
            });

        it('should not show a toast for the "assessment is not possible yet" error while the banner explains it', () => {
            const alertService = TestBed.inject(AlertService);
            const alertServiceSpy = vi.spyOn(alertService, 'error');
            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: exerciseWithRunningExam, headers: new HttpHeaders() })));
            modelingSubmissionStubWithoutAssessment.mockReturnValue(throwError(() => notPossibleYetError()));
            modelingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [], headers: new HttpHeaders() })));

            comp.loadAll();

            expect(comp.assessmentNotPossibleYetReason()).toBeDefined();
            expect(alertServiceSpy).not.toHaveBeenCalled();
        });

        it('should still explain the error in a toast when no banner is shown, e.g. when the browser clock runs ahead', () => {
            // the banner is computed from the browser clock while the gate uses the server clock, so the two can
            // disagree; without a toast the tutor would get no feedback at all
            const alertService = TestBed.inject(AlertService);
            const alertServiceSpy = vi.spyOn(alertService, 'error');
            vi.spyOn(TestBed.inject(ArtemisDatePipe), 'transform').mockReturnValue('1 Aug 2026, 10:00');
            modelingSubmissionStubWithoutAssessment.mockReturnValue(throwError(() => notPossibleYetError()));
            modelingSubmissionStubWithAssessment.mockReturnValue(of(new HttpResponse({ body: [], headers: new HttpHeaders() })));

            comp.loadAll();

            expect(comp.assessmentNotPossibleYetReason()).toBeUndefined();
            // the date the server sent, rendered in the browser's locale
            expect(alertServiceSpy).toHaveBeenCalledWith(`error.${ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING}`, { date: '1 Aug 2026, 10:00' });
        });

        it('should render the explanation and make the assessment actions unreachable, also via the keyboard', () => {
            exerciseServiceGetForTutorsStub.mockReturnValue(of(new HttpResponse({ body: exerciseWithRunningExam, headers: new HttpHeaders() })));

            fixture.detectChanges();

            const banner = fixture.nativeElement.querySelector('#assessment-not-possible-yet');
            expect(banner).not.toBeNull();

            const continueAssessment = fixture.nativeElement.querySelector('#continue-assessment');
            expect(continueAssessment).not.toBeNull();
            // Disabled links have no route and are excluded from keyboard navigation.
            expect(continueAssessment.getAttribute('href')).toBeNull();
            expect(continueAssessment.getAttribute('aria-disabled')).toBe('true');
            expect(continueAssessment.getAttribute('tabindex')).toBe('-1');
        });

        it('should not overflow the timer delay for an exam that is still more than 24 days away', () => {
            vi.useFakeTimers();
            const setTimeoutSpy = vi.spyOn(globalThis, 'setTimeout');
            try {
                const assessmentPossibleFrom = dayjs().add(60, 'days');
                exerciseServiceGetForTutorsStub.mockReturnValue(
                    of(new HttpResponse({ body: { ...modelingExercise, latestExamEndDate: assessmentPossibleFrom, assessmentPossibleFrom } as ModelingExercise })),
                );

                comp.loadAll();

                // a larger delay would overflow setTimeout's signed 32-bit delay and fire immediately, spinning the loop
                const delays = setTimeoutSpy.mock.calls.map((call) => call[1]);
                expect(delays).toContain(2_147_483_647);
                expect(Math.max(...(delays as number[]))).toBeLessThanOrEqual(2_147_483_647);
            } finally {
                setTimeoutSpy.mockRestore();
                vi.useRealTimers();
            }
        });

        it('should offer no explanation once assessment is possible', () => {
            exerciseServiceGetForTutorsStub.mockReturnValue(
                of(
                    new HttpResponse({
                        body: { ...modelingExercise, latestExamEndDate: dayjs().subtract(1, 'hour'), assessmentPossibleFrom: dayjs().subtract(1, 'hour') } as ModelingExercise,
                        headers: new HttpHeaders(),
                    }),
                ),
            );

            comp.loadAll();

            expect(comp.assessmentNotPossibleYetReason()).toBeUndefined();
            expect(comp.assessmentNotPossibleYetTooltip()).toBe('');
            expect(modelingSubmissionStubWithoutAssessment).toHaveBeenCalled();
        });
    });
    it.each([false, true])('reports a failed complaint queue without changing audience, instructor=%s', (isInstructor) => {
        accountService.userIdentity.set({ id: 10, login: 'assessor' } as User);
        vi.spyOn(accountService, 'isAtLeastInstructorForExercise').mockReturnValue(isInstructor);
        const alert = vi.spyOn(TestBed.inject(AlertService), 'error');
        comp.submissionsWithComplaints.set([]);
        if (!isInstructor) {
            vi.mocked(submissionService.getSubmissionsWithComplaintsForTutor).mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
        }

        comp.ngOnInit();
        if (isInstructor) {
            const http = TestBed.inject(HttpTestingController);
            http.expectOne(`api/exercise/exercises/${modelingExercise.id}/submissions-with-complaints/for-instructor`).flush({}, { status: 403, statusText: 'Forbidden' });
            expect(submissionService.getSubmissionsWithComplaintsForTutor).not.toHaveBeenCalled();
        } else {
            TestBed.inject(HttpTestingController).expectNone(`api/exercise/exercises/${modelingExercise.id}/submissions-with-complaints/for-instructor`);
        }
        expect(alert).toHaveBeenCalledExactlyOnceWith('error.http.403');
        expect(comp.submissionsWithComplaints()).toEqual([]);
    });
});
