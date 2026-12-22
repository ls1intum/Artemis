import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { EditorModeSwitchComponent } from 'app/shared-ui/form/editor-mode-switch/editor-mode-switch.component';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { CourseExerciseGeneralSettingsComponent } from 'app/exercise/course-exercise-editor/course-exercise-general-settings.component';
import { showAdvancedField } from 'app/shared-ui/form/advanced-field-visibility';
import { CourseExerciseEditor } from 'app/exercise/course-exercise-editor/course-exercise-editor';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { Component, OnInit, computed, inject, signal, viewChild, viewChildren } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { PresentationScoreComponent } from 'app/exercise/presentation-score/presentation-score.component';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { TextExerciseService } from '../service/text-exercise.service';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Exercise, ExerciseMode, IncludedInOverallScore, ValidationReason, resetForImport } from 'app/exercise/shared/entities/exercise/exercise.model';
import { withLatestFrom } from 'rxjs';
import { FormsModule, NgForm } from '@angular/forms';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import { onError } from 'app/foundation/util/global.utils';
import { EditType, SaveExerciseCommand } from 'app/exercise/util/exercise.utils';
import { AlertService } from 'app/foundation/service/alert.service';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { DocumentationButtonComponent, DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { scrollToTopOfPage } from 'app/foundation/util/utils';
import { TeamConfigFormGroupComponent } from 'app/exercise/team-config-form-group/team-config-form-group.component';
import { getExerciseFormType } from 'app/exercise/course-exercise-editor/exercise-form-type';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { ExerciseGroupTimelineLockComponent } from 'app/course/manage/exercises/group-timeline-lock/exercise-group-timeline-lock.component';
import { FormulaAction } from 'app/editor/monaco-editor/model/actions/formula.action';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExerciseUpdatePlagiarismComponent } from 'app/plagiarism/manage/exercise-update-plagiarism/exercise-update-plagiarism.component';
import { FormSectionStatus, formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_PLAGIARISM } from 'app/app.constants';
import { FeatureOverlayComponent } from 'app/shared-ui/components/feature-overlay/feature-overlay.component';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import { ExerciseTimelineComponent } from 'app/exercise/exercise-timeline/exercise-timeline.component';
import { ExerciseGroupDateNoticeComponent } from 'app/exercise/exercise-group-date-notice/exercise-group-date-notice.component';
import {
    getCommonExerciseInvalidReasons,
    getGeneralSectionInvalidReasons,
    getGradingSectionInvalidReasons,
    getModeSectionInvalidReasons,
    getPlagiarismInvalidReasons,
    getScheduleSectionInvalidReasons,
} from 'app/exercise/util/exercise-validation.util';
import { getAssessmentInstructionsSummaryKey } from 'app/exercise/course-exercise-editor/assessment-instructions-summary';
import { ExerciseFormState } from 'app/exercise/util/exercise-form-state';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';

@Component({
    selector: 'jhi-text-exercise-update',
    templateUrl: './text-exercise-update.component.html',
    imports: [
        CdkScrollable,
        FormsModule,
        TranslateDirective,
        DocumentationButtonComponent,
        CourseTitleBarTitleDirective,
        CourseTitleBarActionsDirective,
        EditorModeSwitchComponent,
        FormFoldComponent,
        FormSectionComponent,
        FormSectionNavigationComponent,
        CourseExerciseGeneralSettingsComponent,
        TeamConfigFormGroupComponent,
        ExerciseTitleChannelNameComponent,
        MarkdownEditorMonacoComponent,
        CompetencySelectionComponent,
        ExerciseGroupTimelineLockComponent,
        IncludedInOverallScorePickerComponent,
        ExerciseUpdatePlagiarismComponent,
        PresentationScoreComponent,
        GradingInstructionsDetailsComponent,
        FormFooterComponent,
        ArtemisTranslatePipe,
        FeatureOverlayComponent,
        ExerciseTimelineComponent,
        ExerciseGroupDateNoticeComponent,
        PointsInputComponent,
        TumAetUiMessageComponent,
    ],
})
export class TextExerciseUpdateComponent implements OnInit {
    private readonly activatedRoute = inject(ActivatedRoute);
    private readonly alertService = inject(AlertService);
    private readonly textExerciseService = inject(TextExerciseService);
    private readonly modalService = inject(TumAetUiDialogService);
    private readonly popupService = inject(ExerciseUpdateWarningService);
    private readonly eventManager = inject(EventManager);
    private readonly navigationUtilService = inject(ArtemisNavigationUtilService);
    private readonly profileService = inject(ProfileService);
    private readonly calendarService = inject(CalendarService);

    protected readonly IncludedInOverallScore = IncludedInOverallScore;
    protected readonly documentationType: DocumentationType = 'Text';

    editForm = viewChild<NgForm>('editForm');
    exerciseUpdatePlagiarismComponent = viewChild(ExerciseUpdatePlagiarismComponent);
    exerciseTitleChannelNameComponent = viewChild(ExerciseTitleChannelNameComponent);
    gradingInstructionsDetails = viewChild(GradingInstructionsDetailsComponent);
    private readonly markdownEditors = viewChildren<MarkdownEditorMonacoComponent>('assignmentMarkdown');

    readonly isExamMode = signal<boolean>(undefined!);
    readonly isImport = signal(false);
    AssessmentType = AssessmentType;
    readonly isPlagiarismEnabled = signal(false);

    /** Every write to the exercise goes through this, so that {@link invalidReasons} and {@link formSections} follow it. */
    readonly exerciseState = new ExerciseFormState<TextExercise>();
    get textExercise(): TextExercise {
        return this.exerciseState.exercise();
    }
    set textExercise(value: TextExercise) {
        this.exerciseState.set(value);
    }
    backupExercise!: TextExercise; // set in ngOnInit() from the route-resolved exercise before save() reads it
    readonly isSaving = signal(false);
    readonly timelineStatus = signal<TimelineStatus>({ valid: true, empty: false, invalidItems: [] });
    notificationText?: string;

    domainActionsProblemStatement = [new FormulaAction()];
    domainActionsExampleSolution = [new FormulaAction()];

    readonly editorMode = new CourseExerciseEditor(
        this.exerciseState.exercise,
        this.isExamMode,
        this.exerciseTitleChannelNameComponent,
        this.timelineStatus,
        this.markdownEditors,
        this.gradingInstructionsDetails,
    );
    readonly existingCategories = this.editorMode.loadCategoryOptions();
    /** How many competencies the course has; undefined until they are loaded. */
    protected readonly competencyCount = signal<number | undefined>(undefined);
    protected readonly assessmentInstructionsSummary = getAssessmentInstructionsSummaryKey;
    readonly showPlagiarism = showAdvancedField(this.editorMode.simple, () => !!this.exerciseUpdatePlagiarismComponent()?.invalidControlNames().length);

    /** Every reason the exercise cannot be saved; drives the footer's disabled state and its tooltip. */
    readonly invalidReasons = computed<ValidationReason[]>(() => {
        const exercise = this.exerciseState.exercise();
        if (!exercise) {
            return [];
        }
        return [...getCommonExerciseInvalidReasons(exercise, this.editorMode.validationViewState()), ...getPlagiarismInvalidReasons(this.exerciseUpdatePlagiarismComponent())];
    });

    readonly formSections = computed<FormSectionStatus[]>(() => {
        const exercise = this.exerciseState.exercise();
        if (!exercise) {
            return [];
        }
        const viewState = this.editorMode.validationViewState();
        return [
            { title: formSectionKey('general'), valid: getGeneralSectionInvalidReasons(exercise, viewState).length === 0 },
            { title: formSectionKey('problem'), valid: true, empty: !exercise.problemStatement },
            ...(this.editorMode.showParticipation() ? [{ title: formSectionKey('participation'), valid: getModeSectionInvalidReasons(exercise).length === 0 }] : []),
            ...(this.editorMode.showSolution()
                ? [
                      {
                          title: formSectionKey('solution'),
                          valid: !this.editorMode.solutionPublicationDateError(),
                          empty: !exercise.exampleSolution,
                      },
                  ]
                : []),
            ...(viewState.isExamMode
                ? []
                : [{ title: formSectionKey('schedule'), valid: getScheduleSectionInvalidReasons(exercise, viewState).length === 0, empty: viewState.timelineStatus.empty }]),
            {
                title: formSectionKey('grading'),
                valid: getGradingSectionInvalidReasons(exercise).length === 0 && (viewState.isExamMode || this.exerciseUpdatePlagiarismComponent()?.isFormValid() !== false),
            },
        ];
    });

    protected readonly formType = computed(() => getExerciseFormType(this.exerciseState.exercise(), this.isImport()));

    get editType(): EditType {
        if (this.isImport()) {
            return EditType.IMPORT;
        }

        return this.textExercise.id == undefined ? EditType.CREATE : EditType.UPDATE;
    }

    /**
     * Initializes all relevant data for creating or editing text exercise
     */
    ngOnInit() {
        scrollToTopOfPage();

        this.activatedRoute.data.pipe(withLatestFrom(this.activatedRoute.url)).subscribe(([{ textExercise }, segments]) => {
            this.isExamMode.set(segments.some((segment) => segment.path === 'exercise-groups'));
            this.isImport.set(segments.some((segment) => segment.path === 'import'));
            this.textExercise = textExercise;
            this.backupExercise = deepClone(this.textExercise);
            if (this.isExamMode()) {
                this.exerciseState.update((exercise) => {
                    exercise.mode = ExerciseMode.INDIVIDUAL;
                    exercise.teamAssignmentConfig = undefined;
                    exercise.teamMode = false;
                    if (exercise.includedInOverallScore === IncludedInOverallScore.NOT_INCLUDED) {
                        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
                    }
                });
            }
            if (this.isImport()) {
                this.exerciseState.update(resetForImport);
            }
        });

        this.isPlagiarismEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_PLAGIARISM));

        this.isSaving.set(false);
        this.notificationText = undefined;
    }

    /**
     * Return to the exercise overview page
     */
    previousState() {
        this.navigationUtilService.navigateBackFromExerciseUpdate(this.textExercise);
    }

    save() {
        if (!this.editorMode.prepareForSave()) {
            return;
        }
        this.isSaving.set(true);
        // The save trims the title as well, but in place; doing it here first keeps the reasons in step after a failed save.
        this.exerciseState.update(Exercise.sanitize);

        new SaveExerciseCommand(this.modalService, this.popupService, this.textExerciseService, this.backupExercise, this.editType)
            .save(this.textExercise, this.isExamMode(), this.notificationText)
            .subscribe({
                next: (exercise: TextExercise) => this.onSaveSuccess(exercise),
                error: (error: HttpErrorResponse) => this.onSaveError(error),
                complete: () => {
                    this.isSaving.set(false);
                },
            });
    }

    private onSaveSuccess(exercise: TextExercise) {
        this.eventManager.broadcast({ name: 'textExerciseListModification', content: 'OK' });
        this.isSaving.set(false);

        this.navigationUtilService.navigateForwardFromExerciseUpdateOrCreation(exercise);
        this.calendarService.reloadEvents();
    }

    private onSaveError(errorRes: HttpErrorResponse) {
        if (errorRes.error && errorRes.error.title) {
            this.alertService.addErrorAlert(errorRes.error.title, errorRes.error.message, errorRes.error.params);
        } else {
            onError(this.alertService, errorRes);
        }
        this.isSaving.set(false);
    }
}
