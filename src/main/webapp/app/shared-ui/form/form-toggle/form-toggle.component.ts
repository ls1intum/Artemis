import { Component, input, output } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { EnabledToggleComponent } from 'app/shared-ui/enabled-toggle/enabled-toggle.component';

/** A feature in a form that is switched on or off: its name and what it does, and beside them the switch. */
@Component({
    selector: 'jhi-form-toggle',
    template: `
        <div class="flex flex-wrap items-center gap-x-5 gap-y-2" [id]="toggleId()">
            <div class="min-w-0 flex-[1_1_16rem]">
                <div class="flex items-center gap-1">
                    <span class="font-medium" [jhiTranslate]="labelKey()"></span>
                    @if (helpKey(); as helpKey) {
                        <jhi-help-icon [text]="helpKey" />
                    }
                </div>
                <div class="text-muted-color" [jhiTranslate]="descriptionKey()"></div>
            </div>
            <jhi-enabled-toggle
                [enabled]="enabled()"
                [disabled]="disabled()"
                [ariaLabel]="labelKey() | artemisTranslate"
                [testId]="toggleId()"
                (enabledChange)="onChange($event)"
            />
        </div>
    `,
    host: { class: 'block text-sm' },
    imports: [TranslateDirective, ArtemisTranslatePipe, HelpIconComponent, EnabledToggleComponent],
})
export class FormToggleComponent {
    readonly labelKey = input.required<string>();
    readonly descriptionKey = input.required<string>();
    readonly helpKey = input<string>();
    readonly enabled = input.required<boolean>();
    /** Blocks the switch, for example while something else decides about the feature. */
    readonly disabled = input(false);
    /** The id of the row. The two buttons have it as their test id, followed by `-enable` and `-disable`. */
    readonly toggleId = input.required<string>();

    /** Emits only when the state changes, not when the button of the current state is pressed. */
    readonly enabledChange = output<boolean>();

    protected onChange(enabled: boolean): void {
        if (enabled !== this.enabled()) {
            this.enabledChange.emit(enabled);
        }
    }
}
