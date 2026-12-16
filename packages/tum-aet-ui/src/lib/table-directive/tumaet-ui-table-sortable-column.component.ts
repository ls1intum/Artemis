import { ChangeDetectionStrategy, Component, booleanAttribute, computed, inject, input } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faSort, faSortDown, faSortUp } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiTableDirective } from './tumaet-ui-table.directive';

type TumAetUiSortDirection = 'asc' | 'desc' | 'none';

/**
 * Sortable header cell of a `table[tumAetUiTable]`, for example `<th tumAetUiSortableColumn="name">Name</th>`. Its content becomes a
 * button, a click anywhere in the cell asks the table to sort by the field through `sortChange`, and the cell shows the table's
 * current direction with an icon and `aria-sort`.
 */
@Component({
    selector: 'th[tumAetUiSortableColumn]',
    templateUrl: './tumaet-ui-table-sortable-column.component.html',
    styleUrl: './tumaet-ui-table-sortable-column.component.css',
    imports: [FaIconComponent],
    host: {
        '[class]': 'hostClasses()',
        '[attr.aria-sort]': 'ariaSort()',
        '(click)': 'onHostClick($event)',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiTableSortableColumnComponent {
    private readonly table = inject(TumAetUiTableDirective);

    /** Field this column sorts by, set as the value of the `tumAetUiSortableColumn` attribute. It is the `field` of the table's `sortChange`. */
    readonly field = input.required<string>({ alias: 'tumAetUiSortableColumn' });

    readonly disabled = input(false, { transform: booleanAttribute });

    protected readonly direction = computed<TumAetUiSortDirection>(() => {
        if (this.table.sortField() !== this.field()) {
            return 'none';
        }
        const order = this.table.sortOrder();
        if (order === 0) {
            return 'none';
        }
        return order < 0 ? 'desc' : 'asc';
    });

    protected readonly ariaSort = computed<'ascending' | 'descending' | 'none'>(() => {
        switch (this.direction()) {
            case 'asc':
                return 'ascending';
            case 'desc':
                return 'descending';
            default:
                return 'none';
        }
    });
    protected readonly sortIcon = computed(() => {
        switch (this.direction()) {
            case 'asc':
                return faSortUp;
            case 'desc':
                return faSortDown;
            default:
                return faSort;
        }
    });

    protected readonly hostClasses = computed(() => (this.disabled() ? '' : 'tumaet:cursor-pointer tumaet:select-none tumaet:hover:bg-table-header-hover'));

    protected onActivate(): void {
        this.table.requestSort(this.field());
    }

    /** The whole header cell sorts, not only the label: a click on the button itself is handled by the button. */
    protected onHostClick(event: MouseEvent): void {
        if (!this.disabled() && !(event.target as Element | null)?.closest('button')) {
            this.onActivate();
        }
    }
}
