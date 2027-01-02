import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, linkedSignal, model, output, signal } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { catchError, of, startWith, switchMap } from 'rxjs';
import dayjs from 'dayjs/esm';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';

import { HyperionBriefInterviewComponent } from './hyperion-brief-interview.component';
import { HyperionBriefSourcesComponent } from './hyperion-brief-sources.component';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Course } from 'app/course/shared/entities/course.model';
import { DifficultyLevel, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HyperionExerciseGenerationService } from 'app/hyperion/exercise-generation/hyperion-exercise-generation.service';
import { HyperionMetadataSuggestion } from 'app/hyperion/exercise-generation/hyperion-generation-stream.model';
import { HyperionJobRegistryService } from 'app/hyperion/exercise-generation/state/hyperion-job-registry.service';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { EntityDeletionService } from 'app/shared-ui/delete-dialog/service/entity-deletion.service';
import { exerciseDeletionTarget, isDeletionCompleted } from 'app/shared-ui/delete-dialog/entity-deletion-target.util';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';

const MIN_BRIEF_LENGTH = 40;
const MAX_BRIEF_LENGTH = 8000;
const MAX_EXAMPLES = 5;

// Mirror ConfirmedExample at the worker boundary. Only simple, deterministic calls are executable.
const INTEGER = '-?(?:0|[1-9][0-9]{0,8})';
const ARGUMENTS = `\\( *${INTEGER}(?: *, *${INTEGER}){0,7} *\\)`;
const JAVA_CALL = new RegExp(`^[a-zA-Z]\\w{0,62}\\.[a-zA-Z]\\w{0,62}${ARGUMENTS}$`);
const PYTHON_CALL = new RegExp(`^[a-z][a-z0-9_]{0,62}\\.[a-zA-Z]\\w{0,62}${ARGUMENTS}$`);
const OCAML_CALL = new RegExp(`^[a-z]\\w{0,62}(?: +(?:[0-9]{1,9}|\\(${INTEGER}\\))){1,8}$`);
const SCALAR = new RegExp(`^(?:${INTEGER}(?:\\.[0-9]{1,9})?|true|false)$`);

function exampleRow(call = '', expected = '') {
    return { call: signal(call), expected: signal(expected) };
}

function inputKey(language: ProgrammingLanguage | undefined, call: string) {
    switch (language) {
        case ProgrammingLanguage.JAVA:
        case ProgrammingLanguage.PYTHON:
            return call.replaceAll(' ', '');
        case ProgrammingLanguage.OCAML:
            return call.replace(/[()]/g, '').replace(/ +/g, ' ');
        default:
            return call;
    }
}

function validExample(language: ProgrammingLanguage | undefined, call: string, expected: string): boolean {
    if (!call || !expected || [call, expected].some((value) => value.length > 160 || value.includes('=>') || /[\r\n]/.test(value))) {
        return false;
    }
    switch (language) {
        case ProgrammingLanguage.JAVA:
            return JAVA_CALL.test(call) && SCALAR.test(expected);
        case ProgrammingLanguage.PYTHON:
            return PYTHON_CALL.test(call) && SCALAR.test(expected);
        case ProgrammingLanguage.OCAML:
            return OCAML_CALL.test(call) && SCALAR.test(expected) && !expected.includes('.');
        case ProgrammingLanguage.C:
            return true;
        default:
            return false;
    }
}

/** Creates one unreleased draft from a brief, deriving metadata before using the normal exercise setup API. */
@Component({
    selector: 'jhi-hyperion-brief-dialog',
    templateUrl: './hyperion-brief-dialog.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        ArtemisTranslatePipe,
        TranslateDirective,
        HyperionBriefInterviewComponent,
        HyperionBriefSourcesComponent,
        DecimalPipe,
        FormsModule,
        TumAetUiButtonComponent,
        TumAetUiButtonDirective,
        TumAetUiDialogComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TumAetUiRadioButtonComponent,
    ],
})
export class HyperionBriefDialogComponent {
    private readonly programmingExerciseService = inject(ProgrammingExerciseService);
    private readonly entityDeletionService = inject(EntityDeletionService);
    private readonly generationService = inject(HyperionExerciseGenerationService);
    private readonly registry = inject(HyperionJobRegistryService);
    private readonly router = inject(Router);
    private readonly destroyRef = inject(DestroyRef);

    readonly visible = model(false);
    readonly courseId = input.required<number>();
    readonly backRequested = output<void>();
    readonly exerciseCreated = output<ProgrammingExercise>();
    readonly exerciseDeleted = output<number>();

    readonly brief = linkedSignal({ source: this.courseId, computation: () => '' });
    readonly briefTouched = signal(false);
    protected readonly interview = linkedSignal({
        source: () => [this.courseId(), this.visible(), this.brief()],
        computation: (): 'active' | 'empty' | 'failed' | undefined => undefined,
    });
    protected readonly interviewing = computed(() => this.interview() === 'active');
    readonly provisioning = signal(false);
    readonly setupFailed = signal(false);
    readonly deleting = signal(false);
    readonly deleteFailed = signal(false);
    readonly createdExercise = signal<ProgrammingExercise | undefined>(undefined);
    readonly startError = signal<HttpErrorResponse | undefined>(undefined);

    protected readonly languages = toSignal(
        toObservable(this.visible).pipe(
            switchMap((visible) =>
                visible
                    ? this.generationService.getSupportedGenerationLanguages().pipe(
                          catchError(() => of<ProgrammingLanguage[]>([])),
                          startWith(undefined),
                      )
                    : of(undefined),
            ),
        ),
    );
    // Reopening a saved brief must never silently switch the target language when worker availability changes.
    readonly language = linkedSignal<ProgrammingLanguage[] | undefined, ProgrammingLanguage | undefined>({
        source: this.languages,
        computation: (available, previous) => {
            const selected = previous?.value;
            return selected && (available?.includes(selected) || this.brief()) ? selected : available?.[0];
        },
    });

    private runLanguage = ProgrammingLanguage.JAVA;
    private runBrief = '';
    private runCourseId = 0;

    protected readonly minimumBriefLength = MIN_BRIEF_LENGTH;
    protected readonly maximumBriefLength = MAX_BRIEF_LENGTH;
    protected readonly typicalBandParams = { min: 10, max: 25 };
    protected readonly examples = linkedSignal({ source: this.courseId, computation: (): ReturnType<typeof exampleRow>[] => [] });
    protected readonly maximumExamples = MAX_EXAMPLES;
    protected readonly examplesInvalid = computed(() => {
        const rows = this.examples();
        const calls = rows.map((row) => inputKey(this.language(), row.call().trim()));
        return rows.length > MAX_EXAMPLES || new Set(calls).size !== rows.length || rows.some((row) => !validExample(this.language(), row.call().trim(), row.expected().trim()));
    });
    protected readonly confirmedBrief = computed(() =>
        [this.brief().trim(), ...this.examples().map((row) => '@example ' + row.call().trim() + ' => ' + row.expected().trim())].join('\n'),
    );
    protected readonly briefLength = computed(() => this.confirmedBrief().length);
    protected readonly reservedLine = computed(() => /^\s*@example(?: |$)/m.test(this.brief()));
    protected readonly lengthInvalid = computed(() => this.brief().trim().length < MIN_BRIEF_LENGTH || this.briefLength() > MAX_BRIEF_LENGTH);
    protected readonly briefInvalid = computed(() => this.interviewing() || this.lengthInvalid() || this.examplesInvalid() || this.reservedLine());
    protected readonly showBriefError = computed(() => !this.interviewing() && this.briefTouched() && this.lengthInvalid());
    protected readonly startFailed = computed(() => this.startError() !== undefined);
    protected readonly capacityUnavailable = computed(() => this.errorKeyOf(this.startError()) === 'generationCapacityUnavailable');
    readonly busy = computed(() => this.provisioning() || this.deleting());
    readonly canGenerate = computed(() => {
        const language = this.language();
        return language !== undefined && !!this.languages()?.includes(language) && !this.briefInvalid() && !this.busy() && this.createdExercise() === undefined;
    });

    protected addExample(): void {
        this.examples.update((rows) => [...rows, exampleRow()]);
    }

    protected removeExample(index: number): void {
        this.examples.update((rows) => rows.filter((_, position) => position !== index));
    }

    protected applyAnswers(combined: string): void {
        const text: string[] = [];
        const rows: ReturnType<typeof exampleRow>[] = [];
        for (const line of combined.split('\n')) {
            if (line.trim().startsWith('@example ')) {
                const entry = line.trim().slice('@example '.length);
                const split = entry.indexOf('=>');
                rows.push(split < 0 ? exampleRow(entry) : exampleRow(entry.slice(0, split).trim(), entry.slice(split + 2).trim()));
            } else {
                text.push(line);
            }
        }
        this.examples.set(rows);
        this.brief.set(text.join('\n').trimEnd());
        this.interview.set(undefined);
    }

    /** Freeze the brief for metadata, creation, and retries so one run cannot combine different requests. */
    generate(): void {
        const language = this.language();
        if (!this.canGenerate() || !language) {
            return;
        }
        this.runLanguage = language;
        this.runBrief = this.confirmedBrief();
        this.runCourseId = this.courseId();
        this.setupFailed.set(false);
        this.provisioning.set(true);
        this.deriveAndCreate(true);
    }

    private deriveAndCreate(mayRetryNameConflict: boolean): void {
        this.generationService
            .suggestMetadata(this.runCourseId, this.runBrief, this.runLanguage === ProgrammingLanguage.JAVA ? ProjectType.GRADLE_GRADLE : undefined)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (metadata) => this.createDraft(metadata, mayRetryNameConflict),
                error: () => this.failSetup(),
            });
    }

    private createDraft(metadata: HyperionMetadataSuggestion, mayRetryNameConflict: boolean): void {
        this.programmingExerciseService
            // Only Java uses emptyRepositories. Other languages start from the standard template and replace the sample when the verified draft is saved.
            .automaticSetup(this.buildExercise(metadata), this.runLanguage === ProgrammingLanguage.JAVA)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: ({ body: created }) => {
                    if (created?.id === undefined) {
                        this.failSetup();
                        return;
                    }
                    this.createdExercise.set(created);
                    this.exerciseCreated.emit(created);
                    this.startRun(created.id);
                },
                error: (error: unknown) => {
                    const key = this.errorKeyOf(error);
                    if (mayRetryNameConflict && (key === 'titleAlreadyExists' || key === 'shortnameAlreadyExists')) {
                        // A concurrent creation can take a derived name. Re-derive once, never loop indefinitely.
                        this.deriveAndCreate(false);
                    } else {
                        this.failSetup();
                    }
                },
            });
    }

    private failSetup(): void {
        this.provisioning.set(false);
        this.setupFailed.set(true);
    }

    /** Retry on the existing draft; never provision another exercise after a failed start. */
    retryStart(): void {
        const exerciseId = this.createdExercise()?.id;
        if (exerciseId === undefined || this.busy()) {
            return;
        }
        this.startError.set(undefined);
        this.provisioning.set(true);
        this.startRun(exerciseId);
    }

    private startRun(exerciseId: number): void {
        this.generationService
            .generate(exerciseId, { mode: 'GENERATE', prompt: this.runBrief })
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: ({ jobId }) => {
                    this.provisioning.set(false);
                    this.openRun(jobId);
                },
                error: (error: unknown) => {
                    const failure = error instanceof HttpErrorResponse ? error : new HttpErrorResponse({});
                    if (failure.status === 0 || failure.status === 409) {
                        // The server may have accepted a start whose response was lost. Reattach before offering another start.
                        this.generationService
                            .getStatus(exerciseId)
                            .pipe(takeUntilDestroyed(this.destroyRef))
                            .subscribe({
                                next: (status) => {
                                    this.provisioning.set(false);
                                    if (status?.ownedByCaller) {
                                        this.openRun(status.jobId);
                                    } else {
                                        this.startError.set(failure);
                                    }
                                },
                                error: () => {
                                    this.provisioning.set(false);
                                    this.startError.set(failure);
                                },
                            });
                    } else {
                        this.provisioning.set(false);
                        this.startError.set(failure);
                    }
                },
            });
    }

    /**
     * Remove the unused draft after a failed start, preserving the brief for another attempt.
     * <p>
     * The server deletes the draft in the background and answers the request right away, so the draft only counts as removed, and a new
     * attempt is only possible, once the deletion has ended. If it fails, the draft stays and the deletion can be retried.
     */
    deleteCreatedExercise(): void {
        const exercise = this.createdExercise();
        const exerciseId = exercise?.id;
        if (exercise === undefined || exerciseId === undefined || this.busy()) {
            return;
        }
        this.deleting.set(true);
        this.deleteFailed.set(false);
        // Silent: this dialog is its own progress feedback, and the service reports a failed deletion with an alert.
        this.entityDeletionService
            .delete(
                exerciseDeletionTarget({ id: exerciseId, title: exercise.title, type: ExerciseType.PROGRAMMING }),
                this.programmingExerciseService.delete(exerciseId, false, false),
                { silent: true },
            )
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (progress) => {
                    this.deleting.set(false);
                    if (!isDeletionCompleted(progress)) {
                        this.deleteFailed.set(true);
                        return;
                    }
                    this.createdExercise.set(undefined);
                    this.startError.set(undefined);
                    this.exerciseDeleted.emit(exerciseId);
                },
                error: () => {
                    this.deleting.set(false);
                    this.deleteFailed.set(true);
                },
            });
    }

    close(): void {
        if (!this.busy()) {
            this.visible.set(false);
        }
    }

    back(): void {
        if (!this.busy()) {
            this.backRequested.emit();
        }
    }

    reset(): void {
        this.language.set(this.languages()?.[0]);
        this.brief.set('');
        this.examples.set([]);
        this.briefTouched.set(false);
        this.provisioning.set(false);
        this.setupFailed.set(false);
        this.startError.set(undefined);
        this.deleteFailed.set(false);
        this.deleting.set(false);
        this.createdExercise.set(undefined);
        this.runBrief = '';
    }

    private openRun(jobId: string): void {
        const exercise = this.createdExercise();
        if (exercise?.id === undefined) {
            return;
        }
        const courseId = this.runCourseId;
        const exerciseId = exercise.id;
        this.registry.track({ jobId, exerciseId, courseId, exerciseTitle: exercise.title ?? '', mode: 'GENERATE' });
        this.visible.set(false);
        this.reset();
        void this.router.navigate([], { queryParams: { aiRun: `authoring:${exerciseId}:${jobId}` }, queryParamsHandling: 'merge' });
    }

    private errorKeyOf(error: unknown): string | undefined {
        const body = error instanceof HttpErrorResponse ? (error.error as { errorKey?: string } | undefined) : undefined;
        return typeof body?.errorKey === 'string' ? body.errorKey : undefined;
    }

    private buildExercise(metadata: HyperionMetadataSuggestion): ProgrammingExercise {
        const course = new Course();
        course.id = this.runCourseId;
        const exercise = new ProgrammingExercise(course, undefined);
        exercise.title = metadata.title;
        exercise.shortName = metadata.shortName;
        exercise.packageName = this.runLanguage === ProgrammingLanguage.JAVA ? metadata.packageName : undefined;
        exercise.maxPoints = metadata.maxPoints;
        exercise.difficulty = DifficultyLevel[metadata.difficulty];
        exercise.problemStatement = '';
        // The draft is created empty and filled by the run, so it must stay invisible to students until the instructor reviews it and schedules the real release.
        exercise.releaseDate = dayjs().add(1, 'year');
        exercise.assessmentType = AssessmentType.AUTOMATIC;
        exercise.programmingLanguage = this.runLanguage;
        exercise.projectType = undefined;
        if (this.runLanguage === ProgrammingLanguage.JAVA) {
            exercise.projectType = ProjectType.GRADLE_GRADLE;
        } else if (this.runLanguage === ProgrammingLanguage.C) {
            exercise.projectType = ProjectType.GCC;
        } else if (this.runLanguage === ProgrammingLanguage.OCAML && exercise.buildConfig) {
            exercise.buildConfig.checkoutSolutionRepository = true;
        }
        exercise.allowOnlineEditor = true;
        exercise.allowOfflineIde = true;
        return exercise;
    }
}
