import { Directive } from '@angular/core';

/**
 * Marks an element projected into `tumaet-ui-table-layout` as an action of its empty state, such as a button that creates the first
 * entry. Put it on a direct child of the layout; the element is shown only while `empty` is set.
 */
@Directive({ selector: '[tumAetUiTableEmptyLayoutActions]' })
export class TumAetUiTableEmptyLayoutActionsDirective {}
