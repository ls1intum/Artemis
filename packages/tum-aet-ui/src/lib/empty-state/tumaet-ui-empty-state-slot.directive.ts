import { Directive, TemplateRef, inject } from '@angular/core';

/** Marks an `<ng-template>` as one action of a `tumaet-ui-empty-state`, such as a button. Several actions sit side by side in their order. */
@Directive({ selector: '[tumAetUiEmptyStateActions]' })
export class TumAetUiEmptyStateActionsDirective {
    /** @internal Rendered by the empty state in its action area. */
    readonly template = inject(TemplateRef<unknown>);
}

/** Marks an `<ng-template>` as the documentation link of a `tumaet-ui-empty-state`, shown below the actions. */
@Directive({ selector: '[tumAetUiEmptyStateDocumentation]' })
export class TumAetUiEmptyStateDocumentationDirective {
    /** @internal Rendered by the empty state below its actions. */
    readonly template = inject(TemplateRef<unknown>);
}
