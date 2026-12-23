import { Injector, afterNextRender, inject, linkedSignal } from '@angular/core';
import type { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { scrollToFormField } from 'app/shared-ui/form/form-section/form-section-scroll';

/** The parts of the editor of the assessment instructions that the check needs. */
export type CheckedGradingInstructions = Pick<GradingInstructionsDetailsComponent, 'prepareForSave' | 'isTextAccepted' | 'focusText'>;

/**
 * Checks the assessment instructions of an exercise form. Create it in an injection context.
 * The form gives the editor of the instructions the id `gradingInstructions`, so that a rejected text can be found in the page.
 */
export class GradingInstructionsCheck {
    private readonly injector = inject(Injector);
    /** Set when the text prevents what the user wants to do, until it is accepted again. */
    private readonly rejected = linkedSignal<boolean, boolean>({
        source: () => this.details()?.isTextAccepted() !== false,
        computation: (accepted, previous) => !accepted && (previous?.value ?? false),
    });
    readonly invalid = this.rejected.asReadonly();

    /** @param details the editor of the instructions, undefined while the form does not show it */
    constructor(private readonly details: () => CheckedGradingInstructions | undefined) {}

    /**
     * Writes the text into the exercise. Leads the user to the text each time it is rejected.
     * @returns whether the text was accepted
     */
    prepareForSave(): boolean {
        const details = this.details();
        const accepted = details?.prepareForSave() !== false;
        this.rejected.set(!accepted);
        if (!accepted) {
            // The caller may still switch to the advanced mode, and only then the instructions can take the focus.
            afterNextRender(() => scrollToFormField('gradingInstructions', () => details?.focusText()), { injector: this.injector });
        }
        return accepted;
    }
}
