import { ChangeDetectionStrategy, Component, ElementRef, computed, effect, inject, input, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NgTemplateOutlet, UpperCasePipe } from '@angular/common';
import { ActivatedRoute } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { ExerciseStatementStylesDirective } from 'app/foundation/directives/exercise-statement-styles.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { RatingComponent } from 'app/exercise/rating/rating.component';
import dayjs from 'dayjs/esm';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Participation, ParticipationType, getExercise } from 'app/exercise/shared/entities/participation/participation.model';
import { FileUploadSubmissionService } from 'app/fileupload/overview/file-upload-submission.service';
import { addPublicFilePrefix } from 'app/app.constants';
import { MAX_SUBMISSION_FILE_SIZE } from 'app/foundation/constants/input.constants';
import { omit } from 'lodash-es';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { EditorViewingPurpose, ExerciseSubmission } from 'app/exercise/shared/exercise-submission.interface';
import { FileUploadParticipation, FileUploadSubmission } from 'app/fileupload/shared/entities/file-upload-submission.model';
import { getExerciseDueDate, hasExerciseDueDatePassed } from 'app/exercise/util/exercise.utils';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { AccountService } from 'app/core/auth/account.service';
import { getLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { getManualUnreferencedFeedback } from 'app/exercise/result/result.utils';
import { checkSubsequentFeedbackInAssessment } from 'app/assessment/shared/entities/feedback.model';
import { onError } from 'app/foundation/util/global.utils';
import { Exercise, ExerciseType, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { faListAlt } from '@fortawesome/free-regular-svg-icons/faListAlt';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';
import { ResizeableContainerComponent } from 'app/shared-ui/resizeable-container/resizeable-container.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ExerciseActionButtonComponent } from 'app/shared-ui/components/buttons/exercise-action-button/exercise-action-button.component';
import { GeneralFeedbackComponent } from 'app/exercise/general-feedback/general-feedback.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { ProblemStatementDirective } from 'app/exercise/shared/problem-statement.directive';
import { FileService } from 'app/foundation/service/file.service';
import { BehaviorSubject, EMPTY, Observable, catchError, filter, firstValueFrom, map, skip, startWith, switchMap, take } from 'rxjs';
import { AssessmentSubmissionPanelComponent } from 'app/assessment/manage/assessment-submission-panel/assessment-submission-panel.component';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';

@Component({
    selector: 'jhi-file-upload-submission',
    templateUrl: './file-upload-submission.component.html',
    styleUrl: './file-upload-submission.component.css',
    // The page gives its panel no padding, so the component adds it, unless the assessed submission panel fills the panel to
    // its edges; an exam summary has its own frame.
    host: { class: 'block', '[class.file-upload-submission--fill]': 'showsAssessedSubmission()', '[class.p-2]': '!displayedInExamSummary() && !showsAssessedSubmission()' },
    imports: [
        ExerciseStatementStylesDirective,
        ResizeableContainerComponent,
        TumAetUiTagComponent,
        TranslateDirective,
        ExerciseActionButtonComponent,
        GeneralFeedbackComponent,
        RatingComponent,
        FaIconComponent,
        UpperCasePipe,
        ArtemisTranslatePipe,
        ArtemisTimeAgoPipe,
        ProblemStatementDirective,
        NgTemplateOutlet,
        AssessmentSubmissionPanelComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FileUploadSubmissionComponent implements ComponentCanDeactivate, ExerciseSubmission {
    private route = inject(ActivatedRoute);
    private fileUploadSubmissionService = inject(FileUploadSubmissionService);
    private alertService = inject(AlertService);
    private fileService = inject(FileService);
    private participationWebsocketService = inject(ParticipationWebsocketService);
    private accountService = inject(AccountService);

    readonly fileInput = viewChild<ElementRef<HTMLInputElement>>('fileInput');

    readonly viewingPurpose = input<EditorViewingPurpose>('owner');
    readonly participationId = input<number>();
    readonly expandProblemStatement = input(true);
    readonly showProblemStatement = input(true);
    readonly displayedInExamSummary = input(false);

    readonly inputExercise = input<FileUploadExercise>();
    readonly inputSubmission = input<FileUploadSubmission>();
    readonly inputParticipation = input<StudentParticipation>();

    submission = signal<FileUploadSubmission | undefined>(undefined);
    fileUploadExercise = signal<FileUploadExercise | undefined>(undefined);
    participation = signal<StudentParticipation | undefined>(undefined);
    result = signal<Result | undefined>(undefined);
    readonly displayedResult = this.result.asReadonly();
    submissionFile = signal<File | undefined>(undefined);

    // Derived state via computed signals
    course = computed(() => getCourseFromExercise(this.fileUploadExercise()));
    examMode = computed(() => !!this.fileUploadExercise()?.exerciseGroup);

    submittedFileName = computed(() => {
        const filePath = this.submission()?.filePath;
        return filePath ? (filePath.split('/').pop() ?? '') : '';
    });

    /**
     * Whether the assessed submission panel is shown, which then fills the panel of the exercise page. A completed assessment
     * without any feedback (e.g. 0 points) is framed too, so it does not look unassessed.
     */
    readonly showsAssessedSubmission = computed(() => !!this.result()?.completionDate || !!this.result()?.feedbacks?.length);

    submittedFileExtension = computed(() => {
        const fileName = this.submittedFileName();
        return fileName ? (fileName.split('.').pop() ?? '') : '';
    });

    isLate = computed(() => {
        const exercise = this.fileUploadExercise();
        const participation = this.participation();
        return !!(
            exercise &&
            exercise.dueDate &&
            participation?.initializationDate &&
            dayjs(participation.initializationDate).isAfter(getExerciseDueDate(exercise, participation))
        );
    });

    acceptedFileExtensions = computed(() => {
        return (
            this.fileUploadExercise()
                ?.filePattern?.split(',')
                .map((extension) => `.${extension}`)
                .join(',') ?? ''
        );
    });

    isOwnerOfParticipation = signal(false);
    isSaving = signal(false);
    /** {@link isSaving} without the delay of toObservable, in which a pending request could still be answered. */
    private readonly isSaving$ = new BehaviorSubject(false);

    // Converted Getters to Computed
    unreferencedFeedback = computed(() => {
        const result = this.result();
        if (result?.feedbacks) {
            checkSubsequentFeedbackInAssessment(result.feedbacks);
            return getManualUnreferencedFeedback(result.feedbacks);
        }
        return undefined;
    });

    isActive = computed(() => {
        const exercise = this.fileUploadExercise();
        const participation = this.participation();
        return !this.examMode() && !!exercise && !!participation && !hasExerciseDueDatePassed(exercise, participation);
    });

    faDownload = faDownload;

    // Icons
    farListAlt = faListAlt;

    private routeParticipationId = toSignal(this.route.params.pipe(map((params) => Number(params['participationId']))));

    constructor() {
        effect((onCleanup) => {
            // Priority: Input values -> Route values
            if (this.inputValuesArePresent()) {
                this.setupComponentWithInputValues();
            } else {
                // Check direct input ID (signal) or route ID (signal)
                const pId = this.participationId() ?? this.routeParticipationId();
                if (pId && !Number.isNaN(pId)) {
                    const viewingPurpose = this.viewingPurpose();
                    const sub = this.newResults(pId, viewingPurpose)
                        .pipe(
                            startWith(undefined),
                            // A request answered during an upload could bring back the replaced file, so it waits for the upload or is repeated after it
                            switchMap(() =>
                                this.isSaving$.pipe(
                                    switchMap((isSaving) => (isSaving ? EMPTY : this.loadData(pId, viewingPurpose))),
                                    take(1),
                                ),
                            ),
                        )
                        .subscribe((submission) => this.handleDataLoad(submission));
                    onCleanup(() => sub.unsubscribe());
                } else if (pId && Number.isNaN(pId)) {
                    // Should be handled better, but alert is side effect
                    // We avoid alerting inside effect loop unless guarded
                }
            }
        });
    }

    private loadData(participationId: number, viewingPurpose: EditorViewingPurpose): Observable<FileUploadSubmission> {
        return this.fileUploadSubmissionService.getDataForFileUploadEditor(participationId, viewingPurpose).pipe(
            // Handled per request, so that a failed one does not end the updates
            catchError((error: HttpErrorResponse) => {
                onError(this.alertService, error);
                return EMPTY;
            }),
        );
    }

    /**
     * Emits when an assessment of the participation is published or overridden while the page is open. It only announces the result:
     * the websocket message lacks the linked grading instructions, so the page loads its data again instead of showing the message.
     */
    private newResults(participationId: number, viewingPurpose: EditorViewingPurpose): Observable<Result | undefined> {
        if (viewingPurpose !== 'owner') {
            // The results are only sent to the participants themselves
            return EMPTY;
        }
        return this.participationWebsocketService.subscribeForLatestResultOfParticipation(participationId, true).pipe(
            // The first value is the latest result known when subscribing, which the initial request returns as well
            skip(1),
            filter((result) => !!result),
        );
    }

    private handleDataLoad(submission: FileUploadSubmission) {
        const participation = submission.participation;
        if (!this.isFileUploadParticipation(participation)) {
            return;
        }
        const exercise = getExercise(participation);
        if (!this.isFileUploadExercise(exercise)) {
            return;
        }

        const tmpResult = getLatestSubmissionResult(submission);

        // reconnect participation <--> submission
        participation.submissions = [omit(submission, 'participation')];

        this.submission.set(submission);
        this.result.set(tmpResult);
        this.fileUploadExercise.set(exercise);
        exercise.studentParticipations = [participation];
        this.participation.set(participation);

        if (this.submission()?.submitted) {
            this.setSubmittedFile();
        }
        this.isOwnerOfParticipation.set(this.isOwnerOfFileUploadParticipation(participation));
    }

    private isFileUploadParticipation(participation: Participation | undefined): participation is FileUploadParticipation {
        return participation?.type === ParticipationType.STUDENT;
    }

    private isFileUploadExercise(exercise: Exercise | undefined): exercise is FileUploadExercise {
        return exercise?.type === ExerciseType.FILE_UPLOAD;
    }

    private isOwnerOfFileUploadParticipation(participation: FileUploadParticipation): boolean {
        if (typeof participation.isOwner === 'boolean') {
            return participation.isOwner;
        }
        if (participation.student || participation.team?.students) {
            return this.accountService.isOwnerOfParticipation(participation);
        }
        return false;
    }

    private inputValuesArePresent(): boolean {
        // Signals are tracked here
        return !!(this.inputExercise() || this.inputSubmission() || this.inputParticipation());
    }

    private setupComponentWithInputValues() {
        const exercise = this.inputExercise();
        if (exercise) {
            this.fileUploadExercise.set(exercise);
        }
        const submission = this.inputSubmission();
        if (submission) {
            if (submission.filePath && !submission.filePathUrl) {
                submission.filePathUrl = addPublicFilePrefix(submission.filePath);
            }
            this.submission.set(submission);
        }
        const participation = this.inputParticipation();
        if (participation) {
            this.participation.set(participation);
        }

        if (this.submission()?.submitted) {
            this.setSubmittedFile();
        }
    }

    /**
     * Uploads a submission file and submits File Upload Exercise
     */
    async submitExercise() {
        if (this.isSaving()) {
            return;
        }

        const file = this.submissionFile();
        const submission = this.submission();
        const currentExercise = this.fileUploadExercise();

        if (!submission || !file || !currentExercise || !currentExercise.id) {
            return;
        }
        this.isSaving.set(true);
        this.isSaving$.next(true);

        try {
            const res = await firstValueFrom(this.fileUploadSubmissionService.update(submission, currentExercise.id, file));
            const newSubmission = res.body;

            if (newSubmission) {
                this.submission.set(newSubmission);
                const participation = newSubmission.participation;
                if (this.isFileUploadParticipation(participation)) {
                    participation.submissions = [newSubmission];
                    this.participationWebsocketService.addParticipation(participation, currentExercise);
                    this.participation.set(participation);
                    this.fileUploadExercise.update((exercise) => {
                        if (exercise) {
                            exercise.studentParticipations = [participation];
                        }
                        return exercise;
                    });
                }

                this.result.set(getLatestSubmissionResult(newSubmission));
                this.setSubmittedFile();
                if (this.isActive()) {
                    this.alertService.success('artemisApp.fileUploadExercise.submitSuccessful');
                } else {
                    this.alertService.warning('artemisApp.fileUploadExercise.submitDueDateMissed');
                }
            }
        } catch (error: unknown) {
            this.submission.update((sub) => {
                if (sub) sub.submitted = false;
                return sub;
            });
            let serverError: string | null = null;
            if (error instanceof HttpErrorResponse) {
                serverError = error.headers?.get('X-artemisApp-error');
            }

            if (serverError) {
                this.alertService.error(serverError, { fileName: file.name });
            } else {
                this.alertService.error('artemisApp.fileUploadSubmission.fileUploadError', { fileName: file.name });
            }
            const fileInput = this.fileInput();
            if (fileInput && fileInput.nativeElement) {
                fileInput.nativeElement.value = '';
            }
            this.submissionFile.set(undefined);
        } finally {
            this.isSaving.set(false);
            this.isSaving$.next(false);
        }
    }

    /**
     * Sets file submission for exercise
     */
    setFileSubmissionForExercise(event: Event): void {
        const target = event.target as HTMLInputElement;
        if (target.files && target.files.length) {
            const fileList: FileList = target.files;
            const submissionFile = fileList[0];
            const exercise = this.fileUploadExercise();
            const allowedFileExtensions = exercise?.filePattern?.split(',') ?? [];

            if (!allowedFileExtensions.some((extension) => submissionFile.name.toLowerCase().endsWith(extension.trim()))) {
                this.alertService.error('artemisApp.fileUploadSubmission.fileExtensionError');
            } else if (submissionFile.size > MAX_SUBMISSION_FILE_SIZE) {
                this.alertService.error('artemisApp.fileUploadSubmission.fileTooBigError', { fileName: submissionFile.name });
            } else {
                this.submissionFile.set(submissionFile);
            }
        }
    }

    private setSubmittedFile() {
        this.submissionFile.set(undefined);
    }

    downloadFile(filePath: string) {
        this.fileService.downloadFile(filePath);
    }

    /**
     * Returns false if user selected a file, but didn't submit the exercise, true otherwise.
     */
    canDeactivate(): boolean {
        const submission = this.submission();
        return !(submission && !submission.submitted && this.submissionFile());
    }
}
