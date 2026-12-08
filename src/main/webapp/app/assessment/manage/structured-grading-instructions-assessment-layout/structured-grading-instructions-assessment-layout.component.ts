import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { Component, OnInit, computed, effect, inject, input, signal, viewChildren } from '@angular/core';
import { faCompress } from '@fortawesome/free-solid-svg-icons/faCompress';
import { faExpand } from '@fortawesome/free-solid-svg-icons/faExpand';
import { faInfoCircle } from '@fortawesome/free-solid-svg-icons/faInfoCircle';
import { ExpandableSectionComponent } from 'app/assessment/manage/assessment-instructions/expandable-section/expandable-section.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { GradingInstructionSelectionService, GradingInstructionWithCriterionTitle } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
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
        TumAetUiTableDirective,
        TumAetUiMessageComponent,
    ],
})
export class StructuredGradingInstructionsAssessmentLayoutComponent implements OnInit {
    private readonly selectionService = inject(GradingInstructionSelectionService);
    private readonly deleteDialogService = inject(DeleteDialogService);

    public readonly criteria = input.required<GradingCriterion[]>();
    readonly readonly = input<boolean>();
    /** How many of the instructions are applied, and how many exist; shown at the end of the toolbar of Expand All and Collapse All. */
    readonly appliedCount = input<{ applied: number; total: number }>();
    readonly allowDrop = signal<boolean>(undefined!);
    // Icons
    faInfoCircle = faInfoCircle;
    faExpand = faExpand;
    faCompress = faCompress;

    readonly expandableSections = viewChildren(ExpandableSectionComponent);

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

    constructor() {
        // A feedback card names the criterion of its instruction, which only this panel knows
        effect(() => this.selectionService.setCriteria(this.criteria() ?? []));
    }

    readonly appliedCountPerCriterion = computed(() => {
        const applied = this.selectionService.appliedInstructionIds();
        return this.sortedCriteria().map((criterion) => criterion.instructions.filter((instruction) => instruction.id !== undefined && applied.has(instruction.id)).length);
    });

    /**
     * OnInit set the allowDrop property to allow drop of SGI if not in readOnly mode
     */
    ngOnInit(): void {
        this.allowDrop.set(!this.readonly());
    }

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
        const usageLimit = instruction.usageCount ?? 0;
        if (usageLimit <= 0) {
            return true;
        }
        return this.selectionService.applicationCount(instruction) < usageLimit;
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
            deleteQuestion: 'artemisApp.feedback.delete.question',
            translateValues: { text: '' },
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            requireConfirmationOnlyForAdditionalChecks: false,
            delete: () => this.selectionService.setApplied(instruction, false),
        });
    }

    /**
     * Set the tooltip of the draggable grading instruction to be equal to the feedback detail text
     * @param {GradingInstruction} instr - the instruction object from which the feedback detail text is retrieved
     */
    setTooltip(instr: GradingInstruction) {
        return 'Feedback: ' + instr.feedback;
    }

    /**
     * Set the color of the draggable grading instruction based on the credits of the instruction
     *  @param {GradingInstruction} instr - the instruction object we set its color based on its credits
     */
    setInstrColour(instr: GradingInstruction) {
        let colour;
        if (instr.credits === 0) {
            colour = 'var(--sgi-assessment-layout-zero-background)';
        } else if (instr.credits < 0) {
            colour = 'var(--sgi-assessment-layout-negative-background)';
        } else {
            colour = 'var(--sgi-assessment-layout-positive-background)';
        }
        return colour;
    }
    setScore(nr: number) {
        return nr + 'P';
    }
    /**
     * Connects the SGI with the Feedback of a Submission Element in assessment detail
     * @param {Event} event - The drag event
     * @param {Object} instruction - The SGI element that should be connected with the feedback on drop
     * @param criterionTitle - The title of the instruction's criterion, which names the feedback it is dropped on
     * the corresponding drop method is in AssessmentDetailComponent
     */
    drag(event: DragEvent, instruction: GradingInstruction, criterionTitle?: string) {
        if (!this.isDraggable(instruction)) {
            event.preventDefault();
            return;
        }
        // The criterion's title travels with the instruction, which does not carry it, so the drop target can name the feedback after it
        const payload: GradingInstructionWithCriterionTitle = cloneWith(instruction, { criterionTitle: criterionTitle ?? this.selectionService.criterionTitleOf(instruction) });
        // The mimetype has to be text/plain to enable dragging into an external application, e.g, Apollon
        event.dataTransfer?.setData('text/plain', JSON.stringify(payload));
    }
    /**
     * disables drag if on readOnly mode
     */
    disableDrag() {
        return this.allowDrop();
    }
}
