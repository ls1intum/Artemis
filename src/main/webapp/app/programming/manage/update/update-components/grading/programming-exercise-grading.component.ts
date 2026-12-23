import { AfterViewInit, Component, EffectCleanupRegisterFn, effect, input, output, signal, untracked, viewChild } from '@angular/core';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { IncludedInOverallScore, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { PresentationScoreComponent } from 'app/exercise/presentation-score/presentation-score.component';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { assessmentInstructionsSummary } from 'app/exercise/course-exercise-editor/course-exercise-editor';
import { GradingInstructionsCheck } from 'app/exercise/course-exercise-editor/grading-instructions-check';
import { Observable } from 'rxjs';
import { FormsModule, NgModel } from '@angular/forms';
import { SubmissionPolicyUpdateComponent } from 'app/exercise/submission-policy/submission-policy-update.component';
import { ProgrammingExerciseAssessmentOptionsComponent } from 'app/programming/shared/programming-exercise-assessment-options/programming-exercise-assessment-options.component';
import { ExerciseUpdatePlagiarismComponent } from 'app/plagiarism/manage/exercise-update-plagiarism/exercise-update-plagiarism.component';
import { FeatureOverlayComponent } from 'app/shared-ui/components/feature-overlay/feature-overlay.component';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { Dayjs } from 'dayjs/esm';
import { ImportOptions } from 'app/programming/manage/programming-exercises';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiInputGroupAddonComponent, TumAetUiInputGroupComponent } from '@tumaet/ui-angular/input-group';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { KeyValuePipe } from '@angular/common';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

@Component({
    selector: 'jhi-programming-exercise-grading',
    templateUrl: './programming-exercise-grading.component.html',
    styleUrls: ['../../../../shared/programming-exercise-form.css'],
    imports: [
        FormSectionComponent,
        TranslateDirective,
        IncludedInOverallScorePickerComponent,
        FormsModule,
        FaIconComponent,
        TumAetUiInputDirective,
        TumAetUiInputGroupAddonComponent,
        TumAetUiInputGroupComponent,
        TumAetUiMessageComponent,
        TumAetUiTooltipDirective,
        SubmissionPolicyUpdateComponent,
        ProgrammingExerciseAssessmentOptionsComponent,
        ExerciseUpdatePlagiarismComponent,
        FeatureOverlayComponent,
        FormFoldComponent,
        GradingInstructionsDetailsComponent,
        PresentationScoreComponent,
        KeyValuePipe,
        ArtemisTranslatePipe,
        PointsInputComponent,
    ],
    host: { class: 'contents' },
})
export class ProgrammingExerciseGradingComponent implements AfterViewInit {
    protected readonly IncludedInOverallScore = IncludedInOverallScore;
    protected readonly AssessmentType = AssessmentType;
    protected readonly assessmentInstructionsSummary = assessmentInstructionsSummary;
    protected readonly faQuestionCircle = faQuestionCircle;
    protected readonly submissionPolicyKeys = { none: 'none', lock_repository: 'lockRepository', submission_penalty: 'submissionPenalty' };

    programmingExercise = input.required<ProgrammingExercise>();
    programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    importOptions = input.required<ImportOptions>();
    isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
    scoreAccuracy = input(1);
    originalExercise = input<ProgrammingExercise>();
    editable = input(true);
    criteriaGenerated = output<void>();
    readonly plagiarismEnabled = input(false);
    /** Passed separately like the two values below, because the other sections change the exercise in place, which the exercise input does not signal. */
    readonly staticCodeAnalysisEnabled = input(false);
    readonly assessmentType = input<AssessmentType>();
    readonly dueDate = input<Dayjs>();

    submissionPolicyUpdateComponent = viewChild(SubmissionPolicyUpdateComponent);
    gradingInstructionsDetails = viewChild(GradingInstructionsDetailsComponent);
    readonly plagiarismComponent = viewChild(ExerciseUpdatePlagiarismComponent);
    private readonly gradingInstructionsCheck = new GradingInstructionsCheck(() => this.gradingInstructionsDetails());
    /** Set when the assessment instructions prevent saving, until their text is accepted again. */
    readonly gradingInstructionsInvalid = this.gradingInstructionsCheck.invalid;
    maxScoreField = viewChild<NgModel>('maxScore');
    bonusPointsField = viewChild<NgModel>('bonusPoints');
    maxPenaltyField = viewChild<NgModel>('maxPenalty');

    private readonly formValidity = signal<boolean | undefined>(undefined);

    protected readonly submissionPolicyInvalid = signal(false);

    /** Whether the fields of the section except the timeline hold valid values, undefined until the fields exist. */
    get formValid(): boolean | undefined {
        return this.formValidity();
    }

    readonly editPolicyUrl = signal<string | undefined>(undefined);

    constructor() {
        // A field only exists while its part of the form is shown: the max penalty once static code analysis is on, the policy
        // with its edit field. That can begin after the first render, and a subscription made once after that render would
        // never see such a field, leaving the form status stale. Each subscription therefore follows its field.
        effect((onCleanup) => this.recalculateOnChangeOf(this.maxScoreField()?.valueChanges, onCleanup));
        effect((onCleanup) => this.recalculateOnChangeOf(this.bonusPointsField()?.valueChanges, onCleanup));
        effect((onCleanup) => this.recalculateOnChangeOf(this.maxPenaltyField()?.valueChanges, onCleanup));
        effect((onCleanup) => this.recalculateOnChangeOf(this.submissionPolicyUpdateComponent()?.policyForm()?.valueChanges, onCleanup));

        // A field that appears or disappears changes what counts for the validity as well, for example an invalid max penalty stops
        // counting when static code analysis is switched off. Nothing is emitted for that, so the status is recalculated here.
        // The first run only sees the fields before the first render.
        let firstRun = true;
        effect(() => {
            this.maxScoreField();
            this.bonusPointsField();
            this.maxPenaltyField();
            this.submissionPolicyUpdateComponent();
            if (firstRun) {
                firstRun = false;
                return;
            }
            untracked(() => this.calculateFormStatus());
        });
    }

    ngAfterViewInit() {
        this.setEditPolicyPageLink();
    }

    private recalculateOnChangeOf(changes: Observable<unknown> | null | undefined, onCleanup: EffectCleanupRegisterFn) {
        const subscription = changes?.subscribe(() => this.calculateFormStatus());
        onCleanup(() => subscription?.unsubscribe());
    }

    /**
     * Flushes pending text-mode grading-instruction markdown before the host save disables this form. Leads the user to a rejected text.
     *
     * @returns false when that text was rejected and the host must abort the save.
     */
    prepareForSave(): boolean {
        return this.gradingInstructionsCheck.prepareForSave();
    }

    calculateFormStatus() {
        const programmingExercise = this.programmingExercise();
        // Bonus points are only entered (and the field only rendered) when the exercise is INCLUDED_COMPLETELY,
        // so its validity must not block the form in the other modes (the field is hidden via [hidden]).
        const bonusPointsValidOrHidden = this.bonusPointsField()?.valid || programmingExercise.includedInOverallScore !== IncludedInOverallScore.INCLUDED_COMPLETELY;
        // The simple mode has no field for the penalty unless its value is invalid.
        const maxPenaltyValidOrHidden = this.maxPenaltyField()?.valid !== false || !programmingExercise.staticCodeAnalysisEnabled;
        const scoreFieldsValid = this.maxScoreField()?.valid && bonusPointsValidOrHidden && maxPenaltyValidOrHidden;
        const submissionPolicy = this.submissionPolicyUpdateComponent();
        this.formValidity.set(Boolean(scoreFieldsValid && !submissionPolicy?.invalid));
        // The policy counts as invalid until its form exists, which must not open the fold.
        this.submissionPolicyInvalid.set(!!submissionPolicy?.invalid && !!submissionPolicy.policyForm());
    }

    onIncludedInOverallScoreChange(includedInOverallScore: IncludedInOverallScore): void {
        const programmingExercise = this.programmingExercise();
        programmingExercise.includedInOverallScore = includedInOverallScore;
        if (!programmingExercise.maxPoints) {
            programmingExercise.maxPoints = 1;
        }
        if (includedInOverallScore !== IncludedInOverallScore.INCLUDED_COMPLETELY) {
            programmingExercise.bonusPoints = 0;
        }
        this.calculateFormStatus();
    }

    private setEditPolicyPageLink(): void {
        const programmingExercise = this.programmingExercise();
        const linkParts = [
            'course-management',
            getCourseFromExercise(programmingExercise)?.id,
            ...(programmingExercise?.exerciseGroup?.exam ? ['exams', programmingExercise.exerciseGroup.exam.id] : []),
            'programming-exercises',
            programmingExercise.id,
            'grading',
            'submission-policy',
        ];
        this.editPolicyUrl.set(linkParts.join('/'));
    }
}
