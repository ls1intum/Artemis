import { Component, OnInit, Signal, WritableSignal, computed, effect, inject, input, model, output, signal } from '@angular/core';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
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

@Component({
    selector: 'jhi-programming-exercise-timeline',
    templateUrl: './programming-exercise-timeline.component.html',
    imports: [FormsModule, TranslateDirective, HelpIconComponent, TimelineComponent, TumAetUiCheckboxComponent],
})
export class ProgrammingExerciseTimelineComponent implements OnInit {
    private profileService = inject(ProfileService);
    private activatedRoute = inject(ActivatedRoute);
    private programmingExerciseService = inject(ProgrammingExerciseService);

    protected readonly AssessmentType = AssessmentType;

    isImport = this.getIsImportSignal();

    isExamMode = input.required<boolean>();
    exampleSolutionPublicationDateSet = input(true);
    isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord = input<Record<ProgrammingExerciseInputField, boolean>>();
    skipAutomaticAfterDueDatePreview = input(false);
    exercise = input.required<ProgrammingExercise>();
    exercisePartOfExerciseGroup = input<boolean>(false);
    timelineStatus = output<TimelineStatus>();

    releaseDate = model<Dayjs | undefined>();
    startDate = model<Dayjs | undefined>();
    dueDate = model<Dayjs | undefined>();
    buildAndTestStudentSubmissionsAfterDueDate = model<Dayjs | undefined>();
    assessmentDueDate = model<Dayjs | undefined>();
    exampleSolutionPublicationDate = model<Dayjs | undefined>();
    assessmentType = model<AssessmentType>();
    releaseTestsWithExampleSolution = model<boolean>();

    isEnablingToRunTestsAfterDueDateToggleVisible = computed(() => !this.isLocalCIEnabled && this.isDisplayed(ProgrammingExerciseInputField.RUN_TESTS_AFTER_DUE_DATE));
    isEnablingToRunTestsAfterDueDateToggleEnabled = computed(() => this.isExamMode() || !!this.dueDate());
    isDatePickerForRunningTestsAfterDueDateVisible = signal(false);
    isSemiAutomaticAssessmentToggleVisible = computed(() => this.isDisplayed(ProgrammingExerciseInputField.ASSESSMENT_DUE_DATE));
    isSemiAutomaticAssessmentToggleEnabled = computed(() => this.isExamMode() || this.isImport() || !!this.dueDate());
    isDatePickerForSemiAutomaticAssessmentDueDateVisible = computed(
        () => !this.isExamMode() && this.isSemiAutomaticAssessmentToggleEnabled() && this.assessmentType() === AssessmentType.SEMI_AUTOMATIC,
    );

    timelineItems = computed<TimelineItem[]>(() => this.computeTimelineItems());

    isLocalCIEnabled = this.profileService.isProfileActive(PROFILE_LOCALCI);

    /** The date for running the tests again that disappeared with the due date while the simple mode hid it. It returns with the next due date. */
    private hiddenRunTestsDate?: Dayjs;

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
            if (!this.isEnablingToRunTestsAfterDueDateToggleEnabled()) {
                if (!this.isDisplayed(ProgrammingExerciseInputField.RUN_TESTS_AFTER_DUE_DATE)) {
                    this.hiddenRunTestsDate = this.buildAndTestStudentSubmissionsAfterDueDate() ?? this.hiddenRunTestsDate;
                }
                this.isDatePickerForRunningTestsAfterDueDateVisible.set(false);
            } else if (this.hiddenRunTestsDate) {
                this.buildAndTestStudentSubmissionsAfterDueDate.set(this.hiddenRunTestsDate);
                this.isDatePickerForRunningTestsAfterDueDateVisible.set(true);
                this.hiddenRunTestsDate = undefined;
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
            // The imported exercise is published at a time of its own. A date that only the simple mode hides keeps its value.
            if (this.isImport() && this.exampleSolutionPublicationDate() !== undefined) {
                this.exampleSolutionPublicationDate.set(undefined);
            }
        });
        effect(() => {
            // Without a date the timeline, which reports the status, is not in the page. In exams that happens when the tests no longer run again.
            if (!this.timelineItems().length) {
                this.timelineStatus.emit({ valid: true, empty: false, invalidItems: [] });
            }
        });
        effect(() => {
            this.updateAutomaticAfterDueDatePreview();
        });
    }

    ngOnInit(): void {
        this.isDatePickerForRunningTestsAfterDueDateVisible.set(this.buildAndTestStudentSubmissionsAfterDueDate() !== undefined);

        if (!this.isImport() && this.assessmentType() === undefined) {
            this.assessmentType.set(AssessmentType.AUTOMATIC);
        }

        this.updateAutomaticAfterDueDatePreview();
    }

    toggleAssessmentType() {
        this.assessmentType.update((assessmentType) => (assessmentType === AssessmentType.AUTOMATIC ? AssessmentType.SEMI_AUTOMATIC : AssessmentType.AUTOMATIC));
    }

    /** The dates that apply to the exercise. The simple mode collapses some of them, so that they keep their value and are still checked. */
    private computeTimelineItems(): TimelineItem[] {
        const { RELEASE_DATE, START_DATE, DUE_DATE, RUN_TESTS_AFTER_DUE_DATE, ASSESSMENT_DUE_DATE, EXAMPLE_SOLUTION_PUBLICATION_DATE } = ProgrammingExerciseInputField;
        const timelineItems: TimelineItem[] = [];
        const addOptionalDate = (field: ProgrammingExerciseInputField, label: string, date: WritableSignal<Dayjs | undefined>) =>
            timelineItems.push({
                kind: 'optional',
                labelStringKey: `artemisApp.exercise.${label}`,
                date,
                disabled: this.exercisePartOfExerciseGroup(),
                collapsed: !this.isDisplayed(field),
            });
        if (!this.isExamMode()) {
            addOptionalDate(RELEASE_DATE, 'releaseDate', this.releaseDate);
            addOptionalDate(START_DATE, 'startDate', this.startDate);
            addOptionalDate(DUE_DATE, 'dueDate', this.dueDate);
        }
        if (this.isDatePickerForRunningTestsAfterDueDateVisible()) {
            timelineItems.push({
                kind: 'required',
                labelStringKey: 'artemisApp.exercise.dateForRunningTestsAfterDueDate',
                date: this.buildAndTestStudentSubmissionsAfterDueDate,
                collapsed: !this.isDisplayed(RUN_TESTS_AFTER_DUE_DATE),
            });
        }
        if (this.isDatePickerForSemiAutomaticAssessmentDueDateVisible()) {
            addOptionalDate(ASSESSMENT_DUE_DATE, 'assessmentDueDate', this.assessmentDueDate);
        }
        if (!this.isExamMode() && !this.isImport()) {
            addOptionalDate(EXAMPLE_SOLUTION_PUBLICATION_DATE, 'exampleSolutionPublicationDate', this.exampleSolutionPublicationDate);
        }
        return timelineItems;
    }

    private isDisplayed(field: ProgrammingExerciseInputField): boolean {
        return this.isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord()?.[field] ?? true;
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
