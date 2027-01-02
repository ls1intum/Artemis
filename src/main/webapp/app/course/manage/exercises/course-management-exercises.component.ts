import { ExerciseReviewCountsService } from 'app/hyperion/exercise-generation/review/exercise-review-counts.service';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { Observable, Subject, Subscription, catchError, forkJoin, map, of } from 'rxjs';
import { ActivatedRoute, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent, TumAetUiEmptyStateDocumentationDirective } from '@tumaet/ui-angular/empty-state';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { IconProp } from '@fortawesome/fontawesome-svg-core';
import { faCalendarDays } from '@fortawesome/free-solid-svg-icons/faCalendarDays';
import { faCheckDouble } from '@fortawesome/free-solid-svg-icons/faCheckDouble';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faCode } from '@fortawesome/free-solid-svg-icons/faCode';
import { faFileExport } from '@fortawesome/free-solid-svg-icons/faFileExport';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faLayerGroup } from '@fortawesome/free-solid-svg-icons/faLayerGroup';
import { faList } from '@fortawesome/free-solid-svg-icons/faList';
import { faMagnifyingGlass } from '@fortawesome/free-solid-svg-icons/faMagnifyingGlass';
import { faPen } from '@fortawesome/free-solid-svg-icons/faPen';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faWrench } from '@fortawesome/free-solid-svg-icons/faWrench';
import dayjs from 'dayjs/esm';
import { Course } from 'app/course/shared/entities/course.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseEditSelectedComponent } from 'app/programming/manage/edit-selected/programming-exercise-edit-selected.component';
import { ConsistencyCheckComponent } from 'app/programming/manage/consistency-check/consistency-check.component';
import { ProgrammingAssessmentRepoExportButtonComponent } from 'app/programming/manage/assess/repo-export/export-button/programming-assessment-repo-export-button.component';
import { ExerciseScoresExportButtonComponent } from 'app/exercise/exercise-scores/export-button/exercise-scores-export-button.component';
import { facArtemisIntelligence } from 'app/foundation/icons/icons';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { PROFILE_LOCALCI } from 'app/app.constants';
import { QuizExercise, QuizMode } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { TextExerciseApi } from 'app/openapi/api/text-exercise-api';
import { FileUploadExerciseService } from 'app/fileupload/manage/services/file-upload-exercise.service';
import { ModelingExerciseApi } from 'app/openapi/api/modeling-exercise-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseExerciseGroup } from 'app/exercise/shared/entities/exercise/course-exercise-group.model';
import {
    ExerciseVariantGroupService,
    isPersistableGroup,
    toCourseExerciseGroup,
    toCreateGroupPayload,
    toUpdateGroupPayload,
} from 'app/course/manage/exercises/exercise-variant-group.service';
import { ExerciseVariantGroupApi } from 'app/openapi/api/exercise-variant-group-api';
import { CourseExerciseCard, ExerciseManagementView, buildCourseExerciseCards } from 'app/course/manage/exercises/course-exercise-cards';
import { ExerciseGroupSyncService } from 'app/course/manage/exercises/exercise-group-sync.service';
import { ExerciseTableComponent, TableGroupChange } from 'app/course/manage/exercises/exercise-row/exercise-table.component';
import { CREATE_EXERCISE_GROUP } from 'app/course/manage/exercises/create-exercise-group';
import { AddModalMode, ExerciseAddModalComponent } from 'app/course/manage/exercises/create-modal/exercise-add-modal.component';
import { ExerciseGroupEditModalComponent } from 'app/course/manage/exercises/group-edit-modal/exercise-group-edit-modal.component';
import { SearchFilterComponent } from 'app/shared-ui/search-filter/search-filter.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { CourseTitleBarToolbarDirective } from 'app/course/shared/directives/course-title-bar-toolbar.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ActionType, EntitySummaryCategory } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { EntityDeletionService } from 'app/shared-ui/delete-dialog/service/entity-deletion.service';
import { exerciseDeletionTarget, isRejectionReportedByGlobalHandler } from 'app/shared-ui/delete-dialog/entity-deletion-target.util';
import { mergeSummaryCategories } from 'app/shared-ui/delete-dialog/entity-summary.util';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { cloneWith, hydrate } from 'app/foundation/util/deep-clone.util';
import { QuizExerciseDeletionApi } from 'app/openapi/api/quiz-exercise-deletion-api';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { findLatestResult } from 'app/foundation/util/utils';
import { getAllResultsOfAllSubmissions } from 'app/exercise/shared/entities/submission/submission.model';

/** Local-storage key under which the last-selected view is remembered, so closing an exercise editor returns to it. */
const VIEW_STORAGE_KEY = 'artemis.exerciseManagement.view';

@Component({
    selector: 'jhi-course-management-exercises',
    templateUrl: './course-management-exercises.component.html',
    styleUrl: './course-management-exercises.component.css',
    providers: [ExerciseReviewCountsService],
    imports: [
        FormsModule,
        TumAetUiSelectButtonComponent,
        TumAetUiPanelComponent,
        TumAetUiButtonComponent,
        TumAetUiButtonDirective,
        TumAetUiEmptyStateActionsDirective,
        TumAetUiEmptyStateComponent,
        TumAetUiEmptyStateDocumentationDirective,
        TumAetUiTooltipDirective,
        FaIconComponent,
        ExerciseTableComponent,
        ExerciseAddModalComponent,
        ExerciseGroupEditModalComponent,
        ConsistencyCheckComponent,
        ProgrammingExerciseEditSelectedComponent,
        ProgrammingAssessmentRepoExportButtonComponent,
        ExerciseScoresExportButtonComponent,
        DeleteButtonDirective,
        SearchFilterComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        CourseTitleBarTitleDirective,
        CourseTitleBarToolbarDirective,
        CourseTitleBarActionsDirective,
        TranslateDirective,
    ],
})
export class CourseManagementExercisesComponent implements OnInit {
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly courseExerciseService = inject(CourseExerciseService);
    private readonly quizExerciseService = inject(QuizExerciseService);
    private readonly quizExerciseDeletionApi = inject(QuizExerciseDeletionApi);
    private readonly programmingExerciseService = inject(ProgrammingExerciseService);
    private readonly textExerciseApi = inject(TextExerciseApi);
    private readonly fileUploadExerciseService = inject(FileUploadExerciseService);
    private readonly modelingExerciseApi = inject(ModelingExerciseApi);
    private readonly translateService = inject(TranslateService);
    private readonly exerciseVariantGroupService = inject(ExerciseVariantGroupService);
    private readonly exerciseVariantGroupApi = inject(ExerciseVariantGroupApi);
    private readonly groupSync = inject(ExerciseGroupSyncService);
    private readonly deleteDialogService = inject(DeleteDialogService);
    private readonly alertService = inject(AlertService);
    private readonly entityDeletionService = inject(EntityDeletionService);
    private readonly exerciseService = inject(ExerciseService);
    private readonly localStorageService = inject(LocalStorageService);
    private readonly profileService = inject(ProfileService);
    private readonly destroyRef = inject(DestroyRef);
    private readonly participationWebsocketService = inject(ParticipationWebsocketService);
    private readonly featureToggleService = inject(FeatureToggleService);

    protected readonly faPlus = faPlus;
    protected readonly facArtemisIntelligence = facArtemisIntelligence;
    protected readonly faFileImport = faFileImport;
    protected readonly faFileExport = faFileExport;
    protected readonly faCircleInfo = faCircleInfo;
    protected readonly faCode = faCode;
    protected readonly faList = faList;
    protected readonly faMagnifyingGlass = faMagnifyingGlass;
    protected readonly faPen = faPen;
    protected readonly faTrash = faTrash;
    protected readonly faWrench = faWrench;
    protected readonly faCheckDouble = faCheckDouble;
    protected readonly faLayerGroup = faLayerGroup;
    protected readonly ExerciseType = ExerciseType;

    readonly viewOptions: { labelKey: string; value: ExerciseManagementView; icon: IconProp }[] = [
        { labelKey: 'artemisApp.exerciseManagement.view.list', value: 'list', icon: faList },
        { labelKey: 'artemisApp.exerciseManagement.view.type', value: 'type', icon: faCode },
        { labelKey: 'artemisApp.exerciseManagement.view.week', value: 'week', icon: faCalendarDays },
        { labelKey: 'artemisApp.exerciseManagement.view.group', value: 'group', icon: faLayerGroup },
    ];

    readonly view = signal<ExerciseManagementView>('type');
    readonly search = signal('');

    readonly course = signal<Course | undefined>(undefined);
    readonly exercises = signal<Exercise[]>([]);
    readonly groups = signal<CourseExerciseGroup[]>([]);
    readonly cards = signal<CourseExerciseCard[]>([]);
    /** Whether the initial load has finished, so the empty state is not shown while the exercises are still coming. */
    readonly loaded = signal(false);
    protected readonly loadingBuildResults = signal(false);

    readonly selectedIds = signal<Set<number>>(new Set());
    readonly addModalVisible = signal(false);
    readonly addModalMode = signal<AddModalMode>('create');

    // Declarative-modal state: a `show*` visibility flag plus, where the modal's input is required, its data signal.
    readonly showGroupEdit = signal(false);
    readonly groupEditGroup = signal<CourseExerciseGroup | undefined>(undefined);
    /** Whether the group-edit modal is creating (vs. updating) — chooses the persistence path on save. */
    protected readonly groupEditIsNew = signal(false);
    readonly showConsistencyCheck = signal(false);
    readonly consistencyExercises = signal<ProgrammingExercise[]>([]);
    readonly showEditSelected = signal(false);
    readonly editSelectedData = signal<ProgrammingExercise[]>([]);

    readonly isGroup = computed(() => this.view() === 'group');
    /** Deleting a group requires the same permission as deleting an exercise: instructor (or admin) on the course. */
    readonly canDeleteGroups = computed(() => this.course()?.isAtLeastInstructor ?? false);
    private readonly exportsEnabled = toSignal(this.featureToggleService.getFeatureToggleActive(FeatureToggle.Exports), { initialValue: true });
    /** The export endpoints accept instructors only and honour the Exports feature toggle. */
    readonly canExport = computed(() => (this.course()?.isAtLeastInstructor ?? false) && this.exportsEnabled());
    /** Ids of all rendered cards, so each group's exercise table is a connected CDK drop target for the others. */
    readonly dropListIds = computed(() => this.cards().map((card) => card.id));
    readonly exerciseCount = computed(() => this.exercises().length);
    readonly courseId = computed(() => this.course()?.id);
    readonly selectedCount = computed(() => this.selectedIds().size);

    readonly selectedTypes = computed(() => {
        const ids = this.selectedIds();
        return new Set(
            this.exercises()
                .filter((e) => e.id !== undefined && ids.has(e.id))
                .map((e) => e.type),
        );
    });
    readonly allSelectedAreProgramming = computed(() => {
        const t = this.selectedTypes();
        return t.size === 1 && t.has(ExerciseType.PROGRAMMING);
    });

    /**
     * Whether the selection contains a variant-group member. The edit-selected modal writes each exercise's timeline
     * directly, which would desync a member from its group, so only bulk timeline editing is blocked for those.
     */
    readonly selectionHasGroupMember = computed(() => this.selectedExercises().some((exercise) => exercise.exerciseVariantGroup?.id !== undefined));

    /** The currently selected exercises, resolved from {@link selectedIds} to the full exercise objects. */
    readonly selectedExercises = computed(() => {
        const ids = this.selectedIds();
        return this.exercises().filter((exercise) => exercise.id !== undefined && ids.has(exercise.id));
    });
    /** The selected exercises narrowed to programming exercises — the mass actions below only apply to those. */
    readonly selectedProgrammingExercises = computed(() => this.selectedExercises().filter((exercise) => exercise.type === ExerciseType.PROGRAMMING) as ProgrammingExercise[]);

    /** Under LocalCI repositories and build plans live inside Artemis, so the delete dialog offers no external cleanup checks. */
    protected readonly localCIEnabled = signal(true);

    private courseExercisesSubscription?: Subscription;
    private buildResultsSubscription?: Subscription;
    private courseContextVersion = 0;
    /** Whether the course overview opened this page to create an exercise group. */
    private createGroupAfterLoading = this.router.currentNavigation()?.extras.info === CREATE_EXERCISE_GROUP;
    private readonly participationResultSubscriptions = new Map<number, { subscription: Subscription; exercise: Exercise }>();

    private readonly groupDeleteError = new Subject<string>();
    private readonly selectedDeleteError = new Subject<string>();
    /** Exposed to the bulk-delete button (jhiDeleteButton) so the shared delete dialog can surface deletion errors. */
    readonly selectedDeleteError$ = this.selectedDeleteError.asObservable();

    constructor() {
        // Restore the last-selected view, validated so a stale entry falls back to the default.
        const storedView = this.localStorageService.retrieve<ExerciseManagementView>(VIEW_STORAGE_KEY);
        if (storedView && this.viewOptions.some((option) => option.value === storedView)) {
            this.view.set(storedView);
        }
        this.localCIEnabled.set(this.profileService.isProfileActive(PROFILE_LOCALCI));
        this.destroyRef.onDestroy(() => this.clearParticipationResultSubscriptions());
    }

    ngOnInit(): void {
        // Card titles are resolved eagerly via TranslateService.instant, so rebuild them on a language switch.
        this.translateService.onLangChange.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.rebuildCards());

        this.route.parent!.data.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(({ course }) => {
            this.courseExercisesSubscription?.unsubscribe();
            this.buildResultsSubscription?.unsubscribe();
            this.clearParticipationResultSubscriptions();
            this.courseContextVersion++;
            this.clearSelection();
            this.exercises.set([]);
            this.groups.set([]);
            this.loaded.set(false);
            this.loadingBuildResults.set(false);
            this.course.set(course);
            this.rebuildCards();
            if (course?.id) {
                this.loadCourseExercises(course.id);
            } else {
                this.rebuildCards();
                this.loaded.set(true);
            }
        });
    }

    /** Loads the course's exercises (with access rights, quiz state, groups and batches) and rebuilds the cards. */
    private loadCourseExercises(courseId: number): void {
        this.courseExercisesSubscription?.unsubscribe();
        this.buildResultsSubscription?.unsubscribe();
        this.clearParticipationResultSubscriptions();
        this.loadingBuildResults.set(false);
        this.courseExercisesSubscription = this.courseManagementService
            .findWithExercises(courseId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (response) => {
                    const loadedCourse = response.body;
                    const exercises = loadedCourse?.exercises ?? [];
                    exercises.forEach((exercise) => {
                        exercise.isAtLeastTutor = loadedCourse?.isAtLeastTutor;
                        exercise.isAtLeastEditor = loadedCourse?.isAtLeastEditor;
                        exercise.isAtLeastInstructor = loadedCourse?.isAtLeastInstructor;
                        if (exercise.type === ExerciseType.QUIZ) {
                            this.groupSync.applyQuizClientState(exercise);
                        }
                    });
                    this.exercises.set(exercises);
                    // The variant-group endpoints are editor-only, and this page is also reachable by tutors.
                    if (loadedCourse?.isAtLeastEditor) {
                        this.loadGroupsFromServer(courseId);
                    } else {
                        // Clear groups left over from a previously shown course, since the instance is reused.
                        this.groups.set([]);
                    }
                    this.rebuildCards();
                    this.loaded.set(true);
                    this.loadQuizBatches(courseId);
                    this.loadProgrammingBuildResults(courseId);
                    if (this.createGroupAfterLoading) {
                        this.createGroupAfterLoading = false;
                        this.onAddModalGroupCreate();
                    }
                },
            });
    }

    /** The optional build lookup must not delay the exercise list, group controls or quiz actions. */
    private loadProgrammingBuildResults(courseId: number): void {
        if (!this.exercises().some((exercise) => exercise.type === ExerciseType.PROGRAMMING)) {
            return;
        }
        this.loadingBuildResults.set(true);
        this.buildResultsSubscription = this.courseExerciseService
            .findAllProgrammingExercisesForCourse(courseId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (response) => {
                    const byId = new Map((response.body ?? []).map((exercise) => [exercise.id, exercise]));
                    // Group and quiz requests may have refreshed the objects while build results were pending.
                    for (const exercise of this.exercises()) {
                        const programming = byId.get(exercise.id);
                        if (exercise.type === ExerciseType.PROGRAMMING && programming) {
                            const target = exercise as ProgrammingExercise;
                            target.templateParticipation = programming.templateParticipation;
                            target.solutionParticipation = programming.solutionParticipation;
                        }
                    }
                    this.syncParticipationResultSubscriptions();
                    this.rebuildCards();
                    this.loadingBuildResults.set(false);
                },
                // Keep the list available without implying a successful build when results cannot be loaded.
                error: () => this.loadingBuildResults.set(false),
            });
    }

    /** Own one result observer per base participation, independent of the selected view or visible rows. */
    private syncParticipationResultSubscriptions(): void {
        const participations = new Map<number, { exercise: ProgrammingExercise; field: 'templateParticipation' | 'solutionParticipation' }>();
        for (const exercise of this.exercises()) {
            if (exercise.type !== ExerciseType.PROGRAMMING || exercise.id === undefined) {
                continue;
            }
            const programming = exercise as ProgrammingExercise;
            for (const field of ['templateParticipation', 'solutionParticipation'] as const) {
                const id = programming[field]?.id;
                if (id !== undefined) {
                    participations.set(id, { exercise: programming, field });
                }
            }
        }
        for (const [id, tracked] of this.participationResultSubscriptions) {
            if (!participations.has(id)) {
                tracked.subscription.unsubscribe();
                this.participationWebsocketService.unsubscribeForLatestResultOfParticipation(id, tracked.exercise);
                this.participationResultSubscriptions.delete(id);
            }
        }
        for (const [id, { exercise, field }] of participations) {
            if (this.participationResultSubscriptions.has(id)) {
                continue;
            }
            const subscription = new Subscription();
            // Register before subscribing because the shared BehaviorSubject may replay a result immediately.
            this.participationResultSubscriptions.set(id, { subscription, exercise });
            subscription.add(
                this.participationWebsocketService.subscribeForLatestResultOfParticipation(id, false, exercise).subscribe((result) => {
                    const current = this.exercises().find<ProgrammingExercise>((candidate): candidate is ProgrammingExercise => candidate.id === exercise.id);
                    const participation = current?.[field];
                    if (result && current && participation?.id === id) {
                        // The shared stream replays cached results, which can predate the fresh HTTP snapshot.
                        // Keep same-ID updates: findLatestResult favors the later entry when IDs are equal.
                        if (findLatestResult([...getAllResultsOfAllSubmissions(participation.submissions), result]) !== result) {
                            return;
                        }
                        const updated = cloneWith(current, { [field]: cloneWith(participation, { submissions: [{ results: [result] }] }) });
                        this.onExerciseUpdated(updated);
                    }
                }),
            );
        }
    }

    private clearParticipationResultSubscriptions(): void {
        for (const [id, { subscription, exercise }] of this.participationResultSubscriptions) {
            subscription.unsubscribe();
            // The shared service deliberately retains active-exercise topics for other consumers.
            this.participationWebsocketService.unsubscribeForLatestResultOfParticipation(id, exercise);
        }
        this.participationResultSubscriptions.clear();
    }

    onViewChange(view: ExerciseManagementView): void {
        this.view.set(view);
        // Remember the selection so it is restored when the component is re-instantiated (e.g. after closing an editor).
        this.localStorageService.store(VIEW_STORAGE_KEY, view);
        this.rebuildCards();
    }

    onSearchChange(term: string): void {
        this.search.set(term);
        this.rebuildCards();
    }

    onGeneratedExerciseCreated(exercise: ProgrammingExercise): void {
        const course = this.course();
        exercise.isAtLeastTutor = course?.isAtLeastTutor;
        exercise.isAtLeastEditor = course?.isAtLeastEditor;
        exercise.isAtLeastInstructor = course?.isAtLeastInstructor;
        this.exercises.update((exercises) => [...exercises.filter((current) => current.id !== exercise.id), exercise]);
        this.syncParticipationResultSubscriptions();
        this.rebuildCards();
    }

    /** Only individual-mode quizzes support per-student dates, so only they can join a group's shared timeline. */
    private isQuizNonIndividual(exercise: Exercise): boolean {
        return exercise.type === ExerciseType.QUIZ && (exercise as QuizExercise).quizMode !== undefined && (exercise as QuizExercise).quizMode !== QuizMode.INDIVIDUAL;
    }

    toggleSelection(id: number): void {
        const current = new Set(this.selectedIds());
        if (current.has(id)) {
            current.delete(id);
        } else {
            current.add(id);
        }
        this.selectedIds.set(current);
    }

    clearSelection(): void {
        this.selectedIds.set(new Set());
    }

    changeExerciseGroup(exercise: Exercise, newGroup: CourseExerciseGroup | undefined): void {
        if (newGroup && this.isQuizNonIndividual(exercise)) {
            // Defensive fallback (e.g. drag-and-drop) for what the server rejects and the UI already disables.
            this.alertService.addErrorAlert('artemisApp.exerciseManagement.error.onlyIndividualQuiz');
            return;
        }
        const courseId = this.course()?.id;
        if (courseId !== undefined && exercise.id !== undefined) {
            this.exerciseVariantGroupApi.setExerciseVariantGroup(exercise.id, courseId, { groupId: newGroup?.id }).subscribe({
                next: () => this.loadGroupsFromServer(courseId),
                error: (errorRes: HttpErrorResponse) => {
                    if (errorRes.error?.errorKey === 'automaticTestRunAfterAssessmentDueDate') {
                        this.alertService.addErrorAlert('artemisApp.exerciseManagement.error.automaticTestRunAfterAssessmentDueDate');
                    } else {
                        this.alertService.addErrorAlert(errorRes.error?.title ?? errorRes.message, errorRes.error?.message, errorRes.error?.params);
                    }
                },
            });
        }
    }

    /** What is deleted together with all selected exercises, added up per row, so the dialog shows the total amount of data. */
    fetchSelectedExercisesDeletionSummary(): Observable<EntitySummaryCategory[]> {
        const summaries = this.selectedExercises().map((exercise) => this.exerciseService.getDeletionSummary(exercise));
        return summaries.length === 0 ? of([]) : forkJoin(summaries).pipe(map((categories) => mergeSummaryCategories(categories)));
    }

    /**
     * Deletes every selected exercise via its type-specific service, invoked by the bulk-delete button on confirm.
     * Reloads afterwards so the view matches the server even on a partial failure.
     */
    deleteSelectedExercises(event: { [key: string]: boolean } = {}): void {
        const exercisesToDelete = this.selectedExercises();
        const courseId = this.course()?.id;
        if (exercisesToDelete.length === 0 || courseId === undefined) {
            this.selectedDeleteError.next('');
            return;
        }
        // Every deletion runs in the background on the server and is silent: there is no progress dialog per exercise. The service itself
        // raises an alert for each deletion that fails, and the global error handling reports a refused request, so the failures are reported
        // even after the instructor left this page. This component only has to refresh the view once the whole batch ended. catchError turns a
        // rejected request into an emitted value, so forkJoin waits for the whole batch instead of unsubscribing the remaining deletions.
        const deletionObservables = exercisesToDelete.map((exercise) =>
            this.entityDeletionService.delete(exerciseDeletionTarget(exercise), this.deleteObservableFor(exercise, event), { silent: true }).pipe(
                map(() => undefined),
                catchError((error: unknown) => {
                    // The global error handling stays silent about some rejections, e.g. the plain 502 page of a proxy, so those are reported here.
                    if (!isRejectionReportedByGlobalHandler(error, this.alertService)) {
                        this.alertService.error('artemisApp.deletionProgress.requestRejected', { title: exercise.title ?? '' });
                    }
                    return of(undefined);
                }),
            ),
        );
        this.alertService.info('artemisApp.deletionProgress.bulkStarted', { count: exercisesToDelete.length });
        const contextVersion = this.courseContextVersion;
        forkJoin(deletionObservables)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: () => {
                    this.selectedDeleteError.next('');
                    if (this.courseContextVersion !== contextVersion) {
                        return;
                    }
                    // Some exercises may already be gone; reload so the view matches the server (even on a partial failure).
                    this.clearSelection();
                    this.loadCourseExercises(courseId);
                },
            });
    }

    /** Resolves the type-specific deletion request for a single exercise, forwarding the delete dialog's cleanup checks. */
    private deleteObservableFor(exercise: Exercise, event: { [key: string]: boolean }): Observable<unknown> {
        switch (exercise.type) {
            case ExerciseType.PROGRAMMING:
                // Preserve omitted LocalCI cleanup flags so the server applies its repository deletion defaults.
                return this.programmingExerciseService.delete(exercise.id!, event.deleteStudentReposBuildPlans, event.deleteBaseReposBuildPlans);
            case ExerciseType.QUIZ:
                return this.quizExerciseDeletionApi.deleteQuizExercise(exercise.id!);
            case ExerciseType.TEXT:
                return this.textExerciseApi.deleteTextExercise(exercise.id!);
            case ExerciseType.FILE_UPLOAD:
                return this.fileUploadExerciseService.delete(exercise.id!);
            case ExerciseType.MODELING:
                return this.modelingExerciseApi.deleteModelingExercise(exercise.id!);
            default:
                return new Observable<HttpResponse<void>>((subscriber) => subscriber.complete());
        }
    }

    /** Opens the "edit selected" modal to apply a common timeline to all selected programming exercises at once. */
    editSelectedExercises(): void {
        // Defensive: the button is already disabled, and a group member routed through here would desync.
        if (this.selectionHasGroupMember()) {
            return;
        }
        this.editSelectedData.set(this.selectedProgrammingExercises());
        this.showEditSelected.set(true);
    }

    /**
     * Reads the exercises of the course from the server again. Used after the "edit selected" modal saved, so the updated dates show in the table and cards,
     * and after a deletion ended with an unknown outcome, when nothing is announced or removed locally and the server tells what is left.
     */
    reloadCourseExercises(): void {
        const courseId = this.course()?.id;
        if (courseId !== undefined) {
            this.loadCourseExercises(courseId);
        }
    }

    /** Runs a consistency check over the selected programming exercises and shows the results in a dialog. */
    consistencyCheckSelected(): void {
        this.consistencyExercises.set(this.selectedProgrammingExercises());
        this.showConsistencyCheck.set(true);
    }

    openCreateModal(): void {
        this.addModalMode.set('create');
        this.addModalVisible.set(true);
    }

    openImportModal(): void {
        this.addModalMode.set('import');
        this.addModalVisible.set(true);
    }

    openExportModal(): void {
        this.addModalMode.set('export');
        this.addModalVisible.set(true);
    }

    onAddModalGroupCreate(): void {
        // Switch to (and remember) the group view, so a later editor visit returns here.
        this.onViewChange('group');
        // Blank draft: the user names the group in the modal, and it is only persisted on save.
        this.openGroupEditDialog({ exercises: [] }, true);
    }

    onTableGroupChange(event: TableGroupChange): void {
        this.changeExerciseGroup(event.exercise, event.group);
    }

    onTableSelectionAllChange(card: CourseExerciseCard, selectAll: boolean): void {
        const current = new Set(this.selectedIds());
        for (const exercise of card.exercises) {
            if (exercise.id !== undefined) {
                if (selectAll) {
                    current.add(exercise.id);
                } else {
                    current.delete(exercise.id);
                }
            }
        }
        this.selectedIds.set(current);
    }

    onExerciseUpdated(updated: Exercise): void {
        this.exercises.set(this.exercises().map((e) => (e.id === updated.id ? updated : e)));
        this.syncParticipationResultSubscriptions();
        this.groups.set(this.groups().map((g) => cloneWith(g, { exercises: (g.exercises ?? []).map((e) => (e.id === updated.id ? updated : e)) })));
        this.rebuildCards();
    }

    onGeneratedExerciseDeleted(exerciseId: number): void {
        const exercise = this.exercises().find((candidate) => candidate.id === exerciseId);
        if (exercise) {
            this.onExerciseDeleted(exercise);
        }
    }

    onExerciseDeleted(deleted: Exercise): void {
        // Prune the exercise locally (flat list + its group) so it disappears without a reload.
        this.exercises.set(this.exercises().filter((e) => e.id !== deleted.id));
        this.syncParticipationResultSubscriptions();
        this.groups.set(this.groups().map((g) => cloneWith(g, { exercises: (g.exercises ?? []).filter((e) => e.id !== deleted.id) })));
        if (deleted.id !== undefined && this.selectedIds().has(deleted.id)) {
            const remaining = new Set(this.selectedIds());
            remaining.delete(deleted.id);
            this.selectedIds.set(remaining);
        }
        this.rebuildCards();
    }

    /** Rebuilds the view's panels for the current view mode, exercises, groups and search term. */
    private rebuildCards(): void {
        this.cards.set(
            buildCourseExerciseCards(this.view(), {
                exercises: this.exercises(),
                groups: this.groups(),
                searchTerm: this.search(),
                translate: (key, interpolateParams) => this.translateService.instant(key, interpolateParams),
            }),
        );
    }

    openGroupEditModal(id: number): void {
        const group = this.groups().find((g) => g.id === id);
        if (group) {
            this.openGroupEditDialog(group, false);
        }
    }

    /** Opens the group-edit modal. {@code isNew} selects the create vs. update path in {@link onGroupEditModalSave}. */
    private openGroupEditDialog(group: CourseExerciseGroup, isNew: boolean): void {
        this.groupEditGroup.set(group);
        this.groupEditIsNew.set(isNew);
        this.showGroupEdit.set(true);
    }

    /** Applies the group-edit modal's result, choosing the create vs. update path via the remembered {@code isNew} flag. */
    protected onGroupEditSaved(updated: CourseExerciseGroup): void {
        this.onGroupEditModalSave(updated, this.groupEditIsNew());
    }

    /** Opens the shared delete-confirmation dialog for a group; the actual deletion runs on confirm. */
    confirmDeleteGroup(group: CourseExerciseGroup): void {
        this.deleteDialogService.openDeleteDialog({
            entityTitle: group.title,
            deleteQuestion: 'artemisApp.exerciseVariantGroup.deleteDialog.question',
            deleteConfirmationText: 'artemisApp.exerciseVariantGroup.deleteDialog.typeNameToConfirm',
            translateValues: {},
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            requireConfirmationOnlyForAdditionalChecks: false,
            dialogError: this.groupDeleteError.asObservable(),
            delete: () => this.deleteGroup(group),
        });
    }

    /** Deletes the group. Member exercises are not deleted, they simply fall back into the "Ungrouped" card. */
    private deleteGroup(group: CourseExerciseGroup): void {
        const courseId = this.course()?.id;
        if (courseId !== undefined && group.id !== undefined) {
            this.exerciseVariantGroupApi.deleteExerciseVariantGroup(group.id, courseId).subscribe({
                next: () => {
                    this.groupDeleteError.next('');
                    this.loadGroupsFromServer(courseId);
                },
                error: (error: HttpErrorResponse) => this.groupDeleteError.next(error.message),
            });
        }
    }

    onGroupEditModalSave(updated: CourseExerciseGroup, isNew: boolean): void {
        const courseId = this.course()?.id;
        // The modal's Save button already enforces a non-empty title; narrowing makes that explicit.
        if (courseId === undefined || !isPersistableGroup(updated)) {
            return;
        }
        if (isNew) {
            this.exerciseVariantGroupService.createGroup(courseId, toCreateGroupPayload(updated)).subscribe({
                next: (dto) => {
                    const created = toCourseExerciseGroup(dto, this.exercisesById());
                    this.groups.set([...this.groups(), created]);
                    this.rebuildCards();
                },
                error: (errorRes: HttpErrorResponse) => this.alertService.addErrorAlert(errorRes.error?.title ?? errorRes.message, errorRes.error?.message, errorRes.error?.params),
            });
            return;
        }

        const groupId = updated.id;
        if (groupId !== undefined) {
            this.exerciseVariantGroupService.updateGroup(courseId, toUpdateGroupPayload(updated, groupId)).subscribe({
                next: (dto) => {
                    // Mirror the server-side re-sync onto each member, so dates and quiz badges update without a reload.
                    const memberIds = new Set(dto.exerciseIds ?? []);
                    const now = dayjs();
                    const refreshedExercises = this.exercises().map((ex) =>
                        ex.id !== undefined && memberIds.has(ex.id) ? this.groupSync.applyGroupTimelineToMember(ex, dto, now) : ex,
                    );
                    this.exercises.set(refreshedExercises);
                    const refreshedById = new Map(refreshedExercises.filter((e) => e.id !== undefined).map((e) => [e.id!, e]));
                    const mapped = toCourseExerciseGroup(dto, refreshedById);
                    // Merge rather than replace: the DTO carries no `order`, so mapping alone drops the display order.
                    this.groups.set(this.groups().map((group) => (group.id === updated.id ? hydrate(new CourseExerciseGroup(), group, mapped) : group)));
                    this.rebuildCards();
                },
                error: (errorRes: HttpErrorResponse) => this.alertService.addErrorAlert(errorRes.error?.title ?? errorRes.message, errorRes.error?.message, errorRes.error?.params),
            });
        }
    }

    /** The /with-exercises response omits the quizBatches association, so fetch it from the quiz endpoint and merge. */
    private loadQuizBatches(courseId: number): void {
        this.quizExerciseService.findForCourse(courseId).subscribe((quizExercises) => {
            if (this.course()?.id !== courseId) {
                return;
            }
            const merged = this.groupSync.mergeQuizInfo(this.exercises(), this.groups(), quizExercises);
            if (!merged) {
                return;
            }
            this.exercises.set(merged.exercises);
            this.groups.set(merged.groups);
            this.rebuildCards();
        });
    }

    /** Loads the course's variant groups from the server and merges them into the exercise list and view model. */
    private loadGroupsFromServer(courseId: number): void {
        this.exerciseVariantGroupService.getGroupsForCourse(courseId).subscribe({
            next: (dtos) => {
                if (this.course()?.id !== courseId) {
                    return;
                }
                const merged = this.groupSync.mergeGroupsIntoExercises(this.exercises(), dtos);
                this.exercises.set(merged.exercises);
                this.groups.set(merged.groups);
                this.rebuildCards();
            },
            error: (errorRes: HttpErrorResponse) => {
                if (this.course()?.id !== courseId) {
                    return;
                }
                // Drop the previous course's groups, or they would be rendered against the new exercise list.
                this.groups.set([]);
                this.rebuildCards();
                this.alertService.addErrorAlert(errorRes.error?.title ?? errorRes.message, errorRes.error?.message, errorRes.error?.params);
            },
        });
    }

    private exercisesById(): Map<number, Exercise> {
        return new Map(
            this.exercises()
                .filter((exercise) => exercise.id !== undefined)
                .map((exercise) => [exercise.id!, exercise]),
        );
    }
}
