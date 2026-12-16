import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, output } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faXmark } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiTranslatePipe } from '../i18n/tumaet-ui-translate.pipe';

export type TumAetUiChipSize = 'small';

/**
 * Compact label for a tag, filter or selected value, with an optional remove button. Give the text as `label` or project it as content;
 * text longer than the space its container leaves is truncated with an ellipsis.
 */
@Component({
    selector: 'tumaet-ui-chip',
    templateUrl: './tumaet-ui-chip.component.html',
    styleUrl: './tumaet-ui-chip.component.css',
    imports: [FaIconComponent, TumAetUiTranslatePipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiChipComponent {
    /** Text of the chip. Without it, the projected content is shown instead. */
    readonly label = input<string>();

    readonly removable = input(false, { transform: booleanAttribute });

    readonly size = input<TumAetUiChipSize>();

    /** Accessible name of the remove button. Defaults to the package's translated "Remove", so name the item when several chips are shown. */
    readonly removeAriaLabel = input<string>();

    /**
     * Emits the native event when the remove button is clicked, or when Backspace or Delete is pressed on it. The chip stays rendered: the
     * consumer removes it from its data.
     */
    readonly removed = output<Event>();

    protected readonly faXmark = faXmark;

    protected readonly chipClasses = computed(() => {
        const small = this.size() === 'small';
        const type = small ? 'tumaet:gap-1 tumaet:text-sm' : 'tumaet:gap-2 tumaet:text-base';
        const padding = small
            ? this.removable()
                ? 'tumaet:py-1 tumaet:ps-2 tumaet:pe-1'
                : 'tumaet:px-2 tumaet:py-1'
            : this.removable()
              ? 'tumaet:py-2 tumaet:ps-3 tumaet:pe-2'
              : 'tumaet:px-3 tumaet:py-2';
        // min-w-0 and max-w-full let the chip shrink to its host, which a flex or width-limited parent constrains, so a
        // long label truncates instead of overflowing.
        const base = 'tumaet:inline-flex tumaet:min-w-0 tumaet:max-w-full tumaet:items-center tumaet:rounded-2xl tumaet:bg-hover-background tumaet:text-text';
        return `${base} ${type} ${padding}`;
    });

    protected remove(event: Event): void {
        this.removed.emit(event);
    }
    protected onRemoveKeydown(event: KeyboardEvent): void {
        if (event.key === 'Backspace' || event.key === 'Delete') {
            event.preventDefault();
            this.remove(event);
        }
    }
}
