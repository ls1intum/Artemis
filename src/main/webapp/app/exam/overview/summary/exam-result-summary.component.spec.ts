import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { FileUploadSubmission } from 'app/fileupload/shared/entities/file-upload-submission.model';
import { ComponentFixture, DeferBlockBehavior, DeferBlockState, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { User } from 'app/account/user/user.model';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { GradeType } from 'app/assessment/shared/entities/grading-scale.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { ExerciseResult, StudentExamWithGradeDTO, StudentResult } from 'app/exam/manage/exam-scores/exam-score-dtos.model';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { ExamResultSummaryComponent, ResultSummaryExerciseInfo } from 'app/exam/overview/summary/exam-result-summary.component';
import { ModelingExamSummaryComponent } from 'app/exam/overview/summary/exercises/modeling-exam-summary/modeling-exam-summary.component';
import { TextExamSummaryComponent } from 'app/exam/overview/summary/exercises/text-exam-summary/text-exam-summary.component';
import { ExamResultOverviewComponent } from 'app/exam/overview/summary/result-overview/exam-result-overview.component';
import { CollapsibleCardComponent } from 'app/exam/overview/summary/collapsible-card/collapsible-card.component';
import { ExamResultSummaryExerciseCardHeaderComponent } from 'app/exam/overview/summary/exercises/header/exam-result-summary-exercise-card-header.component';
import { ExamGeneralInformationComponent } from 'app/exam/overview/general-information/exam-general-information.component';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';
import { ExampleSolutionComponent } from 'app/exercise/example-solution/example-solution.component';
import { QuizExamSummaryComponent } from 'app/exam/overview/summary/exercises/quiz-exam-summary/quiz-exam-summary.component';
import { FileUploadExamSummaryComponent } from 'app/exam/overview/summary/exercises/file-upload-exam-summary/file-upload-exam-summary.component';
import { ComplaintsStudentViewComponent } from 'app/assessment/overview/complaints-for-students/complaints-student-view.component';
import { ExamExerciseHeaderComponent } from 'app/exam/overview/exercises/exam-exercise-header/exam-exercise-header.component';
import { ExamRequestAiFeedbackButtonComponent } from 'app/exam/overview/summary/exam-request-ai-feedback-button/exam-request-ai-feedback-button.component';
import { CourseSidebarToggleButtonComponent } from 'app/course/shared/course-sidebar-toggle-button/course-sidebar-toggle-button.component';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { RouterLink } from '@angular/router';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { MockExamParticipationService } from 'test/helpers/mocks/service/mock-exam-participation.service';
import { MockArtemisServerDateService } from 'test/helpers/mocks/service/mock-server-date.service';
import { Course } from 'app/course/shared/entities/course.model';
import * as ExamUtils from 'app/exam/overview/exam.utils';
import { ProgrammingExamSummaryComponent } from 'app/exam/overview/summary/exercises/programming-exam-summary/programming-exam-summary.component';
import { StudentExamService } from 'app/exam/manage/student-exams/student-exam.service';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';

let fixture: ComponentFixture<ExamResultSummaryComponent>;
let component: ExamResultSummaryComponent;
let artemisServerDateService: ArtemisServerDateService;
let examParticipationService: ExamParticipationService;
/** The live result streams the component asked the participation websocket service for, by participation id. */
let liveResultStreams: Map<number, BehaviorSubject<Result | undefined>>;

const user = { id: 1, name: 'Test User' } as User;

const visibleDate = dayjs().subtract(6, 'hours');
const startDate = dayjs().subtract(5, 'hours');
const endDate = dayjs().subtract(4, 'hours');
const publishResultsDate = dayjs().subtract(3, 'hours');
const examStudentReviewStart = dayjs().subtract(2, 'hours');
const examStudentReviewEnd = dayjs().add(1, 'hours');

const course = { id: 1, accuracyOfScores: 2 } as Course;

const exam = {
    id: 1,
    title: 'ExamForTesting',
    visibleDate,
    startDate,
    endDate,
    publishResultsDate,
    examStudentReviewStart,
    examStudentReviewEnd,
    examMode: ExamMode.REAL,
    course,
} as Exam;

const practiceExam = {
    id: 2,
    title: 'PracticeExam for Testing',
    visibleDate,
    startDate,
    endDate,
    examMode: ExamMode.PRACTICE,
    course,
} as Exam;

const exerciseGroup = {
    exam,
    title: 'exercise group',
} as ExerciseGroup;

const textSubmission = { id: 1, submitted: true } as TextSubmission;
const quizSubmission = { id: 1 } as QuizSubmission;
const modelingSubmission = { id: 1 } as ModelingSubmission;
const programmingSubmission = { id: 1 } as ProgrammingSubmission;

const textParticipation = { id: 1, student: user, submissions: [textSubmission] } as StudentParticipation;
const quizParticipation = { id: 2, student: user, submissions: [quizSubmission] } as StudentParticipation;
const modelingParticipation = { id: 3, student: user, submissions: [modelingSubmission] } as StudentParticipation;
const programmingParticipation = { id: 4, student: user, submissions: [programmingSubmission] } as StudentParticipation;

const textExercise = {
    id: 1,
    type: ExerciseType.TEXT,
    studentParticipations: [textParticipation],
    exerciseGroup,
} as TextExercise;
const quizExercise = {
    id: 2,
    type: ExerciseType.QUIZ,
    studentParticipations: [quizParticipation],
    exerciseGroup,
} as QuizExercise;
const modelingExercise = {
    id: 3,
    type: ExerciseType.MODELING,
    studentParticipations: [modelingParticipation],
    exerciseGroup,
} as ModelingExercise;
const programmingExercise = {
    id: 4,
    type: ExerciseType.PROGRAMMING,
    studentParticipations: [programmingParticipation],
    exerciseGroup,
} as ProgrammingExercise;
const exercises = [textExercise, quizExercise, modelingExercise, programmingExercise];

const studentExam = {
    id: 1,
    exam,
    user,
    exercises,
} as StudentExam;

const studentExamForPracticeExam = {
    id: 2,
    exam: practiceExam,
    user,
    exercises,
} as StudentExam;

const textExerciseResult = {
    exerciseId: textExercise.id,
    achievedScore: 60,
    achievedPoints: 6,
    maxScore: textExercise.maxPoints,
} as ExerciseResult;

const gradeInfo: StudentExamWithGradeDTO = {
    maxPoints: 100,
    maxBonusPoints: 10,
    studentResult: {} as StudentResult,
    gradeType: GradeType.GRADE,
    achievedPointsPerExercise: {
        1: 20,
        2: 10,
    },
};

function sharedSetup(url: string[], renderScoreHeaders = false) {
    beforeEach(async () => {
        liveResultStreams = new Map();
        await TestBed.configureTestingModule({
            imports: [ExamResultSummaryComponent],
            // The modeling summary sits in a deferred block (it brings the diagram editor), which a test renders explicitly.
            deferBlockBehavior: DeferBlockBehavior.Manual,
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: {
                        snapshot: {
                            url,
                        },
                        parent: {
                            parent: {
                                snapshot: {
                                    paramMap: convertToParamMap({
                                        courseId: '1',
                                    }),
                                },
                            },
                        },
                    },
                },

                { provide: ArtemisServerDateService, useClass: MockArtemisServerDateService },
                { provide: ExamParticipationService, useClass: MockExamParticipationService },
                {
                    provide: ParticipationWebsocketService,
                    useValue: {
                        subscribeForLatestResultOfParticipation: (participationId: number) => {
                            if (!liveResultStreams.has(participationId)) {
                                liveResultStreams.set(participationId, new BehaviorSubject<Result | undefined>(undefined));
                            }
                            return liveResultStreams.get(participationId)!;
                        },
                    },
                },
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                SessionStorageService,
            ],
        })
            .overrideComponent(ExamResultSummaryComponent, {
                set: {
                    imports: [
                        FaIconComponent,
                        MockDirective(TranslateDirective),
                        MockPipe(ArtemisTranslatePipe),
                        RouterLink,
                        TumAetUiButtonDirective,
                        TumAetUiMessageComponent,
                        TumAetUiTagComponent,
                        MockDirective(TumAetUiTooltipDirective),
                        ExamExerciseHeaderComponent,
                        MockComponent(ExamRequestAiFeedbackButtonComponent),
                        MockComponent(CourseSidebarToggleButtonComponent),
                        MockComponent(ExamGeneralInformationComponent),
                        MockComponent(ExamResultOverviewComponent),
                        renderScoreHeaders ? CollapsibleCardComponent : MockComponent(CollapsibleCardComponent),
                        renderScoreHeaders ? ExamResultSummaryExerciseCardHeaderComponent : MockComponent(ExamResultSummaryExerciseCardHeaderComponent),
                        MockComponent(ProgrammingExerciseExampleSolutionRepoDownloadComponent),
                        MockComponent(ExampleSolutionComponent),
                        MockComponent(TextExamSummaryComponent),
                        MockComponent(ModelingExamSummaryComponent),
                        MockComponent(QuizExamSummaryComponent),
                        MockComponent(FileUploadExamSummaryComponent),
                        MockComponent(ComplaintsStudentViewComponent),
                        MockComponent(ProgrammingExamSummaryComponent),
                    ],
                },
            })
            .compileComponents();
        fixture = TestBed.createComponent(ExamResultSummaryComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('studentExam', studentExam);
        artemisServerDateService = TestBed.inject(ArtemisServerDateService);
        examParticipationService = TestBed.inject(ExamParticipationService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });
}

describe('ExamResultSummaryComponent', () => {
    sharedSetup(['', '']);

    it('restores collapse flags while retaining a grade received during printing', async () => {
        fixture.detectChanges();
        for (const deferBlock of await fixture.getDeferBlocks()) {
            await deferBlock.render(DeferBlockState.Complete);
        }
        component.exerciseInfos()[1].isCollapsed = true;
        vi.spyOn(TestBed.inject(ThemeService), 'print').mockImplementation(async () => {
            component.exerciseInfos.update((infos) => ({ ...infos, 1: { ...infos[1], achievedPoints: 17 } }));
        });

        await component.printPDF();

        expect(component.exerciseInfos()[1]).toMatchObject({ isCollapsed: true, achievedPoints: 17 });
    });

    it('should expand all exercises and call print when Export PDF is clicked', async () => {
        const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
        fixture.detectChanges();
        // The export waits for the modeling summary, which sits in a deferred block
        for (const deferBlock of await fixture.getDeferBlocks()) {
            await deferBlock.render(DeferBlockState.Complete);
        }
        fixture.detectChanges();
        const exportToPDFButton = fixture.debugElement.query(By.css('#exportToPDFButton'));

        expect(exportToPDFButton).not.toBeNull();
        expect(exportToPDFButton.nativeElement.getAttribute('data-testid')).toBe('exam-summary-export-button');

        component.exerciseInfos()[1].isCollapsed = true;
        component.exerciseInfos()[2].isCollapsed = true;
        component.exerciseInfos()[3].isCollapsed = true;
        component.exerciseInfos()[4].isCollapsed = true;

        exportToPDFButton.nativeElement.click();

        expect(component.exerciseInfos()[1].isCollapsed).toBe(false);
        expect(component.exerciseInfos()[2].isCollapsed).toBe(false);
        expect(component.exerciseInfos()[3].isCollapsed).toBe(false);
        expect(component.exerciseInfos()[4].isCollapsed).toBe(false);

        await fixture.whenStable();
        await vi.waitFor(() => expect(printStub).toHaveBeenCalledOnce());
        printStub.mockRestore();
    });

    it('shows a message instead of the modeling summary when its chunk cannot be loaded', async () => {
        fixture.detectChanges();
        const failedBlocks = await fixture.getDeferBlocks();
        expect(failedBlocks.length).toBeGreaterThan(0);

        for (const deferBlock of failedBlocks) {
            await deferBlock.render(DeferBlockState.Error);
        }
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="modeling-editor-load-failed"]')).not.toBeNull();
    });

    describe('export as PDF while the modeling summary is still loading', () => {
        // The modeling summaries sit in deferred blocks (they bring the diagram editor) and each of them then loads its submission. On a
        // page that has just loaded, both may still be going on when the student exports the PDF, and the export must not capture the
        // page before that. The deferred blocks stay unrendered in these specs, so a summary and its submission are put into the page by hand.
        function loadModelingSummary() {
            return vi.spyOn(component as unknown as { loadModelingSummary: () => Promise<unknown> }, 'loadModelingSummary');
        }

        function addRenderedModelingSummary(busy: boolean): HTMLElement {
            const summary = document.createElement('jhi-modeling-exam-summary');
            const submission = document.createElement('jhi-modeling-submission');
            submission.setAttribute('aria-busy', String(busy));
            summary.appendChild(submission);
            fixture.nativeElement.appendChild(summary);
            return submission;
        }

        it('prints only after the code of the modeling summary has loaded', async () => {
            const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
            let finishDownload!: () => void;
            loadModelingSummary().mockReturnValue(new Promise<void>((resolve) => (finishDownload = resolve)));
            fixture.detectChanges();
            addRenderedModelingSummary(false);

            const printing = component.printPDF();
            await Promise.resolve();
            await Promise.resolve();

            expect(printStub).not.toHaveBeenCalled();

            finishDownload();
            await printing;

            expect(printStub).toHaveBeenCalledOnce();
        });

        it('prints only after the modeling summary is rendered and its submission has loaded', async () => {
            const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
            loadModelingSummary().mockResolvedValue(undefined);
            fixture.detectChanges();

            const printing = component.printPDF();
            await new Promise<void>((resolve) => setTimeout(resolve, 120));
            expect(printStub).not.toHaveBeenCalled(); // the code is loaded, but the summary is not rendered yet

            const submission = addRenderedModelingSummary(true);
            await new Promise<void>((resolve) => setTimeout(resolve, 120));
            expect(printStub).not.toHaveBeenCalled(); // rendered, but the submission is still loading

            submission.setAttribute('aria-busy', 'false');
            await printing;

            expect(printStub).toHaveBeenCalledOnce();
        });

        it('prints what is there after the wait limit when the code never finishes downloading', async () => {
            vi.useFakeTimers();
            try {
                const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
                loadModelingSummary().mockReturnValue(new Promise<void>(() => {}));
                fixture.detectChanges();

                const printing = component.printPDF();
                await vi.advanceTimersByTimeAsync(14_000);
                expect(printStub).not.toHaveBeenCalled();

                await vi.advanceTimersByTimeAsync(2_000);
                await printing;

                expect(printStub).toHaveBeenCalledOnce();
            } finally {
                vi.useRealTimers();
            }
        });

        it('prints what is there after the wait limit when a submission never finishes loading', async () => {
            vi.useFakeTimers();
            try {
                const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
                loadModelingSummary().mockResolvedValue(undefined);
                fixture.detectChanges();
                addRenderedModelingSummary(true);

                const printing = component.printPDF();
                await vi.advanceTimersByTimeAsync(14_000);
                expect(printStub).not.toHaveBeenCalled();

                await vi.advanceTimersByTimeAsync(2_000);
                await printing;

                expect(printStub).toHaveBeenCalledOnce();
            } finally {
                vi.useRealTimers();
            }
        });

        it('does not print when the summary was left while the modeling content loaded', async () => {
            const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
            let finishDownload!: () => void;
            loadModelingSummary().mockReturnValue(new Promise<void>((resolve) => (finishDownload = resolve)));
            fixture.detectChanges();
            addRenderedModelingSummary(false);

            const printing = component.printPDF();
            fixture.destroy();
            finishDownload();
            await printing;

            expect(printStub).not.toHaveBeenCalled();
        });

        it('waits for the other modeling example solution when the summary import fails', async () => {
            vi.useFakeTimers();
            try {
                const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
                loadModelingSummary().mockRejectedValue(new Error('offline'));
                fixture.componentRef.setInput('studentExam', { ...studentExam, exercises: [...exercises, { ...modelingExercise, id: 5 }] });
                fixture.detectChanges();
                component.exerciseInfos.update((infos) => ({ ...infos, 5: { ...infos[5], displayExampleSolution: true } as ResultSummaryExerciseInfo }));
                const solution = document.createElement('jhi-example-solution');
                solution.setAttribute('data-modeling', '');
                solution.setAttribute('aria-busy', 'true');
                fixture.nativeElement.appendChild(solution);

                const printing = component.printPDF();
                await vi.advanceTimersByTimeAsync(100);
                expect(printStub).not.toHaveBeenCalled();
                solution.setAttribute('aria-busy', 'false');
                await vi.advanceTimersByTimeAsync(50);
                await printing;
                expect(printStub).toHaveBeenCalledOnce();
            } finally {
                vi.useRealTimers();
            }
        });

        it('still prints when the modeling summary cannot be loaded', async () => {
            const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
            loadModelingSummary().mockRejectedValue(new Error('offline'));
            fixture.detectChanges();

            await component.printPDF();

            expect(printStub).toHaveBeenCalledOnce();
        });

        it('does not wait for the summary of a modeling exercise that shows its example solution instead', async () => {
            // The template replaces the modeling summary with the example solution, so no `jhi-modeling-exam-summary` will ever appear for it.
            const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
            const loadSpy = loadModelingSummary().mockResolvedValue(undefined);
            fixture.detectChanges();
            component.exerciseInfos.set({
                ...component.exerciseInfos(),
                3: { ...component.exerciseInfos()[3], displayExampleSolution: true } as ResultSummaryExerciseInfo,
            });

            const solution = document.createElement('jhi-example-solution');
            solution.setAttribute('data-modeling', '');
            solution.setAttribute('aria-busy', 'true');
            fixture.nativeElement.appendChild(solution);
            const printing = component.printPDF();
            await new Promise<void>((resolve) => setTimeout(resolve, 100));
            expect(printStub).not.toHaveBeenCalled();
            solution.setAttribute('aria-busy', 'false');
            await printing;

            expect(loadSpy).not.toHaveBeenCalled();
            expect(printStub).toHaveBeenCalledOnce();
        });

        it('rechecks the selected view while waiting for a modeling summary', async () => {
            const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
            loadModelingSummary().mockResolvedValue(undefined);
            fixture.detectChanges();
            const printing = component.printPDF();
            await new Promise<void>((resolve) => setTimeout(resolve, 100));
            component.exerciseInfos.set({ ...component.exerciseInfos(), 3: { ...component.exerciseInfos()[3], displayExampleSolution: true } as ResultSummaryExerciseInfo });
            const solution = document.createElement('jhi-example-solution');
            solution.setAttribute('data-modeling', '');
            solution.setAttribute('aria-busy', 'false');
            fixture.nativeElement.appendChild(solution);
            await printing;
            expect(printStub).toHaveBeenCalledOnce();
        });

        it('does not wait for a download when the exam has no modeling exercise', async () => {
            const printStub = vi.spyOn(TestBed.inject(ThemeService), 'print').mockResolvedValue(undefined);
            const loadSpy = loadModelingSummary().mockReturnValue(new Promise<void>(() => {}));
            fixture.componentRef.setInput('studentExam', { ...studentExam, exercises: exercises.filter((exercise) => exercise.type !== ExerciseType.MODELING) });
            fixture.detectChanges();

            await component.printPDF();

            expect(loadSpy).not.toHaveBeenCalled();
            expect(printStub).toHaveBeenCalledOnce();
        });
    });

    it('should use supplied management grade info without a second request', () => {
        fixture.componentRef.setInput('instructorView', true);
        fixture.componentRef.setInput('managementGradeInfo', { ...gradeInfo });
        const management = vi.spyOn(TestBed.inject(StudentExamService), 'find');
        const owner = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
        fixture.detectChanges();
        expect(management).not.toHaveBeenCalled();
        expect(owner).not.toHaveBeenCalled();
        expect(component.studentExamGradeInfoDTO()).toEqual({ ...gradeInfo, studentExam });
    });

    it('should load management grades through the existing instructor detail API', () => {
        fixture.componentRef.setInput('instructorView', true);
        const management = vi.spyOn(TestBed.inject(StudentExamService), 'find').mockReturnValue(of(new HttpResponse({ body: { ...gradeInfo } })));
        const owner = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
        fixture.detectChanges();
        expect(management).toHaveBeenCalledWith(1, studentExam.exam!.id, studentExam.id);
        expect(owner).not.toHaveBeenCalled();
        expect(component.studentExamGradeInfoDTO()).toEqual({ ...gradeInfo, studentExam });
    });

    it('should load the grade overview for a submitted test exam without a publication date', () => {
        const submittedPracticeExam = { ...studentExamForPracticeExam, submitted: true };
        fixture.componentRef.setInput('studentExam', submittedPracticeExam);
        const owner = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of({ ...gradeInfo }));
        fixture.detectChanges();
        expect(owner).toHaveBeenCalledWith(1, practiceExam.id, submittedPracticeExam.id);
        expect(component.studentExamGradeInfoDTO()).toBeDefined();
    });

    it.each([0, 500, 503])('recovers an initial owner grade request with status %s into pending polling', async (status) => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
            const pending = { ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] };
            const completed = { ...gradeInfo, pendingExerciseIds: [], studentResult: { ...gradeInfo.studentResult, overallPointsAchieved: 16 } };
            const load = vi
                .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status })))
                .mockReturnValueOnce(of(pending))
                .mockReturnValue(of(completed));
            fixture.detectChanges();
            expect(component.studentExamGradeInfoDTO()).toBeUndefined();
            await vi.advanceTimersByTimeAsync(2000);
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('[data-testid="exam-summary-result-overview"]')).not.toBeNull();
            expect(component.studentExamGradeInfoDTO()?.pendingExerciseIds).toHaveLength(1);
            await vi.advanceTimersByTimeAsync(2000);
            expect(component.studentExamGradeInfoDTO()?.studentResult.overallPointsAchieved).toBe(16);
            await vi.advanceTimersByTimeAsync(60000);
            expect(load).toHaveBeenCalledTimes(3);
        } finally {
            fixture.destroy();
            vi.useRealTimers();
        }
    });

    it('backs off initial transient failures and recovers a published real-exam summary', async () => {
        vi.useFakeTimers();
        try {
            const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
            fixture.detectChanges();
            await vi.advanceTimersByTimeAsync(6000);
            expect(load).toHaveBeenCalledTimes(4);
            await vi.advanceTimersByTimeAsync(2000);
            expect(load).toHaveBeenCalledTimes(4);
            await vi.advanceTimersByTimeAsync(2000);
            expect(load).toHaveBeenCalledTimes(5);
            await vi.advanceTimersByTimeAsync(24000);
            expect(load).toHaveBeenCalledTimes(7);
            await vi.advanceTimersByTimeAsync(30000);
            expect(load).toHaveBeenCalledTimes(8);
            expect(component.studentExamGradeInfoDTO()).toBeUndefined();
            load.mockReturnValue(of({ ...gradeInfo }));
            await vi.advanceTimersByTimeAsync(29999);
            expect(load).toHaveBeenCalledTimes(8);
            await vi.advanceTimersByTimeAsync(1);
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('[data-testid="exam-summary-result-overview"]')).not.toBeNull();
            await vi.advanceTimersByTimeAsync(90000);
            expect(load).toHaveBeenCalledTimes(9);
        } finally {
            fixture.destroy();
            vi.useRealTimers();
        }
    });

    it.each([401, 403])('does not retry an initial owner request with permanent status %s', async (status) => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
            const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
            fixture.detectChanges();
            await vi.advanceTimersByTimeAsync(60000);
            expect(load).toHaveBeenCalledOnce();
            expect(component.studentExamGradeInfoDTO()).toBeUndefined();
        } finally {
            fixture.destroy();
            vi.useRealTimers();
        }
    });

    it.each(['attempt change', 'destroy'])('cancels an initial owner retry timer on %s', async (cancellation) => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
            const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
            fixture.detectChanges();
            if (cancellation === 'destroy') {
                fixture.destroy();
            } else {
                fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, id: 999, submitted: true });
                fixture.detectChanges();
            }
            await vi.advanceTimersByTimeAsync(60000);
            expect(load).toHaveBeenCalledOnce();
            expect(component.studentExamGradeInfoDTO()).toBeUndefined();
        } finally {
            fixture.destroy();
            vi.useRealTimers();
        }
    });

    it.each(['attempt change', 'destroy'])('unsubscribes an in-flight initial owner retry on %s', async (cancellation) => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
            const retryRequest = new Subject<StudentExamWithGradeDTO>();
            const load = vi
                .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })))
                .mockReturnValue(retryRequest);
            fixture.detectChanges();
            await vi.advanceTimersByTimeAsync(2000);
            expect(retryRequest.observed).toBe(true);
            if (cancellation === 'destroy') {
                fixture.destroy();
            } else {
                fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, id: 999, submitted: true });
                fixture.detectChanges();
            }
            expect(retryRequest.observed).toBe(false);
            retryRequest.next({ ...gradeInfo });
            await vi.advanceTimersByTimeAsync(60000);
            expect(load).toHaveBeenCalledTimes(2);
            expect(component.studentExamGradeInfoDTO()).toBeUndefined();
        } finally {
            fixture.destroy();
            vi.useRealTimers();
        }
    });

    it('refreshes pending automatic results and stops after completion', async () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
        const pending = { ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] };
        const completed = { ...gradeInfo, pendingExerciseIds: [], studentResult: { ...gradeInfo.studentResult, overallPointsAchieved: 16 } };
        const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValueOnce(of(pending)).mockReturnValue(of(completed));
        fixture.detectChanges();
        expect(component.studentExamGradeInfoDTO()?.pendingExerciseIds).toEqual([programmingExercise.id!]);
        await vi.advanceTimersByTimeAsync(2000);
        expect(component.studentExamGradeInfoDTO()?.studentResult.overallPointsAchieved).toBe(16);
        await vi.advanceTimersByTimeAsync(4000);
        expect(load).toHaveBeenCalledTimes(2);
        vi.useRealTimers();
    });

    it('backs off while automatic results stay pending', async () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
        const pending = { ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] };
        const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of(pending));
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(6000);
        expect(load).toHaveBeenCalledTimes(4);
        await vi.advanceTimersByTimeAsync(2000);
        expect(load).toHaveBeenCalledTimes(4);
        await vi.advanceTimersByTimeAsync(2000);
        expect(load).toHaveBeenCalledTimes(5);
        vi.useRealTimers();
    });

    it.each([true, false])('refreshes a pending bonus source and stops after completion (test exam: %s)', async (practiceExam) => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', practiceExam ? { ...studentExamForPracticeExam, submitted: true } : studentExam);
        const pending = { ...gradeInfo, pendingExerciseIds: [], studentResult: { ...gradeInfo.studentResult, gradeWithBonus: { pending: true } } };
        const completed = { ...gradeInfo, pendingExerciseIds: [], studentResult: { ...gradeInfo.studentResult, gradeWithBonus: { pending: false, finalGrade: '1.0' } } };
        const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValueOnce(of(pending)).mockReturnValue(of(completed));
        fixture.detectChanges();
        expect(component.studentExamGradeInfoDTO()?.studentResult.gradeWithBonus?.pending).toBe(true);
        await vi.advanceTimersByTimeAsync(2000);
        expect(component.studentExamGradeInfoDTO()?.studentResult.gradeWithBonus?.finalGrade).toBe('1.0');
        await vi.advanceTimersByTimeAsync(4000);
        expect(load).toHaveBeenCalledTimes(2);
        vi.useRealTimers();
    });

    it('does not poll a completed zero-point bonus source', async () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
        const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(
            of({
                ...gradeInfo,
                studentResult: { ...gradeInfo.studentResult, gradeWithBonus: { pending: false, studentPointsOfBonusSource: 0, bonusGrade: 0, finalGrade: '3.0' } },
            }),
        );
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(10000);
        expect(load).toHaveBeenCalledOnce();
        expect(component.studentExamGradeInfoDTO()?.studentResult.gradeWithBonus?.studentPointsOfBonusSource).toBe(0);
        vi.useRealTimers();
    });

    it('recovers from a failed pending-result refresh', async () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
        const pending = { ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] };
        const completed = { ...gradeInfo, pendingExerciseIds: [] };
        const load = vi
            .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
            .mockReturnValueOnce(of(pending))
            .mockReturnValueOnce(throwError(() => new Error('offline')))
            .mockReturnValue(of(completed));
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(2000);
        expect(component.studentExamGradeInfoDTO()?.pendingExerciseIds).toHaveLength(1);
        await vi.advanceTimersByTimeAsync(2000);
        expect(component.studentExamGradeInfoDTO()?.pendingExerciseIds).toHaveLength(0);
        expect(load).toHaveBeenCalledTimes(3);
        vi.useRealTimers();
    });

    it.each([400, 401, 403, 404, 409])('stops pending owner refreshes after a permanent HTTP %s response', async (status) => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
            const pending = { ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] };
            const load = vi
                .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                .mockReturnValueOnce(of(pending))
                .mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
            fixture.detectChanges();
            await vi.advanceTimersByTimeAsync(2000);
            expect(component.studentExamGradeInfoDTO()?.pendingExerciseIds).toEqual([programmingExercise.id!]);
            await vi.advanceTimersByTimeAsync(120000);
            expect(load).toHaveBeenCalledTimes(2);
        } finally {
            fixture.destroy();
            vi.useRealTimers();
        }
    });

    it.each([401, 403])('stops pending instructor refreshes after HTTP %s without querying owner grades', async (status) => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
            fixture.componentRef.setInput('instructorView', true);
            fixture.componentRef.setInput('managementGradeInfo', { ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] });
            const load = vi.spyOn(TestBed.inject(StudentExamService), 'find').mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
            const owner = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
            fixture.detectChanges();
            await vi.advanceTimersByTimeAsync(122000);
            expect(load).toHaveBeenCalledOnce();
            expect(owner).not.toHaveBeenCalled();
        } finally {
            fixture.destroy();
            vi.useRealTimers();
        }
    });

    it.each([0, 500, 503])('recovers pending owner grades after transient HTTP %s', async (status) => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
            const pending = { ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] };
            const load = vi
                .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                .mockReturnValueOnce(of(pending))
                .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status })))
                .mockReturnValue(of({ ...gradeInfo, pendingExerciseIds: [] }));
            fixture.detectChanges();
            await vi.advanceTimersByTimeAsync(2000);
            expect(component.studentExamGradeInfoDTO()?.pendingExerciseIds).toHaveLength(1);
            await vi.advanceTimersByTimeAsync(2000);
            expect(component.studentExamGradeInfoDTO()?.pendingExerciseIds).toHaveLength(0);
            await vi.advanceTimersByTimeAsync(120000);
            expect(load).toHaveBeenCalledTimes(3);
        } finally {
            fixture.destroy();
            vi.useRealTimers();
        }
    });

    it('refreshes supplied pending management grades through the instructor API', async () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
        fixture.componentRef.setInput('instructorView', true);
        fixture.componentRef.setInput('managementGradeInfo', { ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] });
        vi.spyOn(TestBed.inject(StudentExamService), 'find').mockReturnValue(of(new HttpResponse({ body: { ...gradeInfo, pendingExerciseIds: [] } })));
        const owner = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(2000);
        expect(component.studentExamGradeInfoDTO()?.pendingExerciseIds).toHaveLength(0);
        expect(owner).not.toHaveBeenCalled();
        vi.useRealTimers();
    });

    it('does not apply an old attempt refresh after the summary input changes', async () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
        const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of({ ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] }));
        fixture.detectChanges();
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, id: 999, submitted: true });
        fixture.detectChanges();
        expect(component.studentExamGradeInfoDTO()).toBeUndefined();
        await vi.advanceTimersByTimeAsync(4000);
        expect(load).toHaveBeenCalledOnce();
        vi.useRealTimers();
    });

    it('cancels pending-result polling when the summary is destroyed', async () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: true });
        const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of({ ...gradeInfo, pendingExerciseIds: [programmingExercise.id!] }));
        fixture.detectChanges();
        fixture.destroy();
        await vi.advanceTimersByTimeAsync(4000);
        expect(load).toHaveBeenCalledOnce();
        vi.useRealTimers();
    });

    it.each(['publication', 'review start', 'review end'])('requests one full summary refresh at the scheduled %s boundary', async (boundary) => {
        vi.useFakeTimers();
        try {
            const future = dayjs().add(10, 'seconds');
            const past = dayjs().subtract(1, 'minute');
            fixture.componentRef.setInput('studentExam', {
                ...studentExam,
                submitted: true,
                exam: {
                    ...exam,
                    publishResultsDate: boundary === 'publication' ? future : past,
                    examStudentReviewStart: boundary === 'review end' ? past : future,
                    examStudentReviewEnd: boundary === 'review end' ? future : future.add(1, 'minute'),
                },
            });
            vi.spyOn(artemisServerDateService, 'now').mockImplementation(() => dayjs());
            const refresh = vi.spyOn(component.refreshSummary, 'emit');
            const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
            fixture.detectChanges();
            expect(refresh).not.toHaveBeenCalled();
            if (boundary === 'publication') {
                expect(load).not.toHaveBeenCalled();
            }

            await vi.advanceTimersByTimeAsync(11_000);
            expect(refresh).toHaveBeenCalledOnce();
            await vi.advanceTimersByTimeAsync(80_000);
            expect(refresh).toHaveBeenCalledOnce();
        } finally {
            vi.useRealTimers();
        }
    });

    it('does not request scheduled grades after the summary is destroyed', async () => {
        vi.useFakeTimers();
        try {
            fixture.componentRef.setInput('studentExam', { ...studentExam, exam: { ...exam, publishResultsDate: dayjs().add(10, 'seconds') } });
            vi.spyOn(artemisServerDateService, 'now').mockImplementation(() => dayjs());
            const refresh = vi.spyOn(component.refreshSummary, 'emit');
            fixture.detectChanges();
            fixture.destroy();
            await vi.advanceTimersByTimeAsync(11_000);
            expect(refresh).not.toHaveBeenCalled();
        } finally {
            vi.useRealTimers();
        }
    });

    it('does not load a previous exam when its publication deadline passes after changing the input', async () => {
        vi.useFakeTimers();
        try {
            const futureExam = { ...studentExam, exam: { ...exam, publishResultsDate: dayjs().add(10, 'seconds') } };
            fixture.componentRef.setInput('studentExam', futureExam);
            vi.spyOn(artemisServerDateService, 'now').mockImplementation(() => dayjs());
            const refresh = vi.spyOn(component.refreshSummary, 'emit');
            fixture.detectChanges();
            fixture.componentRef.setInput('studentExam', { ...futureExam, id: 999 });
            fixture.detectChanges();
            await vi.advanceTimersByTimeAsync(11_000);
            expect(refresh).not.toHaveBeenCalled();
        } finally {
            vi.useRealTimers();
        }
    });

    it('uses the server clock for publication even when the client clock is ahead', () => {
        const publication = dayjs().subtract(10, 'seconds');
        fixture.componentRef.setInput('studentExam', { ...studentExam, exam: { ...exam, publishResultsDate: publication } });
        vi.spyOn(artemisServerDateService, 'now').mockReturnValue(publication.subtract(1, 'second'));
        expect(component.resultsArePublished).toBe(false);
        vi.mocked(artemisServerDateService.now).mockReturnValue(publication.add(1, 'second'));
        expect(component.resultsArePublished).toBe(true);
    });

    it('never starts polling unpublished real-exam results', async () => {
        vi.useFakeTimers();
        fixture.componentRef.setInput('studentExam', { ...studentExam, exam: { ...exam, publishResultsDate: dayjs().add(1, 'day') } });
        const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(4000);
        expect(load).not.toHaveBeenCalled();
        vi.useRealTimers();
    });

    it('should not request grades while a test exam is still being conducted', () => {
        fixture.componentRef.setInput('studentExam', { ...studentExamForPracticeExam, submitted: false });
        const owner = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
        fixture.detectChanges();
        expect(owner).not.toHaveBeenCalled();
    });

    it('should retrieve grade info correctly', () => {
        const serviceSpy = vi.spyOn(TestBed.inject(ExamParticipationService), 'loadStudentExamGradeInfoForSummary').mockReturnValue(of({ ...gradeInfo }));

        fixture.detectChanges();

        const courseId = 1;
        expect(component.studentExam()).toEqual(studentExam);
        expect(serviceSpy).toHaveBeenCalledOnce();
        expect(serviceSpy).toHaveBeenCalledWith(courseId, studentExam.exam!.id, studentExam.id);
        expect(component.studentExamGradeInfoDTO()).toEqual({ ...gradeInfo, studentExam });
    });

    it.each([
        [null, undefined],
        [undefined, undefined],
        [{}, undefined],
        [{ studentParticipations: null }, undefined],
        [{ studentParticipations: undefined }, undefined],
        [{ studentParticipations: [] }, undefined],
        [{ studentParticipations: [{ id: 1 }] }, ['/courses', undefined, 'undefined-exercises', undefined, 'participate', 1]],
    ])('should handle missing/empty fields correctly for %o in generateLink', (exercise, expectedResult) => {
        const link = component.generateLink(exercise as Exercise);
        expect(link).toEqual(expectedResult);
    });

    it.each([
        [{}, undefined],
        [{ studentParticipations: null }, undefined],
        [{ studentParticipations: undefined }, undefined],
        [{ studentParticipations: [] }, undefined],
        [{ studentParticipations: [null] }, undefined],
        [{ studentParticipations: [undefined] }, undefined],
        [{ studentParticipations: [{ id: 2 }] }, { id: 2 }],
    ])('should handle missing/empty fields correctly for %o in getParticipationForExercise', (exercise, expectedResult) => {
        const participation = component.getParticipationForExercise(exercise as Exercise);
        expect(participation).toEqual(expectedResult);
    });

    it.each([
        [null, undefined],
        [undefined, undefined],
        [{}, undefined],
        [{ studentParticipations: null }, undefined],
        [{ studentParticipations: undefined }, undefined],
        [{ studentParticipations: [] }, undefined],
        [{ studentParticipations: [null] }, undefined],
        [{ studentParticipations: [undefined] }, undefined],
        [{ studentParticipations: [{}] }, undefined],
        [{ studentParticipations: [{ submissions: null }] }, undefined],
        [{ studentParticipations: [{ submissions: undefined }] }, undefined],
        [{ studentParticipations: [{ submissions: [{ id: 3 }] }] }, { id: 3 }],
    ])('should handle missing/empty fields correctly for %o in getSubmissionForExercise', (exercise, expectedResult) => {
        const submission = component.getSubmissionForExercise(exercise as Exercise);
        expect(submission).toEqual(expectedResult);
    });

    it('should update student exam correctly', async () => {
        const plagiarismService = TestBed.inject(PlagiarismCasesService);
        const plagiarismServiceSpy = vi.spyOn(plagiarismService, 'getPlagiarismCaseInfosForStudent');

        // Run change detection once for the default studentExam (id 1) so the component initialises with valid state
        fixture.detectChanges();
        expect(component.studentExam().id).toBe(studentExam.id);

        const courseId = 10;
        component.courseId.set(courseId);
        plagiarismServiceSpy.mockClear();

        // After init, studentExamGradeInfoDTO should be set with the original studentExam
        component.studentExamGradeInfoDTO.set({} as StudentExamWithGradeDTO);

        // Switch to a different studentExam — the effect propagates the new value to studentExamGradeInfoDTO and reloads plagiarism cases with the new courseId
        const studentExam3 = { id: 3, exam: studentExam.exam, user, exercises } as StudentExam;
        fixture.componentRef.setInput('studentExam', studentExam3);
        fixture.detectChanges();
        await Promise.resolve();
        expect(component.studentExamGradeInfoDTO()!.studentExam).toEqual(studentExam3);
        expect(component.studentExam().id).toBe(studentExam3.id);
        expect(plagiarismServiceSpy).toHaveBeenCalledOnce();
        expect(plagiarismServiceSpy).toHaveBeenCalledWith(courseId, [1, 2, 3, 4]);
    });

    it('should correctly identify a PracticeExam', () => {
        fixture.componentRef.setInput('studentExam', studentExamForPracticeExam);
        component.ngOnInit();
        expect(component.isRealExam()).toBe(false);
        expect(component.practiceExamConduction()).toBe(true);

        studentExamForPracticeExam.submitted = true;
        fixture.componentRef.setInput('studentExam', studentExamForPracticeExam);
        component.ngOnInit();
        expect(component.isRealExam()).toBe(false);
        expect(component.practiceExamConduction()).toBe(false);
    });

    it('should correctly identify a RealExam', () => {
        fixture.componentRef.setInput('studentExam', studentExam);
        component.ngOnInit();
        expect(component.isRealExam()).toBe(true);
        expect(component.practiceExamConduction()).toBe(false);
        expect(component.isTestRun()).toBe(false);
        expect(component.testRunConduction).toBe(false);

        studentExam.submitted = true;
        fixture.componentRef.setInput('studentExam', studentExam);
        component.ngOnInit();
        expect(component.isRealExam()).toBe(true);
        expect(component.practiceExamConduction()).toBe(false);
        expect(component.isTestRun()).toBe(false);
        expect(component.testRunConduction).toBe(false);
    });

    it('should correctly determine if the results are published', () => {
        fixture.componentRef.setInput('studentExam', studentExam);
        component.testRunConduction = true;
        expect(component.resultsArePublished).toBe(false);

        component.practiceExamConduction.set(true);
        component.testRunConduction = false;
        expect(component.resultsArePublished).toBe(false);

        component.isTestRun.set(true);
        component.practiceExamConduction.set(false);
        expect(component.resultsArePublished).toBe(true);

        component.isRealExam.set(false);
        component.isTestRun.set(false);
        expect(component.resultsArePublished).toBe(true);

        component.isRealExam.set(true);
        // const publishResultsDate is in the past
        expect(component.resultsArePublished).toBe(true);

        component.studentExam().exam!.publishResultsDate = dayjs().add(2, 'hours');
        expect(component.resultsArePublished).toBe(false);
    });

    it('should load exam summary when results are published', () => {
        fixture.componentRef.setInput('studentExam', studentExam);
        const loadStudentExamGradeInfoForSummarySpy = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
        const isExamResultPublishedSpy = vi.spyOn(ExamUtils, 'isExamResultPublished').mockReturnValue(true);

        component.ngOnInit();

        expect(isExamResultPublishedSpy).toHaveBeenCalledOnce();
        expect(loadStudentExamGradeInfoForSummarySpy).toHaveBeenCalledOnce();
    });

    it('should correctly determine if it is after student review start', () => {
        const now = dayjs();
        const dateSpy = vi.spyOn(artemisServerDateService, 'now').mockReturnValue(now);

        component.isRealExam.set(false);
        component.ngOnInit();
        expect(component.isAfterStudentReviewStart()).toBe(true);

        component.isRealExam.set(true);
        component.isTestRun.set(true);
        component.ngOnInit();
        expect(component.isAfterStudentReviewStart()).toBe(true);

        component.isTestRun.set(false);
        component.studentExam().exam!.examStudentReviewStart = examStudentReviewStart;
        component.studentExam().exam!.examStudentReviewEnd = examStudentReviewEnd;
        component.ngOnInit();
        expect(component.isAfterStudentReviewStart()).toBe(true);

        component.studentExam().exam!.examStudentReviewStart = dayjs().add(30, 'minutes');
        component.ngOnInit();
        expect(component.isAfterStudentReviewStart()).toBe(false);

        expect(dateSpy).toHaveBeenCalled();
    });

    it('should correctly determine if it is before student review end', () => {
        const now = dayjs();
        const dateSpy = vi.spyOn(artemisServerDateService, 'now').mockReturnValue(now);

        component.isRealExam.set(false);
        component.ngOnInit();
        expect(component.isBeforeStudentReviewEnd()).toBe(true);

        component.isRealExam.set(true);
        component.isTestRun.set(true);
        component.ngOnInit();
        expect(component.isBeforeStudentReviewEnd()).toBe(true);

        component.isTestRun.set(false);
        component.studentExam().exam!.examStudentReviewEnd = examStudentReviewEnd;
        component.ngOnInit();
        expect(component.isBeforeStudentReviewEnd()).toBe(true);

        component.studentExam().exam!.examStudentReviewEnd = dayjs().subtract(30, 'minutes');
        component.ngOnInit();
        expect(component.isBeforeStudentReviewEnd()).toBe(false);

        expect(dateSpy).toHaveBeenCalled();
    });

    describe('getAchievedPercentageByExerciseId', () => {
        beforeEach(() => {
            const studentExam = {
                exam: {
                    course,
                },
            } as StudentExam;

            const studentResult = {
                exerciseGroupIdToExerciseResult: {
                    [textExercise.id!]: textExerciseResult,
                },
            } as StudentResult;

            component.studentExamGradeInfoDTO.set({ ...gradeInfo, studentExam, studentResult });
        });

        it('should return undefined if exercise result is undefined', () => {
            component.studentExamGradeInfoDTO()!.studentResult.exerciseGroupIdToExerciseResult = {};
            const scoreAsPercentage = component.getAchievedPercentageByExerciseId(textExercise.id);

            expect(scoreAsPercentage).toBeUndefined();
        });

        it('should calculate percentage based on achievedScore considering course settings', () => {
            textExerciseResult.achievedScore = 60.6666;

            const scoreAsPercentage = component.getAchievedPercentageByExerciseId(textExercise.id);

            expect(scoreAsPercentage).toBe(60.67);
        });

        it('should calculate percentage based on maxScore and achievedPoints', () => {
            textExerciseResult.achievedScore = undefined;
            textExerciseResult.maxScore = 10;
            textExerciseResult.achievedPoints = 6.066666;
            component.studentExamGradeInfoDTO()!.studentExam!.exam!.course!.accuracyOfScores = 3;

            const scoreAsPercentage = component.getAchievedPercentageByExerciseId(textExercise.id);

            expect(scoreAsPercentage).toBe(60.667);
        });

        it('should return undefined if not set and not calculable', () => {
            textExerciseResult.achievedScore = undefined;
            textExerciseResult.achievedPoints = undefined;

            const scoreAsPercentage = component.getAchievedPercentageByExerciseId(textExercise.id);

            expect(scoreAsPercentage).toBeUndefined();
        });
    });

    describe('getTextColorAndIconClassByExercise', () => {
        function exerciseWithStaleResult(exerciseId: number, staleScore: number): TextExercise {
            const staleResult = { id: exerciseId, score: staleScore, rated: true, completionDate: dayjs().subtract(1, 'hour') } as Result;
            const submission = { id: exerciseId, results: [staleResult] } as TextSubmission;
            const participation = { id: exerciseId, submissions: [submission] } as StudentParticipation;
            return { id: exerciseId, type: ExerciseType.TEXT, studentParticipations: [participation], exerciseGroup } as TextExercise;
        }

        it('should color the percentage based on the authoritative exam score, not the stale participation result', () => {
            // Participation result still holds the pre-complaint (failing) score, while the exam grade info
            // reflects the accepted complaint with full points.
            const exercise = exerciseWithStaleResult(42, 20);
            const studentResult = {
                exerciseGroupIdToExerciseResult: { [exercise.id!]: { exerciseId: exercise.id, achievedScore: 100 } as ExerciseResult },
            } as StudentResult;
            component.studentExamGradeInfoDTO.set({ ...gradeInfo, studentResult });

            expect(component.getTextColorAndIconClassByExercise(exercise).textColorClass).toBe('text-state-success');
        });

        it('should fall back to the participation result color when there is no authoritative exam score', () => {
            const exercise = exerciseWithStaleResult(43, 20);
            component.studentExamGradeInfoDTO.set({ ...gradeInfo, studentResult: { exerciseGroupIdToExerciseResult: {} } as StudentResult });

            expect(component.getTextColorAndIconClassByExercise(exercise).textColorClass).toBe('text-state-danger');
        });
    });

    describe('scrollToOverviewOrTop', () => {
        const EXAM_SUMMARY_RESULT_OVERVIEW_ID = 'exam-summary-result-overview';
        const EXAM_RESULTS_TITLE_ID = 'exam-results-title';

        it('should scroll to exam title when overview is not displayed', () => {
            const scrollIntoViewSpy = vi.fn();

            // Call detectChanges first to render the DOM before mocking getElementById
            fixture.detectChanges();

            // To ensure there is no exam summary overview
            const getElementByIdMock = vi.spyOn(document, 'getElementById').mockImplementation((id) => {
                if (id === EXAM_SUMMARY_RESULT_OVERVIEW_ID) {
                    return null;
                }
                if (id === EXAM_RESULTS_TITLE_ID) {
                    return {
                        scrollIntoView: scrollIntoViewSpy,
                    } as unknown as HTMLElement;
                }
                return null;
            });

            // Call the component method directly to avoid querySelector issues with jsdom
            component.scrollToOverviewOrTop();

            expect(getElementByIdMock).toHaveBeenCalledWith(EXAM_SUMMARY_RESULT_OVERVIEW_ID);
            expect(getElementByIdMock).toHaveBeenCalledWith(EXAM_RESULTS_TITLE_ID);
            expect(scrollIntoViewSpy).toHaveBeenCalled();
        });

        it('should scroll to overview when it is displayed', () => {
            const scrollIntoViewSpy = vi.fn();

            fixture.componentRef.setInput('studentExam', studentExam);
            component.studentExamGradeInfoDTO.set({ ...gradeInfo, studentExam });

            // Call detectChanges first to render the DOM before mocking getElementById
            fixture.detectChanges();

            const getElementByIdMock = vi.spyOn(document, 'getElementById').mockReturnValue({
                scrollIntoView: scrollIntoViewSpy,
            } as unknown as HTMLElement);

            // Call the component method directly to avoid querySelector issues with jsdom
            component.scrollToOverviewOrTop();

            expect(getElementByIdMock).toHaveBeenCalledWith(EXAM_SUMMARY_RESULT_OVERVIEW_ID);
            expect(scrollIntoViewSpy).toHaveBeenCalled();
        });
    });

    describe('page frame', () => {
        const element = (selector: string): HTMLElement | null => fixture.nativeElement.querySelector(selector);
        const header = (): HTMLElement => element('#exam-results-title [data-testid="exam-exercise-header"]')!;
        const title = (): HTMLElement => element('#exam-results-title [data-testid="exam-exercise-title"]')!;
        const actions = (): HTMLElement => header().lastElementChild as HTMLElement;
        const submittedExam = (overrides: Partial<Exam> = {}): StudentExam => ({ ...studentExam, submitted: true, exam: { ...exam, ...overrides } as Exam }) as StudentExam;

        it('shows the page title in the shared 40px title row that holds the export button', () => {
            fixture.detectChanges();

            expect(header().classList).toContain('h-10');
            expect(title().textContent).toContain('artemisApp.exam.examSummary.examResults');
            // the id the "back to overview" scroll falls back to stays on the title row
            expect(element('#exam-results-title')!.contains(title())).toBe(true);
            expect(actions().querySelector('#exportToPDFButton')).not.toBeNull();
        });

        it('lays out the actions in the title row without floats: the AI feedback button first, the export button last, both small', () => {
            fixture.detectChanges();

            const children = [...actions().children];
            expect(children.map((child) => child.id || child.tagName.toLowerCase())).toEqual(['jhi-exam-request-ai-feedback-button', 'exportToPDFButton']);
            const exportButton = children[1];
            // the small size is 34px, so the button fits the 40px row
            expect(exportButton.classList).toContain('tumaet:text-sm');
            expect(exportButton.classList).not.toContain('tumaet:text-base');
            expect(exportButton.classList).not.toContain('float-right');
            // the host of a button that is not shown must not leave an empty flex item (and an extra gap) behind
            expect(children[0].classList).toContain('contents');
        });

        it('puts the toggle of a collapsed sidebar in front of the title inside the same row, and forwards its click', () => {
            fixture.detectChanges();
            expect(element('jhi-course-sidebar-toggle-button')).toBeNull();

            fixture.componentRef.setInput('isSidebarCollapsed', true);
            fixture.detectChanges();

            expect(title().previousElementSibling?.tagName.toLowerCase()).toBe('jhi-course-sidebar-toggle-button');
            expect(actions().querySelector('jhi-course-sidebar-toggle-button')).toBeNull();

            const toggled = vi.fn();
            component.toggleSidebar.subscribe(toggled);
            fixture.debugElement.query(By.directive(CourseSidebarToggleButtonComponent)).componentInstance.toggleSidebar.emit();
            expect(toggled).toHaveBeenCalledOnce();
        });

        it('marks a test run with a tag next to the title instead of the diagonal ribbon', () => {
            fixture.detectChanges();
            expect(element('#testRunRibbon')).toBeNull();

            component.isTestRun.set(true);
            fixture.changeDetectorRef.detectChanges();

            const tag = element('#testRunRibbon')!;
            expect(tag.tagName.toLowerCase()).toBe('tumaet-ui-tag');
            expect(title().nextElementSibling).toBe(tag);
            expect(element('jhi-test-run-ribbon')).toBeNull();
        });

        it('shows only the AI feedback button, aligned to the right edge, when an instructor looks at a test run', () => {
            fixture.componentRef.setInput('instructorView', true);
            fixture.detectChanges();
            component.isTestRun.set(true);
            fixture.changeDetectorRef.detectChanges();

            expect(element('#exam-results-title')).toBeNull();
            expect(element('#testRunRibbon')).toBeNull();
            const aiButton = element('jhi-exam-request-ai-feedback-button')!;
            expect(aiButton.parentElement!.classList).toContain('justify-end');
            // the old float and the extra right margin left the button 8px short of the edge
            expect(aiButton.classList).not.toContain('float-right');
            expect(aiButton.classList).not.toContain('mr-2');
        });

        it('makes the back-to-overview button a small one', () => {
            fixture.detectChanges();

            const button = element('#back-to-overview-button')!;
            expect(button.getAttribute('data-testid')).toBe('exam-summary-back-button');
            expect(button.classList).toContain('tumaet:text-sm');
            expect(button.classList).not.toContain('tumaet:text-base');
        });

        it('styles the exercises heading like a section heading and keeps the note about unpublished results apart from it', () => {
            fixture.componentRef.setInput('studentExam', submittedExam({ publishResultsDate: dayjs().add(2, 'hours') }));
            fixture.detectChanges();

            const heading = element('h3[jhiTranslate="artemisApp.exam.exercises"]')!;
            expect(heading.classList).toContain('text-base');
            expect(heading.classList).toContain('font-semibold');
            expect(heading.getAttribute('data-testid')).toBe('exam-summary-heading');
            expect(heading.classList).toContain('mb-3!');
            expect(element('fa-icon.info-icon')!.parentElement!.classList).toContain('mb-6!');
        });

        it('adds no margins around the complaint area that would open an empty line above it', () => {
            fixture.componentRef.setInput('studentExam', submittedExam({ examStudentReviewStart: dayjs().subtract(1, 'hour'), examStudentReviewEnd: dayjs().add(1, 'hour') }));
            fixture.detectChanges();

            const complaintView = element('jhi-complaint-student-view')!;
            expect(complaintView).not.toBeNull();
            expect(complaintView.classList.length).toBe(0);
        });

        it.each([false, true])('lets the complaint area read the complaint as staff only in the instructor view (%s)', (instructorView) => {
            fixture.componentRef.setInput('studentExam', submittedExam({ examStudentReviewStart: dayjs().subtract(1, 'hour'), examStudentReviewEnd: dayjs().add(1, 'hour') }));
            fixture.componentRef.setInput('instructorView', instructorView);
            fixture.detectChanges();

            const complaintView = fixture.debugElement.query(By.directive(ComplaintsStudentViewComponent));
            expect(complaintView).not.toBeNull();
            expect(complaintView.componentInstance.forStaff()).toBe(instructorView);
        });

        it('caps the problem statement panel of every exercise card at 45% of the card, but not in the printout', () => {
            fixture.detectChanges();

            const content = element('.collapsible-content')!;
            expect(content.style.getPropertyValue('--resizeable-container-right-max-width')).toBe('45%');

            component.isPrinting.set(true);
            fixture.changeDetectorRef.detectChanges();

            expect(content.style.getPropertyValue('--resizeable-container-right-max-width')).toBe('none');
        });

        it('makes the plagiarism case link and the example solution toggle small buttons', () => {
            fixture.componentRef.setInput('studentExam', submittedExam({ exampleSolutionPublicationDate: dayjs().subtract(1, 'hour') }));
            fixture.detectChanges();
            component.plagiarismCaseInfos.set({ [textExercise.id!]: { id: 5, verdict: PlagiarismVerdict.PLAGIARISM } });
            fixture.changeDetectorRef.detectChanges();

            const link = fixture.debugElement.query(By.css('a[tumAetUiButton]')).nativeElement as HTMLElement;
            const toggle = element(`#show-sample-solution-button-${textExercise.id}`)!;
            for (const button of [link, toggle]) {
                expect(button.classList).toContain('tumaet:text-sm');
                expect(button.classList).not.toContain('tumaet:text-base');
            }
        });

        it('links each exercise to its plagiarism case as the server sends it', () => {
            const httpMock = TestBed.inject(HttpTestingController);
            fixture.detectChanges();

            // The server keys the infos by exercise id as JSON object keys, and sends the verdict as the name of the Java enum constant.
            httpMock
                .expectOne((request) => request.method === 'GET' && request.url.startsWith('/api/plagiarism/courses/1/plagiarism-cases'))
                .flush({
                    [textExercise.id!]: { id: 5, verdict: 'PLAGIARISM', createdByContinuousPlagiarismControl: false },
                    [modelingExercise.id!]: { id: 6, verdict: 'NO_PLAGIARISM', createdByContinuousPlagiarismControl: true },
                });
            fixture.detectChanges();

            const links = fixture.debugElement.queryAll(By.css('a[tumAetUiButton]'));
            expect(links.map((link) => link.nativeElement.getAttribute('href'))).toEqual(['/courses/1/plagiarism-cases/5', '/courses/1/plagiarism-cases/6']);
            expect(links.map((link) => link.injector.get(TumAetUiButtonDirective).severity())).toEqual(['danger', 'info']);
        });
    });

    describe('toggleShowSampleSolution', () => {
        it('should be called on button click', () => {
            component.exerciseInfos.set({
                1: { isCollapsed: false, displayExampleSolution: true } as ResultSummaryExerciseInfo,
            });
            exam.exampleSolutionPublicationDate = dayjs().subtract(1, 'hour');
            const toggleShowSampleSolutionSpy = vi.spyOn(component, 'toggleShowSampleSolution');

            fixture.detectChanges();

            const button = fixture.debugElement.nativeElement.querySelector(`#show-sample-solution-button-${textExercise.id}`);
            expect(button).toBeTruthy();

            button.click();
            expect(toggleShowSampleSolutionSpy).toHaveBeenCalled();
        });
    });
    it.each([false, true])('passes explicit management purpose %s to the example-solution download', (instructorView) => {
        fixture.componentRef.setInput('studentExam', { ...studentExam, exam: { ...exam, exampleSolutionPublicationDate: dayjs().subtract(1, 'hour') } });
        fixture.componentRef.setInput('instructorView', instructorView);
        fixture.detectChanges();
        const download = fixture.debugElement.query(By.directive(ProgrammingExerciseExampleSolutionRepoDownloadComponent));
        expect(download).not.toBeNull();
        expect(download.componentInstance.forStaff()).toBe(instructorView);
    });

    it.each([
        { testRun: false, instructorView: false, purpose: 'owner' },
        { testRun: true, instructorView: false, purpose: 'staff-preview' },
        { testRun: false, instructorView: true, purpose: 'staff-preview' },
    ])('derives reusable editor purpose from explicit context $purpose, test run $testRun, management $instructorView', async ({ testRun, instructorView, purpose }) => {
        const fileSubmission = { id: 5, submitted: true } as FileUploadSubmission;
        const fileParticipation = { id: 5, student: user, submissions: [fileSubmission] } as StudentParticipation;
        const fileExercise = { id: 5, type: ExerciseType.FILE_UPLOAD, studentParticipations: [fileParticipation], exerciseGroup } as FileUploadExercise;
        fixture.componentRef.setInput('studentExam', { ...studentExam, exercises: [...exercises, fileExercise] });
        fixture.detectChanges();
        component.isTestRun.set(testRun);
        fixture.componentRef.setInput('instructorView', instructorView);
        component.exerciseInfos.set({
            ...component.exerciseInfos(),
            1: { participation: textParticipation, submission: textSubmission, isCollapsed: false } as ResultSummaryExerciseInfo,
            3: { participation: modelingParticipation, submission: modelingSubmission, isCollapsed: false } as ResultSummaryExerciseInfo,
            5: { participation: fileParticipation, submission: fileSubmission, isCollapsed: false } as ResultSummaryExerciseInfo,
        });
        fixture.changeDetectorRef.detectChanges();
        for (const deferBlock of await fixture.getDeferBlocks()) {
            await deferBlock.render(DeferBlockState.Complete);
        }
        fixture.changeDetectorRef.detectChanges();
        for (const editorType of [TextExamSummaryComponent, ModelingExamSummaryComponent, FileUploadExamSummaryComponent]) {
            const editor = fixture.debugElement.query(By.directive(editorType)).componentInstance;
            expect(editor.viewingPurpose()).toBe(purpose);
        }
    });

    describe('a programming result that arrives while the page is open', () => {
        // The task indicators of the problem statement follow the websocket on their own. The points, the percentage, the icon and the total of the page come from the
        // grade information and from the participation, and have to follow the same result.
        const gradeBeforeGrading: StudentExamWithGradeDTO = {
            ...gradeInfo,
            studentResult: {
                overallPointsAchieved: 30,
                overallScoreAchieved: 37.5,
                exerciseGroupIdToExerciseResult: { 1: { exerciseId: programmingExercise.id!, achievedScore: 0, achievedPoints: 0, maxScore: 50 } as ExerciseResult },
            } as unknown as StudentResult,
            achievedPointsPerExercise: { [programmingExercise.id!]: 0 },
        };
        const gradeAfterGrading: StudentExamWithGradeDTO = {
            ...gradeInfo,
            studentResult: {
                overallPointsAchieved: 33.85,
                overallScoreAchieved: 42.31,
                exerciseGroupIdToExerciseResult: { 1: { exerciseId: programmingExercise.id!, achievedScore: 7.69, achievedPoints: 3.85, maxScore: 50 } as ExerciseResult },
            } as unknown as StudentResult,
            achievedPointsPerExercise: { [programmingExercise.id!]: 3.85 },
        };
        const gradedResult = { id: 77, rated: true, score: 7.69, successful: false, completionDate: dayjs() } as Result;

        beforeEach(() => {
            // an exam of its own: another spec moves the publication date of the shared one into the future
            fixture.componentRef.setInput('studentExam', { ...studentExam, exam: { ...exam, publishResultsDate: dayjs().subtract(1, 'hours') } as Exam });
        });

        function emitLiveResult(result: Result | undefined) {
            liveResultStreams.get(programmingParticipation.id!)!.next(result);
        }

        it('updates the points, the percentage, the icon, the participation and the total together', () => {
            const load = vi
                .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                .mockReturnValueOnce(of(structuredClone(gradeBeforeGrading)))
                .mockReturnValue(of(structuredClone(gradeAfterGrading)));
            fixture.detectChanges();
            expect(component.exerciseInfos()[programmingExercise.id!]).toMatchObject({ achievedPoints: 0, achievedPercentage: 0 });
            const iconBefore = component.exerciseInfos()[programmingExercise.id!].resultIconClass;

            emitLiveResult(gradedResult);

            const info = component.exerciseInfos()[programmingExercise.id!];
            expect(load).toHaveBeenCalledTimes(2);
            expect(info.achievedPoints).toBe(3.85);
            expect(info.achievedPercentage).toBeCloseTo(7.69, 2);
            expect(info.resultIconClass).not.toEqual(iconBefore);
            expect(info.participation?.submissions?.[0]?.results?.map((result) => result.id)).toContain(gradedResult.id);
            expect(component.studentExamGradeInfoDTO()?.studentResult.overallPointsAchieved).toBe(33.85);
        });

        it('keeps what the student collapsed or opened', () => {
            vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                .mockReturnValueOnce(of(structuredClone(gradeBeforeGrading)))
                .mockReturnValue(of(structuredClone(gradeAfterGrading)));
            fixture.detectChanges();
            component.exerciseInfos()[textExercise.id!].isCollapsed = true;
            component.toggleShowSampleSolution(programmingExercise.id!);

            emitLiveResult(gradedResult);

            expect(component.exerciseInfos()[textExercise.id!].isCollapsed).toBe(true);
            expect(component.exerciseInfos()[programmingExercise.id!].displayExampleSolution).toBe(true);
        });

        it('does not let a grade response that was requested earlier replace one that was requested later', () => {
            const initialResponse = new Subject<StudentExamWithGradeDTO>();
            const load = vi
                .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                .mockReturnValueOnce(initialResponse)
                .mockReturnValue(of(structuredClone(gradeAfterGrading)));
            fixture.detectChanges();

            // the result arrives while the first request is pending, and the reload is answered first
            emitLiveResult(gradedResult);
            expect(component.exerciseInfos()[programmingExercise.id!].achievedPoints).toBe(3.85);
            initialResponse.next(structuredClone(gradeBeforeGrading));

            expect(load).toHaveBeenCalledTimes(2);
            expect(component.exerciseInfos()[programmingExercise.id!].achievedPoints).toBe(3.85);
            expect(component.studentExamGradeInfoDTO()?.studentResult.overallPointsAchieved).toBe(33.85);
        });

        it('reconciles a result that the stream replays when the page opens', () => {
            liveResultStreams.set(programmingParticipation.id!, new BehaviorSubject<Result | undefined>(gradedResult));
            const load = vi
                .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                .mockReturnValueOnce(of(structuredClone(gradeBeforeGrading)))
                .mockReturnValue(of(structuredClone(gradeAfterGrading)));

            fixture.detectChanges();

            expect(load).toHaveBeenCalledTimes(2);
            expect(component.exerciseInfos()[programmingExercise.id!].achievedPoints).toBe(3.85);
            expect(component.studentExamGradeInfoDTO()?.studentResult.overallPointsAchieved).toBe(33.85);
        });

        it('shows the result of a rebuilt submission on that submission and not on the one the page was loaded with', () => {
            vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of(structuredClone(gradeAfterGrading)));
            fixture.detectChanges();
            const loadedSubmissionId = component.exerciseInfos()[programmingExercise.id!].participation?.submissions?.[0]?.id;

            emitLiveResult({ ...gradedResult, submission: { id: 9999, commitHash: 'newcommit' } as ProgrammingSubmission } as Result);

            const submissions = component.exerciseInfos()[programmingExercise.id!].participation?.submissions;
            expect(submissions?.[0]?.id).toBe(9999);
            expect(submissions?.[0]?.results?.map((result) => result.id)).toEqual([gradedResult.id]);
            expect(submissions?.[1]?.id).toBe(loadedSubmissionId);
            expect((submissions?.[1]?.results ?? []).map((result) => result.id)).not.toContain(gradedResult.id);
        });

        it('ignores a pending or failed Athena result when choosing the latest completed result', () => {
            const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of(structuredClone(gradeBeforeGrading)));
            fixture.detectChanges();
            emitLiveResult({ ...gradedResult, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: false });

            expect(load).toHaveBeenCalledTimes(1);
            expect(component.exerciseInfos()[programmingExercise.id!].submission?.results ?? []).toHaveLength(0);
        });

        it('orders results for the same submission by completion time and breaks ties by id', () => {
            const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of(structuredClone(gradeAfterGrading)));
            fixture.detectChanges();
            emitLiveResult(gradedResult);
            const loadsAfterLatestBuild = load.mock.calls.length;

            emitLiveResult({ ...gradedResult, id: 80, completionDate: dayjs(gradedResult.completionDate).subtract(1, 'minute') });
            expect(load).toHaveBeenCalledTimes(loadsAfterLatestBuild);

            emitLiveResult({ ...gradedResult, id: 76, completionDate: dayjs(gradedResult.completionDate).add(1, 'minute') });
            emitLiveResult({ ...gradedResult, id: 75, completionDate: dayjs(gradedResult.completionDate).add(1, 'minute') });
            expect(component.exerciseInfos()[programmingExercise.id!].submission?.results?.map((result) => result.id)).toEqual([76]);
            expect(load).toHaveBeenCalledTimes(loadsAfterLatestBuild + 1);
        });

        it('keeps the refreshed submission when a delayed build for the earlier commit finishes', () => {
            const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of(structuredClone(gradeAfterGrading)));
            fixture.detectChanges();
            emitLiveResult({ ...gradedResult, submission: { id: 10 } });
            const updatedSubmission = { id: 11, results: [{ ...gradedResult, id: 78 }] };
            const exercise = { ...programmingExercise, studentParticipations: [{ ...programmingParticipation, submissions: [updatedSubmission] }] };
            fixture.componentRef.setInput('studentExam', { ...component.studentExam(), exercises: [exercise] });
            fixture.detectChanges();
            const loadsAfterRefresh = load.mock.calls.length;

            emitLiveResult({ ...gradedResult, id: 79, completionDate: dayjs().add(1, 'minute'), submission: { id: 10 } });

            expect(component.exerciseInfos()[programmingExercise.id!].submission?.id).toBe(11);
            expect(component.exerciseInfos()[programmingExercise.id!].submission?.results?.[0]?.id).toBe(78);
            expect(load).toHaveBeenCalledTimes(loadsAfterRefresh);
        });

        it('does not reload anything for the result the page already shows', () => {
            const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of(structuredClone(gradeBeforeGrading)));
            fixture.detectChanges();

            // the stream replays what it holds, and an undefined value is its initial state
            emitLiveResult(undefined);
            emitLiveResult({ id: 5, rated: true, score: 0, completionDate: dayjs() } as Result);
            const loadsForTheKnownResult = load.mock.calls.length;
            emitLiveResult({ id: 5, rated: true, score: 0, completionDate: dayjs() } as Result);

            expect(load).toHaveBeenCalledTimes(loadsForTheKnownResult);
        });

        it('asks again until the grade information contains the result', async () => {
            vi.useFakeTimers();
            try {
                const load = vi
                    .spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary')
                    .mockReturnValueOnce(of(structuredClone(gradeBeforeGrading)))
                    // the websocket message can overtake the commit the grade information is read from
                    .mockReturnValueOnce(of(structuredClone(gradeBeforeGrading)))
                    .mockReturnValue(of(structuredClone(gradeAfterGrading)));
                fixture.detectChanges();

                emitLiveResult(gradedResult);
                expect(component.exerciseInfos()[programmingExercise.id!].achievedPoints).toBe(0);
                await vi.advanceTimersByTimeAsync(1000);

                expect(component.exerciseInfos()[programmingExercise.id!].achievedPoints).toBe(3.85);
                await vi.advanceTimersByTimeAsync(30000);
                expect(load).toHaveBeenCalledTimes(3);
            } finally {
                vi.useRealTimers();
            }
        });

        it('gives up after a bounded number of attempts', async () => {
            vi.useFakeTimers();
            try {
                const load = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary').mockReturnValue(of(structuredClone(gradeBeforeGrading)));
                fixture.detectChanges();

                emitLiveResult(gradedResult);
                await vi.advanceTimersByTimeAsync(120000);

                expect(load.mock.calls.length).toBeGreaterThan(2);
                expect(load.mock.calls.length).toBeLessThanOrEqual(6);
            } finally {
                vi.useRealTimers();
            }
        });

        it('does not listen for results when an instructor looks at the summary', () => {
            fixture.componentRef.setInput('instructorView', true);
            fixture.componentRef.setInput('managementGradeInfo', structuredClone(gradeBeforeGrading));
            fixture.detectChanges();

            expect(liveResultStreams.size).toBe(0);
        });
    });
});

describe.each([
    { name: 'published real exam', url: ['', ''], testRun: false },
    { name: 'genuine test run before real publication', url: ['', 'test-runs', '', 'summary'], testRun: true },
])('ExamResultSummary supplied management scores: $name', ({ url, testRun }) => {
    sharedSetup(url, true);

    function setScoredAttempt() {
        const scoredAttempt: StudentExam = {
            ...studentExam,
            testRun,
            exam: { ...exam, publishResultsDate: testRun ? dayjs().add(1, 'day') : publishResultsDate },
            exercises: [{ ...textExercise, maxPoints: 10 }],
        };
        fixture.componentRef.setInput('studentExam', scoredAttempt);
        fixture.componentRef.setInput('instructorView', true);
        return { ...gradeInfo, achievedPointsPerExercise: { 1: 6 } };
    }

    function expectEarnedScore() {
        expect.soft(component.exerciseInfos()[1].achievedPoints).toBe(6);
        expect.soft(component.exerciseInfos()[1].achievedPercentage).toBe(60);
        const score = fixture.nativeElement.querySelector('[data-testid="exercise-result-score"]') as HTMLElement;
        expect(score).not.toBeNull();
        expect.soft(score.textContent).toContain('[6 / 10');
        expect.soft(score.querySelector('[data-testid="achieved-percentage"]')?.textContent ?? '').toContain('60%');
    }

    it('keeps supplied nonzero points in final state and the real rendered score header without another request', () => {
        const supplied = setScoredAttempt();
        fixture.componentRef.setInput('managementGradeInfo', supplied);
        const management = vi.spyOn(TestBed.inject(StudentExamService), 'find');
        const owner = vi.spyOn(examParticipationService, 'loadStudentExamGradeInfoForSummary');
        fixture.detectChanges();
        expect(management).not.toHaveBeenCalled();
        expect(owner).not.toHaveBeenCalled();
        expectEarnedScore();
    });

    it('retains asynchronously loaded management scores in the real header', () => {
        const supplied = setScoredAttempt();
        const response = new Subject<HttpResponse<StudentExamWithGradeDTO>>();
        vi.spyOn(TestBed.inject(StudentExamService), 'find').mockReturnValue(response);
        fixture.detectChanges();
        expect(component.exerciseInfos()[1].achievedPoints).toBeUndefined();
        response.next(new HttpResponse({ body: supplied }));
        fixture.detectChanges();
        expectEarnedScore();
        response.complete();
    });
});
