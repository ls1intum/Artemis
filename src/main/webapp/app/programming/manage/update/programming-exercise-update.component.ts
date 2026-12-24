import { CdkScrollable } from '@angular/cdk/scrolling';
import { createExerciseMetadataHandlers } from 'app/exercise/synchronization/metadata/exercise-metadata-handlers';
import { isEqual } from 'lodash-es';
import { CreateVariantWithAiButtonComponent } from 'app/hyperion/variants/create-variant-with-ai-button.component';
import { HyperionGenerationActivityFacade } from 'app/hyperion/exercise-generation/hyperion-generation-activity.facade';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { isTemplateOrEmpty } from 'app/hyperion/problem-statement/problem-statement.utils';
import { usesCanonicalProblemStatementSync } from 'app/hyperion/exercise-generation/hyperion-generation-support';
import { ActivatedRoute, Params } from '@angular/router';
import { ChangeDetectorRef, Component, DestroyRef, OnDestroy, OnInit, afterEveryRender, computed, inject, signal, viewChild } from '@angular/core';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { EMPTY, Observable, Subject, Subscription, defer, of } from 'rxjs';
import dayjs from 'dayjs/esm';
import { RepositoryReopenService } from 'app/programming/shared/services/repository-reopen.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType, resetProgrammingForImport } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import type { ProgrammingExerciseImport } from 'app/programming/api/programming-exercise-extensions';
import { TranslateService } from '@ngx-translate/core';
import { catchError, finalize, map, switchMap, take, tap } from 'rxjs/operators';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { Exercise, ExerciseMode, ExerciseType, IncludedInOverallScore, ValidationReason, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { AccountService } from 'app/core/auth/account.service';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { ProgrammingLanguageFeatureService } from 'app/programming/shared/services/programming-language-feature/programming-language-feature.service';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import {
    APP_NAME_PATTERN_FOR_SWIFT,
    EXERCISE_TITLE_NAME_REGEX,
    INVALID_DIRECTORY_NAME_PATTERN,
    INVALID_REPOSITORY_NAME_PATTERN,
    MAX_PACKAGE_NAME_LENGTH,
    MAX_PENALTY_PATTERN,
    MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH,
    PACKAGE_NAME_PATTERN_FOR_DART,
    PACKAGE_NAME_PATTERN_FOR_GO,
    PACKAGE_NAME_PATTERN_FOR_JAVA_BLACKBOX,
    PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN,
    PROGRAMMING_EXERCISE_NAME_MAX_LENGTH,
    PROGRAMMING_EXERCISE_SHORT_NAME_PATTERN,
} from 'app/foundation/constants/input.constants';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { AuxiliaryRepository } from 'app/programming/shared/entities/programming-exercise-auxiliary-repository-model';
import { SubmissionPolicyType } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { ModePickerOption } from 'app/exercise/mode-picker/mode-picker.component';
import { DocumentationButtonComponent, DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import {
    MODULE_FEATURE_HYPERION,
    MODULE_FEATURE_HYPERION_EXERCISE_GENERATION,
    MODULE_FEATURE_METIS,
    MODULE_FEATURE_PLAGIARISM,
    MODULE_FEATURE_SANDBOX,
    MODULE_FEATURE_THEIA,
    PROFILE_LOCALCI,
} from 'app/app.constants';
import {
    MINIMUM_TITLE_LENGTH,
    ProgrammingExerciseInformationComponent,
} from 'app/programming/manage/update/update-components/information/programming-exercise-information.component';
import { ProgrammingExerciseParticipationComponent } from 'app/programming/manage/update/update-components/participation/programming-exercise-participation.component';
import { ProgrammingExerciseLanguageComponent } from 'app/programming/manage/update/update-components/language/programming-exercise-language.component';
import { ProgrammingExerciseGradingComponent } from 'app/programming/manage/update/update-components/grading/programming-exercise-grading.component';
import { ExerciseGroupTimelineLockComponent } from 'app/course/manage/exercises/group-timeline-lock/exercise-group-timeline-lock.component';
import { ImportOptions } from 'app/programming/manage/programming-exercises';
import { exceedsScorePrecision } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';
import { IS_DISPLAYED_IN_SIMPLE_MODE, ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FormsModule, NgForm } from '@angular/forms';
import { ProgrammingExerciseProblemComponent } from 'app/programming/manage/update/update-components/problem/programming-exercise-problem.component';
import { loadCourseExerciseCategories } from 'app/exercise/course-exercises/course-utils';
import { ProgrammingExerciseBuildComponent } from 'app/programming/manage/update/update-components/build-settings/programming-exercise-build.component';
import {
    BUILD_TIME_WINDOW_ERROR_TRANSLATION_KEYS,
    BuildTimeWindowError,
    getBoundOutsideExerciseDates,
    getBuildTimeWindowError,
} from 'app/programming/shared/utils/build-time-window.utils';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { EditorModeSwitchComponent } from 'app/shared-ui/form/editor-mode-switch/editor-mode-switch.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { FormSectionStatus, formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import { getModeSectionInvalidReasons, getPlagiarismInvalidReasons, getTimelineInvalidReasons } from 'app/exercise/util/exercise-validation.util';
import {
    DisplayedBuildSettings,
    PROGRAMMING_FORM_INPUTS,
    ProgrammingFormProblem,
    ProgrammingFormSection,
    assignReasons,
    auxiliaryRepositoryInput,
    createProblem,
    getDisplayedBuildSettings,
} from 'app/programming/manage/update/programming-exercise-form-sections';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FileService } from 'app/foundation/service/file.service';
import { NgTemplateOutlet } from '@angular/common';
import { ExerciseGroupDateNoticeComponent } from 'app/exercise/exercise-group-date-notice/exercise-group-date-notice.component';
import { ProgrammingExerciseTimelineComponent } from 'app/programming/shared/programming-exercise-update-timeline/programming-exercise-timeline.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { ExerciseEditorSyncService } from 'app/exercise/synchronization/services/exercise-editor-sync.service';
import { ExerciseMetadataSyncService } from 'app/exercise/synchronization/services/exercise-metadata-sync.service';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import { MetisExerciseSettingsComponent } from 'app/metis/manage/exercise-settings/metis-exercise-settings.component';

export const LOCAL_STORAGE_KEY_IS_SIMPLE_MODE = 'isSimpleMode';

@Component({
    selector: 'jhi-programming-exercise-update',
    templateUrl: './programming-exercise-update.component.html',
    styleUrls: ['../../shared/programming-exercise-form.css'],
    providers: [HyperionGenerationActivityFacade, TumAetUiConfirmationService],
    imports: [
        CdkScrollable,
        TumAetUiButtonDirective,
        TumAetUiConfirmDialogComponent,
        CreateVariantWithAiButtonComponent,
        TranslateDirective,
        DocumentationButtonComponent,
        CourseTitleBarTitleDirective,
        CourseTitleBarActionsDirective,
        EditorModeSwitchComponent,
        FormSectionNavigationComponent,
        FormsModule,
        ProgrammingExerciseInformationComponent,
        ProgrammingExerciseLanguageComponent,
        ProgrammingExerciseProblemComponent,
        ProgrammingExerciseParticipationComponent,
        ProgrammingExerciseBuildComponent,
        ProgrammingExerciseGradingComponent,
        ExerciseGroupTimelineLockComponent,
        ExerciseGroupDateNoticeComponent,
        FormSectionComponent,
        NgTemplateOutlet,
        ProgrammingExerciseTimelineComponent,
        MetisExerciseSettingsComponent,
        FormFooterComponent,
    ],
})
export class ProgrammingExerciseUpdateComponent implements OnDestroy, OnInit {
    private readonly changeDetector = inject(ChangeDetectorRef);
    private readonly programmingExerciseService = inject(ProgrammingExerciseService);
    private readonly repositoryReopenService = inject(RepositoryReopenService);
    private readonly modalService = inject(TumAetUiDialogService);
    private readonly popupService = inject(ExerciseUpdateWarningService);
    private readonly courseService = inject(CourseManagementService);
    private readonly alertService = inject(AlertService);
    private readonly exerciseService = inject(ExerciseService);
    private readonly fileService = inject(FileService);
    private readonly activatedRoute = inject(ActivatedRoute);
    private readonly translateService = inject(TranslateService);
    private readonly profileService = inject(ProfileService);
    private readonly accountService = inject(AccountService);
    private readonly exerciseGroupService = inject(ExerciseGroupService);
    private readonly programmingLanguageFeatureService = inject(ProgrammingLanguageFeatureService);
    private readonly navigationUtilService = inject(ArtemisNavigationUtilService);
    private readonly calendarService = inject(CalendarService);
    private readonly localStorageService = inject(LocalStorageService);
    private readonly exerciseEditorSyncService = inject(ExerciseEditorSyncService);
    private readonly metadataSyncService = inject(ExerciseMetadataSyncService);
    protected readonly generationActivity = inject(HyperionGenerationActivityFacade);
    private readonly confirmationService = inject(TumAetUiConfirmationService);
    private readonly destroyRef = inject(DestroyRef);

    private readonly packageNameRegexForJavaKotlin = RegExp(PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN);
    private readonly packageNameRegexForJavaBlackbox = RegExp(PACKAGE_NAME_PATTERN_FOR_JAVA_BLACKBOX);
    private readonly appNameRegexForSwift = RegExp(APP_NAME_PATTERN_FOR_SWIFT);
    private readonly packageNameRegexForGo = RegExp(PACKAGE_NAME_PATTERN_FOR_GO);
    private readonly packageNameRegexForDart = RegExp(PACKAGE_NAME_PATTERN_FOR_DART);
    protected readonly ExerciseMode = ExerciseMode;
    protected readonly documentationType: DocumentationType = 'Programming';
    protected readonly maxPenaltyPattern = MAX_PENALTY_PATTERN;
    protected readonly invalidRepositoryNamePattern = INVALID_REPOSITORY_NAME_PATTERN;
    protected readonly invalidDirectoryNamePattern = INVALID_DIRECTORY_NAME_PATTERN;
    protected readonly shortNamePattern = PROGRAMMING_EXERCISE_SHORT_NAME_PATTERN;
    private readonly maxProblemStatementLength = MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH;
    private readonly maxNameLength = PROGRAMMING_EXERCISE_NAME_MAX_LENGTH;

    exerciseProblemComponent = viewChild(ProgrammingExerciseProblemComponent);
    exerciseInfoComponent = viewChild(ProgrammingExerciseInformationComponent);
    exerciseGradingComponent = viewChild(ProgrammingExerciseGradingComponent);
    readonly exercisePlagiarismComponent = computed(() => this.exerciseGradingComponent()?.plagiarismComponent());
    private readonly buildComponent = viewChild(ProgrammingExerciseBuildComponent);
    private readonly participationComponent = viewChild(ProgrammingExerciseParticipationComponent);
    readonly buildTimeWindowComponent = computed(() => this.buildComponent()?.buildTimeWindowComponent());
    private readonly metisComponent = viewChild(MetisExerciseSettingsComponent);

    packageNamePattern = '';
    readonly preferredSimpleMode = signal(this.localStorageService.retrieve<boolean>(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE) ?? true);
    readonly importing = computed(() => this.isImportFromExistingExercise || this.isImportFromFile || this.isExternalImport);
    readonly isSimpleMode = computed(() => !this.importing() && this.preferredSimpleMode());

    /** What the form does. The title bar reads it before {@link ngOnInit} has set the exercise, because the shell renders before the page. */
    protected get formType(): 'create' | 'edit' | 'import' {
        if (this.importing()) {
            return 'import';
        }
        return this.programmingExercise?.id ? 'edit' : 'create';
    }

    /**
     * Settings with a value that blocks saving. The simple mode shows them although it normally hides them, so that they can be corrected. Once shown for that reason,
     * they stay until the mode is switched, so that they do not disappear while the user corrects them.
     */
    private readonly settingsKeptVisible = signal<ReadonlySet<ProgrammingExerciseInputField>>(new Set());
    protected readonly shortNameValid = signal(false);
    private displayedBuildSettings?: DisplayedBuildSettings;

    isEditFieldDisplayedRecord = computed(() => {
        const simple = this.isSimpleMode();
        const settingsKeptVisible = this.settingsKeptVisible();
        const isEditFieldDisplayedMapping: Partial<Record<ProgrammingExerciseInputField, boolean>> = {};
        for (const [field, shownInSimpleMode] of Object.entries(IS_DISPLAYED_IN_SIMPLE_MODE)) {
            const setting = field as ProgrammingExerciseInputField;
            isEditFieldDisplayedMapping[setting] = !simple || shownInSimpleMode || settingsKeptVisible.has(setting);
        }
        return isEditFieldDisplayedMapping as Record<ProgrammingExerciseInputField, boolean>;
    });

    private readonly translationBasePath = 'artemisApp.programmingExercise.';

    programmingLanguageChanged = (language: ProgrammingLanguage) => this.onProgrammingLanguageChange(language);
    withDependenciesChanged = (withDependencies: boolean) => this.onWithDependenciesChanged(withDependencies);
    categoriesChanged = (categories: ExerciseCategory[]) => this.updateCategories(categories);
    projectTypeChanged = (projectType: ProjectType) => this.onProjectTypeChange(projectType);
    staticCodeAnalysisChanged = () => this.onStaticCodeAnalysisChanged();
    checkoutSolutionRepositoryChanged = () => this.resetCheckoutPaths();
    // The child components call the callbacks of the creation config as methods of the config, so they must be bound to this component.
    recreateBuildPlanChanged = () => this.onRecreateBuildPlanChange();
    repositoryNameUpdater = (editedAuxiliaryRepository: AuxiliaryRepository) => this.updateRepositoryName(editedAuxiliaryRepository);
    checkoutDirectoryUpdater = (editedAuxiliaryRepository: AuxiliaryRepository) => this.updateCheckoutDirectory(editedAuxiliaryRepository);
    auxiliaryRepositoryChecksRefresher = () => this.refreshAuxiliaryRepositoryChecks();

    auxiliaryRepositoryDuplicateNames = false;
    auxiliaryRepositoryDuplicateDirectories = false;
    auxiliaryRepositoryNamedCorrectly = false;
    private readonly isImportFromExistingExerciseState = signal(false);

    get isImportFromExistingExercise(): boolean {
        return this.isImportFromExistingExerciseState();
    }

    set isImportFromExistingExercise(value: boolean) {
        this.isImportFromExistingExerciseState.set(value);
    }
    private readonly isImportFromFileState = signal(false);

    get isImportFromFile(): boolean {
        return this.isImportFromFileState();
    }

    set isImportFromFile(value: boolean) {
        this.isImportFromFileState.set(value);
    }
    private readonly externalImport = signal<ProgrammingExerciseImport | undefined>(undefined);
    get isExternalImport(): boolean {
        return !!this.externalImport();
    }

    private readonly editMode = signal(false);
    get isEdit(): boolean {
        return this.editMode();
    }
    set isEdit(value: boolean) {
        this.editMode.set(value);
    }
    isCreate = false;
    readonly isExamMode = signal<boolean>(undefined!);
    isLocalCIEnabled = false;
    /** The template that was last loaded for the statement of a new exercise. Empty when it could not be loaded. */
    private loadedTemplate = '';
    /** Whether the user chose a language or a project type. The default of the course does not replace that choice. */
    private languageChosen = false;
    // programmingExercise is deeply template-bound (directly via [programmingExercise]/[(exercise)] and through the
    // recomputed getProgrammingExerciseCreationConfig()) and populated asynchronously from the route resolver, so it
    // is backed by a signal to schedule change detection under zoneless. The getter/setter facade keeps the existing
    // synchronous reads/writes (this.programmingExercise = ... assignments, template bindings) unchanged.
    private readonly _programmingExercise = signal<ProgrammingExercise>(undefined!);

    get programmingExercise(): ProgrammingExercise {
        return this._programmingExercise();
    }

    set programmingExercise(value: ProgrammingExercise) {
        value.id = value.id ?? undefined;
        this._programmingExercise.set(value);
    }

    private readonly settingsMetadataFields = createExerciseMetadataHandlers(ExerciseType.PROGRAMMING);

    /** Compare editable metadata, not hydrated course, participation, result or presentation state. */
    get variantSourceHasUnsavedChanges(): boolean {
        if (!this.backupExercise) return true;
        return this.editableSettingsDiffer(this.programmingExercise, this.backupExercise);
    }

    private editableSettingsDiffer(current: ProgrammingExercise, baseline: ProgrammingExercise): boolean {
        if (current.problemStatement !== baseline.problemStatement) return true;
        if (
            !isEqual(
                [current.programmingLanguage, current.projectType, current.packageName, current.staticCodeAnalysisEnabled],
                [baseline.programmingLanguage, baseline.projectType, baseline.packageName, baseline.staticCodeAnalysisEnabled],
            )
        )
            return true;
        return this.settingsMetadataFields.some((field) => {
            const currentValue = field.getCurrentValue(current);
            const baselineValue = field.getBaselineValue(baseline);
            // The settings page initializes absent category/repository lists to an empty array.
            const list = field.key === 'categories' || field.key === 'programmingData.auxiliaryRepositories';
            return !isEqual(list ? (currentValue ?? []) : currentValue, list ? (baselineValue ?? []) : baselineValue);
        });
    }

    protected readonly generationExerciseId = signal<number | undefined>(undefined);
    private readonly settingsForm = viewChild<NgForm>('editForm');
    readonly generationRefreshRequired = signal(false);
    readonly generationRefreshPending = signal(false);
    private readonly generationReloading = signal(false);
    private generationRefreshSequence = 0;
    readonly generationEditingLocked = computed(
        () => this.generationExerciseId() !== undefined && (this.generationActivity.running() || this.generationActivity.statusLoading() || this.generationReloading()),
    );
    readonly generationSaveBlocked = computed(
        () =>
            this.generationRefreshPending() ||
            (this.generationExerciseId() !== undefined &&
                (this.generationActivity.running() ||
                    this.generationActivity.statusLoading() ||
                    this.generationActivity.statusLoadFailed() ||
                    this.generationRefreshRequired() ||
                    this.generationReloading())),
    );

    private readonly storedExercise = signal<ProgrammingExercise | undefined>(undefined);
    get backupExercise(): ProgrammingExercise {
        // The route supplies the original exercise before edit and update actions read it.
        return this.storedExercise()!;
    }
    set backupExercise(value: ProgrammingExercise) {
        this.storedExercise.set(value);
    }
    readonly isSaving = signal<boolean>(undefined!);
    goBackAfterSaving = false;
    /** Edits and imports already have a statement. Only a new exercise waits for a template. */
    readonly problemStatementLoaded = signal(true);
    protected readonly saveBlocked = computed(() => !this.problemStatementLoaded() || this.generationSaveBlocked());
    templateParticipationResultLoaded = true;
    notificationText?: string;
    readonly courseId = signal<number>(undefined!);

    rerenderSubject = new Subject<void>();
    // Created once rather than per `asObservable()` call, because getProgrammingExerciseCreationConfig() hands this to
    // the child components on every change-detection pass and a new wrapper each pass is a new input identity.
    private readonly rerenderObservable = this.rerenderSubject.asObservable();
    // This is used to revert the select if the user cancels to override the new selected programming language.
    private selectedProgrammingLanguageValue!: ProgrammingLanguage; // set in ngOnInit() from the loaded exercise before the selectedProgrammingLanguage getter is read
    // This is used to revert the select if the user cancels to override the new selected project type.
    private selectedProjectTypeValue?: ProjectType;

    // Initialised here rather than left undefined, because getProgrammingExerciseCreationConfig() must hand the child
    // components a stable array identity. See the comment on that getter.
    exerciseCategories: ExerciseCategory[] = [];
    existingCategories: ExerciseCategory[] = [];

    private formSections: FormSectionStatus[] = [];
    private invalidReasons: ValidationReason[] = [];
    readonly timelineStatus = signal<TimelineStatus>({ valid: true, empty: false, invalidItems: [] });

    private templateSubscription?: Subscription;

    public inProductionEnvironment = false;

    public supportedLanguages = ['java'];

    public packageNameRequired = true;
    public staticCodeAnalysisAllowed = false;
    public checkoutSolutionRepositoryAllowed = false;
    public sequentialTestRunsAllowed = false;
    public auxiliaryRepositoriesSupported = false;
    auxiliaryRepositoriesValid = signal<boolean>(true);
    private readonly theiaEnabled = signal(false);
    protected readonly onlineIdeAvailable = computed(() => !this.isExamMode() && this.theiaEnabled());
    readonly plagiarismEnabled = signal(false);
    readonly metisEnabled = signal(false);
    /**
     * Whether the sandbox card is shown in the advanced mode: only when an existing exercise is edited by an editor or instructor of its course, and the sandbox module
     * is enabled. Creating an exercise uses the template's setup and an import keeps the setup of its source; the card changes it afterwards.
     */
    readonly sandboxCardAvailable = signal(false);

    // Additional options for import
    // This is a wrapper to allow modifications from the other subcomponents
    public readonly importOptions: ImportOptions = {
        recreateBuildPlans: false,
        setTestCaseVisibilityToAfterDueDate: true,
    };
    public originalStaticCodeAnalysisEnabled: boolean | undefined;

    public projectTypes?: ProjectType[] = [];
    // flag describing if the template and solution projects should include a dependency
    public withDependenciesValue = false;

    public modePickerOptions?: ModePickerOption<ProjectType>[] = [];

    constructor() {
        afterEveryRender(() => this.revealInvalidSettings());
        this.generationActivity.connect({ exerciseId: this.generationExerciseId, refreshingEditor: this.generationReloading });
        this.generationActivity.generationCompleted.pipe(takeUntilDestroyed()).subscribe((event) => {
            if (event.liveExerciseChanged !== false) this.refreshAfterGeneration();
        });
        this.generationActivity.generationReverted.pipe(takeUntilDestroyed()).subscribe(() => this.refreshAfterGeneration());
        this.generationActivity.exerciseContentsInvalidated.pipe(takeUntilDestroyed()).subscribe(() => this.refreshAfterGeneration());
    }

    /**
     * Updates the name of the editedAuxiliaryRepository.
     *
     * @param editedAuxiliaryRepository
     */
    updateRepositoryName(editedAuxiliaryRepository: AuxiliaryRepository) {
        return (newValue: string) => {
            editedAuxiliaryRepository.name = newValue;
            this.refreshAuxiliaryRepositoryChecks();
            return editedAuxiliaryRepository.name;
        };
    }

    /**
     * Updates the checkoutDirectory name of the editedAuxiliaryRepository.
     *
     * @param editedAuxiliaryRepository
     */
    updateCheckoutDirectory(editedAuxiliaryRepository: AuxiliaryRepository) {
        return (newValue: string) => {
            editedAuxiliaryRepository.checkoutDirectory = newValue;
            this.refreshAuxiliaryRepositoryChecks();
            return editedAuxiliaryRepository.checkoutDirectory;
        };
    }

    /**
     * Refreshes auxiliary variables for auxiliary repository checks. Those variables are
     * used in the template to display warnings.
     */
    refreshAuxiliaryRepositoryChecks() {
        if (!this.programmingExercise?.auxiliaryRepositories) {
            return;
        }

        let legalNameAndDirs = false;
        // Check that there are no duplicate names.
        const names = new Set<string | undefined>();
        const auxReposWithName = this.programmingExercise.auxiliaryRepositories?.filter((auxiliaryRepository) => auxiliaryRepository.name);
        auxReposWithName?.forEach((auxiliaryRepository) => {
            names.add(auxiliaryRepository.name);
            legalNameAndDirs ||= !this.invalidRepositoryNamePattern.test(auxiliaryRepository.name!);
        });
        this.auxiliaryRepositoryDuplicateNames = names.size !== auxReposWithName?.length;

        // Check that there are no duplicate checkout directories
        const directories = new Set<string | undefined>();
        const auxReposWithDirectory = this.programmingExercise.auxiliaryRepositories.filter((auxiliaryRepository) => auxiliaryRepository.checkoutDirectory);
        auxReposWithDirectory.forEach((auxiliaryRepository) => {
            directories.add(auxiliaryRepository.checkoutDirectory);
            legalNameAndDirs ||= !this.invalidDirectoryNamePattern.test(auxiliaryRepository.checkoutDirectory!);
        });
        this.auxiliaryRepositoryDuplicateDirectories = directories.size !== auxReposWithDirectory.length;

        // Check that there are no empty/incorrect repository names and directories
        this.auxiliaryRepositoryNamedCorrectly = this.programmingExercise.auxiliaryRepositories.length === auxReposWithName?.length && !legalNameAndDirs;

        // Combining auxiliary variables to one to keep the template readable
        this.auxiliaryRepositoriesValid.set(this.auxiliaryRepositoryNamedCorrectly && !this.auxiliaryRepositoryDuplicateNames && !this.auxiliaryRepositoryDuplicateDirectories);
    }

    /**
     * Will also trigger loading the corresponding programming exercise language template.
     *
     * @param language to change to.
     */
    set selectedProgrammingLanguage(language: ProgrammingLanguage) {
        const languageChanged = this.selectedProgrammingLanguageValue !== language;
        this.selectedProgrammingLanguageValue = language;

        const programmingLanguageFeature = this.programmingLanguageFeatureService.getProgrammingLanguageFeature(language)!;
        this.packageNameRequired = programmingLanguageFeature?.packageNameRequired;
        this.staticCodeAnalysisAllowed = programmingLanguageFeature.staticCodeAnalysis;
        this.checkoutSolutionRepositoryAllowed = programmingLanguageFeature.checkoutSolutionRepositoryAllowed;
        this.sequentialTestRunsAllowed = programmingLanguageFeature.sequentialTestRuns;
        this.auxiliaryRepositoriesSupported = programmingLanguageFeature.auxiliaryRepositoriesSupported;
        // filter out MAVEN_MAVEN and GRADLE_GRADLE because they are not directly selectable but only via a checkbox
        this.projectTypes = programmingLanguageFeature.projectTypes?.filter((projectType) => projectType !== ProjectType.MAVEN_MAVEN && projectType !== ProjectType.GRADLE_GRADLE);
        this.modePickerOptions = this.projectTypes?.map((projectType) => ({
            value: projectType,
            labelKey: 'artemisApp.programmingExercise.projectTypes.' + projectType.toString(),
        }));

        if (languageChanged) {
            this.resetBuildOptionSelections();
            // Reset project type when changing programming language as not all programming languages support (the same) project types
            this.programmingExercise.projectType = this.projectTypes?.[0];
            this.selectedProjectTypeValue = this.projectTypes?.[0];
            this.withDependenciesValue = false;
            if (this.programmingExercise.buildConfig) {
                this.programmingExercise.buildConfig.buildPlanConfiguration = undefined;
                this.resetCheckoutPaths();
                // The image of the online IDE belongs to the previous language as well. The Participation section selects the first one of the new language.
                this.programmingExercise.buildConfig.theiaImage = undefined;
            } else {
                this.programmingExercise.buildConfig = new ProgrammingExerciseBuildConfig();
            }
        }

        // If we switch to another language which does not support static code analysis we need to reset options related to static code analysis
        if (!this.staticCodeAnalysisAllowed) {
            this.programmingExercise.staticCodeAnalysisEnabled = false;
            this.programmingExercise.maxStaticCodeAnalysisPenalty = undefined;
        }

        if (!this.sequentialTestRunsAllowed) {
            this.programmingExercise.buildConfig!.sequentialTestRuns = false;
        }

        if ((languageChanged || this.formType === 'create') && (language === ProgrammingLanguage.HASKELL || language === ProgrammingLanguage.OCAML)) {
            // Instructors typically test against the example solution for Haskell and OCAML exercises.
            // If supported by the current CI configuration, this line activates the option per default. An existing exercise keeps its own choice.
            this.programmingExercise.buildConfig!.checkoutSolutionRepository = this.checkoutSolutionRepositoryAllowed;
        }
        if (!this.checkoutSolutionRepositoryAllowed) {
            this.programmingExercise.buildConfig!.checkoutSolutionRepository = false;
        }

        // Only load problem statement template when creating a new exercise and not when importing an existing exercise
        if (this.programmingExercise.id === undefined && !(this.isImportFromFile || this.isExternalImport)) {
            this.loadProgrammingLanguageTemplate(language);
            // Rerender the instructions as the template has changed.
            this.rerenderSubject.next();
        }
    }

    get selectedProgrammingLanguage() {
        return this.selectedProgrammingLanguageValue;
    }

    /**
     * Will also trigger loading the corresponding project type template.
     *
     * @param type to change to.
     */
    set selectedProjectType(type: ProjectType) {
        // update the (selected) project type
        this.updateProjectTypeSettings(type);

        // Only load problem statement template when creating a new exercise and not when importing an existing exercise
        if (this.programmingExercise.id === undefined && !(this.isImportFromFile || this.isExternalImport)) {
            this.loadProgrammingLanguageTemplate(this.programmingExercise.programmingLanguage!);
            // Rerender the instructions as the template has changed.
            this.rerenderSubject.next();
        }
    }

    get selectedProjectType(): ProjectType | undefined {
        return this.selectedProjectTypeValue;
    }

    private updateProjectTypeSettings(type: ProjectType) {
        if (ProjectType.XCODE === type) {
            // Disable Online Editor
            this.programmingExercise.allowOnlineEditor = false;
        } else if (ProjectType.FACT === type) {
            // Disallow SCA for C (FACT)
            this.disableStaticCodeAnalysis();
        }

        // update the project types for java programming exercises according to whether dependencies should be included
        if (this.programmingExercise.programmingLanguage === ProgrammingLanguage.JAVA) {
            const programmingLanguageFeature = this.programmingLanguageFeatureService.getProgrammingLanguageFeature(ProgrammingLanguage.JAVA)!;
            if (type == ProjectType.MAVEN_BLACKBOX) {
                this.selectedProjectTypeValue = ProjectType.MAVEN_BLACKBOX;
                this.programmingExercise.projectType = ProjectType.MAVEN_BLACKBOX;
                this.sequentialTestRunsAllowed = false;
            } else if (type === ProjectType.PLAIN_MAVEN || type === ProjectType.MAVEN_MAVEN) {
                this.selectedProjectTypeValue = ProjectType.PLAIN_MAVEN;
                this.sequentialTestRunsAllowed = programmingLanguageFeature.sequentialTestRuns;
                if (this.withDependenciesValue) {
                    this.programmingExercise.projectType = ProjectType.MAVEN_MAVEN;
                } else {
                    this.programmingExercise.projectType = ProjectType.PLAIN_MAVEN;
                }
            } else {
                this.selectedProjectTypeValue = ProjectType.PLAIN_GRADLE;
                this.sequentialTestRunsAllowed = programmingLanguageFeature.sequentialTestRuns;
                if (this.withDependenciesValue) {
                    this.programmingExercise.projectType = ProjectType.GRADLE_GRADLE;
                } else {
                    this.programmingExercise.projectType = ProjectType.PLAIN_GRADLE;
                }
            }
        } else {
            this.selectedProjectTypeValue = type;
            this.programmingExercise.projectType = type;
        }

        // The imported build options belong to the imported repositories and are locked, so they must survive setting the imported project type
        if (!(this.isImportFromFile || this.isExternalImport)) {
            this.resetBuildOptionSelections();
        }
    }

    /**
     * Only applies to Java programming exercises.
     * Will also trigger loading the corresponding project type template.
     * @param withDependencies whether the project should include a dependency
     */
    set withDependencies(withDependencies: boolean) {
        this.withDependenciesValue = withDependencies;
        this.selectedProjectType = this.programmingExercise.projectType!;
    }

    get withDependencies() {
        return this.withDependenciesValue;
    }

    private disableStaticCodeAnalysis() {
        this.programmingExercise.staticCodeAnalysisEnabled = false;
        this.programmingExercise.maxStaticCodeAnalysisPenalty = undefined;
    }

    private resetBuildOptionSelections() {
        this.programmingExercise.staticCodeAnalysisEnabled = false;
        this.programmingExercise.maxStaticCodeAnalysisPenalty = undefined;
        if (this.programmingExercise.buildConfig) {
            this.programmingExercise.buildConfig.sequentialTestRuns = false;
        }
    }

    /**
     * Sets the values for the creation/update of a programming exercise
     */
    ngOnInit() {
        this.activatedRoute.data
            .pipe(
                tap(({ programmingExercise, externalImport }) => {
                    this.isSaving.set(false);
                    this.notificationText = undefined;
                    this.externalImport.set(externalImport);
                    this.programmingExercise = this.externalImport()?.exercise ?? programmingExercise;
                    this.backupExercise = deepClone(this.programmingExercise);
                    this.selectedProgrammingLanguageValue = this.programmingExercise.programmingLanguage!;
                    if (this.programmingExercise.projectType === ProjectType.MAVEN_MAVEN) {
                        this.selectedProjectTypeValue = ProjectType.PLAIN_MAVEN;
                    } else if (this.programmingExercise.projectType === ProjectType.GRADLE_GRADLE) {
                        this.selectedProjectTypeValue = ProjectType.PLAIN_GRADLE;
                    } else {
                        this.selectedProjectTypeValue = this.programmingExercise.projectType!;
                    }
                }),
                switchMap(() => this.activatedRoute.url),
                tap((segments) => {
                    this.isImportFromExistingExercise = segments.some((segment) => segment.path === 'import');
                    this.isImportFromFile = segments.some((segment) => segment.path === 'import-from-file');
                    this.isEdit = segments.some((segment) => segment.path === 'edit');
                    this.isCreate = segments.some((segment) => segment.path === 'new');
                }),
                switchMap(() => this.activatedRoute.params),
                tap((params) => {
                    if (this.isImportFromFile) {
                        this.prepareImportedExercise(history.state.programmingExerciseForImportFromFile);
                    }
                    const externalImport = this.externalImport();
                    if (externalImport) {
                        this.prepareImportedExercise(externalImport.exercise);
                    }
                    if (this.isImportFromExistingExercise) {
                        this.createProgrammingExerciseForImport(params);
                    } else {
                        if (params['courseId'] && params['examId'] && params['exerciseGroupId']) {
                            this.isExamMode.set(true);
                            this.exerciseGroupService.find(params['courseId'], params['examId'], params['exerciseGroupId']).subscribe((exerciseGroup) => {
                                this.programmingExercise.exerciseGroup = exerciseGroup;
                                this.changeDetector.markForCheck();
                                this.selectDefaultLanguage(this.programmingExercise.exerciseGroup.exam?.course?.defaultProgrammingLanguage);
                                this.showCourseInSections();
                            });
                            // we need the course id  to make the request to the server if it's an import from file
                            if (this.isImportFromFile || this.isExternalImport) {
                                this.courseId.set(Number(params['courseId']));
                                this.loadCourseExerciseCategories(params['courseId']);
                            }
                        } else if (params['courseId']) {
                            this.courseId.set(Number(params['courseId']));
                            this.isExamMode.set(false);
                            this.courseService.findForManagement(this.courseId()).subscribe((res) => {
                                this.programmingExercise.course = res.body!;
                                this.changeDetector.markForCheck();
                                this.selectDefaultLanguage(this.programmingExercise.course.defaultProgrammingLanguage);
                                this.showCourseInSections();
                                this.exerciseCategories = this.programmingExercise.categories || [];

                                this.loadCourseExerciseCategories(this.programmingExercise.course.id);
                            });
                        }
                    }
                    if (this.importing() && this.isExamMode()) {
                        this.programmingExercise.mode = ExerciseMode.INDIVIDUAL;
                        this.programmingExercise.teamAssignmentConfig = undefined;
                        this.programmingExercise.allowOnlineIde = false;
                        if (this.programmingExercise.includedInOverallScore === IncludedInOverallScore.NOT_INCLUDED) {
                            this.programmingExercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
                        }
                    }
                }),
            )
            .subscribe(() => {
                this.setupMetadataSync();
                this.updateSandboxCardAvailability();
            });

        // If an exercise is created, load our readme template so the problemStatement is not empty
        this.selectedProgrammingLanguage = this.programmingExercise.programmingLanguage!;
        // Select the correct pattern
        this.setPackageNamePattern(this.selectedProgrammingLanguage);

        // Checks if the current environment is production
        this.inProductionEnvironment = this.profileService.isProduction();
        if (this.profileService.isProfileActive(PROFILE_LOCALCI)) {
            this.isLocalCIEnabled = true;
        }
        this.theiaEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_THEIA));
        this.plagiarismEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_PLAGIARISM));
        this.metisEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_METIS));
        this.defineSupportedProgrammingLanguages();
    }

    ngOnDestroy() {
        this.templateSubscription?.unsubscribe();
        this.confirmationService.close('hyperionSettingsReloadConfirmation');
        this.metadataSyncService.destroy();
        this.exerciseEditorSyncService.disconnect();
    }

    private updateSandboxCardAvailability(): void {
        this.sandboxCardAvailable.set(
            this.isEdit &&
                this.formType === 'edit' &&
                this.profileService.isModuleFeatureActive(MODULE_FEATURE_SANDBOX) &&
                this.accountService.isAtLeastEditorForExercise(this.programmingExercise),
        );
    }

    private setupMetadataSync(): void {
        // Pin to the persisted configuration: changing the form's language must not turn off save protection.
        this.generationExerciseId.set(
            this.isEdit &&
                !this.importing() &&
                usesCanonicalProblemStatementSync(this.backupExercise, this.profileService.isModuleFeatureActive(MODULE_FEATURE_HYPERION_EXERCISE_GENERATION))
                ? this.backupExercise.id
                : undefined,
        );
        if (!this.isEdit || this.formType !== 'edit' || !this.programmingExercise.id) {
            return;
        }
        this.ensureExerciseCategoriesReference();
        this.exerciseEditorSyncService.connect(this.programmingExercise.id);
        this.metadataSyncService.initialize({
            exerciseId: this.programmingExercise.id,
            exerciseType: this.programmingExercise.type ?? ExerciseType.PROGRAMMING,
            getCurrentExercise: () => this.programmingExercise,
            setCurrentExercise: (exercise) => {
                const updated = cloneWith(new ProgrammingExercise(undefined, undefined), exercise);
                // Re-seed the selector's linked signal and keep its separate creation-config binding in sync.
                updated.categories = [...(exercise.categories ?? [])];
                this.exerciseCategories = updated.categories;
                this.programmingExercise = updated;
            },
            getBaselineExercise: () => this.backupExercise,
            setBaselineExercise: (exercise) => (this.backupExercise = exercise),
        });
    }

    /**
     * Whether the Metis comprehension check section is part of the form: only in the detailed mode of a course exercise
     * and only when the Metis module is active on this instance. The template shows the section under the same condition.
     * The section writes the configuration of the exercise it edits, so it needs an exercise with an id of its own: it is
     * shown when editing, not when creating or importing (an import would otherwise write the source exercise's
     * configuration). Team exercises never get a check, so the server refuses to enable it for them.
     */
    isMetisSectionDisplayed(): boolean {
        return this.isEditFieldDisplayedRecord().metisCheck && !this.isExamMode() && this.metisEnabled() && this.isEdit && this.programmingExercise.mode !== ExerciseMode.TEAM;
    }

    /**
     * Depending on the build environment not all project types might be supported. Per default the project type is currently set to {@link ProjectType.GRADLE_GRADLE}.
     * This is also the case, even if {@link ProjectType.GRADLE_GRADLE} is not supported by the build environment.
     *
     * This method is called to ensure that a valid project type is selected from the simple mode, if the project type cannot be determined automatically, an error message is
     * displayed to the user that indicates that the advanced mode should be used to define the project type.
     */
    private determineProjectTypeIfNotSelectedAndInSimpleMode() {
        if (this.isSimpleMode() && this.isCreate && this.projectTypes) {
            const selectedProjectType = this.programmingExercise.projectType;
            // Not this.projectTypes, which lacks the types with an example dependency
            const supportedProjectTypes = this.programmingLanguageFeatureService.getProgrammingLanguageFeature(this.programmingExercise.programmingLanguage!)?.projectTypes;
            const isInvalidProjectTypeSelected = selectedProjectType === undefined || !supportedProjectTypes?.includes(selectedProjectType);
            if (isInvalidProjectTypeSelected) {
                if (this.projectTypes.includes(ProjectType.PLAIN_GRADLE)) {
                    this.programmingExercise.projectType = ProjectType.PLAIN_GRADLE;
                } else if (this.projectTypes.includes(ProjectType.PLAIN_MAVEN)) {
                    this.programmingExercise.projectType = ProjectType.PLAIN_MAVEN;
                } else {
                    this.alertService.addErrorAlert('Could not automatically determine project type', 'artemisApp.exercise.errors.projectTypeCouldNotBeDetermined');
                }
            }
        }
    }

    private defineSupportedProgrammingLanguages() {
        this.supportedLanguages = [];

        for (const programmingLanguage of Object.values(ProgrammingLanguage)) {
            if (this.programmingLanguageFeatureService.supportsProgrammingLanguage(programmingLanguage)) {
                this.supportedLanguages.push(programmingLanguage);
            }
        }
    }

    private loadCourseExerciseCategories(courseId?: number) {
        loadCourseExerciseCategories(courseId, this.courseService, this.exerciseService, this.alertService).subscribe((existingCategories) => {
            this.existingCategories = existingCategories;
        });
    }

    /**
     * Ensures that {@link exerciseCategories} and {@link programmingExercise.categories} reference the same array.
     * This is required for metadata sync: the category handler modifies the array in-place,
     * so both references must point to the same object for changes to propagate correctly.
     */
    private ensureExerciseCategoriesReference() {
        this.exerciseCategories = this.programmingExercise.categories ?? this.exerciseCategories;
        this.programmingExercise.categories = this.exerciseCategories;
    }

    /**
     * Setups the programming exercise for import. The route determine whether the new exercise will be imported as an exam
     * or a normal exercise.
     *
     * @param params given by ActivatedRoute
     */
    private createProgrammingExerciseForImport(params: Params) {
        this.isImportFromExistingExercise = true;
        this.originalStaticCodeAnalysisEnabled = this.programmingExercise.staticCodeAnalysisEnabled;
        // The source exercise is injected via the Resolver. The route parameters determine the target exerciseGroup or course
        const courseId = params['courseId'];
        this.courseId.set(courseId);
        if (courseId && params['examId'] && params['exerciseGroupId']) {
            this.exerciseGroupService.find(params['courseId'], params['examId'], params['exerciseGroupId']).subscribe((exerciseGroup) => {
                this.programmingExercise.exerciseGroup = exerciseGroup;
                this.changeDetector.markForCheck();
                // Set course to undefined if a normal exercise is imported
                this.programmingExercise.course = undefined;
                this.showCourseInSections();
            });
            this.isExamMode.set(true);
            this.importOptions.setTestCaseVisibilityToAfterDueDate = true;
        } else if (courseId) {
            this.courseService.findForManagement(courseId).subscribe((res) => {
                this.programmingExercise.course = res.body!;
                this.changeDetector.markForCheck();
                // Set exerciseGroup to undefined if an exam exercise is imported
                this.programmingExercise.exerciseGroup = undefined;
                this.showCourseInSections();
                this.ensureExerciseCategoriesReference();
            });
            this.isExamMode.set(false);
            this.importOptions.setTestCaseVisibilityToAfterDueDate = false;

            // Sync categories
            this.exerciseCategories = this.programmingExercise.categories ?? [];
        }
        this.loadCourseExerciseCategories(courseId);
        resetProgrammingForImport(this.programmingExercise);

        this.programmingExercise.projectKey = undefined;
        if (this.programmingExercise.submissionPolicy) {
            this.programmingExercise.submissionPolicy.id = undefined;
        }
    }

    /**
     * Return to the exercise overview page
     */
    previousState() {
        this.navigationUtilService.navigateBackFromExerciseUpdate(this.programmingExercise);
    }

    /**
     * Updates the categories
     * @param categories which should be set
     */
    updateCategories(categories: ExerciseCategory[]) {
        this.programmingExercise.categories = categories;
        this.exerciseCategories = categories;
    }

    save() {
        this.saveWithModalCheck(
            () => this.saveExercise(),
            (reference) => {
                const requestOptions = { deleteFeedback: reference.componentInstance.deleteFeedback() };
                if (this.saveBlocked()) return;
                this.revalidateGenerationContents().subscribe((valid) => {
                    if (valid && !this.saveBlocked())
                        this.updateStoredExercise(() => this.programmingExerciseService.reevaluateAndUpdate(this.programmingExercise, requestOptions));
                });
            },
        );
    }

    private saveWithModalCheck(
        onConfirmed: () => void,
        onReEvaluated: (reference: Awaited<ReturnType<ExerciseUpdateWarningService['checkExerciseBeforeUpdate']>>) => void = () => onConfirmed(),
    ) {
        if (this.isSaving() || this.saveBlocked()) {
            return;
        }
        // The footer checked the previous text if the user clicked Save immediately after typing.
        this.flushPendingStatement();
        if (this.validateProblemStatementLength().length || this.exerciseGradingComponent()?.prepareForSave() === false) {
            return;
        }
        const preUpdateModalRef = this.popupService.checkExerciseBeforeUpdate(this.programmingExercise, this.backupExercise, this.isExamMode());
        this.determineProjectTypeIfNotSelectedAndInSimpleMode();

        if (!this.modalService.hasOpenDialogs()) {
            onConfirmed();
            return;
        }

        void preUpdateModalRef.then((reference) => {
            reference.componentInstance.confirmed.subscribe(() => onConfirmed());
            reference.componentInstance.reEvaluated.subscribe(() => onReEvaluated(reference));
        });
    }

    saveExercise() {
        if (this.saveBlocked()) return;
        this.revalidateGenerationContents().subscribe((valid) => {
            if (valid && !this.saveBlocked()) this.persistExercise();
        });
    }

    private persistExercise() {
        if (this.programmingExercise.buildConfig?.timeoutSeconds && this.programmingExercise.buildConfig?.timeoutSeconds < 1) {
            this.programmingExercise.buildConfig.timeoutSeconds = 0;
        }

        // If the programming exercise has a submission policy with a NONE type, the policy is removed altogether
        if (this.programmingExercise.submissionPolicy && this.programmingExercise.submissionPolicy.type === SubmissionPolicyType.NONE) {
            this.programmingExercise.submissionPolicy = undefined;
        }

        Exercise.sanitize(this.programmingExercise);

        this.isSaving.set(true);

        /*
         If properties for an auxiliary repository were edited, the changes have to be done manually in the VCS and CIS.
         Creating or deleting new auxiliary repositories works automatically and does not throw a warning.
         We check that by verifying all "current" repositories with an ID (meaning they are not new) with their backup.
         */
        const changedAuxiliaryRepositoryProperties = this.programmingExercise.auxiliaryRepositories?.some((auxRepo) => {
            // Ignore new auxiliary repositories
            if (!auxRepo.id) return false;

            // Verify unchanged properties for all existing auxiliary repositories
            return this.backupExercise?.auxiliaryRepositories?.some((backupAuxRepo) => {
                return backupAuxRepo.id === auxRepo.id && (backupAuxRepo.name !== auxRepo.name || backupAuxRepo.checkoutDirectory !== auxRepo.checkoutDirectory);
            });
        });
        if (changedAuxiliaryRepositoryProperties && this.programmingExercise.id) {
            this.alertService.addAlert({
                type: AlertType.WARNING,
                message: 'artemisApp.programmingExercise.auxiliaryRepository.editedWarning',
            });
        }
        const externalImport = this.externalImport();
        if (this.isImportFromFile) {
            this.subscribeToSaveResponse(this.programmingExerciseService.importFromFile(this.programmingExercise, this.courseId()));
        } else if (externalImport) {
            this.subscribeToSaveResponse(externalImport.save(this.programmingExercise, this.courseId()));
        } else if (this.isImportFromExistingExercise) {
            this.subscribeToSaveResponse(this.programmingExerciseService.importExercise(this.programmingExercise, this.importOptions));
        } else if (this.programmingExercise.id !== undefined) {
            const requestOptions: { notificationText?: string } = {};
            if (this.notificationText) {
                requestOptions.notificationText = this.notificationText;
            }
            this.updateStoredExercise(() => this.programmingExerciseService.update(this.programmingExercise, requestOptions));
        } else {
            this.subscribeToSaveResponse(this.programmingExerciseService.automaticSetup(this.programmingExercise));
        }
    }

    private refreshAfterGeneration(): void {
        if (this.generationExerciseId() === undefined) return;
        this.generationRefreshRequired.set(true);
        this.revalidateGenerationContents(true).subscribe();
    }

    private revalidateGenerationContents(refresh = false): Observable<boolean> {
        return defer(() => {
            const exerciseId = this.generationExerciseId();
            if (exerciseId === undefined) return of(true);
            if (!refresh && this.generationSaveBlocked()) return of(false);
            const sequence = ++this.generationRefreshSequence;
            this.generationRefreshPending.set(true);
            return this.programmingExerciseService.find(exerciseId, true).pipe(
                take(1),
                takeUntilDestroyed(this.destroyRef),
                map((response) => {
                    if (sequence !== this.generationRefreshSequence || this.generationExerciseId() !== exerciseId) return false;
                    if (!response.body) throw new Error('The saved exercise could not be loaded');
                    this.generationRefreshPending.set(false);
                    if (!this.editableSettingsDiffer(response.body, this.backupExercise)) {
                        this.generationRefreshRequired.set(false);
                        return !this.generationSaveBlocked();
                    }
                    this.generationRefreshRequired.set(true);
                    if (refresh && !this.hasLocalSettingsChanges()) this.reloadSettings();
                    return false;
                }),
                catchError(() => {
                    if (sequence === this.generationRefreshSequence && this.generationExerciseId() === exerciseId) {
                        this.generationRefreshRequired.set(true);
                    }
                    return of(false);
                }),
                finalize(() => {
                    if (sequence === this.generationRefreshSequence) this.generationRefreshPending.set(false);
                }),
            );
        });
    }

    private hasLocalSettingsChanges(): boolean {
        return (
            !this.backupExercise ||
            this.editableSettingsDiffer(this.programmingExercise, this.backupExercise) ||
            !!this.settingsForm()?.dirty ||
            !!this.exerciseProblemComponent()?.editableInstructions()?.unsavedChangesValue()
        );
    }

    protected reloadSavedSettings(): void {
        const exerciseId = this.generationExerciseId();
        const sequence = this.generationRefreshSequence;
        if (exerciseId === undefined || !this.generationRefreshRequired() || this.generationReloading()) return;
        this.confirmationService.confirm({
            key: 'hyperionSettingsReloadConfirmation',
            header: this.translateService.instant('artemisApp.hyperion.generationActivity.reloadSavedExerciseConfirmHeader'),
            message: this.translateService.instant('artemisApp.hyperion.generationActivity.reloadSavedExerciseConfirmMessage'),
            acceptLabel: this.translateService.instant('artemisApp.hyperion.generationActivity.reloadSavedExercise'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptSeverity: 'danger',
            accept: () => {
                if (this.generationExerciseId() === exerciseId && this.generationRefreshSequence === sequence && this.generationRefreshRequired()) this.reloadSettings();
            },
        });
    }

    private reloadSettings(): void {
        this.generationReloading.set(true);
        this.settingsForm()?.form.markAsPristine();
        window.location.reload();
    }

    /**
     * Saves the exercise once archived repositories that a changed due date makes writable again are restored. Exam exercises are not archived this way and need no restore.
     * @param save starts the request that saves the exercise
     */
    private afterReopeningRepositories(save: () => Observable<HttpResponse<ProgrammingExercise>>): Observable<HttpResponse<ProgrammingExercise>> {
        const exercise = this.programmingExercise;
        const newDueDate = exercise.dueDate;
        const oldDueDate = this.backupExercise?.dueDate;
        const dueDateChanged = !!newDueDate !== !!oldDueDate || (!!newDueDate && !dayjs(newDueDate).isSame(dayjs(oldDueDate)));
        if (exercise.id === undefined || this.isExamMode() || !dueDateChanged) {
            return save();
        }
        return this.repositoryReopenService.prepareExerciseDueDate(exercise.id, newDueDate, this.destroyRef).pipe(
            switchMap((ready) => {
                if (this.programmingExercise.id !== exercise.id) return EMPTY;
                if (!ready) {
                    // The instructor declined to restore the repositories, so nothing is saved.
                    this.isSaving.set(false);
                    return EMPTY;
                }
                if (this.saveBlocked()) {
                    // The exercise was generated while the prompt was open, saving now would send the state from before
                    this.isSaving.set(false);
                    return EMPTY;
                }
                return save();
            }),
        );
    }

    /**
     * Saves an existing exercise. The server keeps the stored statement if the update has none, because an editor that is not synchronized yet looks empty.
     * If the user emptied the statement, a second request therefore stores that, and the form stays open until both have succeeded.
     */
    private updateStoredExercise(save: () => Observable<HttpResponse<ProgrammingExercise>>): void {
        const update = this.afterReopeningRepositories(save);
        const isStatementEmptied = !!this.backupExercise.problemStatement?.trim() && !this.programmingExercise.problemStatement?.trim();
        this.subscribeToSaveResponse(isStatementEmptied ? update.pipe(switchMap((response) => this.emptyStoredStatement(response))) : update);
    }

    private emptyStoredStatement(updateResponse: HttpResponse<ProgrammingExercise>): Observable<HttpResponse<ProgrammingExercise>> {
        // The router can reuse this form for another exercise while the first request is in flight.
        const updated = updateResponse.body!;
        return this.programmingExerciseService.updateProblemStatement(updated.id!, undefined).pipe(
            tap(() => (updated.problemStatement = undefined)),
            map(() => updateResponse),
            catchError(() => this.adoptStoredSettings(updated)),
        );
    }

    private isCurrentExercise(exerciseId: number | undefined): boolean {
        return !this.destroyRef.destroyed && this.programmingExercise.id === exerciseId;
    }

    /** Only the settings were stored: they become the baseline of the next attempt, which must neither create a repository twice nor notify the students again. */
    private adoptStoredSettings(updated: ProgrammingExercise): Observable<never> {
        const exerciseId = updated.id!;
        if (!this.isCurrentExercise(exerciseId)) return EMPTY;
        // Loaded as when the form was opened, because the response of an update does not have to contain every relation that is compared.
        const loaded = this.isExamMode() ? this.programmingExerciseService.findForExam(exerciseId, true) : this.programmingExerciseService.find(exerciseId, true);
        return loaded.pipe(
            map((response) => response.body ?? updated),
            catchError(() => of(updated)),
            tap((stored) => {
                if (!this.isCurrentExercise(exerciseId)) return;
                this.backupExercise = deepClone(stored);
                this.programmingExercise.auxiliaryRepositories?.forEach((repository) => {
                    repository.id ??= stored.auxiliaryRepositories?.find((storedRepository) => storedRepository.name === repository.name)?.id;
                });
                this.notificationText = undefined;
                this.alertService.error('artemisApp.programmingExercise.problemStatementCouldNotBeUpdated');
                this.isSaving.set(false);
            }),
            switchMap(() => EMPTY),
        );
    }

    private subscribeToSaveResponse(result: Observable<HttpResponse<ProgrammingExercise>>) {
        const exerciseId = this.programmingExercise.id;
        const acknowledgeCanonicalSave = this.exerciseProblemComponent()?.editableInstructions()?.createCanonicalSaveAcknowledgement();
        result.subscribe({
            next: (response: HttpResponse<ProgrammingExercise>) => {
                if (!this.isCurrentExercise(exerciseId)) return;
                acknowledgeCanonicalSave?.(response.body?.problemStatement);
                this.onSaveSuccess(response.body!);
            },
            error: (error: HttpErrorResponse) => {
                if (this.isCurrentExercise(exerciseId)) this.onSaveError(error);
            },
        });
    }

    private onSaveSuccess(exercise: ProgrammingExercise) {
        this.isSaving.set(false);

        if (this.goBackAfterSaving) {
            this.navigationUtilService.navigateBack();

            return;
        }

        this.navigationUtilService.navigateForwardFromExerciseUpdateOrCreation(exercise);
        this.calendarService.reloadEvents();
    }

    private onSaveError(error: HttpErrorResponse) {
        let errorMessage;
        let disableTranslation;
        // Workaround for conflict error, since conflict errors do not have the 'X-artemisApp-alert' header
        if (error.error?.errorKey === 'branchRegexNotSupported') {
            if (this.alertService.showsHttpErrorAlert(error)) {
                // The global HTTP error handler already shows this rejection, so it is not shown a second time.
                this.isSaving.set(false);
                window.scrollTo(0, 0);
                return;
            }
            errorMessage = this.translationBasePath + 'buildConfig.branchRegexNotSupported';
            disableTranslation = false;
        } else if (error.status === 409 && error.error && error.error['X-artemisApp-error'] === 'error.sourceExerciseInconsistent') {
            errorMessage = 'artemisApp.consistencyCheck.error.programmingExerciseImportFailed';
            disableTranslation = false;
        } else {
            errorMessage = error.headers.get('X-artemisApp-alert')!;
            disableTranslation = true;
        }
        this.alertService.addAlert({
            type: AlertType.DANGER,
            message: errorMessage,
            disableTranslation: disableTranslation,
        });
        this.isSaving.set(false);
        window.scrollTo(0, 0);
    }

    /**
     * When setting the programming language, a change guard is triggered.
     * This is because we want to reload the instructions template for a different language, but don't want the user to lose unsaved changes.
     * If the user cancels the language will not be changed.
     *
     * @param language to switch to.
     */
    onProgrammingLanguageChange(language: ProgrammingLanguage) {
        // Choosing the language that is already selected changes nothing. Running the setter again would reset the
        // options that depend on the language and reload the problem statement template.
        if (language === this.selectedProgrammingLanguage) {
            return language;
        }
        if (!this.mayReplaceStatement('unsavedChangesLanguageChange')) {
            return this.selectedProgrammingLanguage;
        }
        this.languageChosen = true;
        // Select the correct pattern
        this.setPackageNamePattern(language);
        this.selectedProgrammingLanguage = language;
        return language;
    }

    /**
     * A new language or project type loads another template into the statement. The user is only asked when that would
     * delete something.
     */
    private mayReplaceStatement(questionKey: string): boolean {
        return !this.hasStatementWork() || window.confirm(this.translateService.instant(this.translationBasePath + questionKey));
    }

    /** Apply edits still waiting for Monaco's change event before saving or replacing the statement. */
    private flushPendingStatement(): void {
        this.exerciseProblemComponent()?.editableInstructions()?.markdownEditorMonaco()?.flushPendingTextChange();
    }

    /**
     * Whether the statement differs from the template or a suggestion for it is under review. While a template is loading
     * the user has already agreed to replace the statement.
     */
    private hasStatementWork(): boolean {
        if (!this.problemStatementLoaded()) return false;
        this.flushPendingStatement();
        const edited = !isTemplateOrEmpty(this.programmingExercise.problemStatement, this.loadedTemplate, true);
        return edited || !!this.exerciseProblemComponent()?.showDiff();
    }

    /**
     * Shows the sections the course or exam of a new or imported exercise, because it can arrive after the form.
     * It is set on the same exercise object, which the sections would not notice. An imported exercise has the id of its source.
     */
    private showCourseInSections() {
        if (this.formType !== 'edit') {
            this.programmingExercise = deepClone(this.programmingExercise);
        }
    }

    /** Selects the default language of the course for a new exercise, unless the user already started to work. An imported exercise keeps its language. */
    private selectDefaultLanguage(language: ProgrammingLanguage | undefined) {
        if (this.formType === 'create' && language && language !== this.selectedProgrammingLanguage && !this.languageChosen && !this.hasStatementWork()) {
            this.setPackageNamePattern(language);
            this.selectedProgrammingLanguage = language;
        }
    }

    /**
     * Sets the regex pattern for the package name for the selected programming language.
     *
     * @param language to choose from
     * @param useBlackboxPattern whether to allow points in the regex
     */
    setPackageNamePattern(language: ProgrammingLanguage, useBlackboxPattern = false) {
        switch (language) {
            case ProgrammingLanguage.SWIFT:
                this.packageNamePattern = APP_NAME_PATTERN_FOR_SWIFT;
                break;
            case ProgrammingLanguage.JAVA:
            case ProgrammingLanguage.KOTLIN:
                this.packageNamePattern = useBlackboxPattern ? PACKAGE_NAME_PATTERN_FOR_JAVA_BLACKBOX : PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN;
                break;
            case ProgrammingLanguage.GO:
                this.packageNamePattern = PACKAGE_NAME_PATTERN_FOR_GO;
                break;
            case ProgrammingLanguage.DART:
                this.packageNamePattern = PACKAGE_NAME_PATTERN_FOR_DART;
                break;
        }
    }

    /**
     * When setting the project type, a change guard is triggered.
     * This is because we want to reload the instructions template for a project type, but don't want the user to lose unsaved changes.
     * If the user cancels the project type will not be changed.
     *
     * @param projectType to switch to.
     */
    onProjectTypeChange(projectType: ProjectType) {
        if (!this.mayReplaceStatement('unsavedChangesProjectTypeChange')) {
            return this.selectedProjectType;
        }
        this.languageChosen = true;
        this.selectedProjectType = projectType;
        const useBlackboxPattern = projectType === ProjectType.MAVEN_BLACKBOX;
        this.setPackageNamePattern(this.programmingExercise.programmingLanguage!, useBlackboxPattern);
        return projectType;
    }

    onWithDependenciesChanged(withDependencies: boolean) {
        this.withDependenciesValue = withDependencies;
        // Only the type itself changes, so that the build options keep their values.
        if (this.selectedProjectType === ProjectType.PLAIN_GRADLE) {
            this.programmingExercise.projectType = withDependencies ? ProjectType.GRADLE_GRADLE : ProjectType.PLAIN_GRADLE;
        } else if (this.selectedProjectType === ProjectType.PLAIN_MAVEN) {
            this.programmingExercise.projectType = withDependencies ? ProjectType.MAVEN_MAVEN : ProjectType.PLAIN_MAVEN;
        }
        // The template describes the project type. It only replaces a statement that nobody has edited.
        if (this.formType === 'create' && !this.hasStatementWork()) {
            this.loadProgrammingLanguageTemplate(this.programmingExercise.programmingLanguage!);
        }

        return withDependencies;
    }

    onStaticCodeAnalysisChanged() {
        // On import: If SCA mode changed, activate recreation of build plans
        if (this.isImportFromExistingExercise && this.programmingExercise.staticCodeAnalysisEnabled !== this.originalStaticCodeAnalysisEnabled) {
            this.importOptions.recreateBuildPlans = true;
        }

        if (!this.programmingExercise.staticCodeAnalysisEnabled) {
            this.programmingExercise.maxStaticCodeAnalysisPenalty = undefined;
        }
    }

    /**
     * Custom checkout paths belong to one language and one choice whether the solution is checked out. The preview of the repositories resets them as well, but it is not
     * in the page in the simple mode.
     */
    private resetCheckoutPaths(): void {
        const buildConfig = this.programmingExercise.buildConfig!;
        buildConfig.assignmentCheckoutPath = undefined;
        buildConfig.testCheckoutPath = undefined;
        buildConfig.solutionCheckoutPath = undefined;
    }

    onRecreateBuildPlanChange() {
        if (!this.importOptions.recreateBuildPlans) {
            this.programmingExercise.staticCodeAnalysisEnabled = this.originalStaticCodeAnalysisEnabled;
        }

        if (!this.programmingExercise.staticCodeAnalysisEnabled) {
            this.programmingExercise.maxStaticCodeAnalysisPenalty = undefined;
        }
    }

    selectMode(simple: boolean): void {
        this.settingsKeptVisible.set(new Set(this.getInvalidSettings(this.getProblems())));
        if (simple !== this.preferredSimpleMode()) {
            this.preferredSimpleMode.set(simple);
            this.localStorageService.store(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE, simple);
        }
    }

    /** A setting can become invalid without a change of its own, for example with a date or when the images of the online IDE do not arrive. */
    private revealInvalidSettings(): void {
        if (!this.isSimpleMode()) {
            return;
        }
        // Until the fields of the Grading section have their first values, the form reports an entry of the policy that no named check knows. A hidden policy has no entry.
        const problems = this.getProblems().filter(({ setting, reason }) => setting !== ProgrammingExerciseInputField.SUBMISSION_POLICY || !!reason.field);
        const hiddenSettings = this.getInvalidSettings(problems).filter((setting) => !this.isEditFieldDisplayedRecord()[setting]);
        if (hiddenSettings.length) {
            this.settingsKeptVisible.update((settings) => new Set([...settings, ...hiddenSettings]));
        }
    }

    /** The settings of the problems that only the user can correct. */
    private getInvalidSettings(problems: ProgrammingFormProblem[]): ProgrammingExerciseInputField[] {
        const { SHORT_NAME, ALLOW_ONLINE_IDE } = ProgrammingExerciseInputField;
        const settings = problems.map((problem) => problem.setting);
        return settings.filter((setting) => {
            // The simple mode derives the short name of a new exercise from the title. The General section shows the field itself while a title does not yield one.
            const isDerived = setting === SHORT_NAME && !this.programmingExercise.id;
            const isLoading = setting === ALLOW_ONLINE_IDE && this.participationComponent()?.areOnlineIdeImagesLoading();
            return !isDerived && !isLoading;
        });
    }

    /** Lets the form footer check the form again when the reasons it displays block a click. */
    readonly revalidate = (): ValidationReason[] => this.getInvalidReasons();

    /**
     * Sets the programming language of the exercise and replaces the problem statement with the template of the language.
     *
     * @param language The new programming language
     */
    private loadProgrammingLanguageTemplate(language: ProgrammingLanguage) {
        this.problemStatementLoaded.set(false);
        this.programmingExercise.programmingLanguage = language;
        if (this.profileService.isModuleFeatureActive(MODULE_FEATURE_HYPERION) && this.formType === 'create') {
            this.programmingExercise = deepClone(this.programmingExercise);
        }
        // A slower response for the previous selection must not replace the template of the current one.
        this.templateSubscription?.unsubscribe();
        this.templateSubscription = this.fileService.getTemplateFile(language, this.programmingExercise.projectType).subscribe({
            next: (file) => {
                this.loadedTemplate = file;
                this.programmingExercise.problemStatement = file;
                this.problemStatementLoaded.set(true);
            },
            error: () => {
                this.loadedTemplate = '';
                this.programmingExercise.problemStatement = '';
                this.problemStatementLoaded.set(true);
            },
        });
    }

    /**
     * checking if at least one of Online Editor, Offline Ide, or Online Ide is selected
     */
    validIdeSelection = () => {
        return (
            this.programmingExercise?.allowOnlineEditor || this.programmingExercise?.allowOfflineIde || (this.onlineIdeAvailable() && !!this.programmingExercise?.allowOnlineIde)
        );
    };

    /**
     * Checking if the online IDE is selected and a valid image is selected
     */
    validOnlineIdeSelection = () => {
        return this.isExamMode() || !this.programmingExercise?.allowOnlineIde || this.programmingExercise?.buildConfig!.theiaImage !== undefined;
    };

    /**
     * Whether the Enter key keeps its default action. It does not in a text input, so that Enter does not submit the form; everywhere else
     * (editors, buttons, links) it does.
     */
    allowEnter(event: Event): boolean {
        return !(event.target instanceof HTMLInputElement);
    }

    /** Everything that blocks saving, in the order of the page. The footer leads to the first problem. */
    getProblems(): ProgrammingFormProblem[] {
        const timelineProblems = (section: 'schedule' | 'grading') =>
            assignReasons(section, ProgrammingExerciseInputField.TIMELINE, getTimelineInvalidReasons(this.timelineStatus()));
        return [
            ...this.validateExerciseTitle(),
            ...this.validateExerciseShortName(),
            ...this.validateExerciseChannelName(),
            ...this.validateProblemStatementLength(),
            ...this.validateExercisePackageName(),
            ...this.validateCheckoutPaths(),
            ...this.validateExerciseAuxiliaryRepositories(),
            ...this.validateBuildTimeWindow(),
            ...this.validateTimeout(),
            ...this.validateTeamSize(),
            ...this.validateExerciseIdeSelection(),
            ...this.validateExerciseOnlineIdeSelection(),
            ...(this.isExamMode() ? [] : timelineProblems('schedule')),
            ...this.validateScores(),
            // Exams have no schedule. Its options are between the scores and the submission policy.
            ...(this.isExamMode() ? timelineProblems('grading') : []),
            ...this.validateSubmissionPolicy(),
            ...assignReasons('grading', ProgrammingExerciseInputField.PLAGIARISM_CONTROL, getPlagiarismInvalidReasons(this.exercisePlagiarismComponent())),
            ...this.validateMetisSettings(),
        ];
    }

    /** The reasons of {@link getProblems}. Returns the same array while nothing changed, because the template binds it. */
    getInvalidReasons(): ValidationReason[] {
        const invalidReasons = this.getProblems().map((problem) => problem.reason);
        if (!isEqual(invalidReasons, this.invalidReasons)) {
            this.invalidReasons = invalidReasons;
        }
        return this.invalidReasons;
    }

    /** The sections whose heading is in the page, in the order of the page. Returns the same array while nothing changed, because the template binds it. */
    getFormSections(): FormSectionStatus[] {
        const invalidSections = new Set(this.getProblems().map((problem) => problem.section));
        // Not one of the problems, because those block the save button. The user saves again to have the corrected instructions checked.
        if (this.exerciseGradingComponent()?.gradingInstructionsInvalid()) {
            invalidSections.add('grading');
        }
        const displayedSections: { section: ProgrammingFormSection; empty?: boolean }[] = [
            { section: 'general' },
            { section: 'problem', empty: !this.programmingExercise.problemStatement },
            { section: 'language' },
            ...(this.buildComponent()?.isDisplayed() ? [{ section: 'build' } as const] : []),
            ...(this.participationComponent()?.isDisplayed() ? [{ section: 'participation' } as const] : []),
            ...(this.isExamMode() ? [] : [{ section: 'schedule', empty: this.timelineStatus().empty } as const]),
            { section: 'grading', empty: this.isExamMode() ? this.timelineStatus().empty : undefined },
            ...(this.isMetisSectionDisplayed() ? [{ section: 'comprehension', empty: !this.metisComponent()?.isCheckEnabled() } as const] : []),
        ];
        const formSections = displayedSections.map(({ section, empty }) => ({ title: formSectionKey(section), valid: !invalidSections.has(section), empty }));
        if (!isEqual(formSections, this.formSections)) {
            this.formSections = formSections;
        }
        return this.formSections;
    }

    /** Returns the same object while nothing changed, because the template binds it. */
    protected getDisplayedBuildSettings(): DisplayedBuildSettings {
        const settings = getDisplayedBuildSettings(this.programmingExercise, this.getProgrammingExerciseCreationConfig(), this.isEditFieldDisplayedRecord(), this.shortNameValid());
        if (!this.displayedBuildSettings || !isEqual(settings, this.displayedBuildSettings)) {
            this.displayedBuildSettings = settings;
        }
        return this.displayedBuildSettings;
    }

    protected areRepositoriesInvalid(): boolean {
        return this.validateCheckoutPaths().length > 0 || this.validateExerciseAuxiliaryRepositories().length > 0;
    }

    private validateTeamSize(): ProgrammingFormProblem[] {
        // Exam exercises are always solved individually.
        return this.isExamMode() ? [] : assignReasons('participation', ProgrammingExerciseInputField.PARTICIPATION_MODE, getModeSectionInvalidReasons(this.programmingExercise));
    }

    private validateMetisSettings(): ProgrammingFormProblem[] {
        const field = this.metisComponent()?.invalidField();
        return field ? [createProblem({ section: 'comprehension', setting: ProgrammingExerciseInputField.METIS_CHECK, field }, 'artemisApp.metis.settings.invalid')] : [];
    }

    private validateScores(): ProgrammingFormProblem[] {
        return [...this.validateExercisePoints(), ...this.validateExerciseBonusPoints(), ...this.validateExerciseSCAMaxPenalty()];
    }

    /** An entry of the Grading section that none of the named checks reports still blocks saving, such as a policy value that is not a number. */
    private validateSubmissionPolicy(): ProgrammingFormProblem[] {
        const problems = this.validateExerciseSubmissionLimit();
        if (this.exerciseGradingComponent()?.formValid === false && !problems.length && !this.validateScores().length) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.otherGradingEntry, 'artemisApp.programmingExercise.gradingSection.invalidReason')];
        }
        return problems;
    }

    /**
     * Whether the build time window is edited in the form. It is a setting of the advanced mode, because it is needed rarely, and the simple mode does not show it. The only
     * exception is a window that a date change in the simple mode invalidates, see {@link revealInvalidSettings}.
     */
    isBuildTimeWindowDisplayed(): boolean {
        return !this.isExamMode() && !!this.isEditFieldDisplayedRecord().buildTimeWindow;
    }

    /**
     * The problem with the build time window, which depends on the dates of the exercise. Exam exercises have no window.
     * The form passes this to the build time window component, which cannot observe the dates edited elsewhere in the form.
     */
    getBuildTimeWindowError(): BuildTimeWindowError | undefined {
        return this.isExamMode() ? undefined : getBuildTimeWindowError(this.programmingExercise);
    }

    private validateBuildTimeWindow(): ProgrammingFormProblem[] {
        const { buildTimeWindowStart, buildTimeWindowEnd } = PROGRAMMING_FORM_INPUTS;
        const problems: ProgrammingFormProblem[] = [];
        const error = this.getBuildTimeWindowError();
        if (error) {
            const isStartWrong = error === BuildTimeWindowError.OUTSIDE_EXERCISE_DATES && getBoundOutsideExerciseDates(this.programmingExercise) === 'start';
            problems.push(createProblem(isStartWrong ? buildTimeWindowStart : buildTimeWindowEnd, BUILD_TIME_WINDOW_ERROR_TRANSLATION_KEYS[error]));
        }
        const buildTimeWindow = this.buildTimeWindowComponent();
        if (buildTimeWindow?.isInputValid() === false) {
            problems.push(
                createProblem(buildTimeWindow.isStartTextValid() ? buildTimeWindowEnd : buildTimeWindowStart, 'artemisApp.programmingExercise.buildTimeWindow.invalidInput'),
            );
        }
        return problems;
    }

    private validateExerciseTitle(): ProgrammingFormProblem[] {
        const titleChannelName = this.exerciseInfoComponent()?.exerciseTitleChannelComponent().titleChannelNameComponent();
        // The titles that are taken arrive later. The errors of the control are no signal, so this makes the template follow them.
        titleChannelName?.isValid();
        const title = this.programmingExercise.title;
        if (!title) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.title, 'artemisApp.exercise.form.title.undefined')];
        }
        if (title.length < MINIMUM_TITLE_LENGTH) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.title, 'artemisApp.exercise.form.title.minlength', { min: MINIMUM_TITLE_LENGTH })];
        }
        if (!EXERCISE_TITLE_NAME_REGEX.test(title)) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.title, 'artemisApp.exercise.form.title.pattern')];
        }
        if (title.length > this.maxNameLength) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.title, 'artemisApp.exercise.form.title.maxlength', { max: this.maxNameLength })];
        }
        if (titleChannelName?.field_title?.control?.errors?.disallowedValue) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.title, 'artemisApp.exercise.form.title.disallowedValue')];
        }
        return [];
    }

    private validateExerciseChannelName(): ProgrammingFormProblem[] {
        return this.programmingExercise.channelName === '' ? [createProblem(PROGRAMMING_FORM_INPUTS.channelName, 'artemisApp.exercise.form.channelName.empty')] : [];
    }

    private validateExerciseShortName(): ProgrammingFormProblem[] {
        const isTitleTooShort = (this.programmingExercise.title?.length ?? 0) < MINIMUM_TITLE_LENGTH;
        if (isTitleTooShort && !this.programmingExercise.id && !this.exerciseInfoComponent()?.shortNameField()) {
            // The short name of a new exercise follows the title while it has no field, so the title has to be corrected first.
            return [];
        }
        const shortName = this.programmingExercise.shortName;
        if (!shortName) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.shortName, 'artemisApp.exercise.form.shortName.undefined')];
        }
        if (this.exerciseInfoComponent()?.shortNameField()?.control?.errors?.disallowedValue) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.shortName, 'artemisApp.exercise.form.title.disallowedValue')];
        }
        const problems: ProgrammingFormProblem[] = [];
        if (shortName.length < 3) {
            problems.push(createProblem(PROGRAMMING_FORM_INPUTS.shortName, 'artemisApp.exercise.form.shortName.minlength'));
        }
        if (!shortName.match(this.shortNamePattern)?.length) {
            problems.push(createProblem(PROGRAMMING_FORM_INPUTS.shortName, 'artemisApp.exercise.form.shortName.pattern'));
        }
        return problems;
    }

    protected get scoreAccuracy(): number {
        return getCourseFromExercise(this.programmingExercise)?.accuracyOfScores ?? 1;
    }

    private validateExercisePoints(): ProgrammingFormProblem[] {
        const points = this.programmingExercise.maxPoints;
        if (points === undefined || points === null) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.points, 'artemisApp.exercise.form.points.undefined')];
        }
        if (points < 1) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.points, 'artemisApp.exercise.form.points.customMin')];
        }
        if (points > 9999) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.points, 'artemisApp.exercise.form.points.customMax')];
        }
        if (exceedsScorePrecision(points, this.scoreAccuracy, this.isEdit ? this.backupExercise?.maxPoints : undefined)) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.points, 'artemisApp.exercise.form.points.precision', { accuracy: this.scoreAccuracy })];
        }
        return [];
    }

    private validateExerciseBonusPoints(): ProgrammingFormProblem[] {
        // The input is hidden and the value reset on save unless the score includes the bonus, so a stale value is not the user's to fix.
        if (this.programmingExercise.includedInOverallScore !== IncludedInOverallScore.INCLUDED_COMPLETELY) {
            return [];
        }
        const bonusPoints = this.programmingExercise.bonusPoints;
        if (typeof bonusPoints !== 'number') {
            return [createProblem(PROGRAMMING_FORM_INPUTS.bonusPoints, 'artemisApp.exercise.form.bonusPoints.undefined')];
        }
        if (bonusPoints < 0) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.bonusPoints, 'artemisApp.exercise.form.bonusPoints.customMin')];
        }
        if (bonusPoints > 9999) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.bonusPoints, 'artemisApp.exercise.form.bonusPoints.customMax')];
        }
        if (exceedsScorePrecision(bonusPoints, this.scoreAccuracy, this.isEdit ? this.backupExercise?.bonusPoints : undefined)) {
            return [createProblem(PROGRAMMING_FORM_INPUTS.bonusPoints, 'artemisApp.exercise.form.bonusPoints.precision', { accuracy: this.scoreAccuracy })];
        }
        return [];
    }

    private validateProblemStatementLength(): ProgrammingFormProblem[] {
        const problemStatementLength = this.programmingExercise.problemStatement?.length ?? 0;
        return problemStatementLength > this.maxProblemStatementLength
            ? [createProblem(PROGRAMMING_FORM_INPUTS.problemStatement, 'artemisApp.programmingExercise.problemStatement.tooLong', { max: this.maxProblemStatementLength })]
            : [];
    }

    private validateExerciseSCAMaxPenalty(): ProgrammingFormProblem[] {
        const match = this.programmingExercise.maxStaticCodeAnalysisPenalty?.toString().match(this.maxPenaltyPattern);
        return match === null || match?.length === 0 ? [createProblem(PROGRAMMING_FORM_INPUTS.maxPenalty, 'artemisApp.exercise.form.maxPenalty.pattern')] : [];
    }

    private validateExercisePackageName(): ProgrammingFormProblem[] {
        // The package name of a saved exercise is read-only. Do not let a name that was valid when the exercise was created, but is not any more, block saving other changes.
        if (this.isEdit && this.formType === 'edit') {
            return [];
        }
        const { programmingLanguage, projectType, packageName } = this.programmingExercise;
        let regex;
        switch (programmingLanguage) {
            case ProgrammingLanguage.JAVA:
                regex = projectType === ProjectType.MAVEN_BLACKBOX ? this.packageNameRegexForJavaBlackbox : this.packageNameRegexForJavaKotlin;
                break;
            case ProgrammingLanguage.KOTLIN:
                regex = this.packageNameRegexForJavaKotlin;
                break;
            case ProgrammingLanguage.SWIFT:
                regex = this.appNameRegexForSwift;
                break;
            case ProgrammingLanguage.GO:
                regex = this.packageNameRegexForGo;
                break;
            case ProgrammingLanguage.DART:
                regex = this.packageNameRegexForDart;
                break;
            default:
                return [];
        }

        const isAppName = programmingLanguage === ProgrammingLanguage.SWIFT && projectType === ProjectType.XCODE;
        const input = isAppName ? PROGRAMMING_FORM_INPUTS.appName : PROGRAMMING_FORM_INPUTS.packageName;
        if (!packageName) {
            return [createProblem(input, 'artemisApp.exercise.form.packageName.undefined')];
        }
        if (packageName.length > MAX_PACKAGE_NAME_LENGTH) {
            return [createProblem(input, 'artemisApp.exercise.form.packageName.maxlength', { max: MAX_PACKAGE_NAME_LENGTH })];
        }
        if (!regex.test(packageName)) {
            const blackboxSuffix = projectType === ProjectType.MAVEN_BLACKBOX ? '_BLACKBOX' : '';
            return [createProblem(input, `artemisApp.exercise.form.packageName.pattern.${programmingLanguage}${blackboxSuffix}`)];
        }
        return [];
    }

    private validateExerciseSubmissionLimit(): ProgrammingFormProblem[] {
        const policy = this.programmingExercise.submissionPolicy;
        const problems: ProgrammingFormProblem[] = [];
        if (policy && policy.type !== SubmissionPolicyType.NONE) {
            const submissionLimit = policy.submissionLimit;
            if (typeof submissionLimit !== 'number') {
                problems.push(createProblem(PROGRAMMING_FORM_INPUTS.submissionLimit, 'artemisApp.programmingExercise.submissionPolicy.submissionLimitWarning.required'));
            } else if (submissionLimit < 1 || submissionLimit > 500 || submissionLimit % 1 !== 0) {
                problems.push(createProblem(PROGRAMMING_FORM_INPUTS.submissionLimit, 'artemisApp.programmingExercise.submissionPolicy.submissionLimitWarning.pattern'));
            }
        }
        if (policy?.type === SubmissionPolicyType.SUBMISSION_PENALTY) {
            const warningKey = 'artemisApp.programmingExercise.submissionPolicy.submissionPenalty.penaltyInputFieldValidationWarning';
            const exceedingPenalty = policy.exceedingPenalty;
            if (typeof exceedingPenalty !== 'number') {
                problems.push(createProblem(PROGRAMMING_FORM_INPUTS.submissionPenalty, `${warningKey}.required`));
            } else if (exceedingPenalty <= 0) {
                problems.push(createProblem(PROGRAMMING_FORM_INPUTS.submissionPenalty, `${warningKey}.pattern`));
            }
        }
        return problems;
    }

    private validateExerciseAuxiliaryRepositories(): ProgrammingFormProblem[] {
        return this.auxiliaryRepositoriesValid() ? [] : [createProblem(this.findInvalidAuxiliaryRepositoryInput(), 'artemisApp.programmingExercise.auxiliaryRepository.error')];
    }

    /** The first input that {@link refreshAuxiliaryRepositoryChecks} objects to. */
    private findInvalidAuxiliaryRepositoryInput() {
        const repositories = this.programmingExercise.auxiliaryRepositories ?? [];
        const isDuplicate = (value: string, values: (string | undefined)[]) => values.filter((other) => other === value).length > 1;
        const names = repositories.map((repository) => repository.name);
        const directories = repositories.map((repository) => repository.checkoutDirectory);
        for (const [index, { name, checkoutDirectory }] of repositories.entries()) {
            if (!name || !this.invalidRepositoryNamePattern.test(name) || isDuplicate(name, names)) {
                return auxiliaryRepositoryInput(index, 'name');
            }
            if (checkoutDirectory && (!this.invalidDirectoryNamePattern.test(checkoutDirectory) || isDuplicate(checkoutDirectory, directories))) {
                return auxiliaryRepositoryInput(index, 'directory');
            }
        }
        return auxiliaryRepositoryInput(0, 'name');
    }

    private validateExerciseIdeSelection(): ProgrammingFormProblem[] {
        if (this.validIdeSelection()) {
            return [];
        }
        const translateKey = this.onlineIdeAvailable() ? 'artemisApp.programmingExercise.allowOnlineEditor.alert' : 'artemisApp.programmingExercise.allowOnlineEditor.alertNoTheia';
        return [createProblem(PROGRAMMING_FORM_INPUTS.offlineIde, translateKey)];
    }

    private validateExerciseOnlineIdeSelection(): ProgrammingFormProblem[] {
        return this.validOnlineIdeSelection() ? [] : [createProblem(PROGRAMMING_FORM_INPUTS.onlineIdeImage, 'artemisApp.programmingExercise.theiaImage.alert')];
    }

    private validateTimeout(): ProgrammingFormProblem[] {
        return (this.programmingExercise.buildConfig?.timeoutSeconds ?? 0) < 0
            ? [createProblem(PROGRAMMING_FORM_INPUTS.timeout, 'artemisApp.programmingExercise.timeout.alert')]
            : [];
    }

    private validateCheckoutPaths(): ProgrammingFormProblem[] {
        const buildConfig = this.programmingExercise.buildConfig;
        // in the order of the inputs
        const checkoutPaths = [
            { path: buildConfig?.assignmentCheckoutPath, input: PROGRAMMING_FORM_INPUTS.assignmentCheckoutPath },
            { path: buildConfig?.testCheckoutPath, input: PROGRAMMING_FORM_INPUTS.testCheckoutPath },
            { path: buildConfig?.solutionCheckoutPath, input: PROGRAMMING_FORM_INPUTS.solutionCheckoutPath },
        ];
        const invalidPath = checkoutPaths.find(
            ({ path }) => !!path && ((path.trim() !== '' && !this.invalidDirectoryNamePattern.test(path)) || checkoutPaths.filter((other) => other.path === path).length > 1),
        );
        return invalidPath ? [createProblem(invalidPath.input, 'artemisApp.programmingExercise.checkoutPath.invalid')] : [];
    }

    private prepareImportedExercise(source: ProgrammingExercise) {
        this.programmingExercise = deepClone(source);
        this.programmingExercise.buildConfig ??= new ProgrammingExerciseBuildConfig();
        this.programmingExercise.id = undefined;
        this.programmingExercise.exerciseGroup = undefined;
        this.programmingExercise.course = undefined;
        this.programmingExercise.projectKey = undefined;

        resetProgrammingForImport(this.programmingExercise);

        this.selectedProgrammingLanguageValue = this.programmingExercise.programmingLanguage!; // avoid detecting language as changed
        this.selectedProgrammingLanguage = this.programmingExercise.programmingLanguage!;
        // Changing the language chooses a default project type. Restore the one from the imported exercise.
        const importedProjectType = source.projectType;
        // The project type setter derives MAVEN_MAVEN and GRADLE_GRADLE from the dependency flag, so it has to match the imported type
        this.withDependenciesValue = importedProjectType === ProjectType.MAVEN_MAVEN || importedProjectType === ProjectType.GRADLE_GRADLE;
        this.selectedProjectType = importedProjectType!;
    }

    /**
     * Cached creation-config object. It is mutated in place and the same reference is returned on every
     * call so the value bound to the child components' {@link ProgrammingExerciseCreationConfig} input keeps
     * a stable identity. Returning a fresh object on every change-detection pass (as the template binding
     * does) would, under zoneless change detection, repeatedly notify the children's input signals; a child
     * effect that both reads the config and writes back a two-way model() (e.g. isShortNameFieldValid)
     * then re-dirties the parent every pass, producing an infinite change-detection loop (NG0103).
     */
    private readonly programmingExerciseCreationConfig: Partial<ProgrammingExerciseCreationConfig> = {};

    getProgrammingExerciseCreationConfig(): ProgrammingExerciseCreationConfig {
        // The fields are assigned onto the cached object one by one, deliberately by reference. A copy helper is
        // wrong here: this getter runs on every change-detection pass (five template bindings use it), and handing
        // out detached copies of the live component state would give `modePickerOptions`, `exerciseCategories`, the
        // validation RegExps and `rerenderSubject` a fresh identity every pass — which re-creates the `track`-by-identity
        // mode picker (NG0956), re-seeds the category selector's local working copy, and disconnects the Subject.
        const config = this.programmingExerciseCreationConfig;
        config.isImportFromFile = this.isImportFromFile;
        config.isExternalImport = this.isExternalImport;
        config.isImportFromExistingExercise = this.isImportFromExistingExercise;
        config.isEdit = this.isEdit;
        config.isExamMode = this.isExamMode();
        config.auxiliaryRepositoriesSupported = this.auxiliaryRepositoriesSupported;
        config.auxiliaryRepositoryDuplicateDirectories = this.auxiliaryRepositoryDuplicateDirectories;
        config.auxiliaryRepositoryDuplicateNames = this.auxiliaryRepositoryDuplicateNames;
        config.checkoutSolutionRepositoryAllowed = this.checkoutSolutionRepositoryAllowed;
        config.invalidDirectoryNamePattern = this.invalidDirectoryNamePattern;
        config.invalidRepositoryNamePattern = this.invalidRepositoryNamePattern;
        config.titleNamePattern = EXERCISE_TITLE_NAME_REGEX;
        config.shortNamePattern = this.shortNamePattern;
        config.updateRepositoryName = this.repositoryNameUpdater;
        config.updateCheckoutDirectory = this.checkoutDirectoryUpdater;
        config.refreshAuxiliaryRepositoryChecks = this.auxiliaryRepositoryChecksRefresher;
        // Assigned directly, never with a `?? []` fallback: this getter runs on every change-detection pass, so a
        // fallback would hand the category selector a new array identity each pass. On a creation page, where the
        // categories start out empty, that re-seeds the selector on every pass, which re-dirties this component and
        // loops. A production build has no dev-mode guard to break that loop, so the page stops responding entirely.
        // The field is initialised at its declaration, which is what makes the direct assignment safe.
        config.exerciseCategories = this.exerciseCategories;
        config.existingCategories = this.existingCategories;
        config.updateCategories = this.categoriesChanged;
        config.modePickerOptions = this.modePickerOptions;
        config.withDependencies = this.withDependencies;
        config.onWithDependenciesChanged = this.withDependenciesChanged;
        config.packageNameRequired = this.packageNameRequired;
        config.packageNamePattern = this.packageNamePattern;
        config.supportedLanguages = this.supportedLanguages;
        config.selectedProgrammingLanguage = this.selectedProgrammingLanguage;
        config.onProgrammingLanguageChange = this.programmingLanguageChanged;
        config.projectTypes = this.projectTypes;
        config.selectedProjectType = this.selectedProjectType;
        config.onProjectTypeChange = this.projectTypeChanged;
        config.sequentialTestRunsAllowed = this.sequentialTestRunsAllowed;
        config.staticCodeAnalysisAllowed = this.staticCodeAnalysisAllowed;
        config.onStaticCodeAnalysisChanged = this.staticCodeAnalysisChanged;
        config.onCheckoutSolutionRepositoryChanged = this.checkoutSolutionRepositoryChanged;
        config.maxPenaltyPattern = this.maxPenaltyPattern;
        config.templateParticipationResultLoaded = this.templateParticipationResultLoaded;
        config.rerenderSubject = this.rerenderObservable;
        config.validIdeSelection = this.validIdeSelection;
        config.validOnlineIdeSelection = this.validOnlineIdeSelection;
        config.inProductionEnvironment = this.inProductionEnvironment;
        config.recreateBuildPlans = this.importOptions.recreateBuildPlans;
        config.recreateBuildPlanChange = this.recreateBuildPlanChanged;
        return config as ProgrammingExerciseCreationConfig;
    }
}
