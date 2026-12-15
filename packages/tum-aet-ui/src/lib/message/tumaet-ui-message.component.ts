import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, output } from '@angular/core';
import { IconProp } from '@fortawesome/fontawesome-svg-core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faXmark } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiTranslatePipe } from '../i18n/tumaet-ui-translate.pipe';

export type TumAetUiMessageSeverity = 'info' | 'success' | 'warn' | 'error' | 'secondary' | 'contrast';

const MESSAGE_BASE = 'tumaet-ui-message';

const MESSAGE_SEVERITY: Record<TumAetUiMessageSeverity, string> = {
    info: '',
    success: '',
    warn: '',
    error: '',
    secondary: 'tumaet:bg-hover-background tumaet:text-text tumaet:outline-border',
    contrast: 'tumaet:bg-contrast-background tumaet:text-contrast tumaet:outline-contrast-background',
};

/**
 * Inline message about the state of a page or a form, such as a saved change or a failed upload. Give the text as `text`, or project
 * content when it needs markup, such as a link.
 */
@Component({
    selector: 'tumaet-ui-message',
    templateUrl: './tumaet-ui-message.component.html',
    styleUrl: './tumaet-ui-message.component.css',
    imports: [FaIconComponent, TumAetUiTranslatePipe],
    host: {
        '[attr.role]': 'messageRole()',
        '[class]': 'hostClasses()',
        '[attr.data-severity]': 'severity()',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiMessageComponent {
    /** `error` makes the message an `alert`, which a screen reader announces at once; every other severity makes it a polite `status`. */
    readonly severity = input<TumAetUiMessageSeverity>('info');

    /** Message text. While it is empty, the projected content is shown instead. */
    readonly text = input<string>();

    /** Font Awesome icon before the text. No severity brings an icon of its own. */
    readonly icon = input<IconProp>();

    /** Shows a dismiss button at the end of the message. The message does not hide itself: the host removes it on {@link dismissed}. */
    readonly dismissible = input(false, { transform: booleanAttribute });

    /** Accessible name of the dismiss button; defaults to the translated "Dismiss". */
    readonly dismissButtonAriaLabel = input<string>();

    readonly dismissed = output<void>();

    protected readonly faXmark = faXmark;

    protected readonly messageRole = computed(() => (this.severity() === 'error' ? 'alert' : 'status'));

    protected readonly hostClasses = computed(() => `${MESSAGE_BASE} ${MESSAGE_SEVERITY[this.severity()]}`.trim());
}
