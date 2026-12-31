import { AfterViewInit, Component, input, output, signal, viewChild } from '@angular/core';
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
import { FormsModule } from '@angular/forms';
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
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiButtonGroupComponent } from '@tumaet/ui-angular/button-group';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiInputGroupAddonComponent, TumAetUiInputGroupComponent } from '@tumaet/ui-angular/input-group';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { KeyValuePipe } from '@angular/common';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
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
        HelpIconComponent,
        TumAetUiButtonDirective,
        TumAetUiButtonGroupComponent,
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
    readonly programmingExerciseChange = output<ProgrammingExercise>();
    programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    importOptions = input.required<ImportOptions>();
    isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
    scoreAccuracy = input(1);
    originalExercise = input<ProgrammingExercise>();
    editable = input(true);
    criteriaGenerated = output<void>();
    readonly plagiarismEnabled = input(false);
    /** Other sections edit these values in place, so the exercise input alone cannot signal a change. */
    readonly teamMode = input(false);
    readonly staticCodeAnalysisEnabled = input(false);
    readonly assessmentType = input<AssessmentType>();
    readonly dueDate = input<Dayjs>();

    gradingInstructionsDetails = viewChild(GradingInstructionsDetailsComponent);
    readonly plagiarismComponent = viewChild(ExerciseUpdatePlagiarismComponent);
    private readonly gradingInstructionsCheck = new GradingInstructionsCheck(() => this.gradingInstructionsDetails());
    /** Set when the assessment instructions prevent saving, until their text is accepted again. */
    readonly gradingInstructionsInvalid = this.gradingInstructionsCheck.invalid;
    readonly submissionPolicyInvalid = input(false);
    readonly editPolicyUrl = signal<string | undefined>(undefined);

    ngAfterViewInit() {
        this.setEditPolicyPageLink();
    }

    /**
     * Flushes pending text-mode grading-instruction markdown before the host save disables this form. Leads the user to a rejected text.
     *
     * @returns false when that text was rejected and the host must abort the save.
     */
    prepareForSave(): boolean {
        return this.gradingInstructionsCheck.prepareForSave();
    }

    setCountOut(countOut: boolean): void {
        const exercise = this.programmingExercise();
        if (countOut === (exercise.featureBonusPoints !== undefined)) {
            return;
        }
        if (countOut) {
            exercise.featureBonusPoints = exercise.bonusPoints ?? 0;
            exercise.bonusPoints = 0;
        } else {
            exercise.bonusPoints = exercise.includedInOverallScore === IncludedInOverallScore.INCLUDED_COMPLETELY ? (exercise.featureBonusPoints ?? 0) : 0;
            exercise.featureBonusPoints = undefined;
        }
        this.programmingExerciseChange.emit(exercise);
    }

    setBonusPoints(points: number | undefined): void {
        const exercise = this.programmingExercise();
        if (exercise.featureBonusPoints !== undefined) {
            // null keeps Count out for a cleared limit, which blocks saving; undefined would mean Count in.
            exercise.featureBonusPoints = points ?? null;
        } else {
            exercise.bonusPoints = points;
        }
        this.programmingExerciseChange.emit(exercise);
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
        this.programmingExerciseChange.emit(programmingExercise);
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
