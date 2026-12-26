import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleQuestion } from '@fortawesome/free-solid-svg-icons/faCircleQuestion';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

/**
 * The round question-mark button next to a label of the Advanced view, which explains the field in a tooltip. It is a button so keyboard users reach the
 * explanation as well.
 */
@Component({
    selector: 'jhi-sandbox-help',
    template: `<button
        type="button"
        class="inline-flex size-6 items-center justify-center rounded-full border-0 bg-transparent p-0 text-muted-color hover:bg-(--tumaet-ui-hover-background) focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-(--tumaet-ui-focus-color) text-sm"
        [attr.aria-label]="text()"
        [tumAetUiTooltip]="text()"
    >
        <fa-icon [icon]="faCircleQuestion" />
    </button>`,
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [FaIconComponent, TumAetUiTooltipDirective],
    host: { class: 'inline-flex' },
})
export class SandboxHelpComponent {
    protected readonly faCircleQuestion = faCircleQuestion;

    /** The translated explanation. */
    readonly text = input.required<string>();
}
