import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_FILEUPLOAD, MODULE_FEATURE_HYPERION_EXERCISE_GENERATION, MODULE_FEATURE_MODELING, MODULE_FEATURE_TEXT } from 'app/app.constants';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faArrowLeft } from '@fortawesome/free-solid-svg-icons/faArrowLeft';
import { faArrowRight } from '@fortawesome/free-solid-svg-icons/faArrowRight';
import { faCheckDouble } from '@fortawesome/free-solid-svg-icons/faCheckDouble';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';
import { faFileUpload } from '@fortawesome/free-solid-svg-icons/faFileUpload';
import { faFont } from '@fortawesome/free-solid-svg-icons/faFont';
import { faKeyboard } from '@fortawesome/free-solid-svg-icons/faKeyboard';
import { faLayerGroup } from '@fortawesome/free-solid-svg-icons/faLayerGroup';
import { faProjectDiagram } from '@fortawesome/free-solid-svg-icons/faProjectDiagram';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseImportComponent, ExerciseImportDialogData } from 'app/exercise/import/exercise-import.component';
import { IMPORT_DIALOG_BACK, ImportDialogFooterComponent } from 'app/course/manage/exercises/create-modal/import-dialog-footer.component';
import { DialogTranslateHeaderComponent } from 'app/shared-ui/dynamic-dialog/dialog-translate-header.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { facArtemisIntelligence } from 'app/foundation/icons/icons';
import { HyperionBriefDialogComponent } from 'app/hyperion/exercise-generation/create/hyperion-brief-dialog.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { importFromFileNavigation } from 'app/exercise/import/import-from-file-navigation';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { downloadZipFileFromResponse } from 'app/foundation/util/download.util';

export type AddModalMode = 'create' | 'import' | 'export' | 'unified';

interface ExerciseTypeCard {
    type: ExerciseType;
    labelKey: string;
    descriptionKey: string;
    icon: typeof faKeyboard;
    routeSegment: string;
}

const EXERCISE_TYPE_CARDS: ExerciseTypeCard[] = [
    {
        type: ExerciseType.PROGRAMMING,
        labelKey: 'artemisApp.exerciseManagement.type.PROGRAMMING',
        descriptionKey: 'artemisApp.exerciseManagement.addModal.cardDescription.PROGRAMMING',
        icon: faKeyboard,
        routeSegment: 'programming-exercises/new',
    },
    {
        type: ExerciseType.QUIZ,
        labelKey: 'artemisApp.exerciseManagement.type.QUIZ',
        descriptionKey: 'artemisApp.exerciseManagement.addModal.cardDescription.QUIZ',
        icon: faCheckDouble,
        routeSegment: 'quiz-exercises/new',
    },
    {
        type: ExerciseType.MODELING,
        labelKey: 'artemisApp.exerciseManagement.type.MODELING',
        descriptionKey: 'artemisApp.exerciseManagement.addModal.cardDescription.MODELING',
        icon: faProjectDiagram,
        routeSegment: 'modeling-exercises/new',
    },
    {
        type: ExerciseType.TEXT,
        labelKey: 'artemisApp.exerciseManagement.type.TEXT',
        descriptionKey: 'artemisApp.exerciseManagement.addModal.cardDescription.TEXT',
        icon: faFont,
        routeSegment: 'text-exercises/new',
    },
    {
        type: ExerciseType.FILE_UPLOAD,
        labelKey: 'artemisApp.exerciseManagement.type.FILE_UPLOAD',
        descriptionKey: 'artemisApp.exerciseManagement.addModal.cardDescription.FILE_UPLOAD',
        icon: faFileUpload,
        routeSegment: 'file-upload-exercises/new',
    },
];

@Component({
    selector: 'jhi-exercise-add-modal',
    templateUrl: './exercise-add-modal.component.html',
    styleUrl: './exercise-add-modal.component.css',
    imports: [TumAetUiDialogComponent, TumAetUiButtonComponent, FaIconComponent, ArtemisTranslatePipe, TranslateDirective, HyperionBriefDialogComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExerciseAddModalComponent {
    private readonly profileService = inject(ProfileService);
    private readonly featureToggleService = inject(FeatureToggleService);
    private readonly router = inject(Router);
    private readonly dialogService = inject(TumAetUiDialogService);
    private readonly exerciseService = inject(ExerciseService);
    private readonly alertService = inject(AlertService);

    readonly visible = input<boolean>(false);
    readonly mode = input<AddModalMode>('create');
    readonly courseId = input<number | undefined>(undefined);
    /** The exercises of the course, from which the Export tab offers those of the chosen type. */
    readonly exercises = input<Exercise[]>([]);
    /** Whether the user may export, which the server allows instructors only. */
    readonly canExport = input<boolean>(false);
    /** Offers only the creation of an exercise, after which the user returns to the preparation of the course. */
    readonly fromPreparation = input<boolean>(false);

    readonly visibleChange = output<boolean>();
    readonly groupCreate = output<void>();
    readonly exerciseCreated = output<ProgrammingExercise>();
    readonly exerciseDeleted = output<number>();

    /** Whether programming exercises are enabled server-side; defaults to active until the toggle resolves. */
    private readonly programmingEnabled = toSignal(this.featureToggleService.getFeatureToggleActive(FeatureToggle.ProgrammingExercises), { initialValue: true });

    /**
     * The exercise-type cards on offer, gated so unavailable types are hidden: text,
     * modeling and file-upload by module feature, programming by its feature toggle.
     */
    protected readonly exerciseTypeCards = computed<ExerciseTypeCard[]>(() =>
        EXERCISE_TYPE_CARDS.filter((card) => {
            switch (card.type) {
                case ExerciseType.PROGRAMMING:
                    return this.programmingEnabled();
                case ExerciseType.TEXT:
                    return this.profileService.isModuleFeatureActive(MODULE_FEATURE_TEXT);
                case ExerciseType.MODELING:
                    return this.profileService.isModuleFeatureActive(MODULE_FEATURE_MODELING);
                case ExerciseType.FILE_UPLOAD:
                    return this.profileService.isModuleFeatureActive(MODULE_FEATURE_FILEUPLOAD);
                default:
                    return true;
            }
        }),
    );

    readonly activeTab = signal<'create' | 'generate' | 'import' | 'export'>('create');
    readonly briefDialogVisible = signal(false);
    /** The exercise type whose exercises the Export tab lists; undefined while it shows the type cards. */
    protected readonly exportType = signal<ExerciseType | undefined>(undefined);
    protected readonly exercisesToExport = computed(() => this.exercises().filter((exercise) => exercise.type === this.exportType()));
    protected readonly exportingExerciseId = signal<number | undefined>(undefined);
    protected readonly faDownload = faDownload;
    private readonly briefDialog = viewChild(HyperionBriefDialogComponent);
    readonly generationEnabled = computed(() => this.programmingEnabled() && this.profileService.isModuleFeatureActive(MODULE_FEATURE_HYPERION_EXERCISE_GENERATION));
    protected readonly facArtemisIntelligence = facArtemisIntelligence;

    protected readonly ExerciseType = ExerciseType;
    protected readonly faArrowRight = faArrowRight;
    protected readonly faArrowLeft = faArrowLeft;
    protected readonly faLayerGroup = faLayerGroup;
    protected readonly faKeyboard = faKeyboard;

    /** Whether the next opening returns from a dialog that was started here, and so shows the tab it was started from. */
    private returning = false;
    private briefOrigin?: 'create' | 'generate';

    constructor() {
        effect(() => {
            if (this.visible()) {
                if (this.returning) {
                    this.returning = false;
                    return;
                }
                const m = this.mode();
                if (m === 'create' || m === 'import' || m === 'export') {
                    this.setActiveTab(m);
                }
            }
        });
    }

    close(): void {
        this.visibleChange.emit(false);
    }

    navigateToCreate(card: ExerciseTypeCard): void {
        const id = this.courseId();
        if (id !== undefined) {
            // The editor reads the state after saving, see ArtemisNavigationUtilService.
            const extras = this.fromPreparation() ? { state: { preparationCourseId: id } } : {};
            void this.router.navigate(['/course-management', id, ...card.routeSegment.split('/')], extras);
        }
        this.close();
    }

    setActiveTab(tab: 'create' | 'generate' | 'import' | 'export'): void {
        this.activeTab.set(tab);
        this.exportType.set(undefined);
    }

    /** Hands over to the brief dialog. Deliberately no navigation: the exercise does not exist until the brief is sent. */
    openProgrammingGeneration(): void {
        if (!this.generationEnabled() || this.courseId() === undefined) {
            return;
        }
        this.briefDialog()?.reset();
        this.briefOrigin = this.visible() ? (this.activeTab() === 'create' ? 'create' : 'generate') : undefined;
        if (this.briefOrigin) {
            this.close();
        }
        this.briefDialogVisible.set(true);
    }

    protected backToGenerationTypes(): void {
        this.briefDialogVisible.set(false);
        if (this.briefOrigin) {
            this.returnTo(this.briefOrigin);
        }
    }

    /**
     * Opens the regular Artemis import dialog for the type, with a switch between the import of an existing exercise and of an
     * exported file.
     */
    startImport(type: ExerciseType): void {
        this.close();

        const headerKey = type === ExerciseType.FILE_UPLOAD ? 'artemisApp.fileUploadExercise.home.importLabel' : `artemisApp.${type}Exercise.home.importLabel`;
        const dialogData: ExerciseImportDialogData & { headerKey: string } = { exerciseType: type, courseId: this.courseId(), fileImport: true, headerKey };

        const dialogRef = this.dialogService.open<ExerciseImportComponent, Exercise | string, ExerciseImportDialogData & { headerKey: string }>(ExerciseImportComponent, {
            size: 'large',
            closable: true,
            closeOnEscape: true,
            dismissableMask: false,
            data: dialogData,
            // Reactive title (re-translates on a language switch) and a "Back" button in the footer that returns to this
            // modal's exercise-type selection (see onClose). PrimeNG's static `header` string would not re-translate.
            templates: { header: DialogTranslateHeaderComponent, footer: ImportDialogFooterComponent },
        });

        dialogRef?.onClose.subscribe((result: Exercise | string | undefined) => {
            if (result === IMPORT_DIALOG_BACK) {
                this.reopenOnImportTab();
            } else if (result) {
                const courseId = this.courseId();
                if (courseId === undefined) {
                    // Without a course id every import route would be invalid ("/course-management/undefined/…").
                    return;
                }
                const exercise = result as Exercise;
                if (exercise.id === undefined) {
                    // An exercise read from a file has no id.
                    const { segments, extras } = importFromFileNavigation(exercise);
                    void this.router.navigate(['/course-management', courseId, ...segments], extras);
                } else {
                    const importSegments = type === ExerciseType.PROGRAMMING ? ['programming-exercises', 'import', exercise.id] : [`${type}-exercises`, exercise.id, 'import'];
                    void this.router.navigate(['/course-management', courseId, ...importSegments], {
                        queryParams: { sourceIsExamExercise: !!exercise.exerciseGroup },
                    });
                }
            }
        });
    }

    /** Reopens this modal at the import-type selection after the user pressed "Back" in the import dialog. */
    private reopenOnImportTab(): void {
        this.returnTo('import');
    }

    private returnTo(tab: 'create' | 'generate' | 'import'): void {
        this.setActiveTab(tab);
        this.returning = true;
        this.visibleChange.emit(true);
    }

    /** Downloads the exercise as a zip file that the import from file reads. */
    protected exportExercise(exercise: Exercise): void {
        this.exportingExerciseId.set(exercise.id);
        this.exerciseService.exportToFile(exercise).subscribe({
            next: (response) => {
                downloadZipFileFromResponse(response);
                this.exportingExerciseId.set(undefined);
            },
            error: () => {
                this.alertService.error('artemisApp.exerciseManagement.addModal.export.failed');
                this.exportingExerciseId.set(undefined);
            },
        });
    }

    createGroup(): void {
        this.groupCreate.emit();
        this.close();
    }
}
