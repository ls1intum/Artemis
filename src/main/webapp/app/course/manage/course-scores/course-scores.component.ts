import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, forkJoin, of } from 'rxjs';
import { ActivatedRoute, RouterLink } from '@angular/router';
import dayjs from 'dayjs/esm';
import { sum } from 'lodash-es';
import { downloadCsv } from 'app/foundation/util/csv-download.util';
import { Exercise, ExerciseType, IncludedInOverallScore, exerciseTypes } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Course } from 'app/course/shared/entities/course.model';
import { SortService } from 'app/foundation/service/sort.service';
import { LocaleConversionService } from 'app/foundation/service/locale-conversion.service';
import { average, round, roundScorePercentSpecifiedByCourseSettings, roundValueSpecifiedByCourseSettings } from 'app/foundation/util/utils';
import { GradingService } from 'app/assessment/manage/grading/grading-service';
import { GradeType, GradingScale } from 'app/assessment/shared/entities/grading-scale.model';
import { catchError } from 'rxjs/operators';
import { HttpResponse } from '@angular/common/http';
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
import { GradeStep } from 'app/assessment/shared/entities/grade-step.model';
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
import { CourseManagementService, GradeScoreDTO, StudentGradeDTO } from 'app/course/manage/services/course-management.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { GradingScaleDTO, toEntity } from 'app/assessment/shared/entities/grading-scale-dto.model';

export enum HighlightType {
    AVERAGE = 'average',
    MEDIAN = 'median',
    NONE = 'none',
}

/** Prefix of the sortable column of the points a student achieved for one exercise type. */
const POINTS_PER_TYPE_PREFIX = 'sumPointsPerExerciseType.';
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
        TumAetUiTableSortableColumnComponent,
        TumAetUiMessageComponent,
        ArtemisTranslatePipe,
        CourseTitleBarActionsDirective,
        HelpIconComponent,
    ],
})
export class CourseScoresComponent implements OnInit {
    private readonly route = inject(ActivatedRoute);
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly sortService = inject(SortService);
    private readonly localeConversionService = inject(LocaleConversionService);
    private readonly gradingService = inject(GradingService);
    private readonly plagiarismCasesService = inject(PlagiarismCasesService);
    private readonly profileService = inject(ProfileService);
    private readonly destroyRef = inject(DestroyRef);

    // State signals
    readonly plagiarismEnabled = signal(false);
    readonly course = signal<Course | undefined>(undefined);
    readonly gradeScores = signal<GradeScoreDTO[]>([]);
    readonly students = signal<StudentGradeDTO[]>([]);
    readonly includedExercises = signal<Exercise[]>([]);
    readonly studentStatistics = signal<CourseScoresStudentStatistics[]>([]);
    readonly exportReady = signal(false);
    /** Whether the server answered in a format the scores cannot be calculated from, so that no scores are shown. */
    readonly scoresUnavailable = signal(false);
    readonly predicate = signal('id');
    readonly reverse = signal(false);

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

    /**
     * On init fetch the course, all released exercises and all participations with the result for the course from the server.
     */
    ngOnInit() {
        this.route.params.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
            this.plagiarismEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_PLAGIARISM));
            this.courseManagementService.findWithExercises(params['courseId']).subscribe((findWithExercisesResult) => {
                this.initializeWithCourse(findWithExercisesResult.body!);
            });
        });
    }

    onSort(event: TumAetUiTableSortEvent): void {
        this.predicate.set(event.field);
        this.reverse.set(event.order === 1);
        this.sortRows();
    }

    sortRows() {
        const statistics = [...this.studentStatistics()];
        const field = this.predicate();
        if (field.startsWith(POINTS_PER_TYPE_PREFIX)) {
            // The points per exercise type live in a Map, which a property path cannot read.
            const exerciseType = field.slice(POINTS_PER_TYPE_PREFIX.length) as ExerciseType;
            this.sortService.sortByFunction(statistics, (statistic) => statistic.sumPointsPerExerciseType.get(exerciseType) ?? 0, this.reverse());
        } else {
            this.sortService.sortByProperty(statistics, field, this.reverse());
        }
        this.studentStatistics.set(statistics);
    }

    /**
     * Initialize the component with the given course.
     * @param course The course which should be displayed.
     */
    private initializeWithCourse(course: Course) {
        this.course.set(course);
        this.initializeExerciseTitles();
        this.includedExercises.set(this.determineExercisesIncludedInScore(course));
        this.numberOfReleasedExercises.set(this.determineReleasedExercises(course).length);
        void this.calculateCourseStatistics(course.id!);
    }

    /**
     * Makes sure the exercise titles are unique.
     */
    private initializeExerciseTitles() {
        const course = this.course();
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
     * Fetch all participations with results from the server for the specified course and calculate the corresponding course statistics
     * @param courseId Id of the course
     */
    private async calculateCourseStatistics(courseId: number) {
        const findGradeScoresObservable = this.courseManagementService.findGradeScores(courseId);
        // find grading scale if it exists for course
        const gradingScaleObservable = this.gradingService.findGradingScaleForCourse(courseId).pipe(catchError(() => of(new HttpResponse<GradingScaleDTO>())));

        // Without the plagiarism module there are no cases, and the grade calculation runs without plagiarism grades.
        const plagiarismCasesObservable: Observable<PlagiarismCaseScoreDTO[]> = this.plagiarismEnabled()
            ? this.plagiarismCasesService.getCoursePlagiarismCasesForScores(courseId)
            : of([]);

        forkJoin([findGradeScoresObservable, gradingScaleObservable, plagiarismCasesObservable]).subscribe(([courseGradeInformation, gradingScaleResponse, plagiarismCases]) => {
            // A server of another version, for instance during a rollout, can answer without the fields the deductions are applied by.
            // Showing or exporting scores calculated without them would look plausible but be wrong, so no scores are shown at all,
            // not even those of a course shown before in this component.
            if (!CourseScoresComponent.arePlagiarismCasesForScores(plagiarismCases)) {
                this.studentStatistics.set([]);
                this.scoresToDisplay.set([]);
                this.exportReady.set(false);
                this.scoresUnavailable.set(true);
                return;
            }
            this.scoresUnavailable.set(false);
            this.gradeScores.set(courseGradeInformation.gradeScores ?? []);
            this.students.set(courseGradeInformation.students ?? []);
            if (gradingScaleResponse.body) {
                this.setUpGradingScale(gradingScaleResponse.body);
            }

            this.calculateExerciseLevelStatistics();
            this.exerciseTypesWithExercises = this.filterExercisesTypesWithExercises();

            this.calculateStudentLevelStatistics(plagiarismCases);

            // if grading scale exists set properties
            if (this.gradingScaleExists()) {
                this.calculateGradingScaleInformation(plagiarismCases);
            }

            this.calculateAverageAndMedianScores();
            const stats = this.studentStatistics();
            const maxPoints = this.maxNumberOfOverallPoints();
            const course = this.course();
            this.scoresToDisplay.set(stats.map((student) => roundScorePercentSpecifiedByCourseSettings(student.overallPoints / maxPoints, course)));
            this.highlightBar(HighlightType.AVERAGE);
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
     * Applies the plagiarism verdicts like the server does for the course scores of a student.
     * @param plagiarismCases the score-relevant information of the plagiarism cases of the course
     */
    private calculateStudentLevelStatistics(plagiarismCases: PlagiarismCaseScoreDTO[]) {
        const studentsMap = this.mapStudentIdToStudentStatistics();
        const plagiarismCasesPerStudent = this.mapPlagiarismCasesToStudentAndExercise(plagiarismCases);
        const includedExercises = this.includedExercises();
        const course = this.course()!;

        const releasedExercises = this.determineReleasedExercises(course);
        const includedExerciseIds = new Set(includedExercises.map((exercise) => exercise.id));

        // prepare exercises
        for (const exercise of includedExercises) {
            exercise.numberOfParticipationsWithRatedResult = 0;
            exercise.numberOfSuccessfulParticipations = 0;
        }

        const statistics: CourseScoresStudentStatistics[] = [];
        const maxPointsPerType = this.maxNumberOfPointsPerExerciseType();

        studentsMap.forEach((student) => {
            statistics.push(student);
            const plagiarismCasesOfStudent = plagiarismCasesPerStudent.get(student.student.id);
            // We need the information of not included exercises as well in order to compute the total average and median
            for (const exercise of releasedExercises) {
                this.updateStudentStatisticsWithExerciseResults(student, exercise, includedExerciseIds.has(exercise.id), plagiarismCasesOfStudent?.get(exercise.id!));
            }

            this.applyVariantGroupCaps(student, includedExercises);

            for (const exerciseType of this.exerciseTypes) {
                if (maxPointsPerType.get(exerciseType)! > 0) {
                    student.scorePerExerciseType.set(exerciseType, (student.sumPointsPerExerciseType.get(exerciseType)! / maxPointsPerType.get(exerciseType)!) * 100);
                }
            }

            this.addPresentationPointsForStudent(student);

            if (plagiarismCasesOfStudent && CourseScoresComponent.hasPlagiarismVerdict(plagiarismCasesOfStudent)) {
                this.resetPointsForPlagiarism(student);
            }
        });

        this.studentStatistics.set(statistics);

        const avgPointsPerType = new Map<ExerciseType, number>();
        for (const exerciseType of this.exerciseTypes) {
            // TODO: can we calculate this average only with students who participated in the exercise?
            avgPointsPerType.set(exerciseType, average(statistics.map((student) => student.sumPointsPerExerciseType.get(exerciseType)!)));
        }
        this.averageNumberOfPointsPerExerciseTypes.set(avgPointsPerType);

        this.averageNumberOfOverallPoints.set(average(statistics.map((student) => student.overallPoints)));
        this.averageNumberOfUncappedPoints.set(average(statistics.map((student) => student.overallPointsUncapped)));
        this.averageNumberOfExcessVariantPoints.set(average(statistics.map((student) => student.excessVariantPoints)));
        this.averageNumberOfPresentationPoints.set(average(statistics.map((student) => student.presentationPoints)));
        this.averageNumberOfSuccessfulExercises.set(average(statistics.map((student) => student.numberOfSuccessfulExercises)));
        this.averageNumberOfParticipatedExercises.set(average(statistics.map((student) => student.numberOfParticipatedExercises)));

        for (const exerciseType of this.exerciseTypes) {
            for (const exercise of this.exercisesPerType.get(exerciseType)!) {
                exercise.averagePoints = sum(statistics.map((student) => student.pointsPerExercise.get(exercise.id!))) / statistics.length;
                this.exerciseAveragePointsPerType.setValue(exerciseType, exercise, exercise.averagePoints);
                this.exerciseParticipationsPerType.setValue(exerciseType, exercise, exercise.numberOfParticipationsWithRatedResult!);
                this.exerciseSuccessfulPerType.setValue(exerciseType, exercise, exercise.numberOfSuccessfulParticipations!);
            }
        }

        this.exportReady.set(true);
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
     * Updates the students' statistics with the presentation points. Both the credited overall points and the uncapped
     * points receive them, so the exported relation "uncapped - excess variant points = overall" keeps holding; the
     * excess variant points themselves are unaffected by presentations.
     * @param studentStatistics
     */
    private addPresentationPointsForStudent(studentStatistics: CourseScoresStudentStatistics) {
        const scale = this.gradingScale();
        const presentationsNumber = scale?.presentationsNumber ?? 0;
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const course = this.course()!;

        if (studentStatistics.presentationScore > 0 && presentationsNumber > 0 && maxPresentationPoints > 0) {
            const presentationPointAvg = studentStatistics.presentationScore / presentationsNumber;
            const presentationPoints = (maxPresentationPoints * presentationPointAvg) / 100.0;

            studentStatistics.presentationPoints = roundValueSpecifiedByCourseSettings(presentationPoints, course);
            studentStatistics.overallPoints += studentStatistics.presentationPoints;
            studentStatistics.overallPointsUncapped += studentStatistics.presentationPoints;
        }
    }

    /**
     * Goes through all grade scores, collects the found students and adds all grade scores.
     * @return A map of the student's id to the student statistic.
     */
    private mapStudentIdToStudentStatistics(): Map<number, CourseScoresStudentStatistics> {
        // student user id --> CourseScoresStudentStatistics
        const studentsMap = new Map<number, CourseScoresStudentStatistics>();
        const gradeScores = this.gradeScores();
        const studentsById = new Map(this.students().map((student) => [student.id, student]));

        for (const gradeScore of gradeScores) {
            let studentStatistic = studentsMap.get(gradeScore.userId);
            if (!studentStatistic) {
                studentStatistic = new CourseScoresStudentStatistics(studentsById.get(gradeScore.userId)!);
                studentsMap.set(gradeScore.userId, studentStatistic);
            }
            // As with the original lookup, the first grade supplies the exercise points. Every presentation counts.
            if (!studentStatistic.gradeScoresByExerciseId.has(gradeScore.exerciseId)) {
                studentStatistic.gradeScoresByExerciseId.set(gradeScore.exerciseId, gradeScore);
            }
            if (gradeScore.presentationScore) {
                studentStatistic.presentationScore += gradeScore.presentationScore;
            }
        }
        return studentsMap;
    }

    /**
     * Updates the student statistics with their result in the given exercise.
     * @param student The student that should be updated.
     * @param exercise The exercise that should be included in the statistics.
     * @param isIncluded Whether the exercise contributes to the course score.
     * @param plagiarismCase The plagiarism case of the student in the exercise, whose point deduction is applied like on the server.
     */
    private updateStudentStatisticsWithExerciseResults(student: CourseScoresStudentStatistics, exercise: Exercise, isIncluded: boolean, plagiarismCase?: PlagiarismCaseScoreDTO) {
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
            // We only include this exercise if it is included in the exercise score.
            // Note: overallPoints and sumPointsPerExerciseType are summed up in a separate pass (see applyVariantGroupCaps)
            // so that the points of variants in an exercise variant group can be capped at the group's maxPoints.
            if (isIncluded) {
                student.numberOfParticipatedExercises += 1;
                exercise.numberOfParticipationsWithRatedResult! += 1;
                if (gradeScore.score >= 100) {
                    student.numberOfSuccessfulExercises += 1;
                    exercise.numberOfSuccessfulParticipations! += 1;
                }

                student.pointsPerExerciseType.setValue(exercise.type!, exercise, pointsAchievedByStudentInExercise);
            }
        } else {
            // there is no result, the student has not participated or submitted too late
            student.pointsPerExercise.set(exercise.id!, 0);
            student.pointsPerExerciseType.setValue(exercise.type!, exercise, Number.NaN);
        }
    }

    /**
     * Computes the per-type and overall point sums, capping each variant group at its maxPoints (mirrors the
     * server's CourseScoreCalculationService).
     * @param student the student whose point sums should be (re)computed
     * @param includedExercises the exercises that are included in the course score
     */
    private applyVariantGroupCaps(student: CourseScoresStudentStatistics, includedExercises: Exercise[]): void {
        const pointsAchieved = (exercise: Exercise) => student.pointsPerExercise.get(exercise.id!)!;
        for (const exerciseType of this.exerciseTypes) {
            const exercisesOfType = includedExercises.filter((exercise) => exercise.type === exerciseType && student.pointsPerExercise.has(exercise.id!));
            // Non-variant exercises are summed individually.
            const nonVariantPoints = sum(exercisesOfType.filter((exercise) => !this.isExerciseVariant(exercise)).map(pointsAchieved));
            // Exercise variants: capped per group at the group's configured maxPoints.
            const variantGroupPoints = this.variantGroupCappedPoints(exercisesOfType.map((exercise) => ({ exercise, value: pointsAchieved(exercise) })));
            student.sumPointsPerExerciseType.set(exerciseType, nonVariantPoints + variantGroupPoints);
        }
        // The overall points cap each group as a whole across all types (summing the per-type sums would not cap
        // cross-type groups), so compute it over all included exercises directly, mirroring the server-side total.
        const overallExercises = includedExercises.filter((exercise) => student.pointsPerExercise.has(exercise.id!));
        // Non-variant exercises are summed individually.
        const nonVariantOverall = sum(overallExercises.filter((exercise) => !this.isExerciseVariant(exercise)).map(pointsAchieved));
        // Exercise variants: capped per group (across all exercise types).
        const variantGroupOverall = this.variantGroupCappedPoints(overallExercises.map((exercise) => ({ exercise, value: pointsAchieved(exercise) })));
        student.overallPoints = nonVariantOverall + variantGroupOverall;
        // The points not counting towards the grade: the uncapped achieved points minus the credited (capped) overallPoints.
        const overallPointsUncapped = sum(overallExercises.map(pointsAchieved));
        student.overallPointsUncapped = overallPointsUncapped;
        student.excessVariantPoints = overallPointsUncapped - student.overallPoints;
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

    /**
     * Sets the grading scale
     * @param gradingScaleDTO
     */
    setUpGradingScale(gradingScaleDTO: GradingScaleDTO) {
        this.gradingScaleExists.set(true);
        gradingScaleDTO.gradeSteps.gradeSteps = this.gradingService.sortGradeSteps(gradingScaleDTO.gradeSteps.gradeSteps);
        this.gradingScale.set(toEntity(gradingScaleDTO, this.course()));
        this.isBonus.set(gradingScaleDTO.gradeSteps.gradeType === GradeType.BONUS);
        this.maxGrade.set(this.gradingService.maxGrade(gradingScaleDTO.gradeSteps.gradeSteps));
    }

    /**
     * Sets grading scale related properties
     * @param plagiarismCases the list of plagiarism cases involving the students of the course
     */
    calculateGradingScaleInformation(plagiarismCases?: PlagiarismCaseScoreDTO[]) {
        const maxOverall = this.maxNumberOfOverallPoints();
        const avgOverall = this.averageNumberOfOverallPoints();
        const scale = this.gradingScale();
        const statistics = this.studentStatistics();

        if (maxOverall >= 0 && scale) {
            const plagiarismMap = this.createStudentPlagiarismMap(plagiarismCases);
            const overallPercentage = maxOverall > 0 ? (avgOverall / maxOverall) * 100 : 0;
            const matchingGradeStep = this.gradingService.findMatchingGradeStep(scale.gradeSteps, overallPercentage);
            if (matchingGradeStep) {
                this.averageGrade.set(matchingGradeStep.gradeName);
            }

            const updatedStatistics = statistics.map((student) => {
                student.gradeStep = this.findStudentGradeStep(student, scale, plagiarismMap);
                return student;
            });
            this.studentStatistics.set(updatedStatistics);
        }
    }

    /**
     * Finds the correct grade step for the student according to the given gradingScale, also handles special grades.
     * @param studentStatistics The student for which the grade should be determined.
     * @param gradingScale The grading scale of the course.
     * @param plagiarismMap An object which has value true for a student id if the student has at least one PlagiarismVerdict.PLAGIARISM verdict assigned in the course.
     */
    findStudentGradeStep(studentStatistics: CourseScoresStudentStatistics, gradingScale: GradingScale, plagiarismMap: { [id: number]: boolean }): GradeStep | undefined {
        const maxOverall = this.maxNumberOfOverallPoints();

        if (!studentStatistics.gradeScoresByExerciseId.size) {
            // Currently the server does not return CourseScoresStudentStatistics for users without participations,
            // but this should handle noParticipation grade if the server response changes.
            const noParticipationGradeStep: Partial<GradeStep> = {
                gradeName: gradingScale.noParticipationGrade || GradingScale.DEFAULT_NO_PARTICIPATION_GRADE,
            };
            return noParticipationGradeStep as GradeStep;
        } else if (plagiarismMap[studentStatistics.student.id]) {
            const plagiarismGradeStep: Partial<GradeStep> = {
                gradeName: gradingScale.plagiarismGrade || GradingScale.DEFAULT_PLAGIARISM_GRADE,
            };
            return plagiarismGradeStep as GradeStep;
        } else {
            const overallPercentageForStudent = studentStatistics.overallPoints && maxOverall ? (studentStatistics.overallPoints / maxOverall) * 100 : 0;
            return this.gradingService.findMatchingGradeStep(gradingScale.gradeSteps, overallPercentageForStudent);
        }
    }

    private createStudentPlagiarismMap(plagiarismCases?: PlagiarismCaseScoreDTO[]): { [id: number]: boolean } {
        const plagiarismMap: { [id: number]: boolean } = {};
        // the same cases as for the points, so that the plagiarism grade and the zeroed points always go together
        this.mapPlagiarismCasesToStudentAndExercise(plagiarismCases ?? []).forEach((plagiarismCasesOfStudent, studentId) => {
            if (CourseScoresComponent.hasPlagiarismVerdict(plagiarismCasesOfStudent)) {
                plagiarismMap[studentId] = true;
            }
        });
        return plagiarismMap;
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
        const statistics = this.studentStatistics();
        if (!this.exportReady() || statistics.length === 0) {
            return;
        }

        const rows: ExportRow[] = [];

        const keys = this.generateExportColumnNames();

        statistics.forEach((student) => rows.push(this.generateStudentStatisticsExportRow(student, customCsvOptions)));

        // empty row as separator
        rows.push(this.prepareEmptyExportRow('', customCsvOptions).build());

        rows.push(this.generateExportRowMaxValues(customCsvOptions));
        rows.push(this.generateExportRowAverageValues(customCsvOptions));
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
        keys.push(COURSE_OVERALL_POINTS_KEY, COURSE_OVERALL_SCORE_KEY);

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

        this.setExportRowGradeValue(rowData, studentStatistics.gradeStep?.gradeName);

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
    private generateExportRowAverageValues(csvExportOptions?: CsvExportOptions): ExportRow {
        const rowData = this.prepareEmptyExportRow('Average', csvExportOptions);
        const avgPointsPerType = this.averageNumberOfPointsPerExerciseTypes();
        const maxPointsPerType = this.maxNumberOfPointsPerExerciseType();
        const avgPresentationPoints = this.averageNumberOfPresentationPoints();
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const avgOverall = this.averageNumberOfOverallPoints();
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
            rowData.setPoints(UNCAPPED_COURSE_POINTS_KEY, this.averageNumberOfUncappedPoints());
            rowData.setPoints(EXCESS_VARIANT_POINTS_KEY, this.excessVariantPointsAsDeduction(this.averageNumberOfExcessVariantPoints()));
        }
        const averageOverallScore = roundScorePercentSpecifiedByCourseSettings(avgOverall / maxOverall, course);
        rowData.setPoints(COURSE_OVERALL_POINTS_KEY, avgOverall);
        rowData.setScore(COURSE_OVERALL_SCORE_KEY, averageOverallScore);

        if (course.presentationScore) {
            rowData.set(PRESENTATION_SCORE_KEY, '');
        }

        this.setExportRowGradeValue(rowData, this.averageGrade());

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
    private calculateAverageAndMedianScores(): void {
        const course = this.course()!;
        const statistics = this.studentStatistics();
        const maxOverall = this.maxNumberOfOverallPoints();
        const maxPresentationPoints = this.maxNumberOfPresentationPoints();
        const avgOverall = this.averageNumberOfOverallPoints();

        // Guard against empty statistics array - mean/median require at least one data point
        if (statistics.length === 0) {
            return;
        }

        // Non-variant exercises summed individually; each variant group contributes at most its configured maxPoints.
        const allCourseExercises = course.exercises!;
        const nonVariantCoursePoints = sum(allCourseExercises.filter((exercise) => !this.isExerciseVariant(exercise)).map((exercise) => exercise.maxPoints ?? 0));
        const variantGroupCoursePoints = this.variantGroupCappedPoints(allCourseExercises.map((exercise) => ({ exercise, value: exercise.maxPoints ?? 0 })));
        const allCoursePoints = nonVariantCoursePoints + variantGroupCoursePoints + maxPresentationPoints;
        const includedPointsPerStudent = statistics.map((student) => student.overallPoints);
        // average points and score included
        const scores = includedPointsPerStudent.map((point) => point / maxOverall);
        this.averageScoreIncluded.set(roundScorePercentSpecifiedByCourseSettings(avgOverall / maxOverall, course));

        // average points and score total
        const achievedPointsTotal = statistics.map((student) => {
            const participatedExercises = allCourseExercises.filter((exercise) => exercise.id !== undefined && student.pointsPerExercise.has(exercise.id));
            const pointsAchieved = (exercise: Exercise) => student.pointsPerExercise.get(exercise.id!)!;
            // Non-variant exercises are summed individually.
            const nonVariantPoints = sum(participatedExercises.filter((exercise) => !this.isExerciseVariant(exercise)).map(pointsAchieved));
            // Exercise variants: capped per group.
            const variantGroupPoints = this.variantGroupCappedPoints(participatedExercises.map((exercise) => ({ exercise, value: pointsAchieved(exercise) })));
            return nonVariantPoints + variantGroupPoints + student.presentationPoints;
        });
        const averageScores = achievedPointsTotal.map((totalPoints) => totalPoints / allCoursePoints);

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
