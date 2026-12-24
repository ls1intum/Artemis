import { Location } from '@angular/common';
import { Component, computed, effect, inject, input, linkedSignal, output, signal } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ParamMap, Router, RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faBookOpen } from '@fortawesome/free-solid-svg-icons/faBookOpen';
import { faClipboardList } from '@fortawesome/free-solid-svg-icons/faClipboardList';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faFilePdf } from '@fortawesome/free-solid-svg-icons/faFilePdf';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { Dayjs } from 'dayjs/esm';
import { forkJoin, map, of, tap, timer } from 'rxjs';
import { MODULE_FEATURE_LECTURE, MODULE_FEATURE_LTI } from 'app/app.constants';
import { CopyToClipboardButtonComponent } from 'app/shared-ui/components/buttons/copy-to-clipboard-button/copy-to-clipboard-button.component';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseTitle } from 'app/exercise/shared/entities/exercise/exercise-title.model';
import { LectureForOverview } from 'app/lecture/shared/entities/lecture-for-overview.model';
import { PDF_UPLOAD_CONFIRMATION_STATE_KEY, PdfUploadConfirmation } from 'app/lecture/manage/lecture-update/pdf-upload-confirmation.model';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { COURSE_PREPARATION_LOCAL_STORAGE_KEY_PREFIX, LocalStorageService } from 'app/foundation/service/local-storage.service';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { PdfDropZoneComponent } from 'app/lecture/manage/pdf-drop-zone/pdf-drop-zone.component';
import { PreparationPdfSelection } from 'app/lecture/manage/pdf-upload-target-dialog/preparation-pdf-selection';
import { AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { ExerciseUnit } from 'app/lecture/shared/entities/lecture-unit/exerciseUnit.model';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { ExerciseAddModalComponent } from '../exercises/create-modal/exercise-add-modal.component';
import { CourseMaterialImportDialogComponent } from '../course-material-import/course-material-import-dialog.component';
import { CompletedCourseMaterialImport, CourseMaterialImportResultDTO, importedCourseSections } from '../course-material-import/course-material-import.model';

interface ContentCatalog {
    exercises: ExerciseTitle[];
    lectures: LectureForOverview[];
}

interface CatalogSelection {
    exercise?: ExerciseTitle;
    lecture?: LectureForOverview;
    unitId?: number;
}

interface PreparationImport extends CompletedCourseMaterialImport {
    before?: ContentCatalog;
    /** The query entry where the import completed, until its canonical return URL is active. */
    origin: ParamMap;
}

/** Carries the completed import across activation of the explicit guide. The URL keeps the selected item on refresh. */
class PreparationImportReturn implements CompletedCourseMaterialImport {
    constructor(
        readonly targetCourseId: number,
        readonly result: CourseMaterialImportResultDTO,
        readonly exerciseId?: number,
        readonly lectureId?: number,
    ) {}
}

/** Counts are all the import endpoint returns. When concurrent changes make the new IDs ambiguous, show the reported counts instead. */
function firstImported<T extends { id: number }>(before: T[], after: T[], count: number): T | undefined {
    if (!count) return undefined;
    const previousIds = new Set(before.map((entry) => entry.id));
    const additions = after.filter((entry) => !previousIds.has(entry.id));
    return additions.length === count ? additions.toSorted((a, b) => a.id - b.id)[0] : undefined;
}

interface PreparationItem {
    title?: string;
    link: (string | number)[];
    releaseDate?: Dayjs;
    lectureWithoutUnits?: boolean;
    variant?: boolean;
    hidden?: boolean;
    uploadedFiles?: string[];
}

@Component({
    selector: 'jhi-course-preparation',
    templateUrl: './course-preparation.component.html',
    imports: [
        CopyToClipboardButtonComponent,
        RouterLink,
        TranslateDirective,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        FaIconComponent,
        PdfDropZoneComponent,
        CourseTitleBarActionsDirective,
        ExerciseAddModalComponent,
        CourseMaterialImportDialogComponent,
    ],
})
export class CoursePreparationComponent {
    private readonly account = inject(AccountService);
    private readonly storage = inject(LocalStorageService);
    private readonly profile = inject(ProfileService);
    private readonly exercises = inject(ExerciseService);
    private readonly lectures = inject(LectureService);
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);
    private readonly clock = inject(ArtemisServerDateService);
    private readonly location = inject(Location);

    readonly course = input.required<Course>();
    readonly fromWizard = input(false);
    readonly expandedChange = output<{ courseId: number; expanded: boolean | undefined }>();
    /** The title bar has room for one set of actions, so the import into the course overview is offered here as well. */
    readonly importRequested = output<void>();
    protected readonly lectureEnabled = this.profile.isModuleFeatureActive(MODULE_FEATURE_LECTURE);
    protected readonly ltiEnabled = this.profile.isModuleFeatureActive(MODULE_FEATURE_LTI);
    protected readonly addExerciseVisible = signal(false);
    protected readonly faBookOpen = faBookOpen;
    protected readonly faClipboardList = faClipboardList;
    protected readonly faFileImport = faFileImport;
    protected readonly faFilePdf = faFilePdf;

    private readonly courseId = computed(() => this.course().id!);
    private readonly preferenceKey = computed(() => {
        const userId = this.account.userIdentity()?.id;
        return userId && this.courseId() ? COURSE_PREPARATION_LOCAL_STORAGE_KEY_PREFIX + userId + '.' + this.courseId() : undefined;
    });
    private readonly preference = linkedSignal<'open' | 'dismissed' | 'auto'>(() => {
        const key = this.preferenceKey();
        if (this.fromWizard()) return 'dismissed';
        if (this.route.snapshot.data['openPreparation']) {
            return 'open';
        }
        return key && this.storage.retrieve<boolean>(key) ? 'dismissed' : 'auto';
    });
    protected readonly shareMaterials = linkedSignal(() => {
        this.courseId();
        return false;
    });

    private readonly query = toSignal(this.route.queryParamMap, { requireSync: true });
    private catalogBeforeImport?: ContentCatalog;
    private readonly importRequest = linkedSignal<PreparationImport | undefined>(() => {
        this.courseId();
        return undefined;
    });
    protected readonly completedImport = computed(() => {
        const query = this.query();
        const request = this.importRequest();
        if (request?.origin === query) return request;
        const info = (this.router.currentNavigation() ?? this.router.lastSuccessfulNavigation())?.extras.info;
        if (
            info instanceof PreparationImportReturn &&
            info.targetCourseId === this.courseId() &&
            (info.exerciseId ?? 0) === Number(query.get('exercise')) &&
            (info.lectureId ?? 0) === Number(query.get('lecture')) &&
            !query.has('unit')
        )
            return info;
        return undefined;
    });
    protected readonly requestedItem = computed(() => {
        const query = this.query();
        return query.has('exercise') || query.has('lecture') || query.has('unit');
    });
    protected readonly importedSections = computed(() => {
        const completed = this.completedImport();
        return completed ? importedCourseSections(completed.result) : [];
    });

    private readonly initialExpansion = computed(() => {
        if (this.preference() !== 'auto') return this.preference() === 'open';
        const course = this.course();
        if (course.numberOfStudents || course.courseArchivePath || course.endDate?.isBefore(this.clock.now())) return false;
        return course.hasTeachingMaterial === undefined ? undefined : !course.hasTeachingMaterial;
    });
    private readonly eligibleCourseId = computed(() => (this.initialExpansion() !== false && this.course().isAtLeastInstructor ? this.courseId() : undefined));
    // The catalogues contain only titles. Load a single item in detail when its release needs to be shown.
    protected readonly catalog = rxResource({
        params: () => {
            const id = this.eligibleCourseId();
            return id ? { id, completed: this.importRequest() } : undefined;
        },
        stream: ({ params: { id, completed } }) =>
            forkJoin({
                exercises: this.exercises.getTitlesForCourseForStaff(id),
                lectures: this.lectureEnabled ? this.lectures.findAllByCourseIdForOverview(id) : of([]),
            }).pipe(
                tap((entries) => {
                    // Rewrite the return URL once the refreshed catalog identifies what this import copied.
                    if (completed && this.completedImport() === completed) this.replaceImportedSelection(this.selectContent(entries, completed), completed.result);
                }),
            ),
    });
    protected readonly expanded = computed(() => {
        const initial = this.initialExpansion();
        if (initial !== undefined) return initial;
        // A management response from an older server lacks the content flag. Wait for its lightweight title projections.
        if (this.catalog.error()) return true;
        if (!this.catalog.hasValue()) return undefined;
        const entries = this.catalog.value();
        return !entries.exercises.length && !entries.lectures.length;
    });

    protected readonly item = rxResource({
        params: () => (this.expanded() && this.catalog.hasValue() ? this.selectContent(this.catalog.value(), this.completedImport()) : undefined),
        stream: ({ params: { exercise, lecture, unitId } }) => {
            const base = ['/course-management', this.courseId()];
            if (exercise) {
                return this.exercises.findForStaff(exercise.id).pipe(
                    map(({ body }): PreparationItem => {
                        if (!body) throw new Error('Missing course exercise');
                        return {
                            title: body.title,
                            releaseDate: body.releaseDate,
                            variant: !!body.exerciseVariantGroup,
                            hidden: !body.releaseDate && 'visibleToStudents' in body && body.visibleToStudents === false,
                            link: [...base, exercise.type + '-exercises', exercise.id],
                        };
                    }),
                );
            }
            if (!lecture) return of<PreparationItem | undefined>(undefined);
            return this.lectures.findWithDetails(lecture.id).pipe(
                map((details): PreparationItem | undefined => {
                    const unit = unitId === undefined ? details.lectureUnits?.[0] : details.lectureUnits?.find((entry) => entry.id === unitId);
                    if (unitId !== undefined && !unit) return undefined;
                    const attachment = unit instanceof AttachmentVideoUnit ? unit.attachment : undefined;
                    const exercise = unit instanceof ExerciseUnit ? unit.exercise : undefined;
                    // Access to a PDF requires both its unit and its file to have been released. A lecture start is a calendar date, not a release gate.
                    let releaseDate = exercise ? exercise.releaseDate : unit?.releaseDate;
                    if (attachment?.releaseDate && (!releaseDate || attachment.releaseDate.isAfter(releaseDate))) {
                        releaseDate = attachment.releaseDate;
                    }
                    return {
                        title: attachment?.name ?? exercise?.title ?? unit?.name ?? details.title,
                        releaseDate,
                        hidden: !releaseDate && unit?.visibleToStudents === false,
                        lectureWithoutUnits: !unit,
                        uploadedFiles: unitId !== undefined ? this.uploadedFileNames(lecture.id) : undefined,
                        variant: !!exercise?.exerciseVariantGroup,
                        link: [...base, 'lectures', lecture.id, 'edit'],
                    };
                }),
            );
        },
    });
    protected readonly now = toSignal(timer(0, 60_000).pipe(map(() => this.clock.now())), { initialValue: this.clock.now() });
    protected readonly registrationUrl = computed(() => new URL('courses/' + this.courseId() + '/register', document.baseURI).href);
    protected readonly access = computed(() => {
        const course = this.course();
        if (course.onlineCourse) {
            if (!this.ltiEnabled) return 'ltiUnavailable';
            return course.onlineCourseConfiguration?.ltiPlatformConfiguration ? 'lti' : 'ltiUnconfigured';
        }
        if (!course.enrollmentEnabled) return 'staff';
        if (course.enrollmentStartDate?.isAfter(this.now())) return 'selfScheduled';
        if (course.enrollmentEndDate && !course.enrollmentEndDate.isAfter(this.now())) return 'selfClosed';
        return 'selfOpen';
    });

    constructor() {
        effect(() => this.expandedChange.emit({ courseId: this.courseId(), expanded: this.expanded() }));
    }

    protected readonly visibilityText = computed(() => {
        const content = this.item.hasValue() ? this.item.value() : undefined;
        if (!content) return '';
        if (content.lectureWithoutUnits) return 'artemisApp.course.preparation.noUnits';
        if (content.hidden) return 'artemisApp.course.preparation.hidden';
        if (content.releaseDate?.isAfter(this.now())) return 'artemisApp.course.preparation.scheduled';
        if (this.access() === 'lti') return 'artemisApp.course.preparation.releasedLti';
        if (this.course().onlineCourse || this.course().startDate?.isAfter(this.now())) return 'artemisApp.course.preparation.releasedInArtemis';
        if (content.variant) return 'artemisApp.course.preparation.releasedVariant';
        return 'artemisApp.course.preparation.released';
    });

    protected toggle(open: boolean): void {
        const key = this.preferenceKey();
        this.preference.set(open ? 'open' : 'dismissed');
        this.shareMaterials.set(false);
        if (!key) return;
        try {
            if (open) this.storage.remove(key);
            else this.storage.store(key, true);
        } catch {
            // Keep the choice on this page when storage is unavailable. A redirect would recreate the guide.
            return;
        }
        if (!open && this.route.snapshot.data['openPreparation']) {
            void this.router.navigate(['/course-management', this.courseId()], { replaceUrl: true });
        }
    }

    protected openPdfTarget(files: File[]): void {
        void this.router.navigate(['/course-management', this.courseId(), 'lectures'], { info: new PreparationPdfSelection(this.courseId(), files) });
    }

    protected openImport(dialog: CourseMaterialImportDialogComponent): void {
        this.catalogBeforeImport = this.catalog.hasValue() ? this.catalog.value() : undefined;
        dialog.open();
    }

    protected onImport(completed: CompletedCourseMaterialImport): void {
        if (completed.targetCourseId !== this.courseId()) return;
        this.preference.set('open');
        this.importRequest.set({ targetCourseId: completed.targetCourseId, result: completed.result, before: this.catalogBeforeImport, origin: this.query() });
    }

    private selectContent(entries: ContentCatalog, completed?: PreparationImport | PreparationImportReturn): CatalogSelection {
        if (completed instanceof PreparationImportReturn) {
            return { exercise: entries.exercises.find((entry) => entry.id === completed.exerciseId), lecture: entries.lectures.find((entry) => entry.id === completed.lectureId) };
        }
        if (completed) {
            if (!completed.before) return {};
            const exercise = firstImported(completed.before.exercises, entries.exercises, completed.result.exercisesImported);
            return exercise ? { exercise } : { lecture: firstImported(completed.before.lectures, entries.lectures, completed.result.lecturesImported) };
        }
        const query = this.query();
        if (query.has('lecture')) {
            return { lecture: entries.lectures.find((entry) => entry.id === Number(query.get('lecture'))), unitId: query.has('unit') ? Number(query.get('unit')) : undefined };
        }
        if (query.has('exercise')) return { exercise: entries.exercises.find((entry) => entry.id === Number(query.get('exercise'))) };
        if (query.has('unit')) return {};
        const exercise = entries.exercises.toSorted((a, b) => a.id - b.id)[0];
        return exercise ? { exercise } : { lecture: entries.lectures.toSorted((a, b) => a.id - b.id)[0] };
    }

    private replaceImportedSelection(selection: CatalogSelection, result: CourseMaterialImportResultDTO): void {
        const query = this.query();
        const exercise = selection.exercise?.id;
        const lecture = selection.lecture?.id;
        const queryParams = { exercise, lecture, unit: undefined };
        const info = new PreparationImportReturn(this.courseId(), result, exercise, lecture);
        if ((exercise || lecture) && !this.route.snapshot.data['openPreparation']) {
            void this.router.navigate(['/course-management', this.courseId(), 'onboarding'], { queryParams, replaceUrl: true, info });
        } else if (Number(query.get('exercise')) !== (exercise ?? 0) || Number(query.get('lecture')) !== (lecture ?? 0) || query.has('unit')) {
            void this.router.navigate([], { relativeTo: this.route, queryParamsHandling: 'merge', queryParams, replaceUrl: true, info });
        }
    }

    private uploadedFileNames(lectureId: number): string[] | undefined {
        if (this.completedImport() || Number(this.query().get('lecture')) !== lectureId) return undefined;
        const state = this.location.getState() as { [PDF_UPLOAD_CONFIRMATION_STATE_KEY]?: PdfUploadConfirmation } | undefined;
        const files = state?.[PDF_UPLOAD_CONFIRMATION_STATE_KEY]?.fileNames;
        return files && files.length > 1 ? files : undefined;
    }
}
