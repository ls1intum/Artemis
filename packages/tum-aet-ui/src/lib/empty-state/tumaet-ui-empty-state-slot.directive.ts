import { Directive, TemplateRef, inject } from '@angular/core';

/** Marks content for the action area of an empty state. */
@Directive({ selector: '[tumAetUiEmptyStateActions]' })
export class TumAetUiEmptyStateActionsDirective {
    readonly template = inject(TemplateRef<unknown>);
}

/** Marks content for the documentation area of an empty state. */
@Directive({ selector: '[tumAetUiEmptyStateDocumentation]' })
export class TumAetUiEmptyStateDocumentationDirective {
    readonly template = inject(TemplateRef<unknown>);
}
