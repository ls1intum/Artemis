import { Component, input, linkedSignal } from '@angular/core';
import { TumAetUiAccordionComponent, TumAetUiAccordionPanelComponent } from '@tumaet/ui-angular/accordion';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

/** A group of rarely used fields that is closed until the user opens it or one of its fields has to be corrected. */
@Component({
    selector: 'jhi-form-fold',
    templateUrl: './form-fold.component.html',
    styleUrl: './form-fold.component.css',
    imports: [TumAetUiAccordionComponent, TumAetUiAccordionPanelComponent, TranslateDirective],
})
export class FormFoldComponent {
    readonly titleKey = input.required<string>();
    /** Translated text that sums up the content while the fold is closed. */
    readonly summary = input<string>();
    readonly invalid = input(false);

    /** An error opens the fold. Correcting it does not close the fold below the cursor of the user. */
    protected readonly expanded = linkedSignal<boolean, boolean>({
        source: this.invalid,
        computation: (invalid, previous) => invalid || (previous?.value ?? false),
    });
}
