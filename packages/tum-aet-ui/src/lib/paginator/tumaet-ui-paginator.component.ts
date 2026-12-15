import { Directionality } from '@angular/cdk/bidi';
import { ChangeDetectionStrategy, Component, DestroyRef, booleanAttribute, computed, inject, input, numberAttribute, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faAngleLeft, faAngleRight, faAnglesLeft, faAnglesRight, faChevronDown } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiTranslatePipe } from '../i18n/tumaet-ui-translate.pipe';

const PAGE_LINK_SIZE = 3;
const NAV_BUTTON_CLASSES =
    'tumaet:inline-flex tumaet:h-7 tumaet:min-w-7 tumaet:shrink-0 tumaet:cursor-pointer tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:rounded-md tumaet:border-0 tumaet:bg-transparent tumaet:px-1.5 tumaet:text-xs tumaet:tabular-nums tumaet:text-text tumaet:transition-colors tumaet:hover:bg-hover-background tumaet:disabled:pointer-events-none tumaet:disabled:opacity-40';

/**
 * Controlled, single-line paginator (at most 40px high) with zero-based page indexes. It never changes `page` or `pageSize` itself:
 * handle `pageChange` and `pageSizeChange` and bind the new values back. It adapts to its own width rather than the viewport, and is
 * meant for the footer of `tumaet-ui-table-layout`, marked with `tumAetUiTableFooter`.
 */
@Component({
    selector: 'tumaet-ui-paginator',
    templateUrl: './tumaet-ui-paginator.component.html',
    imports: [FaIconComponent, FormsModule, TumAetUiTranslatePipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiPaginatorComponent {
    private readonly directionality = inject(Directionality);
    private readonly destroyRef = inject(DestroyRef);

    private readonly direction = signal(this.directionality.value);

    /** Accessible name of the navigation landmark. Defaults to the translated "Pagination"; set it when a page has several paginators. */
    readonly ariaLabel = input<string>();
    /** Total records in the consumer-owned result set. */
    readonly totalRecords = input(0, { transform: numberAttribute });
    /** Zero-based active page index. */
    readonly page = input(0, { transform: numberAttribute });
    /** Controlled number of records per page. */
    readonly pageSize = input(50, { transform: numberAttribute });
    /** Choices of the page-size select. Include the current `pageSize`, otherwise the select shows no value. */
    readonly pageSizeOptions = input<number[]>([10, 20, 50, 100, 200]);
    readonly disabled = input(false, { transform: booleanAttribute });
    /** Draws a border above the paginator. Turn it off where the content above already ends in one. */
    readonly showSeparator = input(true, { transform: booleanAttribute });
    /** Shows the range of records on the page, such as "41–60 of 128", which shrinks to the total in a narrow paginator. */
    readonly showCurrentPageReport = input(true, { transform: booleanAttribute });

    /** Keeps the page-size select available in narrow tables where the rows themselves can scroll. */
    readonly compactPageSize = input(false, { transform: booleanAttribute });
    /** Shows the page-size select. A paginator narrower than 36rem hides it unless `compactPageSize` is set. */
    readonly showRowsPerPage = input(true, { transform: booleanAttribute });

    /** Requests a zero-based page without mutating `page`. */
    readonly pageChange = output<number>();
    /** Requests a page size without mutating `pageSize`. It does not request a page, so reset `page`, usually to 0, as well. */
    readonly pageSizeChange = output<number>();

    protected readonly firstPageIcon = computed(() => (this.direction() === 'rtl' ? faAnglesRight : faAnglesLeft));
    protected readonly previousPageIcon = computed(() => (this.direction() === 'rtl' ? faAngleRight : faAngleLeft));
    protected readonly nextPageIcon = computed(() => (this.direction() === 'rtl' ? faAngleLeft : faAngleRight));
    protected readonly lastPageIcon = computed(() => (this.direction() === 'rtl' ? faAnglesLeft : faAnglesRight));
    protected readonly pageSizeIcon = faChevronDown;

    protected readonly navButtonClasses = NAV_BUTTON_CLASSES;
    protected readonly selectedPageClasses = NAV_BUTTON_CLASSES.replace('tumaet:bg-transparent', 'tumaet:bg-primary/15').replace(
        'tumaet:text-text',
        'tumaet:font-semibold tumaet:text-accent',
    );

    protected readonly totalPages = computed(() => Math.max(1, Math.ceil(this.totalRecords() / Math.max(1, this.pageSize()))));
    protected readonly clampedPage = computed(() => Math.min(Math.max(0, this.page()), this.totalPages() - 1));
    protected readonly isFirst = computed(() => this.clampedPage() <= 0);
    protected readonly isLast = computed(() => this.clampedPage() >= this.totalPages() - 1);
    protected readonly rangeBegin = computed(() => (this.totalRecords() === 0 ? 0 : this.clampedPage() * this.pageSize() + 1));
    protected readonly rangeEnd = computed(() => Math.min(this.totalRecords(), (this.clampedPage() + 1) * this.pageSize()));

    protected readonly visiblePages = computed(() => {
        const total = this.totalPages();
        const size = Math.min(PAGE_LINK_SIZE, total);
        let start = Math.max(0, this.clampedPage() - Math.floor(size / 2));
        const end = Math.min(total, start + size);
        start = Math.max(0, end - size);
        return Array.from({ length: end - start }, (_, i) => start + i);
    });

    constructor() {
        const directionChanges = this.directionality.change.subscribe((direction) => this.direction.set(direction));
        this.destroyRef.onDestroy(() => directionChanges.unsubscribe());
    }

    protected goToPage(target: number): void {
        if (!this.disabled() && target !== this.page() && target >= 0 && target < this.totalPages()) {
            this.pageChange.emit(target);
        }
    }

    protected goToFirst(): void {
        if (!this.disabled() && !this.isFirst()) {
            this.pageChange.emit(0);
        }
    }

    protected goToPrevious(): void {
        if (!this.disabled() && !this.isFirst()) {
            this.pageChange.emit(this.clampedPage() - 1);
        }
    }

    protected goToNext(): void {
        if (!this.disabled() && !this.isLast()) {
            this.pageChange.emit(this.clampedPage() + 1);
        }
    }

    protected goToLast(): void {
        if (!this.disabled() && !this.isLast()) {
            this.pageChange.emit(this.totalPages() - 1);
        }
    }

    protected onPageSizeChange(value: number): void {
        this.pageSizeChange.emit(value);
    }
}
