import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { of, switchMap } from 'rxjs';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { loadCourseExerciseCategories } from 'app/exercise/course-exercises/course-utils';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { AlertService } from 'app/foundation/service/alert.service';
import type { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import type { TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import type { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import type { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { Signal, computed, inject, linkedSignal } from '@angular/core';
import { showAdvancedField } from 'app/shared-ui/form/advanced-field-visibility';
import { AccountService } from 'app/core/auth/account.service';
import { Exercise, ExerciseMode, ExerciseType, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseValidationViewState, getBonusPointsInvalidReasons, getModeSectionInvalidReasons } from 'app/exercise/util/exercise-validation.util';
import { COURSE_EXERCISE_EDITOR_MODE_KEY_PREFIX, LocalStorageService } from 'app/foundation/service/local-storage.service';

type CourseAssignment = Exercise & { exampleSolution?: string };

/** View state for the course text and file upload editors. The persisted preference contains no exercise data. */
export class CourseExerciseEditor {
    private readonly accountService = inject(AccountService);
    private readonly storage = inject(LocalStorageService);

    private readonly preferenceKey = computed(() => {
        const login = this.accountService.userIdentity()?.login;
        return login ? COURSE_EXERCISE_EDITOR_MODE_KEY_PREFIX + login : undefined;
    });
    private readonly prefersSimple = linkedSignal(() => {
        const key = this.preferenceKey();
        return !key || this.storage.retrieve<boolean>(key) !== false;
    });

    readonly simple = computed(() => !this.exam() && this.prefersSimple());
    readonly showTeam = showAdvancedField(this.simple, () => getModeSectionInvalidReasons(this.exercise()).length > 0);
    readonly solutionPublicationDateError = computed(() => {
        const exercise = this.exercise();
        return !this.exam() && exercise.exampleSolutionPublicationDate && !exercise.exampleSolution
            ? 'artemisApp.exercise.exampleSolutionPublicationDateRequiresExampleSolution'
            : undefined;
    });
    readonly showSolution = showAdvancedField(this.simple, () => !!this.solutionPublicationDateError());
    readonly showBonus = showAdvancedField(this.simple, () => getBonusPointsInvalidReasons(this.exercise()).length > 0);
    /** Defer advanced controls until first use and keep their component-local edits across later switches. */
    readonly advancedOpened = linkedSignal<boolean, boolean>({ source: this.simple, computation: (simple, previous) => !simple || !!previous?.value });

    private readonly titleChannel = computed(() => this.titleField()?.titleChannelNameComponent());

    readonly validationViewState = computed<ExerciseValidationViewState>(() => ({
        isExamMode: this.exam(),
        minTitleLength: 3,
        isTitleDisallowed: !!this.titleChannel()?.isTitleDisallowed(),
        isChannelNameRequired: !!this.titleChannel()?.isChannelFieldDisplayed(),
        timelineStatus: this.timeline(),
    }));

    readonly activeSettings = computed(() => {
        if (!this.simple()) {
            return [];
        }
        const exercise = this.exercise();
        const settings: [unknown, string][] = [
            [this.titleChannel()?.hasCustomChannelName(), 'artemisApp.exercise.editor.customChannel'],
            [exercise.categories?.length, 'artemisApp.exercise.categories'],
            [exercise.difficulty, 'artemisApp.exercise.difficulty'],
            [exercise.mode === ExerciseMode.TEAM, 'artemisApp.exercise.modes.team'],
            [exercise.competencyLinks?.length, 'artemisApp.competency.link.title'],
            [exercise.exampleSolution, 'artemisApp.exercise.exampleSolution'],
            [exercise.startDate, 'artemisApp.exercise.startDate'],
            [exercise.assessmentDueDate, 'artemisApp.exercise.assessmentDueDate'],
            [exercise.exampleSolutionPublicationDate, 'artemisApp.exercise.exampleSolutionPublicationDate'],
            [exercise.bonusPoints && exercise.includedInOverallScore === IncludedInOverallScore.INCLUDED_COMPLETELY, 'artemisApp.exercise.bonusPoints'],
            [exercise.gradingInstructions || exercise.gradingCriteria?.length, 'artemisApp.exercise.assessmentInstructions'],
            [exercise.presentationScoreEnabled, 'artemisApp.exercise.presentationScoreEnabled.title'],
            [
                exercise.type === ExerciseType.TEXT && exercise.plagiarismDetectionConfig?.continuousPlagiarismControlEnabled,
                'artemisApp.plagiarism.continuousPlagiarismControlEnabled',
            ],
        ];
        return settings.filter(([active]) => active).map(([, label]) => label);
    });

    constructor(
        private readonly exercise: Signal<CourseAssignment>,
        private readonly exam: Signal<boolean>,
        private readonly titleField: Signal<ExerciseTitleChannelNameComponent | undefined>,
        private readonly timeline: Signal<TimelineStatus>,
        private readonly markdownEditors: Signal<readonly Pick<MarkdownEditorMonacoComponent, 'flushPendingTextChange'>[]>,
        private readonly gradingDetails: Signal<Pick<GradingInstructionsDetailsComponent, 'prepareForSave'> | undefined>,
    ) {}

    /** Subscribe once to the target course's category suggestions when its picker is first opened. */
    loadCategoryOptions(): Signal<ExerciseCategory[]> {
        const routeParams = toSignal(inject(ActivatedRoute).params);
        const courseService = inject(CourseManagementService);
        const exerciseService = inject(ExerciseService);
        const alertService = inject(AlertService);
        const courseId = computed(() => {
            if (this.exam() || !this.advancedOpened()) {
                return undefined;
            }
            return Number(routeParams()?.['courseId'] ?? this.exercise()?.course?.id) || undefined;
        });
        return toSignal(toObservable(courseId).pipe(switchMap((id) => (id ? loadCourseExerciseCategories(id, courseService, exerciseService, alertService) : of([])))), {
            initialValue: [],
        });
    }

    readonly switchEditMode = () => this.select(!this.simple());

    /** Validate the live editor contents before saving disables the editors and the timeline receives the new solution. */
    prepareForSave(): boolean {
        this.markdownEditors().forEach((editor) => editor.flushPendingTextChange());
        if (this.gradingDetails()?.prepareForSave() === false) {
            if (this.simple()) {
                this.select(false);
            }
            return false;
        }
        return !this.solutionPublicationDateError();
    }

    /** Flush buffered input before changing which controls are visible. */
    select(simple: boolean) {
        this.markdownEditors().forEach((editor) => editor.flushPendingTextChange());
        if (simple && this.gradingDetails()?.prepareForSave() === false) {
            return;
        }
        this.prefersSimple.set(simple);
        const key = this.preferenceKey();
        if (key) {
            try {
                this.storage.store(key, simple);
            } catch {
                // Storage can be blocked or full. The selected mode still applies to the open form.
            }
        }
    }
}
