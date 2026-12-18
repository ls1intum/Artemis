import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { Component, OnDestroy, computed, effect, inject, input, viewChildren } from '@angular/core';
import { faClipboard } from '@fortawesome/free-solid-svg-icons/faClipboard';
import { faInfoCircle } from '@fortawesome/free-solid-svg-icons/faInfoCircle';
import { faMinus } from '@fortawesome/free-solid-svg-icons/faMinus';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { ExpandableSectionComponent } from 'app/assessment/manage/assessment-instructions/expandable-section/expandable-section.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';

/** A criterion prepared for display in instructor order, together with its live "applied" counter. */
export interface SortedGradingCriterion {
    title: string;
    instructions: GradingInstruction[];
}

@Component({
    selector: 'jhi-structured-grading-instructions-assessment-layout',
    templateUrl: './structured-grading-instructions-assessment-layout.component.html',
    styleUrls: ['./structured-grading-instructions-assessment-layout.component.css'],
    imports: [
        FaIconComponent,
        TranslateDirective,
        ExpandableSectionComponent,
        TumAetUiTooltipDirective,
        HelpIconComponent,
        MarkdownDirective,
        TumAetUiCheckboxComponent,
        TumAetUiTagComponent,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        TumAetUiButtonComponent,
        TumAetUiMessageComponent,
    ],
})
export class StructuredGradingInstructionsAssessmentLayoutComponent implements OnDestroy {
    protected readonly selectionService = inject(GradingInstructionSelectionService);
    private readonly deleteDialogService = inject(DeleteDialogService);

    private static nextArmHintId = 0;
    /** Describes every arm button, so screen readers announce how to apply an instruction without dragging it. */
    protected readonly armHintId = `sgi-arm-hint-${StructuredGradingInstructionsAssessmentLayoutComponent.nextArmHintId++}`;

    public readonly criteria = input.required<GradingCriterion[]>();
    readonly readonly = input<boolean>();
    /** How many of the instructions are applied, and how many exist; shown at the end of the toolbar of Expand All and Collapse All. */
    readonly appliedCount = input<{ applied: number; total: number }>();
    readonly allowArming = input(true);
    readonly allowDrop = computed(() => !this.readonly());
    // Icons
    faInfoCircle = faInfoCircle;
    faClipboard = faClipboard;
    faMinus = faMinus;
    faPlus = faPlus;

    readonly expandableSections = viewChildren(ExpandableSectionComponent);

    constructor() {
        effect(() => this.selectionService.setCriteria(this.criteria() ?? []));
    }

    /**
     * Preserve the instructor's rubric order in the assessment editor.
     */
    readonly sortedCriteria = computed<SortedGradingCriterion[]>(() =>
        (this.criteria() ?? []).map((criterion) => ({
            title: criterion.title,
            instructions: criterion.structuredGradingInstructions ?? [],
        })),
    );

    readonly selectable = computed(() => !this.readonly() && this.selectionService.isSelectable());

    readonly appliedCountPerCriterion = computed(() => {
        const applied = this.selectionService.appliedInstructionIds();
        return this.sortedCriteria().map((criterion) => criterion.instructions.filter((instruction) => instruction.id !== undefined && applied.has(instruction.id)).length);
    });

    collapseAll() {
        this.expandableSections().forEach((section) => {
            if (!section.isCollapsed()) {
                section.toggleCollapsed();
            }
        });
    }

    expandAll() {
        this.expandableSections().forEach((section) => {
            if (section.isCollapsed()) {
                section.toggleCollapsed();
            }
        });
    }

    isApplied(instruction: GradingInstruction): boolean {
        return this.selectionService.isApplied(instruction);
    }

    /**
     * Whether the instruction is applied to a referenced element (a line of code, a diagram element, a text block)
     * only. Its feedback belongs to that element, so it can be removed there but not from the feedback list.
     */
    isLockedByReferencedFeedback(instruction: GradingInstruction): boolean {
        return this.isApplied(instruction) && !this.selectionService.isRemovable(instruction);
    }

    /**
     * Drag stays enabled until a finite {@link GradingInstruction.usageCount} is exhausted. Zero or an unset limit
     * means unlimited, so the instruction can be dropped onto further targets even after it was checked.
     */
    isDraggable(instruction: GradingInstruction): boolean {
        if (!this.allowDrop()) {
            return false;
        }
        return this.selectionService.canApplyInstruction(instruction);
    }

    /**
     * Applying an instruction via its checkbox is equivalent to dropping it onto the feedback list. Un-applying it
     * deletes every feedback card that instruction produced.
     */
    toggleApplied(event: Event, instruction: GradingInstruction): void {
        event.preventDefault();
        if (this.isLockedByReferencedFeedback(instruction)) {
            return;
        }
        if (!this.isApplied(instruction)) {
            this.selectionService.setApplied(instruction, true);
            return;
        }
        this.deleteDialogService.openDeleteDialog({
            deleteQuestion: 'artemisApp.feedback.delete.allInstances',
            translateValues: { text: '' },
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            requireConfirmationOnlyForAdditionalChecks: false,
            delete: () => this.selectionService.setApplied(instruction, false),
        });
    }

    /**
     * {@link GradingInstruction.usageCount} of 1 is a single application, which the checkbox covers. Zero/unset means
     * unlimited, and any higher value is a finite multi-use limit; both show the stepper.
     */
    isMultiUse(instruction: GradingInstruction): boolean {
        return (instruction.usageCount ?? 0) !== 1;
    }

    setScore(nr: number) {
        return nr > 0 ? `+${nr}` : `${nr}`;
    }
    /**
     * Connects the SGI with the Feedback of a Submission Element in assessment detail
     * @param {Event} event - The drag event
     * @param {Object} instruction - The SGI element that should be connected with the feedback on drop
     * the corresponding drop method is in AssessmentDetailComponent
     */
    drag(event: DragEvent, instruction: GradingInstruction) {
        if (!this.isDraggable(instruction)) {
            event.preventDefault();
            return;
        }
        // The mimetype has to be text/plain to enable dragging into an external application, e.g, Apollon, which shows
        // the title of the instruction's criterion on the assessment it links.
        event.dataTransfer?.setData('text/plain', JSON.stringify(this.selectionService.withCriterionTitle(instruction)));
    }
    /** An assessment shows one instruction list; once it is gone, nothing would show which instruction is armed. */
    ngOnDestroy(): void {
        this.selectionService.clearArmedInstruction();
    }
}
