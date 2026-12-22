import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { EditorModeSwitchComponent } from 'app/shared-ui/form/editor-mode-switch/editor-mode-switch.component';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { CourseExerciseGeneralSettingsComponent } from 'app/exercise/course-exercise-editor/course-exercise-general-settings.component';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { CourseExerciseEditor } from 'app/exercise/course-exercise-editor/course-exercise-editor';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { ChangeDetectionStrategy, Component, OnInit, computed, effect, inject, signal, untracked, viewChild, viewChildren } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { PresentationScoreComponent } from 'app/exercise/presentation-score/presentation-score.component';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { FileUploadExerciseService } from '../services/file-upload-exercise.service';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { Exercise, ExerciseMode, IncludedInOverallScore, ValidationField, ValidationReason, resetForImport } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import { EditType, SaveExerciseCommand } from 'app/exercise/util/exercise.utils';
import { DocumentationButtonComponent, DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';

import { scrollToTopOfPage } from 'app/foundation/util/utils';
import { ExerciseGroupTimelineLockComponent } from 'app/course/manage/exercises/group-timeline-lock/exercise-group-timeline-lock.component';
import { TeamConfigFormGroupComponent } from 'app/exercise/team-config-form-group/team-config-form-group.component';
import { getExerciseFormType } from 'app/exercise/course-exercise-editor/exercise-form-type';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { FormulaAction } from 'app/editor/monaco-editor/model/actions/formula.action';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FormSectionStatus, formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import { ExerciseTimelineComponent } from 'app/exercise/exercise-timeline/exercise-timeline.component';
import { ExerciseGroupDateNoticeComponent } from 'app/exercise/exercise-group-date-notice/exercise-group-date-notice.component';
import {
    getGeneralSectionInvalidReasons,
    getGradingSectionInvalidReasons,
    getModeSectionInvalidReasons,
    getScheduleSectionInvalidReasons,
} from 'app/exercise/util/exercise-validation.util';
import { getAssessmentInstructionsSummaryKey } from 'app/exercise/course-exercise-editor/assessment-instructions-summary';
import { ExerciseFormState } from 'app/exercise/util/exercise-form-state';
import { deepClone } from 'app/foundation/util/deep-clone.util';

import { PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';

// The server ignores ASCII whitespace and trailing commas. Each remaining entry has one to five letters or digits.
const FILE_PATTERN_WHITESPACE = /[ \t\r\n\f\v]/g;
const FILE_PATTERN_SPACE = `${FILE_PATTERN_WHITESPACE.source}*`;
const FILE_EXTENSION = `(?:[a-zA-Z0-9]${FILE_PATTERN_SPACE}){1,5}`;
const FILE_SEPARATOR = `,${FILE_PATTERN_SPACE}`;
const FILE_PATTERN = new RegExp(`^${FILE_PATTERN_SPACE}${FILE_EXTENSION}(?:${FILE_SEPARATOR}${FILE_EXTENSION})*(?:${FILE_SEPARATOR})*$`);

function normalizedExtension(extension: string): string {
    return extension.replaceAll(FILE_PATTERN_WHITESPACE, '').toLowerCase();
}

@Component({
    selector: 'jhi-file-upload-exercise-update',
    templateUrl: './file-upload-exercise-update.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        CdkScrollable,
        FormsModule,
        TumAetUiButtonDirective,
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
        HelpIconComponent,
        MarkdownEditorMonacoComponent,
        CompetencySelectionComponent,
        ExerciseGroupTimelineLockComponent,
        IncludedInOverallScorePickerComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        PresentationScoreComponent,
        GradingInstructionsDetailsComponent,
        FormFooterComponent,
        ArtemisTranslatePipe,
        ExerciseTimelineComponent,
        ExerciseGroupDateNoticeComponent,
        PointsInputComponent,
    ],
})
export class FileUploadExerciseUpdateComponent implements OnInit {
    private readonly fileUploadExerciseService = inject(FileUploadExerciseService);
    private readonly modalService = inject(TumAetUiDialogService);
    private readonly popupService = inject(ExerciseUpdateWarningService);
    private readonly activatedRoute = inject(ActivatedRoute);
    private readonly alertService = inject(AlertService);
    private readonly navigationUtilService = inject(ArtemisNavigationUtilService);
    private readonly calendarService = inject(CalendarService);

    protected readonly IncludedInOverallScore = IncludedInOverallScore;
    protected readonly documentationType: DocumentationType = 'FileUpload';

    exerciseTitleChannelNameComponent = viewChild(ExerciseTitleChannelNameComponent);
    gradingInstructionsDetails = viewChild(GradingInstructionsDetailsComponent);
    private readonly markdownEditors = viewChildren<MarkdownEditorMonacoComponent>('assignmentMarkdown');

    /** Every write to the exercise goes through this, so that {@link invalidReasons} and {@link formSections} follow it. */
    readonly exerciseState = new ExerciseFormState<FileUploadExercise>(new FileUploadExercise(undefined, undefined));
    readonly fileUploadExercise = this.exerciseState.exercise;
    backupExercise = signal<FileUploadExercise>(new FileUploadExercise(undefined, undefined));
    isSaving = signal(false);
    isExamMode = signal(false);
    isImport = signal(false);
    notificationText = signal<string | undefined>(undefined);
    timelineStatus = signal<TimelineStatus>({ valid: true, empty: false, invalidItems: [] });

    protected readonly fileFormatPresets = ['pdf', 'docx', 'png', 'jpg', 'zip'];
    protected readonly filePattern = FILE_PATTERN.source;
    readonly selectedFileFormats = computed(() => (this.fileUploadExercise().filePattern ?? '').split(',').map(normalizedExtension));

    toggleFileFormat(extension: string) {
        const current = (this.fileUploadExercise().filePattern ?? '')
            .split(',')
            .map((item) => item.trim())
            .filter(Boolean);
        const next = this.selectedFileFormats().includes(extension) ? current.filter((item) => normalizedExtension(item) !== extension) : [...current, extension];
        this.exerciseState.patch('filePattern', next.join(', '));
    }

    domainActionsProblemStatement = [new FormulaAction()];
    domainActionsExampleSolution = [new FormulaAction()];

    editType = computed(() => {
        if (this.isImport()) {
            return EditType.IMPORT;
        }
        return this.fileUploadExercise().id == undefined ? EditType.CREATE : EditType.UPDATE;
    });

    /** Whether the exercise of the route has arrived. Until then, {@link fileUploadExercise} is an empty placeholder. */
    private readonly loaded = signal(false);

    protected readonly formType = computed(() => getExerciseFormType(this.loaded() ? this.fileUploadExercise() : undefined, this.isImport()));

    // Route signals
    private routeData = toSignal(this.activatedRoute.data);
    private routeUrl = toSignal(this.activatedRoute.url);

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

    private readonly filePatternInvalidReasons = computed<ValidationReason[]>(() => {
        const filePattern = this.fileUploadExercise().filePattern;
        const field: ValidationField = {
            labelKey: this.editorMode.simple() ? 'artemisApp.fileUploadExercise.allowedFileFormats' : 'artemisApp.fileUploadExercise.filePattern',
            elementId: 'field_filePattern',
        };
        if (!filePattern) {
            return [{ translateKey: 'artemisApp.fileUploadExercise.form.filePattern.undefined', translateValues: {}, field }];
        }
        if (!FILE_PATTERN.test(filePattern)) {
            return [{ translateKey: 'artemisApp.fileUploadExercise.form.filePattern.invalid', translateValues: {}, field }];
        }
        return [];
    });

    /** Every reason the exercise cannot be saved; drives the footer's disabled state and its tooltip. */
    readonly invalidReasons = computed<ValidationReason[]>(() => {
        const exercise = this.fileUploadExercise();
        const viewState = this.editorMode.validationViewState();
        // In the order of the page, because the footer leads to the field of the first reason.
        return [
            ...getGeneralSectionInvalidReasons(exercise, viewState),
            ...this.filePatternInvalidReasons(),
            ...getModeSectionInvalidReasons(exercise),
            ...getScheduleSectionInvalidReasons(exercise, viewState),
            ...getGradingSectionInvalidReasons(exercise),
        ];
    });

    readonly formSections = computed<FormSectionStatus[]>(() => {
        const exercise = this.fileUploadExercise();
        const viewState = this.editorMode.validationViewState();
        return [
            { title: formSectionKey('general'), valid: getGeneralSectionInvalidReasons(exercise, viewState).length === 0 },
            { title: formSectionKey('problem'), valid: !this.filePatternInvalidReasons().length, empty: !exercise.problemStatement },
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
            { title: formSectionKey('grading'), valid: getGradingSectionInvalidReasons(exercise).length === 0 },
        ];
    });

    constructor() {
        effect(() => {
            const exercise = this.routeData()?.fileUploadExercise;
            const segments = this.routeUrl();
            if (!exercise || !segments) {
                return;
            }
            this.isImport.set(segments.some((segment) => segment.path === 'import'));
            this.isExamMode.set(segments.some((segment) => segment.path === 'exercise-groups'));
            this.exerciseState.set(exercise);
            this.backupExercise.set(deepClone(exercise));
            this.loaded.set(true);
            untracked(() => {
                this.handleExerciseSettings();
                if (this.isImport()) {
                    this.exerciseState.update(resetForImport);
                }
            });
        });
    }

    /**
     * Initializes information relevant to file upload exercise
     */
    ngOnInit() {
        scrollToTopOfPage();
        this.isSaving.set(false);
    }

    /**
     * Return to the exercise overview page
     */
    previousState() {
        this.navigationUtilService.navigateBackFromExerciseUpdate(this.fileUploadExercise());
    }

    private handleExerciseSettings() {
        if (this.isExamMode()) {
            this.exerciseState.update((exercise) => {
                // Lock individual mode for exam exercises
                exercise.mode = ExerciseMode.INDIVIDUAL;
                exercise.teamAssignmentConfig = undefined;
                exercise.teamMode = false;
                if (exercise.includedInOverallScore === IncludedInOverallScore.NOT_INCLUDED) {
                    exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
                }
            });
        }
    }

    async save() {
        if (!this.editorMode.prepareForSave()) {
            return;
        }
        this.isSaving.set(true);
        // The save trims the title as well, but in place; doing it here first keeps the reasons in step after a failed save.
        this.exerciseState.update(Exercise.sanitize);

        const command = new SaveExerciseCommand(this.modalService, this.popupService, this.fileUploadExerciseService, this.backupExercise(), this.editType());

        try {
            // Canceling the warning completes the command without emitting an exercise.
            const exercise = await firstValueFrom(command.save(this.fileUploadExercise(), this.isExamMode(), this.notificationText()), { defaultValue: undefined });
            if (exercise) {
                this.onSaveSuccess(exercise);
            }
        } catch (error: unknown) {
            this.onSaveError(error as HttpErrorResponse);
        } finally {
            this.isSaving.set(false);
        }
    }

    private onSaveSuccess(exercise: Exercise) {
        this.calendarService.reloadEvents();
        this.navigationUtilService.navigateForwardFromExerciseUpdateOrCreation(exercise);
    }

    private onSaveError(error: HttpErrorResponse) {
        if (error.error && error.error.title) {
            this.alertService.addErrorAlert(error.error.title, error.error.message, error.error.params);
        }
        const errorMessage = error.headers?.get('X-artemisApp-alert') ?? 'error.unexpectedError';
        this.alertService.addAlert({
            type: AlertType.DANGER,
            message: errorMessage,
            disableTranslation: true,
        });
    }
}
