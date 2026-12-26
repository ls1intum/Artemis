import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiTableDirective, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { EMPTY, finalize, forkJoin, map, of, switchMap, tap } from 'rxjs';
import { ActivatedRoute, RouterLink } from '@angular/router';
import dayjs from 'dayjs/esm';
import { isEqual, sum } from 'lodash-es';
import { downloadCsv } from 'app/foundation/util/csv-download.util';
import { Exercise, ExerciseType, IncludedInOverallScore, exerciseTypes } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Course } from 'app/course/shared/entities/course.model';
import { ScoreTable } from 'app/assessment/manage/score-table/score-table';
import { ScoreTableFiltersComponent } from 'app/assessment/manage/score-table/score-table-filters.component';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { LocaleConversionService } from 'app/foundation/service/locale-conversion.service';
import { average, round, roundScorePercentSpecifiedByCourseSettings, roundValueSpecifiedByCourseSettings } from 'app/foundation/util/utils';
import { GradingService } from 'app/assessment/manage/grading/grading-service';
import { GradingScaleApi } from 'app/openapi/api/grading-scale-api';
import { GradeType, GradingScale } from 'app/assessment/shared/entities/grading-scale.model';
import { catchError } from 'rxjs/operators';
import { HttpErrorResponse } from '@angular/common/http';
import { onError } from 'app/foundation/util/global.utils';
import { AlertService } from 'app/foundation/service/alert.service';
import { faClipboard } from '@fortawesome/free-solid-svg-icons/faClipboard';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { CsvExportRowBuilder } from 'app/shared-ui/export/row-builder/csv-export-row-builder';
import { mean, median, standardDeviation } from 'app/foundation/util/statistics.util';
import { CsvExportOptions } from 'app/shared-ui/export/modal/export-modal.component';
import { ButtonSize } from 'app/shared-ui/components/buttons/button/button.component';
import * as XLSX from '@e965/xlsx';
import { MODULE_FEATURE_PLAGIARISM, VERSION } from 'app/app.constants';
import { ExcelExportRowBuilder } from 'app/shared-ui/export/row-builder/excel-export-row-builder';
import { ExportRow, ExportRowBuilder } from 'app/shared-ui/export/row-builder/export-row-builder';
import {
    BONUS_KEY,
    COURSE_OVERALL_POINTS_KEY,
    COURSE_OVERALL_SCORE_KEY,
    EMAIL_KEY,
    EXCESS_VARIANT_POINTS_KEY,
    GRADE_KEY,
    NAME_KEY,
    POINTS_KEY,
    PRESENTATION_POINTS_KEY,
    PRESENTATION_SCORE_KEY,
    REGISTRATION_NUMBER_KEY,
    SCORE_KEY,
    UNCAPPED_COURSE_POINTS_KEY,
    USERNAME_KEY,
} from 'app/shared-ui/export/export-constants';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { PlagiarismCaseScoreDTO } from 'app/plagiarism/shared/entities/PlagiarismCase';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ParticipantScoresDistributionComponent } from 'app/course/participant-scores/participant-scores-distribution/participant-scores-distribution.component';
import { NgClass } from '@angular/common';
import { ExportButtonComponent } from 'app/shared-ui/export/button/export-button.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseScoresStudentStatistics } from 'app/course/manage/course-scores/course-scores-student-statistics';
import { ExerciseTypeStatisticsMap } from 'app/course/manage/course-scores/exercise-type-statistics-map';
import { CourseManagementService, CourseScoreRow, CourseScoreSummary } from 'app/course/manage/services/course-management.service';
import { ParticipantScoreApi } from 'app/openapi/api/participant-score-api';
import type { CourseGradeOverview } from 'app/openapi/model/course-grade-overview';
import type { StudentCoursePoints } from 'app/openapi/model/student-course-points';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { toGradingScale } from 'app/assessment/shared/util/grading-scale-response.util';

const FEATURE_BONUS_POINTS_KEY = 'Feature Bonus Points';

export enum HighlightType {
    AVERAGE = 'average',
    MEDIAN = 'median',
    NONE = 'none',
}

// The verdicts from the least to the most severe, as ordered on the server by PlagiarismVerdict.BY_SEVERITY
const VERDICTS_FROM_LEAST_SEVERE = [PlagiarismVerdict.NO_PLAGIARISM, PlagiarismVerdict.WARNING, PlagiarismVerdict.POINT_DEDUCTION, PlagiarismVerdict.PLAGIARISM];

@Component({
    selector: 'jhi-course-scores',
    templateUrl: './course-scores.component.html',
    styleUrls: ['./course-scores.component.css'],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        TumAetUiButtonDirective,
        TranslateDirective,
        RouterLink,
        FaIconComponent,
        ParticipantScoresDistributionComponent,
        TumAetUiCheckboxComponent,
        TumAetUiTooltipDirective,
        NgClass,
        ExportButtonComponent,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
        ScoreTableFiltersComponent,
        TumAetUiPaginatorComponent,
        TumAetUiTableSortableColumnComponent,
        TumAetUiMessageComponent,
        ArtemisTranslatePipe,
        CourseTitleBarActionsDirective,
        HelpIconComponent,
    ],
})
export class CourseScoresComponent implements OnInit {
    private readonly alertService = inject(AlertService);
    private readonly route = inject(ActivatedRoute);
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly localeConversionService = inject(LocaleConversionService);
    private readonly gradingService = inject(GradingService);
    private readonly gradingScaleApi = inject(GradingScaleApi);
    private readonly participantScoreApi = inject(ParticipantScoreApi);
    private readonly plagiarismCasesService = inject(PlagiarismCasesService);
    private readonly profileService = inject(ProfileService);
    private readonly destroyRef = inject(DestroyRef);

    // State signals
    readonly plagiarismEnabled = signal(false);
    readonly course = signal<Course | undefined>(undefined);
    private readonly scoreRows = viewChild<ElementRef<HTMLTableElement>>('scoreRows');
    readonly table = new ScoreTable(this.scoreRows);
    readonly exporting = signal(false);
    readonly studentCount = signal(0);
    readonly includedExercises = signal<Exercise[]>([]);
    readonly studentStatistics = signal<CourseScoresStudentStatistics[]>([]);
    readonly exportReady = signal(false);
    /** Whether a complete and consistent export is unavailable for the current snapshot. */
    readonly scoresUnavailable = signal(false);

    // Exercise type statistics (kept as regular properties due to complex Map operations)
    private exerciseTypesWithExercises: ExerciseType[] = [];
    private exerciseSuccessfulPerType = new ExerciseTypeStatisticsMap();
    private exerciseParticipationsPerType = new ExerciseTypeStatisticsMap();
    private exerciseAveragePointsPerType = new ExerciseTypeStatisticsMap();
    exerciseMaxPointsPerType = new ExerciseTypeStatisticsMap();
    private exercisesPerType = new Map<ExerciseType, Exercise[]>();

    // Max values signals
    readonly maxNumberOfPointsPerExerciseType = signal(new Map<ExerciseType, number>());
    readonly maxNumberOfOverallPoints = signal(0);
    // The max points counting every variant in full, i.e. before any variant group's maxPoints cap is applied.
    readonly maxNumberOfUncappedPoints = signal(0);
    // The max points that do NOT count towards the grade because they exceed an exercise variant group's maxPoints cap.
    readonly maxNumberOfExcessVariantPoints = signal(0);
    readonly maxNumberOfPresentationPoints = signal(0);

    // Average values signals
    readonly averageNumberOfParticipatedExercises = signal(0);
    readonly averageNumberOfSuccessfulExercises = signal(0);
    readonly averageNumberOfPointsPerExerciseTypes = signal(new Map<ExerciseType, number>());
    readonly averageNumberOfOverallPoints = signal(0);
    readonly averageNumberOfUncappedPoints = signal(0);
    readonly averageNumberOfExcessVariantPoints = signal(0);
    readonly averageNumberOfPresentationPoints = signal(0);

    /**
     * Whether any variant-group cap actually deducts points; the uncapped and excess columns would otherwise show
     * only zeros beside a duplicate of the overall points.
     */
    readonly variantCapReducesPoints = computed<boolean>(() => this.maxNumberOfExcessVariantPoints() > 0);

    // Grading scale state signals
    readonly gradingScaleExists = signal(false);
    readonly gradingScale = signal<GradingScale | undefined>(undefined);
    readonly isBonus = signal<boolean | undefined>(undefined);
    readonly maxGrade = signal<string | undefined>(undefined);
    readonly averageGrade = signal<string | undefined>(undefined);
    readonly scoresToDisplay = signal<number[]>([]);
    readonly valueToHighlight = signal<number | undefined>(undefined);
    readonly highlightedType = signal(HighlightType.NONE);

    // Statistical values signals
    readonly numberOfReleasedExercises = signal(0);
    readonly averageScoreIncluded = signal(0);
    readonly medianScoreIncluded = signal(0);
    readonly medianPointsIncluded = signal(0);

    readonly averageScoreTotal = signal(0);
    readonly averagePointsTotal = signal(0);
    readonly medianScoreTotal = signal(0);
    readonly medianPointsTotal = signal(0);

    readonly standardDeviationPointsIncluded = signal(0);
    readonly standardDeviationPointsTotal = signal(0);

    // Expose the imports to the template
    readonly exerciseTypes = exerciseTypes;
    readonly highlightType = HighlightType;
    readonly roundScorePercentSpecifiedByCourseSettings = roundScorePercentSpecifiedByCourseSettings;
    readonly roundValueSpecifiedByCourseSettings = roundValueSpecifiedByCourseSettings;
    readonly ButtonSize = ButtonSize;

    // Icons
    readonly faDownload = faDownload;
    readonly faSpinner = faSpinner;
    readonly faClipboard = faClipboard;

    ngOnInit() {
        this.plagiarismEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_PLAGIARISM));
        this.route.params
            .pipe(
                switchMap(({ courseId }) => {
                    this.exportReady.set(false);
                    this.scoresUnavailable.set(false);
                    this.studentStatistics.set([]);
                    this.scoresToDisplay.set([]);
                    this.studentCount.set(0);
                    this.course.set(undefined);
                    return this.table.pages(
                        'student.name',
                        (query) => this.courseManagementService.getCourseScorePage(courseId, query),
                        () => this.refreshScoreSettings(courseId),
                    );
                }),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe((response) => {
                if (response?.summary) {
                    this.applySummary(response.summary);
                    this.exportReady.set(true);
                }
                this.studentStatistics.set((response?.rows ?? []).map((row) => this.tableRow(row)));
            });
    }

    private loadScoreSettings(courseId: number) {
        return forkJoin([this.courseManagementService.findWithExercises(courseId), this.gradingScaleApi.getGradingScaleForCourse(courseId)]).pipe(
            map(([response, grading]) => {
                const course = response.body!;
                const scale = grading ? toGradingScale(grading) : undefined;
                if (scale) {
                    scale.gradeSteps = this.gradingService.sortGradeSteps(scale.gradeSteps);
                }
                this.initializeExerciseTitles(course);
                return { course, scale, included: this.determineExercisesIncludedInScore(course) };
            }),
        );
    }

    private refreshScoreSettings(courseId: number) {
        return this.loadScoreSettings(courseId).pipe(
            tap(({ course, scale, included }) => {
                this.course.set(course);
                this.gradingScaleExists.set(!!scale);
                this.gradingScale.set(scale);
                this.isBonus.set(scale?.gradeType === GradeType.BONUS);
                this.maxGrade.set(scale ? this.gradingService.maxGrade(scale.gradeSteps) : undefined);
                this.maxNumberOfPresentationPoints.set(0);
                this.includedExercises.set(included);
                this.numberOfReleasedExercises.set(this.determineReleasedExercises(course).length);
                this.calculateExerciseLevelStatistics();
                this.exerciseTypesWithExercises = this.filterExercisesTypesWithExercises();
                this.scoresUnavailable.set(false);
            }),
        );
    }

    private tableRow(row: CourseScoreRow) {
        const result = new CourseScoresStudentStatistics(row.student);
        result.numberOfParticipatedExercises = row.participated;
        result.numberOfSuccessfulExercises = row.successful;
        this.setStudentPoints(result, row.points);
        result.gradeName = this.gradeForPoints(result.overallPoints, row.plagiarism);
        return result;
    }

    /** Filtering and sorting the table must not change the chart or the two reference rows. */
    private applySummary(summary: CourseScoreSummary) {
        const included = summary.includedPoints ?? [];
        this.studentCount.set(included.length);
        this.averageNumberOfOverallPoints.set(summary.average.overallPoints);
        this.averageNumberOfUncappedPoints.set(summary.average.uncappedPoints);
        this.averageNumberOfExcessVariantPoints.set(summary.average.uncappedPoints - summary.average.overallPoints);
        this.averageNumberOfPresentationPoints.set(summary.average.presentationPoints);
        this.averageNumberOfPointsPerExerciseTypes.set(new Map(this.exerciseTypes.map((type) => [type, summary.average.pointsByType[type] ?? 0])));
        this.averageNumberOfSuccessfulExercises.set(summary.averageSuccessful);
        this.averageNumberOfParticipatedExercises.set(summary.averageParticipated);
        this.averageGrade.set(this.gradeForPoints(summary.average.overallPoints));
        this.calculateAverageAndMedianScores(included, summary.totalPoints ?? []);
        const maximum = this.maxNumberOfOverallPoints();
        this.scoresToDisplay.set(included.map((points) => (maximum ? roundScorePercentSpecifiedByCourseSettings(points / maximum, this.course()) : 0)));
        this.highlightedType.set(HighlightType.NONE);
        this.highlightBar(HighlightType.AVERAGE);
    }

    /**
     * Makes sure the exercise titles are unique.
     */
    private initializeExerciseTitles(course: Course) {
        if (!course?.exercises) {
            return;
        }

        const titleMap = new Map<string, number>();
        for (const exercise of course.exercises) {
            const title = exercise.title!;

            if (titleMap.has(title)) {
                const currentValue = titleMap.get(title);
                titleMap.set(title, currentValue! + 1);
            } else {
                titleMap.set(title, 1);
            }
        }

        // this workaround is necessary if the course has exercises with the same title (we add the id to make it unique)
        for (const exercise of course.exercises) {
            if (titleMap.has(exercise.title!) && titleMap.get(exercise.title!)! > 1) {
                exercise.title = `${exercise.title} (id=${exercise.id})`;
            }
        }
    }

    /**
     * Determines the exercises of the course that are included in the score calculation.
     */
    private determineExercisesIncludedInScore(course: Course): Array<Exercise> {
        return course
            .exercises!.filter((exercise) => {
                const isReleasedExercise = !exercise.releaseDate || exercise.releaseDate.isBefore(dayjs());
                const isExerciseThatCounts = exercise.includedInOverallScore !== IncludedInOverallScore.NOT_INCLUDED;
                return isReleasedExercise && isExerciseThatCounts;
            })
            .sort(CourseScoresComponent.compareExercises);
    }

    /**
     * Returns all exercise types for which the course has at least one exercise.
     */
    private filterExercisesTypesWithExercises(): Array<ExerciseType> {
        return this.exerciseTypes.filter((exerciseType) => {
            const exercisesWithType = this.exercisesPerType.get(exerciseType)?.length ?? 0;
            return exercisesWithType !== 0;
        });
    }

    /**
     * Group the exercises by type and gather statistics for each type (titles, max points, accumulated max points).
     */
    private calculateExerciseLevelStatistics() {
        const maxPointsPerType = new Map<ExerciseType, number>();
        const includedExercises = this.includedExercises();

        for (const exerciseType of this.exerciseTypes) {
            const exercisesOfType = includedExercises.filter((exercise) => exercise.type === exerciseType);
            this.exercisesPerType.set(exerciseType, exercisesOfType);

            const maxPointsOfAllExercisesOfType = new Map();
            exercisesOfType.forEach((exercise) => maxPointsOfAllExercisesOfType.set(exercise.id!, exercise.maxPoints));
            this.exerciseMaxPointsPerType.set(exerciseType, maxPointsOfAllExercisesOfType);

            const includedExercisesOfType = exercisesOfType
                // only exercises marked as included_completely increase the maximum reachable number of points
                .filter((exercise) => exercise.includedInOverallScore === IncludedInOverallScore.INCLUDED_COMPLETELY);

            // Non-variant exercises are summed individually.
            const nonVariantMaxPoints = sum(includedExercisesOfType.filter((exercise) => !this.isExerciseVariant(exercise)).map((exercise) => exercise.maxPoints!));
            // Exercise variants: each group contributes at most its configured maxPoints. Quirk for cross-type groups:
            // each type bucket caps at the full group cap, so the per-type columns can jointly exceed it. Only the
            // overall total (computed below across all types) is authoritative for the course score.
            const variantGroupMaxPoints = this.variantGroupCappedPoints(includedExercisesOfType.map((exercise) => ({ exercise, value: exercise.maxPoints! })));
            maxPointsPerType.set(exerciseType, nonVariantMaxPoints + variantGroupMaxPoints);
        }
        this.maxNumberOfPointsPerExerciseType.set(maxPointsPerType);

        // The overall max caps each group as a whole across all types (summing the per-type maxima would not cap
        // cross-type groups), so compute it over all included exercises directly, mirroring the server-side total.
        const includedCompletelyExercises = includedExercises.filter((exercise) => exercise.includedInOverallScore === IncludedInOverallScore.INCLUDED_COMPLETELY);
        // Non-variant exercises are summed individually.
        const nonVariantOverallMaxPoints = sum(includedCompletelyExercises.filter((exercise) => !this.isExerciseVariant(exercise)).map((exercise) => exercise.maxPoints!));
        // Exercise variants: each group contributes at most its configured maxPoints (capped across all exercise types).
        const variantGroupOverallMaxPoints = this.variantGroupCappedPoints(includedCompletelyExercises.map((exercise) => ({ exercise, value: exercise.maxPoints! })));
        const creditedOverallMaxPoints = nonVariantOverallMaxPoints + variantGroupOverallMaxPoints;
        this.maxNumberOfOverallPoints.set(creditedOverallMaxPoints);
        // The max points not counting towards the grade: the uncapped max minus the credited (capped) max.
        const uncappedOverallMaxPoints = sum(includedCompletelyExercises.map((exercise) => exercise.maxPoints!));
        this.maxNumberOfUncappedPoints.set(uncappedOverallMaxPoints);
        this.maxNumberOfExcessVariantPoints.set(uncappedOverallMaxPoints - creditedOverallMaxPoints);

        this.calculateReachablePresentationPoints();
    }

    /**
     * Calculates the reachable presentation points and adds them to the max number of overall points. The uncapped
     * maximum receives them as well, so the exported relation "uncapped - excess variant points = overall" also holds
     * for the maximum row; the excess variant points themselves are unaffected by presentations.
     */
    private calculateReachablePresentationPoints() {
        const scale = this.gradingScale();
        const presentationsNumber = scale?.presentationsNumber ?? 0;
        const presentationsWeight = scale?.presentationsWeight ?? 0;
        const maxOverall = this.maxNumberOfOverallPoints();

        if (maxOverall > 0 && presentationsNumber > 0 && presentationsWeight > 0 && presentationsWeight < 100) {
            const reachablePointsWithPresentation = (-maxOverall / (presentationsWeight - 100)) * 100;
            const reachablePresentationPoints = (reachablePointsWithPresentation * presentationsWeight) / 100.0;
            const course = this.course();
            this.maxNumberOfPresentationPoints.set(roundValueSpecifiedByCourseSettings(reachablePresentationPoints, course));
            this.maxNumberOfOverallPoints.set(maxOverall + this.maxNumberOfPresentationPoints());
            this.maxNumberOfUncappedPoints.set(this.maxNumberOfUncappedPoints() + this.maxNumberOfPresentationPoints());
        }
    }

    /**
     * Creates students and calculates the points for each exercise and exercise type.
     * Uses the credited server totals and applies deductions only to the per-exercise breakdown.
     * @param information the full grade breakdown fetched for export
     * @param plagiarismCases the score-relevant information of the plagiarism cases of the course
     */
    private calculateStudentLevelStatistics(information: CourseGradeOverview, plagiarismCases: PlagiarismCaseScoreDTO[]) {
        const studentsMap = this.mapStudentIdToStudentStatistics(information);
        const plagiarismCasesPerStudent = this.mapPlagiarismCasesToStudentAndExercise(plagiarismCases);
        const includedExercises = this.includedExercises();

        for (const exercise of includedExercises) {
            exercise.numberOfParticipationsWithRatedResult = 0;
            exercise.numberOfSuccessfulParticipations = 0;
        }

        const statistics: CourseScoresStudentStatistics[] = [];

        studentsMap.forEach((student) => {
            statistics.push(student);
            const plagiarismCasesOfStudent = plagiarismCasesPerStudent.get(student.student.id);
            for (const exercise of includedExercises) {
                this.updateStudentStatisticsWithExerciseResults(student, exercise, plagiarismCasesOfStudent?.get(exercise.id!));
            }

            this.setStudentPoints(student, information.studentPoints![student.student.id]);
            student.featureBonusPoints = information.featureBonusPoints?.[student.student.id] ?? 0;
            const plagiarism = !!plagiarismCasesOfStudent && CourseScoresComponent.hasPlagiarismVerdict(plagiarismCasesOfStudent);
            if (plagiarism) {
                this.resetPointsForPlagiarism(student);
            }
            student.gradeName = this.gradeForPoints(student.overallPoints, plagiarism);
        });

        for (const exerciseType of this.exerciseTypes) {
            for (const exercise of this.exercisesPerType.get(exerciseType)!) {
                exercise.averagePoints = sum(statistics.map((student) => student.pointsPerExercise.get(exercise.id!))) / statistics.length;
                this.exerciseAveragePointsPerType.setValue(exerciseType, exercise, exercise.averagePoints);
                this.exerciseParticipationsPerType.setValue(exerciseType, exercise, exercise.numberOfParticipationsWithRatedResult!);
                this.exerciseSuccessfulPerType.setValue(exerciseType, exercise, exercise.numberOfSuccessfulParticipations!);
            }
        }

        return statistics;
    }

    private setStudentPoints(student: CourseScoresStudentStatistics, points: StudentCoursePoints) {
        const course = this.course()!;
        const maxPointsPerType = this.maxNumberOfPointsPerExerciseType();
        student.overallPoints = points.overallPoints;
        student.overallPointsUncapped = points.uncappedPoints;
        student.presentationPoints = points.presentationPoints;
        student.excessVariantPoints = roundValueSpecifiedByCourseSettings(student.overallPointsUncapped - student.overallPoints, course);

        for (const exerciseType of this.exerciseTypes) {
            const typePoints = points.pointsByType?.[exerciseType] ?? 0;
            student.sumPointsPerExerciseType.set(exerciseType, typePoints);
            const maxTypePoints = maxPointsPerType.get(exerciseType) ?? 0;
            if (maxTypePoints > 0) {
                student.scorePerExerciseType.set(exerciseType, (typePoints / maxTypePoints) * 100);
            }
        }
    }

    /**
     * Whether every plagiarism case carries the student id and the exercise id that the scores are calculated by.
     * @param plagiarismCases the plagiarism cases the server answered with
     */
    private static arePlagiarismCasesForScores(plagiarismCases: PlagiarismCaseScoreDTO[]): boolean {
        return plagiarismCases.every((plagiarismCase) => typeof plagiarismCase.studentId === 'number' && typeof plagiarismCase.exerciseId === 'number');
    }

    /**
     * Maps the plagiarism cases to the id of the student and the id of the exercise. Like on the server, if a student has more than one case for the same exercise,
     * the more severe case counts, independent of the order of the cases.
     * @param plagiarismCases the score-relevant information of the plagiarism cases of the course
     * @return the plagiarism case per exercise id per student id
     */
    private mapPlagiarismCasesToStudentAndExercise(plagiarismCases: PlagiarismCaseScoreDTO[]): Map<number, Map<number, PlagiarismCaseScoreDTO>> {
        const plagiarismCasesPerStudent = new Map<number, Map<number, PlagiarismCaseScoreDTO>>();
        for (const plagiarismCase of plagiarismCases) {
            let plagiarismCasesOfStudent = plagiarismCasesPerStudent.get(plagiarismCase.studentId);
            if (!plagiarismCasesOfStudent) {
                plagiarismCasesOfStudent = new Map<number, PlagiarismCaseScoreDTO>();
                plagiarismCasesPerStudent.set(plagiarismCase.studentId, plagiarismCasesOfStudent);
            }
            const otherPlagiarismCase = plagiarismCasesOfStudent.get(plagiarismCase.exerciseId);
            if (!otherPlagiarismCase || CourseScoresComponent.compareSeverity(plagiarismCase, otherPlagiarismCase) > 0) {
                plagiarismCasesOfStudent.set(plagiarismCase.exerciseId, plagiarismCase);
            }
        }
        return plagiarismCasesPerStudent;
    }

    /**
     * Compares two plagiarism cases by how strongly they affect the score, like the server: by the severity of their verdict, and between two point deductions by the
     * deducted percentage. A case without a verdict is the least severe.
     * @return a positive number if the first case is more severe, a negative number if the second one is, and zero if both are equally severe
     */
    private static compareSeverity(first: PlagiarismCaseScoreDTO, second: PlagiarismCaseScoreDTO): number {
        const verdictSeverity = CourseScoresComponent.verdictSeverity(first.verdict) - CourseScoresComponent.verdictSeverity(second.verdict);
        return verdictSeverity !== 0 ? verdictSeverity : (first.pointDeduction ?? 0) - (second.pointDeduction ?? 0);
    }

    /**
     * The severity of a verdict, higher for a more severe verdict, as defined by the order of the verdicts on the server.
     * @param verdict the verdict, or undefined for a case without a verdict
     */
    private static verdictSeverity(verdict: PlagiarismVerdict | undefined): number {
        return verdict ? VERDICTS_FROM_LEAST_SEVERE.indexOf(verdict) + 1 : 0;
    }

    /**
     * Whether one of the plagiarism cases of a student, as mapped by {@link mapPlagiarismCasesToStudentAndExercise}, has a PLAGIARISM verdict.
     * @param plagiarismCasesOfStudent the plagiarism case per exercise id of the student
     */
    private static hasPlagiarismVerdict(plagiarismCasesOfStudent: Map<number, PlagiarismCaseScoreDTO>): boolean {
        return [...plagiarismCasesOfStudent.values()].some((plagiarismCase) => plagiarismCase.verdict === PlagiarismVerdict.PLAGIARISM);
    }

    /**
     * A plagiarism verdict sets all points and scores of the student in the course to zero, as on the server. An exercise without participation keeps NaN.
     * @param student the student with a plagiarism verdict
     */
    private resetPointsForPlagiarism(student: CourseScoresStudentStatistics) {
        for (const exerciseId of student.pointsPerExercise.keys()) {
            student.pointsPerExercise.set(exerciseId, 0);
        }
        for (const exerciseType of this.exerciseTypes) {
            const pointsPerExercise = student.pointsPerExerciseType.get(exerciseType);
            pointsPerExercise?.forEach((points, exerciseId) => {
                if (!Number.isNaN(points)) {
                    pointsPerExercise.set(exerciseId, 0);
                }
            });
            student.sumPointsPerExerciseType.set(exerciseType, 0);
            student.scorePerExerciseType.set(exerciseType, 0);
        }
        student.overallPoints = 0;
        student.overallPointsUncapped = 0;
        student.excessVariantPoints = 0;
        student.presentationPoints = 0;
        student.presentationScore = 0;
    }

    /**
     * Goes through all grade scores, collects the found students and adds all grade scores.
     * @return A map of the student's id to the student statistic.
     */
    private mapStudentIdToStudentStatistics(information: CourseGradeOverview): Map<number, CourseScoresStudentStatistics> {
        // student user id --> CourseScoresStudentStatistics
        const studentsMap = new Map<number, CourseScoresStudentStatistics>();
        const gradeScores = information.gradeScores ?? [];
        const studentsById = new Map((information.students ?? []).map((student) => [student.id, student]));

        for (const gradeScore of gradeScores) {
            let studentStatistic = studentsMap.get(gradeScore.userId);
            if (!studentStatistic) {
                studentStatistic = new CourseScoresStudentStatistics(studentsById.get(gradeScore.userId)!);
                studentsMap.set(gradeScore.userId, studentStatistic);
            }
            // Use the best exercise grade. The server sends each participation’s presentation once per student.
            const best = studentStatistic.gradeScoresByExerciseId.get(gradeScore.exerciseId);
            if (!best || gradeScore.score > best.score) {
                studentStatistic.gradeScoresByExerciseId.set(gradeScore.exerciseId, gradeScore);
            }
            if (gradeScore.presentationScore) {
                studentStatistic.presentationScore += gradeScore.presentationScore;
            }
        }
        for (const student of information.students ?? []) {
            if (information.featureBonusPoints?.[student.id] !== undefined && !studentsMap.has(student.id)) {
                studentsMap.set(student.id, new CourseScoresStudentStatistics(student));
            }
        }
        return studentsMap;
    }

    /**
     * Updates the student statistics with their result in the given exercise.
     * @param student The student that should be updated.
     * @param exercise The exercise that should be included in the statistics.
     * @param plagiarismCase The plagiarism case of the student in the exercise, whose point deduction is applied like on the server.
     */
    private updateStudentStatisticsWithExerciseResults(student: CourseScoresStudentStatistics, exercise: Exercise, plagiarismCase?: PlagiarismCaseScoreDTO) {
        const relevantMaxPoints = exercise.maxPoints!;
        const course = this.course()!;
        const gradeScore = student.gradeScoresByExerciseId.get(exercise.id!);

        if (gradeScore) {
            // Note: It is important that we round on the individual exercise level first and then sum up.
            // This is necessary so that the student arrives at the same overall result when doing their own recalculation.
            // Let's assume that the student achieved 1.05 points in each of 5 exercises.
            // In the client, these are now displayed rounded as 1.1 points.
            // If the student adds up the displayed points, they get a total of 5.5 points.
            // In order to get the same total result as the student, we have to round before summing.
            let pointsAchievedByStudentInExercise = roundValueSpecifiedByCourseSettings((gradeScore.score * relevantMaxPoints) / 100, course);
            const pointDeduction = plagiarismCase?.pointDeduction ?? 0;
            if (pointDeduction > 0) {
                pointsAchievedByStudentInExercise = roundValueSpecifiedByCourseSettings((pointsAchievedByStudentInExercise * (100 - pointDeduction)) / 100, course);
            }
            student.pointsPerExercise.set(exercise.id!, pointsAchievedByStudentInExercise);
            exercise.numberOfParticipationsWithRatedResult! += 1;
            if (gradeScore.score >= 100) {
                exercise.numberOfSuccessfulParticipations! += 1;
            }
            student.pointsPerExerciseType.setValue(exercise.type!, exercise, pointsAchievedByStudentInExercise);
        } else {
            // No grade was returned for this exercise.
            student.pointsPerExercise.set(exercise.id!, 0);
            student.pointsPerExerciseType.setValue(exercise.type!, exercise, Number.NaN);
        }
    }

    /**
     * Whether the exercise belongs to a variant group with a points cap; only those take the capped path.
     * @param exercise the exercise to check
     */
    private isExerciseVariant(exercise: Exercise): boolean {
        return exercise.exerciseVariantGroup?.id !== undefined && exercise.exerciseVariantGroup.maxPoints !== undefined;
    }

    /**
     * Sums the variant groups' contributions, capping each at its maxPoints. Non-variant contributions are summed
     * separately and ignored here.
     * @param contributions the per-exercise contributions, each carrying the exercise and the value it contributes
     * @returns the summed, per-group capped contribution of the variant groups
     */
    private variantGroupCappedPoints(contributions: { exercise: Exercise; value: number }[]): number {
        const sumPerVariantGroup = new Map<number, number>();
        const capPerVariantGroup = new Map<number, number>();
        for (const { exercise, value } of contributions) {
            if (!this.isExerciseVariant(exercise)) {
                continue;
            }
            const variantGroup = exercise.exerciseVariantGroup!;
            sumPerVariantGroup.set(variantGroup.id!, (sumPerVariantGroup.get(variantGroup.id!) ?? 0) + value);
            capPerVariantGroup.set(variantGroup.id!, variantGroup.maxPoints!);
        }
        let total = 0;
        for (const [variantGroupId, groupSum] of sumPerVariantGroup) {
            total += Math.min(groupSum, capPerVariantGroup.get(variantGroupId)!);
        }
        return total;
    }

    private gradeForPoints(points: number, plagiarism = false): string | undefined {
        const scale = this.gradingScale();
        if (!scale) {
            return undefined;
        }
        if (plagiarism) {
            return scale.plagiarismGrade || GradingScale.DEFAULT_PLAGIARISM_GRADE;
        }
        const maximum = this.maxNumberOfOverallPoints();
        return this.gradingService.findMatchingGradeStep(scale.gradeSteps, maximum ? (points / maximum) * 100 : 0)?.gradeName;
    }

    /**
     * Localizes a number, e.g. switching the decimal separator
     */
    localize(numberToLocalize: number): string {
        const course = this.course();
        return this.localeConversionService.toLocaleString(numberToLocalize, course?.accuracyOfScores);
    }

    /**
     * Expresses excess variant points (a positive magnitude) as a deduction: the negated value, or 0 when there is no
     * excess (so the displayed/exported value is "0" rather than "-0").
     */
    private excessVariantPointsAsDeduction(points: number): number {
        return points > 0 ? -points : 0;
    }

    /**
     * Localizes the excess variant points as a negative deduction (e.g. "-13"), or "0" when there is no excess.
     */
    localizeExcessVariantPoints(points: number): string {
        return this.localize(this.excessVariantPointsAsDeduction(points));
    }

    readonly localizedMaxExcessVariantPoints = computed(() => this.localizeExcessVariantPoints(this.maxNumberOfExcessVariantPoints()));
    readonly localizedAverageExcessVariantPoints = computed(() => this.localizeExcessVariantPoints(this.averageNumberOfExcessVariantPoints()));

    readonly localizedMaxUncappedPoints = computed(() => this.localize(this.maxNumberOfUncappedPoints()));
    readonly localizedAverageUncappedPoints = computed(() => this.localize(this.averageNumberOfUncappedPoints()));

    /**
     * Method for exporting the csv with the needed data
     */
    exportResults(customCsvOptions?: CsvExportOptions) {
        const course = this.course();
        if (!course?.id || !this.exportReady() || this.exporting()) {
            return;
        }
        this.scoresUnavailable.set(false);
        this.exporting.set(true);
        forkJoin([
            this.participantScoreApi.getGradeOverviewForCourse(course.id),
            this.loadScoreSettings(course.id),
            this.plagiarismEnabled() ? this.plagiarismCasesService.getCoursePlagiarismCasesForScores(course.id) : of([]),
        ])
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                catchError((error: HttpErrorResponse) => {
                    onError(this.alertService, error);
                    return EMPTY;
                }),
                finalize(() => this.exporting.set(false)),
            )
            .subscribe(([information, settings, cases]) => {
                const current = this.course();
                if (!current || current.id !== course.id) {
                    return;
                }
                // Never combine new totals with the wrong exercise columns, maximum or grading key.
                if (
                    settings.course.accuracyOfScores !== current.accuracyOfScores ||
                    settings.course.presentationScore !== current.presentationScore ||
                    !isEqual(settings.scale, this.gradingScale()) ||
                    !isEqual(this.exerciseColumns(settings.included), this.exerciseColumns(this.includedExercises())) ||
                    information.gradeScores?.some((grade) => !information.studentPoints?.[grade.userId]) ||
                    !CourseScoresComponent.arePlagiarismCasesForScores(cases)
                ) {
                    this.scoresUnavailable.set(true);
                    return;
                }
                const statistics = this.calculateStudentLevelStatistics(information, cases);
                if (statistics.length) {
                    this.writeExport(statistics, customCsvOptions);
                }
            });
    }

    private exerciseColumns(exercises: Exercise[]) {
        return exercises.map(({ id, type, title, maxPoints, includedInOverallScore, exerciseVariantGroup }) => ({
            id,
            type,
            title,
            maxPoints,
            includedInOverallScore,
            groupId: exerciseVariantGroup?.id,
            groupMax: exerciseVariantGroup?.maxPoints,
        }));
    }

    private writeExport(statistics: CourseScoresStudentStatistics[], customCsvOptions?: CsvExportOptions) {
        const rows: ExportRow[] = [];

        const keys = this.generateExportColumnNames();

        statistics.forEach((student) => rows.push(this.generateStudentStatisticsExportRow(student, customCsvOptions)));

        // empty row as separator
        rows.push(this.prepareEmptyExportRow('', customCsvOptions).build());

        rows.push(this.generateExportRowMaxValues(customCsvOptions));
        rows.push(this.generateExportRowAverageValues(statistics, customCsvOptions));
        rows.push(this.generateExportRowParticipation(customCsvOptions));
        rows.push(this.generateExportRowSuccessfulParticipation(customCsvOptions));

        if (customCsvOptions) {
            this.exportAsCsv(keys, rows, customCsvOptions);
        } else {
            this.exportAsExcel(keys, rows);
        }
    }

    /**
     * Builds an Excel workbook and starts the download.
     * @param keys The column names used for the export.
     * @param rows The data rows that should be part of the Excel file.
     */
    exportAsExcel(keys: string[], rows: ExportRow[]) {
        const course = this.course()!;
        const workbook = XLSX.utils.book_new();
        const ws = XLSX.utils.json_to_sheet(rows, { header: keys });
        const worksheetName = 'Course Scores';
        XLSX.utils.book_append_sheet(workbook, ws, worksheetName);

        const workbookProps = {
            Title: `${course.title} Scores`,
            Author: `Artemis ${VERSION ?? ''}`,
        };
        const fileName = `${course.title} Scores.xlsx`;
        XLSX.writeFile(workbook, fileName, { Props: workbookProps, compression: true });
    }

    /**
     * Builds the CSV from the rows and starts the download.
     * @param keys The column names of the CSV.
     * @param rows The data rows that should be part of the CSV.
     * @param customOptions Custom csv options that should be used for export.
     */
    exportAsCsv(keys: string[], rows: ExportRow[], customOptions: CsvExportOptions) {
        const course = this.course()!;
        downloadCsv(rows, {
            columnHeaders: keys,
            fileName: `${course.title} Scores`,
            fieldSeparator: customOptions.fieldSeparator,
            quoteStrings: customOptions.quoteStrings,
            quoteCharacter: customOptions.quoteCharacter,
            decimalSeparator: customOptions.decimalSeparator,
        });
    }

    /**
     * Constructs a new builder for a new CSV row.
     * @param csvExportOptions If present, constructs a CSV row builder with these options, otherwise an Excel row builder is returned.
     */
    private newRowBuilder(csvExportOptions?: CsvExportOptions): ExportRowBuilder {
        const course = this.course()!;
        if (csvExportOptions) {
            return new CsvExportRowBuilder(csvExportOptions.decimalSeparator, course.accuracyOfScores);
        } else {
            return new ExcelExportRowBuilder(course.accuracyOfScores);
        }
    }

    /**
     * Generates the list of columns that should be part of the exported CSV or Excel file.
     */
    private generateExportColumnNames(): Array<string> {
        const keys = [NAME_KEY, USERNAME_KEY, EMAIL_KEY, REGISTRATION_NUMBER_KEY];
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const course = this.course()!;

        for (const exerciseType of this.exerciseTypesWithExercises) {
            keys.push(...this.exercisesPerType.get(exerciseType)!.map((exercise) => exercise.title!));
            keys.push(ExportRowBuilder.getExerciseTypeKey(exerciseType, POINTS_KEY));
            keys.push(ExportRowBuilder.getExerciseTypeKey(exerciseType, SCORE_KEY));
        }

        if (maxPresentationPoints > 0) {
            keys.push(PRESENTATION_POINTS_KEY, PRESENTATION_SCORE_KEY);
        }

        if (this.variantCapReducesPoints()) {
            keys.push(UNCAPPED_COURSE_POINTS_KEY, EXCESS_VARIANT_POINTS_KEY);
        }
        keys.push(COURSE_OVERALL_POINTS_KEY, COURSE_OVERALL_SCORE_KEY, FEATURE_BONUS_POINTS_KEY);

        if (course.presentationScore) {
            keys.push(PRESENTATION_SCORE_KEY);
        }

        if (this.gradingScaleExists()) {
            keys.push(this.isBonus() ? BONUS_KEY : GRADE_KEY);
        }

        return keys;
    }

    /**
     * Generates a row used in the export file consisting of statistics for the given student.
     * @param studentStatistics The student for which an export row should be created.
     * @param csvExportOptions If present, generates a CSV row with these options, otherwise an Excel row is generated.
     */
    private generateStudentStatisticsExportRow(studentStatistics: CourseScoresStudentStatistics, csvExportOptions?: CsvExportOptions): ExportRow {
        const rowData = this.newRowBuilder(csvExportOptions);
        const maxPointsPerType = this.maxNumberOfPointsPerExerciseType();
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const maxOverall = this.maxNumberOfOverallPoints();
        const course = this.course()!;

        rowData.setUserInformation(studentStatistics.student.name, studentStatistics.student.login, studentStatistics.student.email, studentStatistics.student.registrationNumber);
        rowData.setPoints(FEATURE_BONUS_POINTS_KEY, roundValueSpecifiedByCourseSettings(studentStatistics.featureBonusPoints, course));

        for (const exerciseType of this.exerciseTypesWithExercises) {
            const exercisePointsPerType = studentStatistics.sumPointsPerExerciseType.get(exerciseType)!;

            let exerciseScoresPerType = 0;
            if (maxPointsPerType.get(exerciseType)! > 0) {
                exerciseScoresPerType = roundScorePercentSpecifiedByCourseSettings(
                    studentStatistics.sumPointsPerExerciseType.get(exerciseType)! / maxPointsPerType.get(exerciseType)!,
                    course,
                );
            }
            const exercisesForType = this.exercisesPerType.get(exerciseType)!;
            exercisesForType.forEach((exercise) => {
                const points = roundValueSpecifiedByCourseSettings(studentStatistics.pointsPerExerciseType.getValue(exerciseType, exercise), course);
                rowData.setPoints(exercise.title!, points);
            });

            rowData.setExerciseTypePoints(exerciseType, exercisePointsPerType);
            rowData.setExerciseTypeScore(exerciseType, exerciseScoresPerType);
        }

        if (maxPresentationPoints > 0) {
            const presentationScore = roundScorePercentSpecifiedByCourseSettings(studentStatistics.presentationPoints / maxPresentationPoints, course);
            rowData.setPoints(PRESENTATION_POINTS_KEY, studentStatistics.presentationPoints);
            rowData.setScore(PRESENTATION_SCORE_KEY, presentationScore);
        }

        if (this.variantCapReducesPoints()) {
            rowData.setPoints(UNCAPPED_COURSE_POINTS_KEY, studentStatistics.overallPointsUncapped);
            rowData.setPoints(EXCESS_VARIANT_POINTS_KEY, this.excessVariantPointsAsDeduction(studentStatistics.excessVariantPoints));
        }
        const overallScore = roundScorePercentSpecifiedByCourseSettings(studentStatistics.overallPoints / maxOverall, course);
        rowData.setPoints(COURSE_OVERALL_POINTS_KEY, studentStatistics.overallPoints);
        rowData.setScore(COURSE_OVERALL_SCORE_KEY, overallScore);

        if (course.presentationScore) {
            rowData.setPoints(PRESENTATION_SCORE_KEY, studentStatistics.presentationScore);
        }

        this.setExportRowGradeValue(rowData, studentStatistics.gradeName);

        return rowData.build();
    }

    /**
     * Generates a row for the exported csv with the maximum values of the various statistics.
     * @param csvExportOptions If present, generates a CSV row with these options, otherwise an Excel row is generated.
     */
    private generateExportRowMaxValues(csvExportOptions?: CsvExportOptions): ExportRow {
        const rowData = this.prepareEmptyExportRow('Max', csvExportOptions);
        const maxPointsPerType = this.maxNumberOfPointsPerExerciseType();
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const maxOverall = this.maxNumberOfOverallPoints();

        for (const exerciseType of this.exerciseTypesWithExercises) {
            const exercisesForType = this.exercisesPerType.get(exerciseType)!;
            exercisesForType.forEach((exercise) => {
                rowData.setPoints(exercise.title!, this.exerciseMaxPointsPerType.getValue(exerciseType, exercise) ?? 0);
            });
            rowData.setExerciseTypePoints(exerciseType, maxPointsPerType.get(exerciseType)!);
            rowData.setExerciseTypeScore(exerciseType, 100);
        }

        if (maxPresentationPoints > 0) {
            rowData.setPoints(PRESENTATION_POINTS_KEY, maxPresentationPoints);
            rowData.setScore(PRESENTATION_SCORE_KEY, 100);
        }

        if (this.variantCapReducesPoints()) {
            rowData.setPoints(UNCAPPED_COURSE_POINTS_KEY, this.maxNumberOfUncappedPoints());
            rowData.setPoints(EXCESS_VARIANT_POINTS_KEY, this.excessVariantPointsAsDeduction(this.maxNumberOfExcessVariantPoints()));
        }
        rowData.setPoints(COURSE_OVERALL_POINTS_KEY, maxOverall);
        rowData.setScore(COURSE_OVERALL_SCORE_KEY, 100);

        const course = this.course()!;
        if (course.presentationScore) {
            rowData.set(PRESENTATION_SCORE_KEY, '');
        }

        this.setExportRowGradeValue(rowData, this.maxGrade());

        return rowData.build();
    }

    /**
     * Generates a row for the exported csv with the average values of the various statistics.
     * @param csvExportOptions If present, generates a CSV row with these options, otherwise an Excel row is generated.
     */
    private generateExportRowAverageValues(statistics: CourseScoresStudentStatistics[], csvExportOptions?: CsvExportOptions): ExportRow {
        const rowData = this.prepareEmptyExportRow('Average', csvExportOptions);
        const avgPointsPerType = new Map(this.exerciseTypes.map((type) => [type, average(statistics.map((student) => student.sumPointsPerExerciseType.get(type) ?? 0))]));
        const maxPointsPerType = this.maxNumberOfPointsPerExerciseType();
        const avgPresentationPoints = average(statistics.map((student) => student.presentationPoints));
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const avgOverall = average(statistics.map((student) => student.overallPoints));
        const maxOverall = this.maxNumberOfOverallPoints();
        const course = this.course()!;

        for (const exerciseType of this.exerciseTypesWithExercises) {
            const exercisesForType = this.exercisesPerType.get(exerciseType)!;
            exercisesForType.forEach((exercise) => {
                const points = roundValueSpecifiedByCourseSettings(this.exerciseAveragePointsPerType.getValue(exerciseType, exercise), course);
                rowData.setPoints(exercise.title!, points);
            });

            const averageScore = roundScorePercentSpecifiedByCourseSettings(avgPointsPerType.get(exerciseType)! / maxPointsPerType.get(exerciseType)!, course);

            rowData.setExerciseTypePoints(exerciseType, avgPointsPerType.get(exerciseType)!);
            rowData.setExerciseTypeScore(exerciseType, averageScore);
        }

        if (maxPresentationPoints > 0) {
            const averagePresentationScore = roundScorePercentSpecifiedByCourseSettings(avgPresentationPoints / maxPresentationPoints, course);
            rowData.setPoints(PRESENTATION_POINTS_KEY, avgPresentationPoints);
            rowData.setScore(PRESENTATION_SCORE_KEY, averagePresentationScore);
        }

        if (this.variantCapReducesPoints()) {
            rowData.setPoints(UNCAPPED_COURSE_POINTS_KEY, average(statistics.map((student) => student.overallPointsUncapped)));
            rowData.setPoints(EXCESS_VARIANT_POINTS_KEY, this.excessVariantPointsAsDeduction(average(statistics.map((student) => student.excessVariantPoints))));
        }
        const averageOverallScore = roundScorePercentSpecifiedByCourseSettings(maxOverall ? avgOverall / maxOverall : 0, course);
        rowData.setPoints(COURSE_OVERALL_POINTS_KEY, avgOverall);
        rowData.setScore(COURSE_OVERALL_SCORE_KEY, averageOverallScore);

        if (course.presentationScore) {
            rowData.set(PRESENTATION_SCORE_KEY, '');
        }

        this.setExportRowGradeValue(rowData, this.gradeForPoints(avgOverall));

        return rowData.build();
    }

    /**
     * Generates a row for the exported Csv with information about the number of participants.
     * @param csvExportOptions If present, generates a CSV row with these options, otherwise an Excel row is generated.
     */
    private generateExportRowParticipation(csvExportOptions?: CsvExportOptions): ExportRow {
        const rowData = this.prepareEmptyExportRow('Number of Participations', csvExportOptions);

        for (const exerciseType of this.exerciseTypesWithExercises) {
            const exercisesForType = this.exercisesPerType.get(exerciseType)!;
            exercisesForType.forEach((exercise) => {
                rowData.setPoints(exercise.title!, this.exerciseParticipationsPerType.getValue(exerciseType, exercise) ?? 0);
            });
            rowData.setExerciseTypePoints(exerciseType, '');
            rowData.setExerciseTypeScore(exerciseType, '');
        }
        this.setExportRowGradeValue(rowData, '');

        return rowData.build();
    }

    /**
     * Generates a row for the exported Csv with information about the number of successful participants.
     * @param csvExportOptions If present, generates a CSV row with these options, otherwise an Excel row is generated.
     */
    private generateExportRowSuccessfulParticipation(csvExportOptions?: CsvExportOptions): ExportRow {
        const rowData = this.prepareEmptyExportRow('Number of Successful Participations', csvExportOptions);

        for (const exerciseType of this.exerciseTypesWithExercises) {
            const exercisesForType = this.exercisesPerType.get(exerciseType)!;
            exercisesForType.forEach((exercise) => {
                rowData.setPoints(exercise.title!, this.exerciseSuccessfulPerType.getValue(exerciseType, exercise) ?? 0);
            });
            rowData.setExerciseTypePoints(exerciseType, '');
            rowData.setExerciseTypeScore(exerciseType, '');
        }
        this.setExportRowGradeValue(rowData, '');

        return rowData.build();
    }

    /**
     * Prepares an empty row (except for the first column) with an empty column for each exercise type.
     * @param firstValue The value that should be placed in the first column of the row.
     * @param csvExportOptions If present, generates a CSV row with these options, otherwise an Excel row is generated.
     */
    private prepareEmptyExportRow(firstValue: string, csvExportOptions?: CsvExportOptions): ExportRow {
        const emptyLine = this.newRowBuilder(csvExportOptions);
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const course = this.course()!;

        emptyLine.set(NAME_KEY, firstValue);
        emptyLine.set(USERNAME_KEY, '');
        emptyLine.set(EMAIL_KEY, '');
        emptyLine.set(REGISTRATION_NUMBER_KEY, '');

        for (const exerciseType of this.exerciseTypesWithExercises) {
            const exercisesForType = this.exercisesPerType.get(exerciseType)!;
            exercisesForType.forEach((exercise) => {
                emptyLine.set(exercise.title!, '');
            });
            emptyLine.setExerciseTypePoints(exerciseType, '');
            emptyLine.setExerciseTypeScore(exerciseType, '');
        }

        if (maxPresentationPoints > 0) {
            emptyLine.set(PRESENTATION_POINTS_KEY, '');
            emptyLine.set(PRESENTATION_SCORE_KEY, '');
        }

        emptyLine.set(COURSE_OVERALL_POINTS_KEY, '');
        emptyLine.set(COURSE_OVERALL_SCORE_KEY, '');

        if (course.presentationScore) {
            emptyLine.set(PRESENTATION_SCORE_KEY, '');
        }
        this.setExportRowGradeValue(emptyLine, '');

        return emptyLine;
    }

    /**
     * Puts the given value into the grading scale column of the Export row.
     * @param exportRow The row in which the value should be stored.
     * @param value The value that should be stored in the row.
     */
    private setExportRowGradeValue(exportRow: ExportRow, value: string | number | undefined) {
        if (this.gradingScaleExists()) {
            if (this.isBonus()) {
                exportRow.set(BONUS_KEY, value);
            } else {
                exportRow.set(GRADE_KEY, value);
            }
        }
    }

    /**
     * Compares two exercises to determine which should be first in a sorted list.
     *
     * Compares them by due date first, then title.
     * @param e1 Some exercise.
     * @param e2 Another exercise.
     */
    private static compareExercises(e1: Exercise, e2: Exercise): number {
        if (e1.dueDate! > e2.dueDate!) {
            return 1;
        }
        if (e1.dueDate! < e2.dueDate!) {
            return -1;
        }
        if (e1.title! > e2.title!) {
            return 1;
        }
        if (e1.title! < e2.title!) {
            return -1;
        }
        return 0;
    }

    /**
     * Filters the course exercises and returns the exercises that are already released or do not have a release date
     * @param course the course whose exercises are filtered
     */
    private determineReleasedExercises(course: Course): Exercise[] {
        return course.exercises!.filter((exercise) => !exercise.releaseDate || exercise.releaseDate.isBefore(dayjs()));
    }

    /**
     * Computes the average of given scores and returns it rounded based on course settings
     * @param scores the scores the average should be computed of
     */
    private calculateAverageScore(scores: number[]): number {
        const course = this.course()!;
        return roundScorePercentSpecifiedByCourseSettings(mean(scores), course);
    }

    /**
     * Computes the average of given points and returns it rounded based on course settings
     * @param points the points the average should be computed of
     */
    private calculateAveragePoints(points: number[]): number {
        const course = this.course()!;
        return roundValueSpecifiedByCourseSettings(mean(points), course);
    }

    /**
     * Computes the median of given scores and returns it rounded based on course settings
     * @param scores the scores the median should be computed of
     */
    private calculateMedianScore(scores: number[]): number {
        const course = this.course()!;
        return roundScorePercentSpecifiedByCourseSettings(median(scores), course);
    }

    /**
     * Computes the median of given points and returns it rounded based on course settings
     * @param points the points the median should be computed of
     */
    private calculateMedianPoints(points: number[]): number {
        const course = this.course()!;
        return roundValueSpecifiedByCourseSettings(median(points), course);
    }

    /**
     * Sets the statistical values displayed in the table next to the distribution chart
     */
    private calculateAverageAndMedianScores(includedPointsPerStudent: number[], achievedPointsTotal: number[]): void {
        const course = this.course()!;
        const maxOverall = this.maxNumberOfOverallPoints();
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const avgOverall = this.averageNumberOfOverallPoints();

        // Guard against empty statistics array - mean/median require at least one data point
        if (!includedPointsPerStudent.length || !achievedPointsTotal.length) {
            return;
        }

        // Non-variant exercises summed individually; each variant group contributes at most its configured maxPoints.
        const allCourseExercises = course.exercises!;
        const nonVariantCoursePoints = sum(allCourseExercises.filter((exercise) => !this.isExerciseVariant(exercise)).map((exercise) => exercise.maxPoints ?? 0));
        const variantGroupCoursePoints = this.variantGroupCappedPoints(allCourseExercises.map((exercise) => ({ exercise, value: exercise.maxPoints ?? 0 })));
        const allCoursePoints = nonVariantCoursePoints + variantGroupCoursePoints + maxPresentationPoints;
        // average points and score included
        const scores = includedPointsPerStudent.map((point) => (maxOverall ? point / maxOverall : 0));
        this.averageScoreIncluded.set(roundScorePercentSpecifiedByCourseSettings(maxOverall ? avgOverall / maxOverall : 0, course));

        // average points and score total
        const averageScores = achievedPointsTotal.map((totalPoints) => (allCoursePoints ? totalPoints / allCoursePoints : 0));

        this.averagePointsTotal.set(this.calculateAveragePoints(achievedPointsTotal));
        this.averageScoreTotal.set(this.calculateAverageScore(averageScores));

        // median points and score included
        this.medianPointsIncluded.set(this.calculateMedianPoints(includedPointsPerStudent));
        this.medianScoreIncluded.set(this.calculateMedianScore(scores));

        // median points and score total
        this.medianPointsTotal.set(this.calculateMedianPoints(achievedPointsTotal));
        this.medianScoreTotal.set(this.calculateMedianScore(averageScores));

        // Since these two values are only statistical details, there is no need to make the rounding dependent of the course settings
        // standard deviation points included
        this.standardDeviationPointsIncluded.set(round(standardDeviation(includedPointsPerStudent), 2));

        // standard deviation points total
        this.standardDeviationPointsTotal.set(round(standardDeviation(achievedPointsTotal), 2));
    }

    /**
     * Handles the case if the user selects either the average or the median in the table next to the chart
     * @param type the statistical type that is selected by the user
     */
    highlightBar(type: HighlightType) {
        if (this.highlightedType() === type) {
            this.valueToHighlight.set(undefined);
            this.highlightedType.set(HighlightType.NONE);
            return;
        }
        switch (type) {
            case HighlightType.AVERAGE:
                this.valueToHighlight.set(this.averageScoreIncluded());
                this.highlightedType.set(HighlightType.AVERAGE);
                break;
            case HighlightType.MEDIAN:
                this.valueToHighlight.set(this.medianScoreIncluded());
                this.highlightedType.set(HighlightType.MEDIAN);
                break;
        }
    }
}
