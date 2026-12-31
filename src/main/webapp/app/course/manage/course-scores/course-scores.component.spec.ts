import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockLanguageHelper, MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { User } from 'app/account/user/user.model';
import { CourseScoresComponent, HighlightType } from 'app/course/manage/course-scores/course-scores.component';
import {
    COURSE_OVERALL_POINTS_KEY,
    COURSE_OVERALL_SCORE_KEY,
    EMAIL_KEY,
    NAME_KEY,
    PRESENTATION_POINTS_KEY,
    PRESENTATION_SCORE_KEY,
    USERNAME_KEY,
} from 'app/shared-ui/export/export-constants';
import { CourseManagementService, StudentCoursePointsDTO } from 'app/course/manage/services/course-management.service';
import { ParticipantScoreApi } from 'app/openapi/api/participant-score-api';
import type { CourseGradeOverview } from 'app/openapi/model/course-grade-overview';
import { Course } from 'app/course/shared/entities/course.model';
import { Exercise, ExerciseType, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { roundScorePercentSpecifiedByCourseSettings } from 'app/foundation/util/utils';
import dayjs from 'dayjs/esm';
import { MockComponent, MockProvider } from 'ng-mocks';
import { Subject, forkJoin, of, throwError } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseScoresStudentStatistics } from './course-scores-student-statistics';
import { GradeType, GradingScale } from 'app/assessment/shared/entities/grading-scale.model';
import { GradingService } from 'app/assessment/manage/grading/grading-service';
import { GradeStep } from 'app/assessment/shared/entities/grade-step.model';
import { ParticipantScoresDistributionComponent } from 'app/course/participant-scores/participant-scores-distribution/participant-scores-distribution.component';
import { CsvDecimalSeparator, CsvExportOptions, CsvFieldSeparator, CsvQuoteStrings } from 'app/shared-ui/export/modal/export-modal.component';
import { ExportButtonComponent } from 'app/shared-ui/export/button/export-button.component';
import { CommonSpreadsheetCellObject } from 'app/shared-ui/export/row-builder/excel-export-row-builder';
import { JhiLanguageHelper } from 'app/core/language/shared/language.helper';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { PlagiarismCaseScoreDTO } from 'app/plagiarism/shared/entities/PlagiarismCase';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ExerciseTypeStatisticsMap } from 'app/course/manage/course-scores/exercise-type-statistics-map';
import { MODULE_FEATURE_PLAGIARISM } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { GradingScaleApi } from 'app/openapi/api/grading-scale-api';
import type { GradingScale as GradingScaleResponse } from 'app/openapi/model/grading-scale';
import { toGradingScaleResponse } from 'test/helpers/sample/grading-scale-response';

describe('CourseScoresComponent', () => {
    let fixture: ComponentFixture<CourseScoresComponent>;
    let component: CourseScoresComponent;
    let courseManagementService: CourseManagementService;
    let participantScoreApi: ParticipantScoreApi;
    let gradingService: GradingService;
    let gradingScaleApi: GradingScaleApi;
    let plagiarismCasesService: PlagiarismCasesService;
    let profileService: ProfileService;

    const exerciseWithFutureReleaseDate = {
        title: 'exercise with future release date',
        releaseDate: dayjs().add(1, 'day'),
        id: 6,
        type: ExerciseType.TEXT,
        includedInOverallScore: IncludedInOverallScore.NOT_INCLUDED,
        maxPoints: 10,
    } as Exercise;

    const overallPoints = 10 + 10 + 10;
    const exerciseMaxPointsPerType = new ExerciseTypeStatisticsMap();
    const textIncludedWith10Points10BonusPoints = {
        title: 'exercise', // testing duplicated titles
        id: 1,
        dueDate: dayjs().add(5, 'minutes'),
        type: ExerciseType.TEXT,
        includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
        maxPoints: 10,
        bonusPoints: 10,
    } as Exercise;
    const sharedDueDate = dayjs().add(4, 'minutes');
    const quizIncludedWith10Points0BonusPoints = {
        title: 'exercise', // testing duplicated titles
        id: 2,
        dueDate: sharedDueDate,
        type: ExerciseType.QUIZ,
        includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
        maxPoints: 10,
        bonusPoints: 0,
    } as Exercise;
    const fileBonusWith10Points0BonusPoints = {
        title: 'exercise three',
        id: 3,
        dueDate: sharedDueDate,
        type: ExerciseType.FILE_UPLOAD,
        includedInOverallScore: IncludedInOverallScore.INCLUDED_AS_BONUS,
        maxPoints: 10,
        bonusPoints: 0,
    } as Exercise;
    const modelingIncludedWith10Points0BonusPoints = {
        title: 'exercise four',
        id: 4,
        dueDate: dayjs().add(2, 'minutes'),
        type: ExerciseType.MODELING,
        includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
        maxPoints: 10,
        bonusPoints: 0,
    } as Exercise;
    const quizNotIncludedWith10Points0BonusPoints = {
        title: 'exercise five',
        id: 5,
        dueDate: sharedDueDate,
        type: ExerciseType.QUIZ,
        includedInOverallScore: IncludedInOverallScore.NOT_INCLUDED,
        maxPoints: 10,
        bonusPoints: 0,
    } as Exercise;
    const modelingNotIncludedWith10Points0BonusPoints = {
        title: 'exercise six',
        id: 6,
        dueDate: sharedDueDate,
        type: ExerciseType.MODELING,
        includedInOverallScore: IncludedInOverallScore.NOT_INCLUDED,
        maxPoints: 10,
        bonusPoints: 0,
    } as Exercise;

    const course = {
        id: 1,
        exercises: [
            quizIncludedWith10Points0BonusPoints,
            exerciseWithFutureReleaseDate,
            quizNotIncludedWith10Points0BonusPoints,
            textIncludedWith10Points10BonusPoints,
            fileBonusWith10Points0BonusPoints,
            modelingIncludedWith10Points0BonusPoints,
            modelingNotIncludedWith10Points0BonusPoints,
        ],
        accuracyOfScores: 1,
    } as Course;

    const user1 = {
        name: 'user1',
        login: 'user1login',
        email: 'user1mail',
        id: 1,
    } as User;
    const user2 = {
        name: 'user2',
        login: 'user2login',
        email: 'user2mail',
        id: 2,
    } as User;
    const participation1 = {
        id: 1,
        student: user1,
        exercise: textIncludedWith10Points10BonusPoints,
        submissions: [{ results: [{ score: 200 } as Result] }],
        presentationScore: 100,
    } as StudentParticipation;

    const createGradeScore = (userId: number, exerciseId: number, score: number, presentationScore = 0) => ({
        userId,
        exerciseId,
        score,
        presentationScore,
    });
    const studentPoints: Record<number, StudentCoursePointsDTO> = {
        1: { overallPoints: 50, uncappedPoints: 50, presentationPoints: 10, pointsByType: { text: 20, modeling: 10, 'file-upload': 10 } },
        2: { overallPoints: 15, uncappedPoints: 15, presentationPoints: 0, pointsByType: { modeling: 5, 'file-upload': 10 } },
    };
    const courseGradeInformation: CourseGradeOverview = {
        studentPoints,
        featureBonusPoints: { [user1.id!]: 4.5 },
        gradeScores: [
            createGradeScore(1, 1, 200, 100),
            createGradeScore(1, 4, 100, 0),
            createGradeScore(1, 3, 100, 0),
            createGradeScore(1, 4, 100, 0),
            createGradeScore(2, 4, 50, 0),
            createGradeScore(2, 3, 100, 0),
            createGradeScore(2, 4, 50, 0),
            createGradeScore(1, 5, 100, 0),
            createGradeScore(2, 5, 100, 0),
            createGradeScore(1, 6, 100, 100),
            createGradeScore(2, 6, 100, 0),
        ],

        students: [
            {
                id: 1,
                login: 'user1login',
                firstName: 'user1',
                lastName: '',
                name: 'user1',
                email: 'user1mail',
            },
            {
                id: 2,
                login: 'user2login',
                firstName: 'user2',
                lastName: '',
                name: 'user2',
                email: 'user2mail',
            },
        ],
    };
    const page = {
        snapshot: 'course-snapshot',
        page: 0,
        total: 2,
        rows: courseGradeInformation.students!.map((student, i) => ({
            student,
            points: studentPoints[student.id],
            participated: i ? 2 : 3,
            successful: i ? 1 : 3,
            plagiarism: false,
            score: i ? 37.5 : 125,
        })),
        summary: {
            includedPoints: [15, 50],
            totalPoints: [25, 60],
            average: { overallPoints: 32.5, uncappedPoints: 32.5, presentationPoints: 5, pointsByType: { text: 10, modeling: 7.5, 'file-upload': 10 } },
            averageParticipated: 2.5,
            averageSuccessful: 2,
        },
    };

    /** Exercise-level details are now calculated only for the full export. */
    function exportStatistics() {
        let result: CourseScoresStudentStatistics[] = [];
        forkJoin([participantScoreApi.getGradeOverviewForCourse(1), plagiarismCasesService.getCoursePlagiarismCasesForScores(1)]).subscribe(([grades, cases]) => {
            result = component['calculateStudentLevelStatistics'](grades, cases);
        });
        return result;
    }

    const pointsOfStudent1 = new ExerciseTypeStatisticsMap();
    const pointsOfStudent2 = new ExerciseTypeStatisticsMap();

    const gradeStep: GradeStep = {
        gradeName: 'A',
        lowerBoundInclusive: true,
        lowerBoundPercentage: 0,
        upperBoundInclusive: true,
        upperBoundPercentage: 100,
        isPassingGrade: true,
    };
    const gradingScale: GradingScale = {
        gradeType: GradeType.GRADE,
        gradeSteps: [gradeStep],
    };
    const gradingScaleWithGradedPresentations: GradingScale = {
        gradeType: GradeType.GRADE,
        gradeSteps: [gradeStep],
        presentationsNumber: 2,
        presentationsWeight: 25,
    };

    const setupMocks = () => {
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(gradingScaleApi, 'getGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(gradingScaleWithGradedPresentations)));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));
        fixture.detectChanges();
    };

    beforeEach(async () => {
        exerciseMaxPointsPerType.setValue(ExerciseType.QUIZ, quizIncludedWith10Points0BonusPoints, 10);
        exerciseMaxPointsPerType.setValue(ExerciseType.FILE_UPLOAD, fileBonusWith10Points0BonusPoints, 10);
        exerciseMaxPointsPerType.setValue(ExerciseType.MODELING, modelingIncludedWith10Points0BonusPoints, 10);
        exerciseMaxPointsPerType.set(ExerciseType.PROGRAMMING, new Map());
        exerciseMaxPointsPerType.setValue(ExerciseType.TEXT, textIncludedWith10Points10BonusPoints, 10);

        pointsOfStudent1.setValue(ExerciseType.QUIZ, quizIncludedWith10Points0BonusPoints, Number.NaN);
        pointsOfStudent1.setValue(ExerciseType.FILE_UPLOAD, fileBonusWith10Points0BonusPoints, 10);
        pointsOfStudent1.setValue(ExerciseType.MODELING, modelingIncludedWith10Points0BonusPoints, 10);
        pointsOfStudent1.set(ExerciseType.PROGRAMMING, new Map());
        pointsOfStudent1.setValue(ExerciseType.TEXT, textIncludedWith10Points10BonusPoints, 20);

        pointsOfStudent2.setValue(ExerciseType.QUIZ, quizIncludedWith10Points0BonusPoints, Number.NaN);
        pointsOfStudent2.setValue(ExerciseType.FILE_UPLOAD, fileBonusWith10Points0BonusPoints, 10);
        pointsOfStudent2.setValue(ExerciseType.MODELING, modelingIncludedWith10Points0BonusPoints, 5);
        pointsOfStudent2.set(ExerciseType.PROGRAMMING, new Map());
        pointsOfStudent2.setValue(ExerciseType.TEXT, textIncludedWith10Points10BonusPoints, Number.NaN);

        await TestBed.configureTestingModule({
            imports: [CourseScoresComponent],
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: { params: of({ courseId: 1 }) },
                },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: JhiLanguageHelper, useClass: MockLanguageHelper },
                MockProvider(AlertService),
                MockProvider(GradingScaleApi, { getGradingScaleForCourse: () => of(toGradingScaleResponse(new GradingScale())) }),
                MockProvider(GradingService, {
                    sortGradeSteps: (steps) => steps,
                }),
                { provide: AccountService, useClass: MockAccountService },
                { provide: ProfileService, useClass: MockProfileService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(CourseScoresComponent, {
                remove: { imports: [ParticipantScoresDistributionComponent, ExportButtonComponent, HelpIconComponent] },
                add: { imports: [MockComponent(ParticipantScoresDistributionComponent), MockComponent(ExportButtonComponent), MockComponent(HelpIconComponent)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(CourseScoresComponent);
        component = fixture.componentInstance;
        courseManagementService = TestBed.inject(CourseManagementService);
        participantScoreApi = TestBed.inject(ParticipantScoreApi);
        gradingService = TestBed.inject(GradingService);
        gradingScaleApi = TestBed.inject(GradingScaleApi);
        plagiarismCasesService = TestBed.inject(PlagiarismCasesService);
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(of(courseGradeInformation));
        vi.spyOn(courseManagementService, 'getCourseScorePage').mockReturnValue(of(page));
        profileService = fixture.debugElement.injector.get(ProfileService);
        const profileInfo = { activeModuleFeatures: [MODULE_FEATURE_PLAGIARISM] } as ProfileInfo;
        const getProfileInfoMock = vi.spyOn(profileService, 'getProfileInfo');
        getProfileInfoMock.mockReturnValue(profileInfo);
    });

    afterEach(() => {
        quizIncludedWith10Points0BonusPoints.title = 'exercise'; // testing duplicated titles
        textIncludedWith10Points10BonusPoints.title = 'exercise'; // testing duplicated titles
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(component).not.toBeNull();
    });

    it('should filter and sort exercises', () => {
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        fixture.detectChanges();

        expect(component.course()).toEqual(course);
        expect(component.includedExercises()).toEqual([
            modelingIncludedWith10Points0BonusPoints,
            quizIncludedWith10Points0BonusPoints,
            fileBonusWith10Points0BonusPoints,
            textIncludedWith10Points10BonusPoints,
        ]);
    });

    it('should make duplicated titles unique', () => {
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        fixture.detectChanges();
        expect(quizIncludedWith10Points0BonusPoints.title).toBe(`exercise (id=2)`);
        expect(textIncludedWith10Points10BonusPoints.title).toBe(`exercise (id=1)`);
    });

    it.each(['student.login', 'student.name', 'overallPoints', 'sumPointsPerExerciseType.text'])('requests a globally sorted page by %s', (field) => {
        setupMocks();
        vi.mocked(courseManagementService.getCourseScorePage).mockReturnValueOnce(of({ rows: [page.rows[1]], total: 1, page: 0, snapshot: page.snapshot }));
        component.table.changeSort({ field, order: -1 });
        expect(courseManagementService.findWithExercises).toHaveBeenCalledTimes(1);
        expect(gradingScaleApi.getGradingScaleForCourse).toHaveBeenCalledTimes(1);
        expect(courseManagementService.getCourseScorePage).toHaveBeenLastCalledWith(
            1,
            expect.objectContaining({ sort: field, ascending: false, page: 0, snapshot: page.snapshot }),
        );
        expect(component.studentStatistics().map((row) => row.student.login)).toEqual(['user2login']);
        expect(component.studentCount()).toBe(2);
        expect(component.averageNumberOfOverallPoints()).toBe(32.5);
        expect(component.medianPointsIncluded()).toBe(32.5);
        expect(component.scoresToDisplay()).toEqual([37.5, 125]);
    });

    it('should group exercises and calculate exercise max score', () => {
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));
        fixture.detectChanges();

        expect(participantScoreApi.getGradeOverviewForCourse).not.toHaveBeenCalled();
        expect(component.maxNumberOfOverallPoints()).toEqual(overallPoints);
        expect(component.exerciseMaxPointsPerType).toEqual(exerciseMaxPointsPerType);
    });

    it('uses the best exercise grade and counts every presentation when several grades match', () => {
        vi.mocked(participantScoreApi.getGradeOverviewForCourse).mockReturnValue(
            of({
                students: [courseGradeInformation.students![0]],
                studentPoints: { 1: { overallPoints: 10, uncappedPoints: 10, presentationPoints: 0, pointsByType: { text: 10 } } },
                gradeScores: [createGradeScore(1, 1, 20, 75), createGradeScore(1, 1, 100, 25)],
            }),
        );
        setupMocks();

        const [student] = exportStatistics();
        expect(student.pointsPerExercise.get(1)).toBe(10);
        expect(student.presentationScore).toBe(100);
        expect(textIncludedWith10Points10BonusPoints.numberOfParticipationsWithRatedResult).toBe(1);
    });

    it('hides previous statistics when a replacement snapshot has no students', () => {
        setupMocks();
        expect(fixture.nativeElement.querySelector('#median_points')).not.toBeNull();
        vi.mocked(courseManagementService.getCourseScorePage).mockReturnValueOnce(
            of({
                snapshot: 'empty',
                page: 0,
                total: 0,
                rows: [],
                summary: {
                    includedPoints: [],
                    totalPoints: [],
                    average: { overallPoints: 0, uncappedPoints: 0, presentationPoints: 0, pointsByType: {} },
                    averageParticipated: 0,
                    averageSuccessful: 0,
                },
            }),
        );

        component.table.changePage(0);
        fixture.detectChanges();
        expect(component.studentCount()).toBe(0);
        expect(fixture.nativeElement.querySelector('#median_points')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="student-score-table"]')).not.toBeNull();
    });

    it('refreshes exercise columns and maximum points with a new snapshot before allowing export', () => {
        setupMocks();
        const extra = { ...quizIncludedWith10Points0BonusPoints, id: 88, title: 'Final quiz', maxPoints: 30 };
        const updated = { ...course, exercises: [...course.exercises!, extra] };
        vi.mocked(courseManagementService.findWithExercises).mockReturnValue(of(new HttpResponse({ body: updated })));
        const exportExcel = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});

        component.exportResults();
        expect(exportExcel).not.toHaveBeenCalled();
        expect(component.scoresUnavailable()).toBe(true);
        expect(component.maxNumberOfOverallPoints()).toBe(40);

        component.table.changePage(0);
        expect(component.maxNumberOfOverallPoints()).toBe(80);
        expect(component.scoresUnavailable()).toBe(false);
        component.exportResults();
        expect(exportExcel.mock.calls[0][0]).toContain('Final quiz');
    });

    it('blocks export when the grading scale was removed since the table loaded', () => {
        setupMocks();
        vi.mocked(gradingScaleApi.getGradingScaleForCourse).mockReturnValue(of(null as unknown as GradingScaleResponse));
        const exportExcel = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});
        component.exportResults();
        expect(exportExcel).not.toHaveBeenCalled();
        expect(component.scoresUnavailable()).toBe(true);
    });

    it('reports an export error and discards a retried download after navigating to another course', () => {
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(gradingScaleApi, 'getGradingScaleForCourse').mockReturnValue(of(null as unknown as GradingScaleResponse));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));
        const alert = vi.spyOn(TestBed.inject(AlertService), 'error');
        const exportExcel = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});
        const results = new Subject<CourseGradeOverview>();
        vi.mocked(participantScoreApi.getGradeOverviewForCourse)
            .mockReturnValueOnce(throwError(() => ({ status: 403 })))
            .mockReturnValueOnce(results);
        fixture.detectChanges();
        expect(component.studentStatistics()[0].gradeName).toBeUndefined();
        component.exportResults();
        expect(alert).toHaveBeenCalledWith('error.http.403');
        expect(component.exporting()).toBe(false);

        component.exportResults();
        component.course.set({ id: 2 } as Course);
        results.next(courseGradeInformation);
        results.complete();
        expect(exportExcel).not.toHaveBeenCalled();
        expect(component.exporting()).toBe(false);
    });

    it('blocks export if the overview omits a student total', () => {
        vi.mocked(participantScoreApi.getGradeOverviewForCourse).mockReturnValue(of({ ...courseGradeInformation, studentPoints: { 1: courseGradeInformation.studentPoints![1] } }));
        setupMocks();
        const exportExcel = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});
        component.exportResults();
        expect(component.scoresUnavailable()).toBe(true);
        expect(exportExcel).not.toHaveBeenCalled();
    });

    it('requests the entire grade breakdown only for export, even when no rows match', () => {
        vi.mocked(courseManagementService.getCourseScorePage).mockRestore();
        vi.mocked(participantScoreApi.getGradeOverviewForCourse).mockRestore();
        const http = TestBed.inject(HttpTestingController);
        setupMocks();
        const first = http.expectOne({ method: 'POST', url: 'api/assessment/courses/1/grade-scores/page' });
        expect(first.request.body).toMatchObject({ page: 0, size: 50, sort: 'student.name' });
        first.flush(page);
        http.expectNone((req) => req.url.endsWith('/overview') || req.url.endsWith('/course-scores'));
        component.table.search.set('no match');
        component.table.changePage(0);
        http.expectOne('api/assessment/courses/1/grade-scores/page').flush({ total: 0, page: 0, snapshot: page.snapshot });
        const exportExcel = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});
        component.exportResults();
        http.expectOne({ method: 'GET', url: '/api/assessment/courses/1/grade-scores/overview' }).flush(courseGradeInformation);
        expect(exportExcel.mock.calls[0][1]).toHaveLength(7);
        expect(component.studentStatistics()).toHaveLength(0);
        expect(component.exportReady()).toBe(true);
    });

    it('should calculate per student score', () => {
        setupMocks();

        expect(exportStatistics()[0].pointsPerExerciseType).toEqual(pointsOfStudent1);
        expect(component.studentStatistics()[0].numberOfParticipatedExercises).toBe(3);
        expect(component.studentStatistics()[0].numberOfSuccessfulExercises).toBe(3);
        expect(component.studentStatistics()[0].presentationPoints).toBe(10);
        expect(component.studentStatistics()[0].overallPoints).toBe(50);

        expect(exportStatistics()[1].pointsPerExerciseType).toEqual(pointsOfStudent2);
        expect(component.studentStatistics()[1].numberOfParticipatedExercises).toBe(2);
        expect(component.studentStatistics()[1].numberOfSuccessfulExercises).toBe(1);
        expect(component.studentStatistics()[1].presentationPoints).toBe(0);
        expect(component.studentStatistics()[1].overallPoints).toBe(15);

        expect(component.maxNumberOfPresentationPoints()).toBe(10);
        expect(component.averageNumberOfPresentationPoints()).toBe(5);

        expect(component.exportReady()).toBe(true);
    });

    it('should cap the points of exercise variants in a group at the group max points', () => {
        const variantGroup = { id: 100, maxPoints: 10 };
        const variantA = {
            title: 'variant A',
            id: 101,
            dueDate: dayjs().add(5, 'minutes'),
            type: ExerciseType.TEXT,
            includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
            maxPoints: 10,
            bonusPoints: 0,
            exerciseVariantGroup: variantGroup,
        } as Exercise;
        const variantB = {
            title: 'variant B',
            id: 102,
            dueDate: dayjs().add(5, 'minutes'),
            type: ExerciseType.TEXT,
            includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
            maxPoints: 10,
            bonusPoints: 0,
            exerciseVariantGroup: variantGroup,
        } as Exercise;
        const variantCourse = { id: 1, exercises: [variantA, variantB], accuracyOfScores: 1 } as Course;
        const variantGradeInfo: CourseGradeOverview = {
            studentPoints: { 1: { overallPoints: 10, uncappedPoints: 20, presentationPoints: 0, pointsByType: { text: 10 } } },
            // The student solved both variants fully, which would be 20 points without the cap.
            gradeScores: [createGradeScore(1, 101, 100), createGradeScore(1, 102, 100)],
            students: [{ id: 1, login: 'user1login', firstName: 'user1', lastName: '', name: 'user1', email: 'user1mail' }],
        };

        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: variantCourse })));
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(of(variantGradeInfo));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));

        fixture.detectChanges();

        // Denominator: the group contributes its cap (10), not the sum of both variants' max points (20).
        expect(component.maxNumberOfOverallPoints()).toBe(10);
        // Numerator: the student's combined variant points are capped at the group max (10) instead of summing to 20.
        expect(exportStatistics()[0].overallPoints).toBe(10);

        // The excess-variant-points column reports the 10 points (20 earned - 10 credited) that the cap removed.
        expect(component.variantCapReducesPoints()).toBe(true);
        expect(component.maxNumberOfExcessVariantPoints()).toBe(10);
        expect(exportStatistics()[0].excessVariantPoints).toBe(10);

        // The uncapped column reports the 20 points the student earned before the cap, so that uncapped - excess = overall.
        expect(component.maxNumberOfUncappedPoints()).toBe(20);
        expect(exportStatistics()[0].overallPointsUncapped).toBe(20);
    });

    it('should keep uncapped - excess = overall when a binding variant cap combines with graded presentations', () => {
        const variantGroup = { id: 100, maxPoints: 10 };
        const makeVariant = (id: number) =>
            ({
                title: `variant ${id}`,
                id,
                dueDate: dayjs().add(5, 'minutes'),
                type: ExerciseType.TEXT,
                includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
                maxPoints: 10,
                bonusPoints: 0,
                exerciseVariantGroup: variantGroup,
            }) as Exercise;
        const variantCourse = { id: 1, exercises: [makeVariant(101), makeVariant(102)], accuracyOfScores: 1 } as Course;
        const variantGradeInfo: CourseGradeOverview = {
            studentPoints: { 1: { overallPoints: 13.3, uncappedPoints: 23.3, presentationPoints: 3.3, pointsByType: { text: 10 } } },
            // Both variants solved fully (20 uncapped, capped to 10) and both presentations held with full marks.
            gradeScores: [createGradeScore(1, 101, 100, 100), createGradeScore(1, 102, 100, 100)],
            students: [{ id: 1, login: 'user1login', firstName: 'user1', lastName: '', name: 'user1', email: 'user1mail' }],
        };

        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: variantCourse })));
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(of(variantGradeInfo));
        vi.spyOn(gradingScaleApi, 'getGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(gradingScaleWithGradedPresentations)));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));

        fixture.detectChanges();

        // Presentations add 25% weight on top of the capped max of 10: (-10 / (25 - 100)) * 100 * 25 / 100 = 3.3 (rounded).
        expect(component.maxNumberOfPresentationPoints()).toBe(3.3);
        const student = exportStatistics()[0];
        expect(student.presentationPoints).toBe(3.3);
        // Presentation points count toward both the credited and the uncapped totals, while the excess column stays a
        // pure variant-cap difference — so the exported relation uncapped - excess = overall holds for both rows.
        expect(student.overallPoints).toBe(13.3);
        expect(student.overallPointsUncapped).toBe(23.3);
        expect(student.excessVariantPoints).toBe(10);
        expect(student.overallPointsUncapped - student.excessVariantPoints).toBe(student.overallPoints);
        expect(component.maxNumberOfOverallPoints()).toBe(13.3);
        expect(component.maxNumberOfUncappedPoints()).toBe(23.3);
        expect(component.maxNumberOfExcessVariantPoints()).toBe(10);
        expect(component.maxNumberOfUncappedPoints() - component.maxNumberOfExcessVariantPoints()).toBe(component.maxNumberOfOverallPoints());
    });

    it('should not show the variant columns when the group cap cannot reduce any points', () => {
        // The group's cap (50) is higher than the combined points of its variants (20), so it can never bite.
        const variantGroup = { id: 100, maxPoints: 50 };
        const makeVariant = (id: number) =>
            ({
                title: `variant ${id}`,
                id,
                dueDate: dayjs().add(5, 'minutes'),
                type: ExerciseType.TEXT,
                includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
                maxPoints: 10,
                bonusPoints: 0,
                exerciseVariantGroup: variantGroup,
            }) as Exercise;
        const variantCourse = { id: 1, exercises: [makeVariant(101), makeVariant(102)], accuracyOfScores: 1 } as Course;
        const variantGradeInfo: CourseGradeOverview = {
            studentPoints: { 1: { overallPoints: 10, uncappedPoints: 20, presentationPoints: 0, pointsByType: { text: 10 } } },
            gradeScores: [createGradeScore(1, 101, 100), createGradeScore(1, 102, 100)],
            students: [{ id: 1, login: 'user1login', firstName: 'user1', lastName: '', name: 'user1', email: 'user1mail' }],
        };
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: variantCourse })));
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(of(variantGradeInfo));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));
        fixture.detectChanges();

        expect(component.variantCapReducesPoints()).toBe(false);

        const exportAsExcelStub = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});
        component.exportResults();
        const exportKeys = exportAsExcelStub.mock.calls[0][0];
        expect(exportKeys).not.toContain('Excess Variant Points');
        expect(exportKeys).not.toContain('Uncapped Course Points');
    });

    it('should export the uncapped and excess variant points columns when a group cap reduces points', () => {
        const variantGroup = { id: 100, maxPoints: 10 };
        const makeVariant = (id: number) =>
            ({
                title: `variant ${id}`,
                id,
                dueDate: dayjs().add(5, 'minutes'),
                type: ExerciseType.TEXT,
                includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
                maxPoints: 10,
                bonusPoints: 0,
                exerciseVariantGroup: variantGroup,
            }) as Exercise;
        const variantCourse = { id: 1, exercises: [makeVariant(101), makeVariant(102)], accuracyOfScores: 1 } as Course;
        const variantGradeInfo: CourseGradeOverview = {
            studentPoints: { 1: { overallPoints: 10, uncappedPoints: 20, presentationPoints: 0, pointsByType: { text: 10 } } },
            gradeScores: [createGradeScore(1, 101, 100), createGradeScore(1, 102, 100)],
            students: [{ id: 1, login: 'user1login', firstName: 'user1', lastName: '', name: 'user1', email: 'user1mail' }],
        };
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: variantCourse })));
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(of(variantGradeInfo));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));
        fixture.detectChanges();

        const exportAsExcelStub = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});
        component.exportResults();
        const exportKeys = exportAsExcelStub.mock.calls[0][0];
        const generatedRows = exportAsExcelStub.mock.calls[0][1];
        // The student row reports the uncapped total (20) and the excess variant points as a negative deduction (-10) next to the credited overall points (10).
        expect(generatedRows[0]['Uncapped Course Points']).toEqual({ t: 'n', v: 20 });
        expect(generatedRows[0]['Excess Variant Points']).toEqual({ t: 'n', v: -10 });
        expect(generatedRows[0][COURSE_OVERALL_POINTS_KEY]).toEqual({ t: 'n', v: 10 });
        // The three columns read as "uncapped - excess = overall" and are exported in that order.
        expect(exportKeys.indexOf('Excess Variant Points')).toBe(exportKeys.indexOf(COURSE_OVERALL_POINTS_KEY) - 1);
        expect(exportKeys.indexOf('Uncapped Course Points')).toBe(exportKeys.indexOf('Excess Variant Points') - 1);
    });

    it('should cap a variant group whose variants span multiple exercise types as a whole', () => {
        // A single group with four variants of different types summing to 18 points, capped at 5.
        const variantGroup = { id: 200, maxPoints: 5 };
        const makeVariant = (id: number, type: ExerciseType, maxPoints: number) =>
            ({
                title: `variant ${id}`,
                id,
                dueDate: dayjs().add(5, 'minutes'),
                type,
                includedInOverallScore: IncludedInOverallScore.INCLUDED_COMPLETELY,
                maxPoints,
                bonusPoints: 0,
                exerciseVariantGroup: variantGroup,
            }) as Exercise;
        const variants = [
            makeVariant(201, ExerciseType.PROGRAMMING, 5),
            makeVariant(202, ExerciseType.MODELING, 5),
            makeVariant(203, ExerciseType.TEXT, 4),
            makeVariant(204, ExerciseType.FILE_UPLOAD, 4),
        ];
        const variantCourse = { id: 1, exercises: variants, accuracyOfScores: 1 } as Course;
        const variantGradeInfo: CourseGradeOverview = {
            studentPoints: { 1: { overallPoints: 5, uncappedPoints: 18, presentationPoints: 0, pointsByType: { text: 4, modeling: 5, programming: 5, 'file-upload': 4 } } },
            // The student solved every variant fully (18 points), which must still be capped at the group max of 5.
            gradeScores: [createGradeScore(1, 201, 100), createGradeScore(1, 202, 100), createGradeScore(1, 203, 100), createGradeScore(1, 204, 100)],
            students: [{ id: 1, login: 'user1login', firstName: 'user1', lastName: '', name: 'user1', email: 'user1mail' }],
        };

        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: variantCourse })));
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(of(variantGradeInfo));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));

        fixture.detectChanges();

        // Overall max: the cross-type group contributes its cap (5), not the summed 18 points of its four variants.
        expect(component.maxNumberOfOverallPoints()).toBe(5);
        // Overall achieved: the student's combined variant points are capped at the group max (5) instead of summing to 18.
        expect(exportStatistics()[0].overallPoints).toBe(5);
    });

    it('should display the assigned points for a late submission', () => {
        const student = courseGradeInformation.students![0];
        const exercise = textIncludedWith10Points10BonusPoints;
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(
            of({
                students: [student],
                gradeScores: [createGradeScore(student.id, exercise.id!, 60)],
                studentPoints: { [student.id]: { overallPoints: 6, uncappedPoints: 6, presentationPoints: 0, pointsByType: { text: 6 } } },
            }),
        );
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));

        fixture.detectChanges();

        expect(exportStatistics()).toHaveLength(1);
        const statistics = exportStatistics()[0];
        expect(statistics.student.id).toBe(student.id);
        expect(statistics.overallPoints).toBe(6);
        expect(statistics.pointsPerExerciseType.getValue(ExerciseType.TEXT, exercise)).toBe(6);
        expect(exercise.numberOfParticipationsWithRatedResult).toBe(1);
    });

    it('should omit student statistics with no participations', () => {
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(of({}));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of([]));

        fixture.detectChanges();

        expect(exportStatistics()).toHaveLength(0);
    });

    it('should assign plagiarism grade if there is a PLAGIARISM verdict', () => {
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(gradingScaleApi, 'getGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(gradingScale)));
        vi.spyOn(gradingService, 'sortGradeSteps').mockReturnValue(gradingScale.gradeSteps);
        const matchingGradeStep = gradingScale.gradeSteps[0];
        vi.spyOn(gradingService, 'findMatchingGradeStep').mockReturnValue(matchingGradeStep);
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(
            of<PlagiarismCaseScoreDTO[]>([
                {
                    exerciseId: textIncludedWith10Points10BonusPoints.id!,
                    verdict: PlagiarismVerdict.PLAGIARISM,
                    studentId: participation1.student!.id!,
                },
            ]),
        );

        fixture.detectChanges();

        expect(exportStatistics()[0].gradeName).toEqual(GradingScale.DEFAULT_PLAGIARISM_GRADE);
        expect(exportStatistics()[1].gradeName).toEqual(matchingGradeStep.gradeName);
        expect(component.averageGrade()).toEqual(matchingGradeStep.gradeName);
    });

    const setupMocksWithPlagiarismCases = (plagiarismCases: PlagiarismCaseScoreDTO[]) => {
        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(gradingScaleApi, 'getGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(gradingScaleWithGradedPresentations)));
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForScores').mockReturnValue(of(plagiarismCases));
        fixture.detectChanges();
    };

    it('should apply the point deduction of a plagiarism verdict to the rounded points of the exercise', () => {
        // The server totals already include the deduction and presentation points.
        vi.mocked(participantScoreApi.getGradeOverviewForCourse).mockReturnValue(
            of({
                ...courseGradeInformation,
                studentPoints: {
                    ...courseGradeInformation.studentPoints,
                    1: { overallPoints: 43.4, uncappedPoints: 43.4, presentationPoints: 10, pointsByType: { text: 13.4, modeling: 10, 'file-upload': 10 } },
                },
            }),
        );
        setupMocksWithPlagiarismCases([
            { studentId: user1.id!, exerciseId: textIncludedWith10Points10BonusPoints.id!, verdict: PlagiarismVerdict.POINT_DEDUCTION, pointDeduction: 33 },
        ]);

        const student1 = exportStatistics()[0];
        expect(student1.pointsPerExercise.get(textIncludedWith10Points10BonusPoints.id!)).toBe(13.4);
        expect(student1.pointsPerExerciseType.getValue(ExerciseType.TEXT, textIncludedWith10Points10BonusPoints)).toBe(13.4);
        expect(student1.sumPointsPerExerciseType.get(ExerciseType.TEXT)).toBe(13.4);
        expect(student1.presentationPoints).toBe(10);
        expect(student1.overallPoints).toBeCloseTo(43.4);
        expect(exportStatistics()[1].overallPoints).toBe(15);
    });

    it('should round the points of the exercise before and after the point deduction, like the server', () => {
        // 16.5 percent of 10 points are 1.65, rounded 1.7; half of it is 0.85, rounded 0.9 (rounding only once would give 0.8)
        vi.spyOn(participantScoreApi, 'getGradeOverviewForCourse').mockReturnValue(
            of({ ...courseGradeInformation, gradeScores: [createGradeScore(1, modelingIncludedWith10Points0BonusPoints.id!, 16.5)] }),
        );
        setupMocksWithPlagiarismCases([
            { studentId: user1.id!, exerciseId: modelingIncludedWith10Points0BonusPoints.id!, verdict: PlagiarismVerdict.POINT_DEDUCTION, pointDeduction: 50 },
        ]);

        expect(exportStatistics()[0].pointsPerExercise.get(modelingIncludedWith10Points0BonusPoints.id!)).toBe(0.9);
    });

    it.each([
        { description: 'the higher point deduction first', higherDeductionFirst: true },
        { description: 'the lower point deduction first', higherDeductionFirst: false },
    ])('should apply the more severe plagiarism case of a student in an exercise, like the server, with $description', ({ higherDeductionFirst }) => {
        const higherDeduction = { studentId: user1.id!, exerciseId: textIncludedWith10Points10BonusPoints.id!, verdict: PlagiarismVerdict.POINT_DEDUCTION, pointDeduction: 50 };
        const lowerDeduction = { studentId: user1.id!, exerciseId: textIncludedWith10Points10BonusPoints.id!, verdict: PlagiarismVerdict.POINT_DEDUCTION, pointDeduction: 10 };
        setupMocksWithPlagiarismCases(higherDeductionFirst ? [higherDeduction, lowerDeduction] : [lowerDeduction, higherDeduction]);

        expect(exportStatistics()[0].pointsPerExercise.get(textIncludedWith10Points10BonusPoints.id!)).toBe(10);
    });

    it('should apply a point deduction rather than a warning or a case without verdict of the same exercise', () => {
        setupMocksWithPlagiarismCases([
            { studentId: user1.id!, exerciseId: textIncludedWith10Points10BonusPoints.id!, verdict: PlagiarismVerdict.POINT_DEDUCTION, pointDeduction: 50 },
            { studentId: user1.id!, exerciseId: textIncludedWith10Points10BonusPoints.id!, verdict: PlagiarismVerdict.WARNING },
            { studentId: user1.id!, exerciseId: textIncludedWith10Points10BonusPoints.id! },
        ]);

        expect(exportStatistics()[0].pointsPerExercise.get(textIncludedWith10Points10BonusPoints.id!)).toBe(10);
    });

    it('refuses to export incompatible plagiarism data', () => {
        setupMocksWithPlagiarismCases([{} as PlagiarismCaseScoreDTO]);
        const writer = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});
        component.exportResults();
        fixture.detectChanges();
        expect(writer).not.toHaveBeenCalled();
        expect(fixture.nativeElement.querySelector('[data-testid="course-scores-unavailable"]')).not.toBeNull();
    });

    it('should set all points of a student with a PLAGIARISM verdict to zero, like the server', () => {
        vi.mocked(courseManagementService.getCourseScorePage).mockReturnValue(
            of({ ...page, summary: { ...page.summary, includedPoints: [0, 15], average: { ...page.summary.average, overallPoints: 7.5, presentationPoints: 0 } } }),
        );
        setupMocksWithPlagiarismCases([{ studentId: user1.id!, exerciseId: modelingIncludedWith10Points0BonusPoints.id!, verdict: PlagiarismVerdict.PLAGIARISM }]);

        const student1 = exportStatistics()[0];
        expect([...student1.pointsPerExercise.values()].every((points) => points === 0)).toBe(true);
        for (const exerciseType of Object.values(ExerciseType)) {
            expect(student1.sumPointsPerExerciseType.get(exerciseType)).toBe(0);
            expect(student1.scorePerExerciseType.get(exerciseType)).toBe(0);
            student1.pointsPerExerciseType.get(exerciseType)!.forEach((points) => expect(points === 0 || Number.isNaN(points)).toBe(true));
        }
        // the quiz without participation stays without participation
        expect(student1.pointsPerExerciseType.getValue(ExerciseType.QUIZ, quizIncludedWith10Points0BonusPoints)).toBeNaN();
        expect(student1.overallPoints).toBe(0);
        expect(student1.overallPointsUncapped).toBe(0);
        expect(student1.presentationPoints).toBe(0);

        // the other student keeps the points, and the averages and displayed scores include the zeros
        expect(exportStatistics()[1].overallPoints).toBe(15);
        expect(component.averageNumberOfOverallPoints()).toBe(7.5);
        expect(component.averageNumberOfPresentationPoints()).toBe(0);
        expect(component.scoresToDisplay()[0]).toBe(0);
    });

    it('should generate excel row correctly', () => {
        setupMocks();
        const exportAsExcelStub = vi.spyOn(component, 'exportAsExcel').mockImplementation(() => {});
        component.exportResults();
        const generatedRows = exportAsExcelStub.mock.calls[0][1];
        const user1Row = generatedRows[0];
        expect(exportAsExcelStub.mock.calls[0][0]).toContain('Feature Bonus Points');
        expect(user1Row['Feature Bonus Points']).toEqual({ t: 'n', v: 4.5 });
        validateUserExportRow(
            user1Row,
            user1.name!,
            user1.login!,
            user1.email!,
            { t: 'n', v: 0 },
            { t: 'n', v: 0, z: '0%' },
            { t: 'n', v: 10 },
            { t: 'n', v: 10 },
            { t: 'n', v: 1, z: '0%' },
            { t: 'n', v: 20 },
            { t: 'n', v: 2, z: '0%' },
            { t: 'n', v: 10 },
            { t: 'n', v: 0, z: '0%' },
            { t: 'n', v: 10 },
            { t: 'n', v: 1, z: '0%' },
            { t: 'n', v: 50 },
            { t: 'n', v: 1.25, z: '0%' },
        );
        const user2Row = generatedRows[1];
        validateUserExportRow(
            user2Row,
            user2.name!,
            user2.login!,
            user2.email!,
            { t: 'n', v: 0 },
            { t: 'n', v: 0, z: '0%' },
            { t: 'n', v: 5 },
            { t: 'n', v: 5 },
            { t: 'n', v: 0.5, z: '0%' },
            { t: 'n', v: 0 },
            { t: 'n', v: 0, z: '0%' },
            { t: 'n', v: 10 },
            { t: 'n', v: 0, z: '0%' },
            { t: 'n', v: 0 },
            { t: 'n', v: 0, z: '0%' },
            { t: 'n', v: 15 },
            { t: 'n', v: 0.375, z: '0.0%' },
        );
        const maxRow = generatedRows[3];
        expect(maxRow[COURSE_OVERALL_POINTS_KEY]).toEqual({ t: 'n', v: 40 });
    });

    it('should generate csv correctly', () => {
        setupMocks();
        const exportAsCsvStub = vi.spyOn(component, 'exportAsCsv').mockImplementation(() => {});
        const testOptions: CsvExportOptions = {
            fieldSeparator: CsvFieldSeparator.SEMICOLON,
            quoteStrings: true,
            quoteCharacter: CsvQuoteStrings.QUOTES_DOUBLE,
            decimalSeparator: CsvDecimalSeparator.PERIOD,
        };
        component.exportResults(testOptions);
        const generatedRows = exportAsCsvStub.mock.calls[0][1];
        const user1Row = generatedRows[0];
        validateUserExportRow(
            user1Row,
            user1.name!,
            user1.login!,
            user1.email!,
            '0',
            '0%',
            '10',
            '10',
            '100%',
            '20',
            '200%',
            '10',
            '0%',
            '10',
            '100%',
            '50',
            roundScorePercentSpecifiedByCourseSettings(50 / 40, course).toLocaleString() + '%',
        );
        const user2Row = generatedRows[1];
        validateUserExportRow(user2Row, user2.name!, user2.login!, user2.email!, '0', '0%', '5', '5', '50%', '0', '0%', '10', '0%', '0', '0%', '15', '37.5%');
        const maxRow = generatedRows[3];
        expect(maxRow[COURSE_OVERALL_POINTS_KEY]).toBe('40');
    });

    it('should set grading scale properties correctly', () => {
        vi.spyOn(gradingService, 'sortGradeSteps').mockReturnValue([gradeStep]);
        vi.spyOn(gradingService, 'maxGrade').mockReturnValue('A');
        vi.spyOn(gradingService, 'findMatchingGradeStep').mockReturnValue(gradeStep);

        vi.spyOn(courseManagementService, 'findWithExercises').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(gradingScaleApi, 'getGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(gradingScale)));
        fixture.detectChanges();

        expect(component.gradingScaleExists()).toBe(true);
        const entity = component.gradingScale()!;
        expect(entity.gradeType).toBe(GradeType.GRADE);
        expect(entity.gradeSteps).toEqual([gradeStep]);
        expect(entity.presentationsNumber).toBeUndefined();
        expect(entity.presentationsWeight).toBeUndefined();
        expect(component.isBonus()).toBe(false);
        expect(component.maxGrade()).toBe('A');
        expect(component.averageGrade()).toBe('A');
    });

    it('should set highlighting to default if current highlighting is deselected', () => {
        component.highlightedType.set(HighlightType.AVERAGE);

        // we deselect the current highlighting
        component.highlightBar(HighlightType.AVERAGE);

        expect(component.highlightedType()).toBe(HighlightType.NONE);
        expect(component.valueToHighlight()).toBeUndefined();
    });

    it('should highlight the median correctly', () => {
        component.highlightedType.set(HighlightType.AVERAGE);
        component.medianScoreIncluded.set(55.5);

        // we select the median
        component.highlightBar(HighlightType.MEDIAN);

        expect(component.highlightedType()).toBe(HighlightType.MEDIAN);
        expect(component.valueToHighlight()).toBe(55.5);
    });

    function validateUserExportRow(
        userRow: any,
        expectedName: string,
        expectedUsername: string,
        expectedEmail: string,
        expectedQuizPoints: string | CommonSpreadsheetCellObject,
        expectedQuizScore: string | CommonSpreadsheetCellObject,
        expectedScoreModelingExercise: string | CommonSpreadsheetCellObject,
        expectedModelingPoints: string | CommonSpreadsheetCellObject,
        expectedModelingScore: string | CommonSpreadsheetCellObject,
        expectedTextPoints: string | CommonSpreadsheetCellObject,
        expectedTextScore: string | CommonSpreadsheetCellObject,
        expectedFileUploadPoints: string | CommonSpreadsheetCellObject,
        expectedFileUploadScore: string | CommonSpreadsheetCellObject,
        expectedPresentationPoints: string | CommonSpreadsheetCellObject,
        expectedPresentationScore: string | CommonSpreadsheetCellObject,
        expectedOverallCoursePoints: string | CommonSpreadsheetCellObject,
        expectedOverallCourseScore: string | CommonSpreadsheetCellObject,
    ) {
        expect(userRow[NAME_KEY]).toEqual(expectedName);
        expect(userRow[USERNAME_KEY]).toEqual(expectedUsername);
        expect(userRow[EMAIL_KEY]).toEqual(expectedEmail);
        expect(userRow['Quiz Points']).toEqual(expectedQuizPoints);
        expect(userRow['Quiz Score']).toEqual(expectedQuizScore);
        expect(userRow['exercise four']).toEqual(expectedScoreModelingExercise);
        expect(userRow['Modeling Points']).toEqual(expectedModelingPoints);
        expect(userRow['Modeling Score']).toEqual(expectedModelingScore);
        expect(userRow['File-upload Points']).toEqual(expectedFileUploadPoints);
        expect(userRow['File-upload Score']).toEqual(expectedFileUploadScore);
        expect(userRow[PRESENTATION_POINTS_KEY]).toEqual(expectedPresentationPoints);
        expect(userRow[PRESENTATION_SCORE_KEY]).toEqual(expectedPresentationScore);
        expect(userRow[COURSE_OVERALL_POINTS_KEY]).toEqual(expectedOverallCoursePoints);
        expect(userRow[COURSE_OVERALL_SCORE_KEY]).toEqual(expectedOverallCourseScore);
    }
});
