import { Component, OnDestroy, OnInit, computed, inject, input, signal, viewChild } from '@angular/core';
import { ExerciseSubmission } from 'app/exercise/shared/exercise-submission.interface';
import { IncludedInScoreBadgeComponent } from 'app/exercise/exercise-headers/included-in-score-badge/included-in-score-badge.component';
import { UpdatingResultComponent } from 'app/exercise/result/updating-result/updating-result.component';
import { ResultApi } from 'app/openapi/api/result-api';
import { toFeedbacksOfResult } from 'app/assessment/shared/util/feedback-response.util';
import { Observable, Subscription, of } from 'rxjs';
import { map, switchMap, tap } from 'rxjs/operators';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { ButtonSize } from 'app/shared-ui/components/buttons/button/button.component';
import { ExerciseType, IncludedInOverallScore, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { Feedback, FeedbackType, checkSubsequentFeedbackInAssessment } from 'app/assessment/shared/entities/feedback.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ActivatedRoute } from '@angular/router';
import { CodeEditorContainerComponent } from 'app/programming/manage/code-editor/container/code-editor-container.component';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { isPracticeMode } from 'app/exercise/shared/entities/participation/student-participation.model';
import { getManualUnreferencedFeedback } from 'app/exercise/result/result.utils';
import { getAllResultsOfAllSubmissions } from 'app/exercise/shared/entities/submission/submission.model';
import { SubmissionPolicyType } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { Course } from 'app/course/shared/entities/course.model';
import { SubmissionPolicyService } from 'app/programming/manage/services/submission-policy.service';
import { hasExerciseDueDatePassed, isCourseEnded } from 'app/exercise/util/exercise.utils';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faTimesCircle } from '@fortawesome/free-solid-svg-icons/faTimesCircle';
import { isManualResult as isManualResultFunction } from 'app/exercise/result/result.utils';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ProgrammingExerciseInstructionComponent } from '../../shared/instructions-render/programming-exercise-instruction.component';
import { GeneralFeedbackComponent } from 'app/exercise/general-feedback/general-feedback.component';
import { CodeEditorRepositoryIsLockedComponent } from 'app/programming/shared/code-editor/layout/code-editor-repository-is-locked.component';
import { ProgrammingExerciseStudentTriggerBuildButtonComponent } from 'app/programming/shared/actions/trigger-build-button/student/programming-exercise-student-trigger-build-button.component';
import { ProgrammingExerciseInstructorTriggerBuildButtonComponent } from 'app/programming/shared/actions/trigger-build-button/instructor/programming-exercise-instructor-trigger-build-button.component';
import { DomainService } from 'app/programming/shared/code-editor/services/code-editor-domain.service';
import { DomainType } from 'app/programming/shared/code-editor/model/code-editor.model';

@Component({
    selector: 'jhi-code-editor-student',
    templateUrl: './code-editor-student-container.component.html',
    // Fills the panel of the exercise page, so the editor below can take its full height
    host: { class: 'block h-full' },
    imports: [
        FaIconComponent,
        TranslateDirective,
        CodeEditorContainerComponent,
        IncludedInScoreBadgeComponent,
        CodeEditorRepositoryIsLockedComponent,
        UpdatingResultComponent,
        ProgrammingExerciseStudentTriggerBuildButtonComponent,
        ProgrammingExerciseInstructorTriggerBuildButtonComponent,
        ProgrammingExerciseInstructionComponent,
        GeneralFeedbackComponent,
    ],
})
export class CodeEditorStudentContainerComponent implements OnInit, OnDestroy, ExerciseSubmission {
    private domainService = inject(DomainService);
    private programmingExerciseParticipationService = inject(ProgrammingExerciseParticipationService);
    private resultApi = inject(ResultApi);
    private submissionPolicyService = inject(SubmissionPolicyService);
    private route = inject(ActivatedRoute);

    readonly codeEditorContainer = viewChild(CodeEditorContainerComponent);
    readonly IncludedInOverallScore = IncludedInOverallScore;

    readonly participationId = input<number>();
    /**
     * Whether the editor is a page of its own and not the editor next to the problem statement on the exercise page. That is the code of a student
     * that an instructor opens from the participations page.
     */
    readonly fullPage = signal(false);
    readonly lightweight = signal(false);
    readonly SubmissionPolicyType = SubmissionPolicyType;

    ButtonSize = ButtonSize;
    PROGRAMMING = ExerciseType.PROGRAMMING;

    paramSub?: Subscription;
    // Template-read state written in async callbacks (route params subscription + HTTP loads) must be
    // signal-backed under zoneless change detection, otherwise the loaded editor never renders.
    readonly participation = signal<ProgrammingExerciseStudentParticipation>(undefined!);
    readonly exercise = signal<ProgrammingExercise>(undefined!);
    readonly course = signal<Course | undefined>(undefined);

    // Fatal error state: when the participation can't be retrieved, the code editor is unusable for the student
    readonly loadingParticipation = signal(false);
    readonly participationCouldNotBeFetched = signal(false);
    readonly repositoryIsLocked = signal(false);
    // Written only in a template event handler, which schedules change detection itself — may stay plain.
    showEditorInstructions = true;
    readonly latestResult = signal<Result | undefined>(undefined);
    /** The result picked in the result history, when the editor shows an earlier submission instead of the working copy. */
    readonly viewedResultId = signal<number | undefined>(undefined);
    readonly displayedResult = computed(() => (this.viewedResultId() === undefined ? undefined : this.latestResult()));
    /** The commit of the picked result's submission, which the editor shows read-only. */
    readonly viewedCommitHash = signal<string | undefined>(undefined);
    /** An earlier result is read-only, so the shell stops offering a Submit that would resubmit unchanged work; so does a locked repository. */
    readonly canSubmitExercise = computed(() => this.viewedResultId() === undefined && !!this.participation() && !this.repositoryIsLocked());
    readonly hasTutorAssessment = signal(false);
    readonly numberOfSubmissionsForSubmissionPolicy = signal<number | undefined>(undefined);

    // Icons
    faCircleNotch = faCircleNotch;
    faTimesCircle = faTimesCircle;

    /**
     * On init set up the route param subscription.
     * Will load the participation according to participation Id with the latest result and result details.
     */
    ngOnInit(): void {
        this.fullPage.set(!!this.route.snapshot.data['fullPageEditor']);
        this.paramSub = this.route.params.subscribe((params) => {
            this.loadingParticipation.set(true);
            this.participationCouldNotBeFetched.set(false);
            const participationId = this.participationId() ?? Number(params['participationId']);
            const resultId = params['resultId'] ? Number(params['resultId']) : undefined;
            this.viewedResultId.set(undefined);
            this.viewedCommitHash.set(undefined);
            this.loadParticipationWithLatestResult(participationId)
                .pipe(
                    switchMap((participation) => (resultId === undefined ? of(participation) : this.withPickedResult(participation, resultId))),
                    tap((participationWithResults) => {
                        this.domainService.setDomain([DomainType.PARTICIPATION, participationWithResults]);
                        this.participation.set(participationWithResults);
                        const exercise = participationWithResults.exercise as ProgrammingExercise;
                        this.exercise.set(exercise);
                        // The exercise page shows the instructions next to this editor, so there it leaves out its own. As a page of its own it brings them.
                        this.lightweight.set(!exercise?.exerciseGroup && !this.fullPage());
                        const dueDateHasPassed = hasExerciseDueDatePassed(exercise, participationWithResults);
                        // TODO: load this information from the server in case submission policies are enabled for programming exercises
                        this.repositoryIsLocked.set(isPracticeMode(participationWithResults) ? isCourseEnded(exercise) : dueDateHasPassed);
                        const allResults = getAllResultsOfAllSubmissions(participationWithResults.submissions);
                        this.latestResult.set(allResults.length >= 1 ? allResults.first() : undefined);
                        this.checkForTutorAssessment(dueDateHasPassed);
                        this.course.set(getCourseFromExercise(exercise));
                        this.submissionPolicyService.getSubmissionPolicyOfProgrammingExercise(exercise.id!).subscribe((submissionPolicy) => {
                            if (submissionPolicy?.active) {
                                this.exercise().submissionPolicy = submissionPolicy;
                                this.getNumberOfSubmissionsForSubmissionPolicy();
                            }
                        });
                        if (allResults && allResults[0] && allResults[0].feedbacks) {
                            checkSubsequentFeedbackInAssessment(allResults[0].feedbacks);
                        }
                    }),
                )
                .subscribe({
                    next: () => {
                        this.loadingParticipation.set(false);
                    },
                    error: () => {
                        this.participationCouldNotBeFetched.set(true);
                        this.loadingParticipation.set(false);
                    },
                });
        });
    }

    submitExercise(): void {
        this.codeEditorContainer()?.commit();
    }

    /**
     * If a subscription exists for paramSub, unsubscribe
     */
    ngOnDestroy() {
        if (this.paramSub) {
            this.paramSub.unsubscribe();
        }
    }

    /**
     * Load the participation from server with the latest result.
     * @param participationId
     */
    loadParticipationWithLatestResult(participationId: number): Observable<ProgrammingExerciseStudentParticipation> {
        return this.programmingExerciseParticipationService.getStudentParticipationWithLatestResult(participationId).pipe(
            map((participation: ProgrammingExerciseStudentParticipation) => {
                return participation;
            }),
        );
    }

    /**
     * The participation as it was at the picked result: its submission with just that result and its feedback, so the
     * editor, the file badges and the feedback panel all show that result. When the result is not found (e.g. an AI result
     * that was removed), the participation stays as it is, with the latest result.
     */
    private withPickedResult(participation: ProgrammingExerciseStudentParticipation, resultId: number): Observable<ProgrammingExerciseStudentParticipation> {
        return this.programmingExerciseParticipationService.getStudentParticipationWithAllResults(participation.id!).pipe(
            switchMap((withAllResults) => {
                const submission = withAllResults.submissions?.find((candidate) => candidate.results?.some((result) => result.id === resultId));
                const result = submission?.results?.find((candidate) => candidate.id === resultId);
                if (!submission || !result) {
                    return of(participation);
                }
                // The results of this endpoint come without their feedback, so it is loaded here: the editor, the file badges and
                // the feedback panel read it from the result as soon as they are created.
                return this.resultApi.getResultDetails(participation.id!, result.id!).pipe(
                    map((feedbacks) => {
                        this.viewedResultId.set(resultId);
                        this.viewedCommitHash.set((submission as ProgrammingSubmission).commitHash);
                        const pickedResult = cloneWith(result, { feedbacks: toFeedbacksOfResult(feedbacks, result) });
                        return cloneWith(participation, { submissions: [cloneWith(submission, { results: [pickedResult] })] });
                    }),
                );
            }),
        );
    }

    checkForTutorAssessment(dueDateHasPassed: boolean) {
        let isManualResult = false;
        let hasTutorFeedback = false;
        const latestResult = this.latestResult();
        if (latestResult) {
            // latest result is the first element of results, see loadParticipationWithLatestResult
            isManualResult = isManualResultFunction(latestResult);
            if (isManualResult) {
                hasTutorFeedback = latestResult.feedbacks!.some((feedback) => feedback.type === FeedbackType.MANUAL);
            }
        }
        // Also check for assessment due date to never show manual feedback before the due date
        this.hasTutorAssessment.set(dueDateHasPassed && isManualResult && hasTutorFeedback);
    }

    getNumberOfSubmissionsForSubmissionPolicy() {
        const participationId = this.participation()?.id;
        if (participationId) {
            this.submissionPolicyService.getParticipationSubmissionCount(participationId).subscribe((numberOfSubmissions) => {
                this.numberOfSubmissionsForSubmissionPolicy.set(numberOfSubmissions);
            });
        }
    }

    /**
     * Check whether a latestResult exists and if, returns the unreferenced feedback of it
     */
    get unreferencedFeedback(): Feedback[] {
        const latestResult = this.latestResult();
        if (latestResult?.feedbacks) {
            checkSubsequentFeedbackInAssessment(latestResult.feedbacks);
            return getManualUnreferencedFeedback(latestResult.feedbacks) ?? [];
        }
        return [];
    }

    receivedNewResult() {
        this.getNumberOfSubmissionsForSubmissionPolicy();
    }
}
