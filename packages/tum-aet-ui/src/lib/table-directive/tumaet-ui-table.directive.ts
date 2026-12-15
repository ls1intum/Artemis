import { Directive, booleanAttribute, computed, input, numberAttribute, output } from '@angular/core';

export type TumAetUiTableSize = 'small' | 'normal' | 'large';

export interface TumAetUiTableSortEvent {
    field: string;
    order: number;
}

/** The size only changes the body cells: every column header is 30px high and horizontally padded like its cells. */
const SIZE_PADDING: Record<TumAetUiTableSize, string> = {
    small: 'tumaet:[&>thead_th]:px-2 tumaet:[&_tbody_td]:px-2 tumaet:[&_tbody_td]:py-1.5',
    normal: 'tumaet:[&>thead_th]:px-4 tumaet:[&_tbody_td]:px-4 tumaet:[&_tbody_td]:py-3',
    large: 'tumaet:[&>thead_th]:px-5 tumaet:[&_tbody_td]:px-5 tumaet:[&_tbody_td]:py-4',
};

const HEADER_CLASSES =
    'tumaet:[&>thead_th]:h-[30px] tumaet:[&>thead_th]:py-0 tumaet:[&>thead_th]:text-start tumaet:[&>thead_th]:font-semibold tumaet:[&>thead_th]:whitespace-nowrap ' +
    'tumaet:[&>thead_th]:sticky tumaet:[&>thead_th]:top-0 tumaet:[&>thead_th]:z-10 ' +
    'tumaet:[&>thead_th]:bg-table-header tumaet:[&>thead_th]:text-text tumaet:[&>thead_th]:border-b tumaet:[&>thead_th]:border-border';

/**
 * Body rows have a rule below them except the final row of the final `<tbody>`, whose edge is supplied by the table frame
 * or the footer. The final row of each preceding `<tbody>` keeps its rule to separate it from the next body.
 * `border-separate` draws a border on cells only, never on a `<tfoot>`, so footer cells carry a heavier rule above them.
 * Inside `tumaet-ui-table-layout`, the layout leaves out the header rule (see `tailwind.css`).
 */
const BODY_CLASSES =
    'tumaet:[&_tbody_td]:text-text tumaet:[&_tbody>tr:not(:last-child)>td]:border-b tumaet:[&_tbody>tr:not(:last-child)>td]:border-border ' +
    'tumaet:[&_tbody>tr:not(:last-child)>th]:border-b tumaet:[&_tbody>tr:not(:last-child)>th]:border-border ' +
    'tumaet:[&_tbody:not(:last-of-type)>tr:last-child>td]:border-b tumaet:[&_tbody:not(:last-of-type)>tr:last-child>td]:border-border ' +
    'tumaet:[&_tbody:not(:last-of-type)>tr:last-child>th]:border-b tumaet:[&_tbody:not(:last-of-type)>tr:last-child>th]:border-border ' +
    'tumaet:[&_tfoot_td]:border-t-2 tumaet:[&_tfoot_td]:border-border tumaet:[&_tfoot_th]:border-t-2 tumaet:[&_tfoot_th]:border-border';

const CORNER_CLASSES =
    'tumaet:[&>thead>tr:first-child>th:first-child]:rounded-ss-md tumaet:[&>thead>tr:first-child>th:last-child]:rounded-se-md ' +
    'tumaet:[&:not(:has(>tfoot))>tbody:last-child>tr:last-child>:first-child]:rounded-es-md ' +
    'tumaet:[&:not(:has(>tfoot))>tbody:last-child>tr:last-child>:last-child]:rounded-ee-md ' +
    'tumaet:[&:has(>tfoot)>tfoot>tr:last-child>:first-child]:rounded-es-md tumaet:[&:has(>tfoot)>tfoot>tr:last-child>:last-child]:rounded-ee-md';

const STRIPED_CLASSES = 'tumaet:[&_tbody_tr:nth-child(odd)]:bg-table-striped-background';

const HOVER_CLASSES = 'tumaet:[&_tbody_tr:hover]:bg-hover-background';

/**
 * Styles a native `<table>` as a kit data table, with a 30px column header that sticks to the top of its scroll container.
 * Sorting is controlled: put `tumAetUiSortableColumn` on the header cells, sort the rows on `sortChange` and bind `sortField`
 * and `sortOrder` back. Inside `tumaet-ui-table-layout` the table becomes the scrolling body of the data table frame.
 */
@Directive({
    selector: 'table[tumAetUiTable]',
    host: {
        '[class]': 'hostClasses()',
    },
})
export class TumAetUiTableDirective {
    /** Padding of the cells. Column headers stay 30px high at every size. */
    readonly size = input<TumAetUiTableSize>('normal');

    readonly striped = input(false, { transform: booleanAttribute });

    readonly rowHover = input(false, { transform: booleanAttribute });

    /** Field the rows are currently sorted by, matched against the `tumAetUiSortableColumn` of each header. */
    readonly sortField = input<string | undefined>(undefined);

    /** Direction of `sortField`: 1 ascending, -1 descending, 0 unsorted. */
    readonly sortOrder = input(1, { transform: numberAttribute });

    /** Order requested when the reader sorts by a column other than `sortField`. Sorting by `sortField` again inverts `sortOrder`. */
    readonly defaultSortOrder = input(1, { transform: numberAttribute });

    /**
     * Emits the `field` and `order` the reader requests by activating a sortable header. The directive does not reorder rows or change
     * `sortField` and `sortOrder`: the consumer sorts and binds both back.
     */
    readonly sortChange = output<TumAetUiTableSortEvent>();

    protected readonly hostClasses = computed(() => {
        const parts = [
            'tumaet-ui-table tumaet:w-full tumaet:rounded-md tumaet:border tumaet:border-border tumaet:border-separate tumaet:border-spacing-0 tumaet:text-sm',
            SIZE_PADDING[this.size()],
            HEADER_CLASSES,
            BODY_CLASSES,
            CORNER_CLASSES,
        ];
        if (this.striped()) {
            parts.push(STRIPED_CLASSES);
        }
        if (this.rowHover()) {
            parts.push(HOVER_CLASSES);
        }
        return parts.join(' ');
    });

    requestSort(field: string): void {
        const order = this.sortField() === field ? this.sortOrder() * -1 : this.defaultSortOrder();
        this.sortChange.emit({ field, order });
    }
}
