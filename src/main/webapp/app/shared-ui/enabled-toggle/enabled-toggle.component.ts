import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';

/**
 * A two-button Enabled / Disabled segmented control, used for the course-level AI feature switches (Iris, Athena).
 *
 * Purely presentational: it renders the current state and reports the state the user asked for. Persisting that state,
 * and rolling it back when the request fails, is the caller's job.
 *
 * The colours live here rather than in a Tailwind utility because Angular's emulated encapsulation gives a component's
 * own selectors higher specificity than a utility class, so a `bg-*` binding would be overridden by the base button
 * rule and the active state would render uncoloured.
 */
@Component({
    selector: 'jhi-enabled-toggle',
    imports: [TranslateDirective, FaIconComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    template: `
        <div class="enabled-toggle-group" role="group" [attr.aria-label]="ariaLabel()">
            <button
                type="button"
                class="enabled-toggle-btn"
                [class.enabled-toggle-btn--active-on]="enabled()"
                [attr.aria-pressed]="enabled()"
                [disabled]="disabled()"
                [attr.data-testid]="testId() ? testId() + '-enable' : undefined"
                (click)="enabledChange.emit(true)"
            >
                <fa-icon [icon]="faCheck" />
                <span jhiTranslate="global.generic.enabled"></span>
            </button>
            <button
                type="button"
                class="enabled-toggle-btn"
                [class.enabled-toggle-btn--active-off]="!enabled()"
                [attr.aria-pressed]="!enabled()"
                [disabled]="disabled()"
                [attr.data-testid]="testId() ? testId() + '-disable' : undefined"
                (click)="enabledChange.emit(false)"
            >
                <fa-icon [icon]="faTimes" />
                <span jhiTranslate="global.generic.disabled"></span>
            </button>
        </div>
    `,
    styles: [
        `
            /* As wide as its labels and as high as the other controls of a page. */
            :host {
                display: block;
                width: fit-content;
            }

            .enabled-toggle-group {
                display: flex;
                height: var(--control-height);
                border: 1px solid var(--tumaet-ui-border-color);
                border-radius: var(--tumaet-ui-radius-md);
                overflow: hidden;
            }

            .enabled-toggle-btn {
                flex: 1;
                display: inline-flex;
                align-items: center;
                justify-content: center;
                gap: 0.4rem;
                padding: 0 0.625rem;
                border: none;
                background: var(--overview-card-nested-bg, var(--tumaet-ui-content-background));
                color: var(--tumaet-ui-muted-color);
                font-weight: 500;
                font-size: var(--text-sm);
                cursor: pointer;
                transition: all 0.2s ease;
            }

            .enabled-toggle-btn:disabled {
                cursor: not-allowed;
                opacity: 0.6;
            }

            .enabled-toggle-btn:first-child {
                border-right: 1px solid var(--tumaet-ui-border-color);
            }

            .enabled-toggle-btn--active-on {
                background: var(--tumaet-ui-state-success);
                color: var(--tumaet-ui-state-success-contrast);
                font-weight: 600;
            }

            .enabled-toggle-btn--active-off {
                background: var(--tumaet-ui-state-danger);
                color: var(--tumaet-ui-state-danger-contrast);
                font-weight: 600;
            }

            /* The narrowest screens have no room for the icons: the control would stick out of the card around it. */
            @media (max-width: 359.98px) {
                .enabled-toggle-btn {
                    padding: 0 0.375rem;
                }

                .enabled-toggle-btn fa-icon {
                    display: none;
                }
            }
        `,
    ],
})
export class EnabledToggleComponent {
    protected readonly faCheck = faCheck;
    protected readonly faTimes = faTimes;

    readonly enabled = input.required<boolean>();
    /** Describes what is being switched, for screen readers. */
    readonly ariaLabel = input<string>();
    /** When set, the two buttons get `<testId>-enable` and `<testId>-disable` as their test ids. */
    readonly testId = input<string>();
    /** Blocks both buttons, e.g. while the state they would switch is still loading. */
    readonly disabled = input(false);

    readonly enabledChange = output<boolean>();
}
