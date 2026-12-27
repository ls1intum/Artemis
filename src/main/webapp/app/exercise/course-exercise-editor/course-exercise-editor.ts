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
import { Signal, computed, inject, signal } from '@angular/core';
import { showAdvancedField } from 'app/shared-ui/form/advanced-field-visibility';
import { CourseExerciseEditorMode } from './course-exercise-editor-mode';
import { CheckedGradingInstructions, GradingInstructionsCheck } from './grading-instructions-check';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import {
    ExerciseValidationViewState,
    getBonusPointsInvalidReasons,
    getGeneralSectionInvalidReasons,
    getGradingSectionInvalidReasons,
    getModeSectionInvalidReasons,
    getScheduleSectionInvalidReasons,
} from 'app/exercise/util/exercise-validation.util';
import { FormSectionStatus, formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';

type CourseAssignment = Exercise & { exampleSolution?: string };

/** What only the form of one exercise type knows about its sections. */
type OwnSectionStatus = {
    isProblemValid?: boolean;
    /** Set when the form shows the solution in the simple mode as well. */
    isSolutionShown?: boolean;
    isSolutionEmpty?: boolean;
    isPlagiarismValid?: boolean;
};

/** The translation key of the text that sums up the assessment instructions while they are folded. It takes the number of criteria as `count`. */
export function assessmentInstructionsSummary(exercise: Exercise): string {
    if (exercise.gradingCriteria?.length) {
        return 'artemisApp.exercise.form.folds.criteria';
    }
    return exercise.gradingInstructions ? 'artemisApp.exercise.form.folds.text' : 'artemisApp.exercise.form.folds.none';
}

/** View state for course assignment editors. The persisted preference contains no exercise data. */
export class CourseExerciseEditor {
    private readonly mode = new CourseExerciseEditorMode(() => this.exam());
    readonly simple = this.mode.simple;
    readonly advancedOpened = this.mode.advancedOpened;
    private readonly showTeam = showAdvancedField(this.simple, () => getModeSectionInvalidReasons(this.exercise()).length > 0);
    /** Students work alone in exams, so there is nothing to choose. */
    readonly showParticipation = computed(() => !this.exam() && this.showTeam());
    readonly solutionPublicationDateError = computed(() => {
        const exercise = this.exercise();
        return !this.exam() && exercise.exampleSolutionPublicationDate && !this.hasExampleSolution()
            ? 'artemisApp.exercise.exampleSolutionPublicationDateRequiresExampleSolution'
            : undefined;
    });
    readonly showSolution = showAdvancedField(this.simple, () => !!this.solutionPublicationDateError());
    readonly showBonus = showAdvancedField(this.simple, () => getBonusPointsInvalidReasons(this.exercise()).length > 0);
    /** How many competencies the course has; undefined until they are loaded. Until then, only existing links show that there are some. */
    readonly competencyCount = signal<number | undefined>(undefined);
    readonly showCompetencies = computed(() => !this.simple() && !!(this.competencyCount() ?? this.exercise().competencyLinks?.length));
    private readonly gradingInstructionsCheck = new GradingInstructionsCheck(() => this.gradingDetails());
    /** Set when the assessment instructions prevent saving or leaving the advanced mode, until their text is accepted again. */
    readonly gradingInstructionsInvalid = this.gradingInstructionsCheck.invalid;
    private readonly titleChannel = computed(() => this.titleField()?.titleChannelNameComponent());

    readonly validationViewState = computed<ExerciseValidationViewState>(() => ({
        isExamMode: this.exam(),
        minTitleLength: 3,
        isTitleDisallowed: !!this.titleChannel()?.isTitleDisallowed(),
        isChannelNameRequired: !!this.titleChannel()?.isChannelFieldDisplayed(),
        timelineStatus: this.timeline(),
    }));

    constructor(
        private readonly exercise: Signal<CourseAssignment>,
        private readonly exam: Signal<boolean>,
        private readonly titleField: Signal<ExerciseTitleChannelNameComponent | undefined>,
        private readonly timeline: Signal<TimelineStatus>,
        private readonly markdownEditors: Signal<readonly Pick<MarkdownEditorMonacoComponent, 'flushPendingTextChange'>[]>,
        private readonly gradingDetails: Signal<CheckedGradingInstructions | undefined>,
        private readonly hasExampleSolution: () => boolean = () => !!this.exercise().exampleSolution,
    ) {}

    /** The sections of the form in the order of the page, without the hidden ones. */
    getFormSections(own: OwnSectionStatus): FormSectionStatus[] {
        const exercise = this.exercise();
        if (!exercise) {
            return [];
        }
        const viewState = this.validationViewState();
        const sections: FormSectionStatus[] = [
            { title: formSectionKey('general'), valid: !getGeneralSectionInvalidReasons(exercise, viewState).length },
            { title: formSectionKey('problem'), valid: own.isProblemValid ?? true, empty: !exercise.problemStatement },
        ];
        if (this.showParticipation()) {
            sections.push({ title: formSectionKey('participation'), valid: !getModeSectionInvalidReasons(exercise).length });
        }
        if (own.isSolutionShown || this.showSolution()) {
            sections.push({ title: formSectionKey('solution'), valid: !this.solutionPublicationDateError(), empty: own.isSolutionEmpty ?? !exercise.exampleSolution });
        }
        if (!viewState.isExamMode) {
            sections.push({ title: formSectionKey('schedule'), valid: !getScheduleSectionInvalidReasons(exercise, viewState).length, empty: viewState.timelineStatus.empty });
        }
        sections.push({
            title: formSectionKey('grading'),
            valid: !getGradingSectionInvalidReasons(exercise).length && !this.gradingInstructionsInvalid() && (viewState.isExamMode || (own.isPlagiarismValid ?? true)),
        });
        return sections;
    }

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

    /** Validate the live editor contents before saving disables the editors and the timeline receives the new solution. */
    prepareForSave(): boolean {
        this.markdownEditors().forEach((editor) => editor.flushPendingTextChange());
        if (!this.gradingInstructionsCheck.prepareForSave()) {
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
        if (simple && !this.gradingInstructionsCheck.prepareForSave()) {
            return;
        }
        this.mode.select(simple);
    }

    assessmentInstructionsSummary(): string {
        return assessmentInstructionsSummary(this.exercise());
    }
}
