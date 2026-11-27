import { ChangeDetectionStrategy, Component, contentChildren, input } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import type { IconProp } from '@fortawesome/fontawesome-svg-core';
import type { TumAetUiEmptyStateVariant } from './tumaet-ui-empty-state.variants';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateDocumentationDirective } from './tumaet-ui-empty-state-slot.directive';

/**
 * Presents a consistent empty state for views without content, including empty search results, while leaving
 * actions and documentation links to the host application. Both content slots are optional. Project each action
 * with `[tumAetUiEmptyStateActions]` and a documentation link with `[tumAetUiEmptyStateDocumentation]`.
 */
@Component({
    selector: 'tumaet-ui-empty-state',
    templateUrl: './tumaet-ui-empty-state.component.html',
    styleUrl: './tumaet-ui-empty-state.component.scss',
    imports: [FaIconComponent, NgTemplateOutlet],
    host: {
        class: 'tumaet-ui-empty-state tumaet:flex tumaet:flex-col tumaet:items-center tumaet:gap-4 tumaet:text-center',
        '[attr.data-variant]': 'variant()',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiEmptyStateComponent {
    protected readonly actions = contentChildren(TumAetUiEmptyStateActionsDirective);
    protected readonly documentation = contentChildren(TumAetUiEmptyStateDocumentationDirective);

    /** Decorative icon shown above the empty state content. */
    readonly icon = input<IconProp>();

    /** Visual treatment of the decorative icon container. */
    readonly variant = input<TumAetUiEmptyStateVariant>('outlined');

    /** Optional heading that describes what content is missing. */
    readonly title = input<string>();

    /** Optional explanation shown below the heading. */
    readonly description = input<string>();
}
