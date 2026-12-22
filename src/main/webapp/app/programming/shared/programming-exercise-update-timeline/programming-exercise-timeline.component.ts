import { Component, OnInit, Signal, computed, effect, inject, input, model, output, signal } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiCheckboxChangeEvent, TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { PROFILE_LOCALCI } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Dayjs } from 'dayjs/esm';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { EMPTY, Subject } from 'rxjs';
import { ActivatedRoute } from '@angular/router';
import { catchError, map, switchMap } from 'rxjs/operators';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { AutomaticAfterDueDatePreviewRequest, ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { FormsModule } from '@angular/forms';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { TimelineComponent, TimelineItem, TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { allPhases, parseBuildPlanPhases } from 'app/programming/shared/entities/build-plan-phases.model';
import { isEqual } from 'lodash-es';
import { findParamInRouteHierarchy } from 'app/foundation/util/navigation.utils';
import { convertDateFromClient } from 'app/foundation/util/date.utils';
import { ExerciseGroupDateNoticeComponent } from 'app/exercise/exercise-group-date-notice/exercise-group-date-notice.component';

@Component({
    selector: 'jhi-programming-exercise-timeline',
    templateUrl: './programming-exercise-timeline.component.html',
    imports: [FormsModule, TranslateDirective, HelpIconComponent, TimelineComponent, TumAetUiCheckboxComponent, TumAetUiConfirmDialogComponent, ExerciseGroupDateNoticeComponent],
    providers: [TumAetUiConfirmationService],
})
export class ProgrammingExerciseTimelineComponent implements OnInit {
    private profileService = inject(ProfileService);
    private activatedRoute = inject(ActivatedRoute);
    private programmingExerciseService = inject(ProgrammingExerciseService);
    private confirmationService = inject(TumAetUiConfirmationService);
    private translateService = inject(TranslateService);

    protected readonly AssessmentType = AssessmentType;

    isImport = this.getIsImportSignal();

    isExamMode = input.required<boolean>();
    readonly canChangeTestCaseVisibility = input(false);
    complaintsInCourseEnabled = input(false);
    exampleSolutionPublicationDateSet = input(true);
    isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord = input<Record<ProgrammingExerciseInputField, boolean>>();
    skipAutomaticAfterDueDatePreview = input(false);
    exercise = input.required<ProgrammingExercise>();
    exercisePartOfExerciseGroup = input<boolean>(false);
    editGroupDates = output<void>();
    timelineStatus = output<TimelineStatus>();

    releaseDate = model<Dayjs | undefined>();
    startDate = model<Dayjs | undefined>();
    dueDate = model<Dayjs | undefined>();
    buildAndTestStudentSubmissionsAfterDueDate = model<Dayjs | undefined>();
    assessmentDueDate = model<Dayjs | undefined>();
    exampleSolutionPublicationDate = model<Dayjs | undefined>();
    assessmentType = model<AssessmentType>();
    setTestCaseVisibilityToAfterDueDate = model<boolean>();
    allowComplaintsForAutomaticAssessments = model<boolean>();
    releaseTestsWithExampleSolution = model<boolean>();
    showTestNamesToStudents = model<boolean>();

    isDatePickerForReleaseDateVisible = computed(() => this.computeIsDatePickerForReleaseDateVisible());
    isDatePickerForStartDateVisible = computed(() => this.computeIsDatePickerForStartDateVisible());
    isDatePickerForDueDateVisible = computed(() => this.computeIsDatePickerForDueDateVisible());
    isEnablingToRunTestsAfterDueDateToggleVisible = computed(() => this.computeIsEnablingToRunTestsAfterDueDateToggleVisible());
    isEnablingToRunTestsAfterDueDateToggleEnabled = computed(() => this.isExamMode() || !!this.dueDate());
    isDatePickerForRunningTestsAfterDueDateVisible = signal(false);
    isSemiAutomaticAssessmentToggleVisible = computed(() => this.computeIsSemiAutomaticAssessmentToggleVisible());
    isSemiAutomaticAssessmentToggleEnabled = computed(() => this.isExamMode() || this.isImport() || !!this.dueDate());
    isDatePickerForSemiAutomaticAssessmentDueDateVisible = computed<boolean>(() => this.computeIfDatePickableForSemiAutomaticAssessmentDueDateVisible());
    isExampleSolutionPublicationDateToggleVisible = computed(() => this.computeIsExampleSolutionPublicationDateToggleVisible());
    isDatePickerForExampleSolutionPublicationDateVisible = signal(false);

    timelineItems = computed<TimelineItem[]>(() => this.computeTimelineItems());

    isLocalCIEnabled = this.profileService.isProfileActive(PROFILE_LOCALCI);

    private previousAutomaticAfterDueDatePreviewRequest: AutomaticAfterDueDatePreviewRequest | undefined = undefined;
    private automaticAfterDueDatePreviewRequests = new Subject<AutomaticAfterDueDatePreviewRequest>();

    constructor() {
        this.automaticAfterDueDatePreviewRequests
            .pipe(
                switchMap((requestData) =>
                    this.programmingExerciseService.previewAutomaticAfterDueDateDate(requestData).pipe(
                        catchError(() => {
                            this.buildAndTestStudentSubmissionsAfterDueDate.set(undefined);
                            this.isDatePickerForRunningTestsAfterDueDateVisible.set(false);
                            this.previousAutomaticAfterDueDatePreviewRequest = undefined;
                            return EMPTY;
                        }),
                    ),
                ),
                takeUntilDestroyed(),
            )
            .subscribe((previewDate) => {
                this.buildAndTestStudentSubmissionsAfterDueDate.set(previewDate);
                this.isDatePickerForRunningTestsAfterDueDateVisible.set(previewDate !== undefined);
            });

        effect(() => {
            if (this.isLocalCIEnabled) {
                return;
            }
            if (!this.isEnablingToRunTestsAfterDueDateToggleVisible()) {
                this.isDatePickerForRunningTestsAfterDueDateVisible.set(false);
            }
            if (!this.isEnablingToRunTestsAfterDueDateToggleEnabled()) {
                this.isDatePickerForRunningTestsAfterDueDateVisible.set(false);
            }
            if (!this.isDatePickerForRunningTestsAfterDueDateVisible()) {
                this.buildAndTestStudentSubmissionsAfterDueDate.set(undefined);
            }
        });
        effect(() => {
            if (!this.isDatePickerForSemiAutomaticAssessmentDueDateVisible()) {
                this.assessmentDueDate.set(undefined);
            }
        });
        effect(() => {
            if (!this.isExampleSolutionPublicationDateToggleVisible()) {
                this.isDatePickerForExampleSolutionPublicationDateVisible.set(false);
            }
            if (!this.isDatePickerForExampleSolutionPublicationDateVisible()) {
                this.exampleSolutionPublicationDate.set(undefined);
            }
        });
        effect(() => {
            if (this.assessmentType() === AssessmentType.SEMI_AUTOMATIC) {
                this.allowComplaintsForAutomaticAssessments.set(false);
            } else if (this.assessmentType() === AssessmentType.AUTOMATIC) {
                this.assessmentDueDate.set(undefined);
                // Do NOT reset allowComplaintsForAutomaticAssessments here: AUTOMATIC is the only assessment type
                // where this setting is meaningful, and this effect also runs on load, so resetting it would wipe
                // the persisted value every time the exercise editor is opened (issue #13070).
            }
        });
        effect(() => {
            this.updateAutomaticAfterDueDatePreview();
        });
    }

    ngOnInit(): void {
        this.isDatePickerForRunningTestsAfterDueDateVisible.set(this.buildAndTestStudentSubmissionsAfterDueDate() !== undefined);
        this.isDatePickerForExampleSolutionPublicationDateVisible.set(this.exampleSolutionPublicationDate() !== undefined);

        if (!this.isImport() && this.assessmentType() === undefined) {
            this.assessmentType.set(AssessmentType.AUTOMATIC);
        }

        this.updateAutomaticAfterDueDatePreview();
    }

    toggleAssessmentType() {
        this.assessmentType.update((assessmentType) => (assessmentType === AssessmentType.AUTOMATIC ? AssessmentType.SEMI_AUTOMATIC : AssessmentType.AUTOMATIC));
    }

    /**
     * Applies a change of the test case visibility checkbox. Unchecking it for an imported exam exercise can leak
     * feedback, so that change only takes effect after the user confirmed it; until then the checkbox stays checked.
     *
     * @param event the change the checkbox reported
     * @param checkbox the checkbox that reported the change
     */
    onSetTestCaseVisibilityChange(event: TumAetUiCheckboxChangeEvent, checkbox: TumAetUiCheckboxComponent) {
        const newValue = event.checked;
        if (!newValue && this.isImport() && this.isExamMode()) {
            checkbox.checked.set(true);
            // The click already unchecked the native input, and the binding sees no change to write back, so check it
            // again here. Otherwise the box shows a tick while the input, and with it assistive technology, says unchecked.
            const input = event.originalEvent.target;
            if (input instanceof HTMLInputElement) {
                input.checked = true;
            }

            this.confirmationService.confirm({
                message: this.translateService.instant('artemisApp.programmingExercise.timeline.warningLeakFeedback'),
                header: this.translateService.instant('artemisApp.programmingExercise.timeline.warningLeakFeedbackHeader'),
                acceptLabel: this.translateService.instant('entity.action.confirm'),
                acceptSeverity: 'danger',
                rejectLabel: this.translateService.instant('entity.action.cancel'),
                rejectSeverity: 'secondary',
                accept: () => {
                    this.setTestCaseVisibilityToAfterDueDate.set(false);
                },
            });
        } else {
            this.setTestCaseVisibilityToAfterDueDate.set(newValue);
        }
    }

    private computeTimelineItems(): TimelineItem[] {
        const timelineItems: TimelineItem[] = [];
        const exercisePartOfExerciseGroup = this.exercisePartOfExerciseGroup();
        if (this.isDatePickerForReleaseDateVisible()) {
            timelineItems.push({
                kind: 'optional',
                labelStringKey: 'artemisApp.exercise.releaseDate',
                date: this.releaseDate,
                disabled: exercisePartOfExerciseGroup,
            });
        }
        if (this.isDatePickerForStartDateVisible()) {
            timelineItems.push({
                kind: 'optional',
                labelStringKey: 'artemisApp.exercise.startDate',
                date: this.startDate,
                disabled: exercisePartOfExerciseGroup,
            });
        }
        if (this.isDatePickerForDueDateVisible()) {
            timelineItems.push({
                kind: 'optional',
                labelStringKey: 'artemisApp.exercise.dueDate',
                date: this.dueDate,
                disabled: exercisePartOfExerciseGroup,
            });
        }
        if (this.isDatePickerForRunningTestsAfterDueDateVisible()) {
            timelineItems.push({
                kind: 'required',
                labelStringKey: 'artemisApp.exercise.dateForRunningTestsAfterDueDate',
                date: this.buildAndTestStudentSubmissionsAfterDueDate,
            });
        }
        if (this.isDatePickerForSemiAutomaticAssessmentDueDateVisible()) {
            timelineItems.push({
                kind: 'optional',
                labelStringKey: 'artemisApp.exercise.assessmentDueDate',
                date: this.assessmentDueDate,
                disabled: exercisePartOfExerciseGroup,
            });
        }
        if (this.isDatePickerForExampleSolutionPublicationDateVisible()) {
            timelineItems.push({
                kind: 'optional',
                labelStringKey: 'artemisApp.exercise.exampleSolutionPublicationDate',
                date: this.exampleSolutionPublicationDate,
                disabled: exercisePartOfExerciseGroup,
            });
        }

        return timelineItems;
    }

    private computeIsDatePickerForReleaseDateVisible(): boolean {
        const isDisplayedInCurrentMode = this.isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord()?.releaseDate ?? true;
        return !this.isExamMode() && (isDisplayedInCurrentMode || this.releaseDate() !== undefined);
    }

    private computeIsDatePickerForStartDateVisible(): boolean {
        const isDisplayedInCurrentMode = this.isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord()?.startDate ?? true;
        return !this.isExamMode() && (isDisplayedInCurrentMode || this.startDate() !== undefined);
    }

    private computeIsDatePickerForDueDateVisible(): boolean {
        const isDisplayedInCurrentMode = this.isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord()?.dueDate ?? true;
        return !this.isExamMode() && (isDisplayedInCurrentMode || this.dueDate() !== undefined);
    }

    private computeIsEnablingToRunTestsAfterDueDateToggleVisible(): boolean {
        const isInputDisplayedAccordingToCurrentModeRecord = this.isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord();
        return (
            (!isInputDisplayedAccordingToCurrentModeRecord ||
                isInputDisplayedAccordingToCurrentModeRecord.runTestsAfterDueDate ||
                this.buildAndTestStudentSubmissionsAfterDueDate() !== undefined) &&
            !this.isLocalCIEnabled
        );
    }

    private computeIsSemiAutomaticAssessmentToggleVisible(): boolean {
        const isInputDisplayedAccordingToCurrentModeRecord = this.isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord();
        return !isInputDisplayedAccordingToCurrentModeRecord || isInputDisplayedAccordingToCurrentModeRecord.assessmentDueDate || this.assessmentDueDate() !== undefined;
    }

    private computeIfDatePickableForSemiAutomaticAssessmentDueDateVisible(): boolean {
        const isSemiAutomaticAssessmentToggleVisible = this.isSemiAutomaticAssessmentToggleVisible();
        const isSemiAutomaticAssessmentToggleEnabled = this.isSemiAutomaticAssessmentToggleEnabled();
        const assessmentTypeIsSemiAutomatic = this.assessmentType() === AssessmentType.SEMI_AUTOMATIC;
        return isSemiAutomaticAssessmentToggleVisible && isSemiAutomaticAssessmentToggleEnabled && assessmentTypeIsSemiAutomatic && !this.isExamMode();
    }

    private computeIsExampleSolutionPublicationDateToggleVisible(): boolean {
        const isInputDisplayedAccordingToCurrentModeRecord = this.isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord();
        const isInputDisplayedAccordingToCurrentMode =
            !isInputDisplayedAccordingToCurrentModeRecord ||
            isInputDisplayedAccordingToCurrentModeRecord.exampleSolutionPublicationDate ||
            this.exampleSolutionPublicationDate() !== undefined;
        return isInputDisplayedAccordingToCurrentMode && !this.isExamMode() && !this.isImport();
    }

    private getIsImportSignal(): Signal<boolean> {
        return toSignal(this.activatedRoute.url.pipe(map((segments) => segments.some((segment) => ['import', 'import-from-file'].includes(segment.path)))), {
            initialValue: false,
        });
    }

    private updateAutomaticAfterDueDatePreview() {
        if (!this.isLocalCIEnabled || this.skipAutomaticAfterDueDatePreview()) {
            return;
        }

        const dueDate = this.dueDate();
        if (!dueDate && !this.isExamMode()) {
            this.buildAndTestStudentSubmissionsAfterDueDate.set(undefined);
            this.isDatePickerForRunningTestsAfterDueDateVisible.set(false);
            this.previousAutomaticAfterDueDatePreviewRequest = undefined;
            return;
        }

        const routeExamId = findParamInRouteHierarchy(this.activatedRoute, 'examId');

        // The build plan is edited on the dedicated build plan editor page, not in this form. For imports the build
        // config is already present on the (not yet saved) exercise, so we parse it here; otherwise the server derives
        // whether an after-due-date build phase exists from the persisted exercise.
        let hasAfterDueDateBuildPhase: boolean | undefined = undefined;
        if (this.isImport()) {
            hasAfterDueDateBuildPhase = this.getImportedHasAfterDueDateBuildPhase();
        }

        const programmingExercise = this.exercise();

        const requestData: AutomaticAfterDueDatePreviewRequest = {
            programmingExerciseId: programmingExercise.id,
            examId: this.isExamMode() ? (routeExamId ? Number(routeExamId) : undefined) : undefined,
            dueDate: this.isExamMode() ? undefined : convertDateFromClient(dueDate),
            hasAfterDueDateBuildPhase: hasAfterDueDateBuildPhase,
            programmingLanguage: programmingExercise.programmingLanguage,
            projectType: programmingExercise.projectType,
            staticCodeAnalysisEnabled: !!programmingExercise.staticCodeAnalysisEnabled,
            sequentialTestRuns: !!programmingExercise.buildConfig?.sequentialTestRuns,
        };

        if (isEqual(requestData, this.previousAutomaticAfterDueDatePreviewRequest)) {
            return;
        }
        this.previousAutomaticAfterDueDatePreviewRequest = requestData;

        if (requestData.hasAfterDueDateBuildPhase === false) {
            this.buildAndTestStudentSubmissionsAfterDueDate.set(undefined);
            this.isDatePickerForRunningTestsAfterDueDateVisible.set(false);
            return;
        }

        this.automaticAfterDueDatePreviewRequests.next(requestData);
    }

    private getImportedHasAfterDueDateBuildPhase(): boolean | undefined {
        const parsedBuildPlan = parseBuildPlanPhases(this.exercise().buildConfig?.buildPlanConfiguration);
        if (!parsedBuildPlan) {
            return undefined;
        }

        return allPhases(parsedBuildPlan).some((phase) => phase.condition === 'AFTER_DUE_DATE');
    }
}
