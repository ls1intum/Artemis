import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { faChalkboardUser } from '@fortawesome/free-solid-svg-icons/faChalkboardUser';
import { faComments } from '@fortawesome/free-solid-svg-icons/faComments';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateService } from '@ngx-translate/core';
import { ExerciseType, getIcon } from 'app/exercise/shared/entities/exercise/exercise.model';
import { LectureForOverview } from 'app/lecture/shared/entities/lecture-for-overview.model';
import { ChatServiceMode, IrisChatService } from 'app/iris/overview/services/iris-chat.service';
import { IrisSessionMode } from 'app/iris/shared/entities/iris-session-context.model';
import { EXERCISE_TYPE_TO_CHAT_MODE } from 'app/iris/shared/entities/iris-session-context.model';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { ExerciseTitle } from 'app/exercise/shared/entities/exercise/exercise-title.model';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { TumAetUiChipComponent } from '@tumaet/ui-angular/chip';
import { TumAetUiPopoverComponent, TumAetUiPopoverTriggerDirective } from '@tumaet/ui-angular/popover';
import { TumAetUiSearchFieldComponent } from '@tumaet/ui-angular/search-field';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { forkJoin } from 'rxjs';

interface ContextOption {
    label: string;
    value: string;
    faIcon: IconDefinition;
    mode: IrisSessionMode;
    entityId: number;
}

interface ContextGroup {
    label: string;
    items: ContextOption[];
}

/** Icon for a selected context, derived from its mode alone so the chip does not need the entity loaded. */
function iconForMode(mode: IrisSessionMode): IconDefinition {
    if (mode === ChatServiceMode.LECTURE) {
        return faChalkboardUser;
    }
    const exerciseType = Object.keys(EXERCISE_TYPE_TO_CHAT_MODE).find((type) => EXERCISE_TYPE_TO_CHAT_MODE[type] === mode);
    // Modes that are not an exercise type, such as a tutor suggestion, would otherwise reach getIcon(undefined)
    if (!exerciseType) {
        return faComments;
    }
    return getIcon(exerciseType as ExerciseType) as IconDefinition;
}

@Component({
    selector: 'jhi-context-selection',
    templateUrl: './context-selection.component.html',
    // Let the component shrink inside the textarea-controls flex row (min-width on a flex item defaults to auto, which would
    // keep the chip at its content width and push the send button out of a narrow Iris window).
    host: { class: 'block max-w-full min-w-0' },
    imports: [
        TumAetUiChipComponent,
        TumAetUiPopoverComponent,
        TumAetUiPopoverTriggerDirective,
        TumAetUiSearchFieldComponent,
        TumAetUiTooltipDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
        FaIconComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ContextSelectionComponent {
    private readonly chatService = inject(IrisChatService);
    private readonly lectureService = inject(LectureService);
    private readonly exerciseService = inject(ExerciseService);
    private readonly entityTitleService = inject(EntityTitleService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    protected readonly faPlus = faPlus;

    readonly disabled = input<boolean>(false);
    readonly contextChanged = output<void>();

    readonly courseId = signal<number | undefined>(this.chatService.getCourseId());

    /**
     * The selectable lectures and exercises. Loaded when the dropdown is first opened rather than up front: the Iris
     * chat is embedded on lecture and exercise pages where the picker is often never used, and these options used to be
     * read off a course object that the course overview happened to have loaded — which silently produced an empty
     * picker as soon as the overview stopped loading that content.
     */
    private readonly lecturesSignal = signal<LectureForOverview[]>([]);
    private readonly exercisesSignal = signal<ExerciseTitle[]>([]);
    private optionsLoadedForCourseId?: number;
    /** True while the options are being loaded, so the open picker says so instead of claiming that nothing matches. */
    protected readonly optionsLoading = signal(false);

    readonly lectures = this.lecturesSignal.asReadonly();
    readonly exercises = this.exercisesSignal.asReadonly();

    /** Resolved name of the currently selected context; the page can set a context without carrying its name. */
    private readonly activeContextName = signal<string>('');

    constructor() {
        effect((onCleanup) => {
            const context = this.chatService.displayContext();
            if (!context || context.mode === ChatServiceMode.COURSE) {
                this.activeContextName.set('');
                return;
            }
            if (context.entityName) {
                this.activeContextName.set(context.entityName);
                return;
            }
            // Do not keep showing the previous entity's title while the current one is being resolved.
            this.activeContextName.set('');
            // A tutor suggestion is keyed by the id of the communication post it was raised from, not by an exercise.
            // Resolving that id as an exercise title labels the chip with whichever unrelated exercise happens to share
            // the number, and leaves it blank when none does.
            if (context.mode === ChatServiceMode.TUTOR_SUGGESTION) {
                this.activeContextName.set(this.translateService.instant('artemisApp.iris.contextSelection.tutorSuggestionContext'));
                return;
            }
            const entityType = context.mode === ChatServiceMode.LECTURE ? EntityType.LECTURE : EntityType.EXERCISE;
            const subscription = this.entityTitleService.getTitle(entityType, [context.entityId]).subscribe((title) => this.activeContextName.set(title));
            // Effects can rerun many times during the component lifetime. Cancel the previous lookup so a slower
            // response for an old context cannot overwrite the title of the newly selected context.
            onCleanup(() => subscription.unsubscribe());
        });
    }

    /**
     * Hides the "add context" hint while the dropdown is open: the hint follows hover, so after the opening click it would
     * otherwise stay over the dropdown, which opens below or above the trigger depending on the space left.
     */
    protected readonly isPickerOpen = signal(false);

    /** The term typed into the picker's search field; the list narrows to the options whose label contains it. */
    protected readonly filterTerm = signal('');

    protected readonly filteredGroups = computed<ContextGroup[]>(() => {
        const term = this.filterTerm().trim().toLowerCase();
        if (!term) {
            return this.allGroups();
        }
        return this.allGroups()
            .map((group) => ({ label: group.label, items: group.items.filter((item) => item.label.toLowerCase().includes(term)) }))
            .filter((group) => group.items.length > 0);
    });

    protected onPickerOpenChange(open: boolean): void {
        this.isPickerOpen.set(open);
        if (open) {
            this.loadContextOptions();
        } else {
            this.filterTerm.set('');
        }
    }

    protected selectOption(option: ContextOption, picker: TumAetUiPopoverComponent): void {
        this.onSelectionChange(option.value);
        picker.close();
    }

    /**
     * Loads the pickable lectures and exercises for the course, once per course. Called when the dropdown opens.
     */
    loadContextOptions(): void {
        const courseId = this.courseId();
        if (courseId === undefined || this.optionsLoadedForCourseId === courseId) {
            return;
        }
        this.optionsLoadedForCourseId = courseId;
        this.optionsLoading.set(true);
        forkJoin({
            lectures: this.lectureService.findAllByCourseIdForOverview(courseId),
            exercises: this.exerciseService.getTitlesForAccessibleCourse(courseId),
        })
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: ({ lectures, exercises }) => {
                    this.lecturesSignal.set(lectures);
                    this.exercisesSignal.set(exercises);
                    this.optionsLoading.set(false);
                },
                error: () => {
                    this.lecturesSignal.set([]);
                    this.exercisesSignal.set([]);
                    this.optionsLoading.set(false);
                    if (this.optionsLoadedForCourseId === courseId) {
                        this.optionsLoadedForCourseId = undefined;
                    }
                },
            });
    }

    readonly supportedExercises = computed(() => this.exercises().filter((e) => e.type && e.type in EXERCISE_TYPE_TO_CHAT_MODE));

    readonly selectedValue = computed(() => {
        const ctx = this.chatService.displayContext();
        if (ctx === undefined) return undefined;
        return `${ctx.mode}:${ctx.entityId}`;
    });

    readonly allGroups = computed<ContextGroup[]>(() => {
        const lectures = this.lectures();
        const exercises = this.supportedExercises();
        const groups: ContextGroup[] = [];

        if (lectures.length > 0) {
            groups.push({
                label: 'artemisApp.iris.contextSelection.lecturesGroup',
                items: lectures
                    .filter((l) => l.id !== undefined)
                    .map((lecture) => ({
                        label: lecture.title ?? '',
                        value: `${ChatServiceMode.LECTURE}:${lecture.id}`,
                        faIcon: faChalkboardUser,
                        mode: ChatServiceMode.LECTURE,
                        entityId: lecture.id,
                    })),
            });
        }

        if (exercises.length > 0) {
            groups.push({
                label: 'artemisApp.iris.contextSelection.exercisesGroup',
                items: exercises
                    .filter((e) => e.id !== undefined)
                    .map((exercise) => ({
                        label: exercise.title ?? '',
                        value: `${EXERCISE_TYPE_TO_CHAT_MODE[exercise.type!]}:${exercise.id}`,
                        faIcon: getIcon(exercise.type) as IconDefinition,
                        mode: EXERCISE_TYPE_TO_CHAT_MODE[exercise.type!],
                        entityId: exercise.id,
                    })),
            });
        }

        return groups;
    });

    readonly activeChip = computed<ContextOption | undefined>(() => {
        const context = this.chatService.displayContext();
        if (context === undefined || context.mode === ChatServiceMode.COURSE) {
            return undefined;
        }
        // Built from the context itself rather than by searching the picker options, so the chip renders correctly even
        // when the options have never been loaded (the picker is lazy, and a page can set a context on its own).
        return {
            label: this.activeContextName(),
            value: `${context.mode}:${context.entityId}`,
            faIcon: iconForMode(context.mode),
            mode: context.mode,
            entityId: context.entityId,
        };
    });

    onSelectionChange(value: string): void {
        const option = this.allGroups()
            .flatMap((g) => g.items)
            .find((o) => o.value === value);
        if (option) {
            this.chatService.stagePendingContext(option.mode, option.entityId, option.label);
            this.contextChanged.emit();
        }
    }

    onChipRemove(): void {
        const courseId = this.courseId();
        if (courseId !== undefined) {
            this.chatService.stagePendingContext(ChatServiceMode.COURSE, courseId);
            this.contextChanged.emit();
        }
    }
}
