import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, model, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { faArrowUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faArrowUpRightFromSquare';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseIngestionDashboardService } from 'app/admin/course-ingestion-dashboard/course-ingestion-dashboard.service';
import { CourseIngestionStoredFieldsComponent } from 'app/admin/course-ingestion-dashboard/course-ingestion-stored-fields/course-ingestion-stored-fields.component';
import { BrowserSelection } from 'app/admin/course-ingestion-dashboard/course-ingestion-dashboard.model';
import { IngestionTypeCount } from 'app/openapi/model/ingestion-type-count';
import { CourseBrowserData } from 'app/openapi/model/course-browser-data';
import { IndexedEntity } from 'app/openapi/model/indexed-entity';
import { IndexedEntityRecord } from 'app/openapi/model/indexed-entity-record';
import { IndexedContentObject } from 'app/openapi/model/indexed-content-object';
import { MissingContent } from 'app/openapi/model/missing-content';
import { MissingEntity } from 'app/openapi/model/missing-entity';

/**
 * A unit can hold hundreds of content chunks, so both stored lists are paged rather than rendered whole. The default
 * has to be one of the sizes the paginator offers, or its rows-per-page control opens with nothing selected.
 */
const DEFAULT_PAGE_SIZE = 10;

/** A breadcrumb step back up the tree. */
interface Crumb {
    /** The entity's title; undefined falls back to fallbackKey (an untitled lecture/unit), same as heading(). */
    label?: string;
    /** Translated fallback shown when the entity has no title. */
    fallbackKey: string;
    selection: BrowserSelection;
}

/** One stored content object prepared for display, with the label the design record specifies. */
interface LabelledContentObject {
    /** Unique per entry, for row tracking and expansion. Labels repeat (one page is several chunks), so they cannot key. */
    key: string;
    label: string;
    object: IndexedContentObject;
}

/**
 * The browser's right pane: what the index holds for whatever is selected in the tree.
 *
 * Everything heavy is fetched per selection rather than with the course. A type's stored records carry the entity body
 * text and a unit's content objects run to hundreds of chunks, so loading either up front would pay for the whole
 * course to look at one part of it.
 */
@Component({
    selector: 'jhi-course-ingestion-browser-detail',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        TumAetUiButtonComponent,
        TumAetUiMessageComponent,
        TumAetUiPaginatorComponent,
        FaIconComponent,
        CourseIngestionStoredFieldsComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
    templateUrl: './course-ingestion-browser-detail.component.html',
})
export class CourseIngestionBrowserDetailComponent {
    private readonly dashboardService = inject(CourseIngestionDashboardService);
    private readonly destroyRef = inject(DestroyRef);
    private readonly router = inject(Router);
    private readonly translateService = inject(TranslateService);

    /**
     * Rebuilds the content labels when the language changes. They are translated inside a computed rather than in the
     * template, because identical labels are numbered against each other and that counting needs the resolved text.
     */
    private readonly languageChange = toSignal(this.translateService.onLangChange);

    readonly courseId = input.required<number>();
    readonly data = input.required<CourseBrowserData>();
    readonly typeCounts = input.required<IngestionTypeCount[]>();

    /** Shared with the tree, so a breadcrumb can move the selection back up. */
    readonly selection = model<BrowserSelection | undefined>(undefined);

    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;
    protected readonly faChevronRight = faChevronRight;
    protected readonly faChevronDown = faChevronDown;

    readonly records = signal<IndexedEntityRecord[]>([]);
    readonly contentObjects = signal<IndexedContentObject[]>([]);
    readonly loading = signal(false);
    readonly error = signal(false);

    readonly recordsPage = signal(0);
    readonly contentPage = signal(0);
    readonly pageSize = signal(DEFAULT_PAGE_SIZE);

    /**
     * The stored records in display order. Weaviate returns them in storage order, which reads as random, so they are
     * sorted by their displayed name here, the same way the tree sorts its nodes.
     */
    readonly sortedRecords = computed<IndexedEntityRecord[]>(() => [...this.records()].sort((a, b) => (a.title || `#${a.entityId}`).localeCompare(b.title || `#${b.entityId}`)));

    /** The visible slice of the stored records. */
    readonly pagedRecords = computed(() => slice(this.sortedRecords(), this.recordsPage(), this.pageSize()));

    /** The counts behind the type detail's tiles, taken from the coverage row the matrix already has. */
    readonly typeCount = computed<IngestionTypeCount | undefined>(() => {
        const current = this.selection();
        return current?.kind === 'type' ? this.typeCounts().find((count) => count.type === current.type) : undefined;
    });

    /** The entities of the selected type that the index does not hold, so the pane can name them. */
    readonly missingOfType = computed(() => {
        const current = this.selection();
        return current?.kind === 'type' ? this.data().missingEntities.filter((entity) => entity.type === current.type) : [];
    });

    /** The stored record of the selected lecture or unit, once its type's records have been read. */
    readonly selectedRecord = computed<IndexedEntityRecord | undefined>(() => {
        const current = this.selection();
        if (current?.kind === 'lecture') {
            return this.records().find((record) => record.entityId === current.lectureId);
        }
        if (current?.kind === 'unit') {
            return this.records().find((record) => record.entityId === current.unitId);
        }
        return undefined;
    });

    /** Which content collections hold something for the selected unit. */
    readonly unitContentKeys = computed<string[]>(() => {
        const current = this.selection();
        const unitId = current?.kind === 'unit' ? current.unitId : undefined;
        return unitId === undefined
            ? []
            : this.data()
                  .contentPresence.filter((presence) => presence.unitIds.includes(unitId))
                  .map((presence) => presence.key);
    });

    /**
     * The content objects in reading order, labelled. Weaviate returns them in storage order, so they are sorted by
     * their position in the unit (page number, else segment start time). A page is stored as several chunks that all
     * carry its number, so repeated labels are numbered to tell the chunks apart.
     */
    readonly labelledContent = computed<LabelledContentObject[]>(() => {
        this.languageChange();
        const sorted = [...this.contentObjects()].sort((a, b) => (positionOf(a) ?? Number.MAX_VALUE) - (positionOf(b) ?? Number.MAX_VALUE));
        const labels = sorted.map((object, index) => this.labelOf(object, index));
        const totals = new Map<string, number>();
        for (const text of labels) {
            totals.set(text, (totals.get(text) ?? 0) + 1);
        }
        const seen = new Map<string, number>();
        return sorted.map((object, index) => {
            const base = labels[index];
            const occurrence = (seen.get(base) ?? 0) + 1;
            seen.set(base, occurrence);
            const total = totals.get(base) ?? 1;
            return { key: `${index}`, label: total > 1 ? `${base} (${occurrence}/${total})` : base, object };
        });
    });

    /** The visible slice of the stored content objects. */
    readonly pagedContent = computed(() => slice(this.labelledContent(), this.contentPage(), this.pageSize()));

    /** The content this unit should have but does not, so the pane can say so rather than just showing what is there. */
    readonly missingContentOfUnit = computed<MissingContent[]>(() => {
        const current = this.selection();
        const unitId = current?.kind === 'unit' ? current.unitId : undefined;
        return unitId === undefined ? [] : this.data().contentGaps.filter((gap) => gap.lectureUnitId === unitId);
    });

    /**
     * Where "open in Artemis" should go for the current selection, and what to call it. A collection belongs to a unit,
     * so it opens the same page a unit does; anything else falls back to the course.
     */
    readonly openTarget = computed<{ link: (string | number)[]; labelKey: string } | undefined>(() => {
        const current = this.selection();
        const courseId = this.courseId();
        if (current?.kind === 'lecture') {
            return { link: ['/course-management', courseId, 'lectures', current.lectureId], labelKey: 'artemisApp.courseIngestionDashboard.browser.openLecture' };
        }
        if (current?.kind === 'unit' || current?.kind === 'collection') {
            const lectureId = this.lectureIdOfUnit(current.unitId);
            if (lectureId !== undefined) {
                return {
                    link: ['/course-management', courseId, 'lectures', lectureId, 'unit-management'],
                    labelKey: 'artemisApp.courseIngestionDashboard.browser.openUnit',
                };
            }
        }
        return { link: ['/course-management', courseId], labelKey: 'artemisApp.courseIngestionDashboard.browser.openCourse' };
    });

    private lectureIdOfUnit(unitId: number): number | undefined {
        return this.entityOf('lecture_unit', unitId)?.lectureId ?? undefined;
    }

    /**
     * The stored row the tree placed a node from, so a heading or a crumb can be drawn before its records are fetched.
     *
     * Falls back to the missing-entities list when the index has no row: a not-indexed lecture still gets a node (its
     * indexed units point to it), and the database title the server already resolved for it is what that node should
     * show, rather than a generic "untitled" placeholder that would otherwise hide exactly the lecture this pane is
     * about.
     */
    private entityOf(type: string, entityId: number): IndexedEntity | MissingEntity | undefined {
        const indexed = this.data().entities.find((entity) => entity.type === type && entity.entityId === entityId);
        if (indexed) {
            return indexed;
        }
        const missing = this.data().missingEntities.find((entity) => entity.type === type && entity.entityId === entityId);
        // The parent lecture comes across for lecture units and is what the open link and the breadcrumb are built
        // from, so dropping it here would leave a unit that the tree draws under its lecture navigating to the course.
        return missing;
    }

    /**
     * The heading for the current selection, paired with the open link on one row.
     *
     * Resolved from the entities the course already loaded rather than from the selection's stored records, so it is
     * there on the first frame instead of appearing as "untitled" until the fetch lands. `text` wins when the index has a
     * title; `key` is the translated name of a type or collection, and the fallback when a row has no title.
     */
    readonly heading = computed<{ text?: string; key?: string }>(() => {
        const current = this.selection();
        switch (current?.kind) {
            case 'type':
                return { key: 'artemisApp.courseIngestionDashboard.matrix.type.' + current.type };
            case 'collection':
                return { key: 'artemisApp.courseIngestionDashboard.browser.content_' + current.key };
            case 'lecture':
                return { text: this.entityOf('lecture', current.lectureId)?.title ?? undefined, key: 'artemisApp.courseIngestionDashboard.browser.untitledLecture' };
            case 'unit':
                return { text: this.entityOf('lecture_unit', current.unitId)?.title ?? undefined, key: 'artemisApp.courseIngestionDashboard.browser.untitledUnit' };
            default:
                return {};
        }
    });

    /** The path back up the tree from the current selection. */
    readonly breadcrumbs = computed<Crumb[]>(() => {
        const current = this.selection();
        if (current?.kind === 'unit' || current?.kind === 'collection') {
            const unitId = current.unitId;
            const unit = this.entityOf('lecture_unit', unitId);
            const crumbs: Crumb[] = [];
            const lectureId = unit?.lectureId ?? undefined;
            if (lectureId !== undefined) {
                const lecture = this.entityOf('lecture', lectureId);
                crumbs.push({
                    label: lecture?.title ?? undefined,
                    fallbackKey: 'artemisApp.courseIngestionDashboard.browser.untitledLecture',
                    selection: { kind: 'lecture', lectureId },
                });
            }
            // Content whose unit is gone from the index has nothing to go back up to: the unit has no pane of its own,
            // so a crumb for it would read "untitled unit" and lead nowhere. Its content is reached from the orphaned
            // group in the tree instead.
            if (current.kind === 'collection' && unit !== undefined) {
                crumbs.push({ label: unit.title ?? undefined, fallbackKey: 'artemisApp.courseIngestionDashboard.browser.untitledUnit', selection: { kind: 'unit', unitId } });
            }
            return crumbs;
        }
        return [];
    });

    constructor() {
        effect(() => {
            const current = this.selection();
            if (!current) {
                return;
            }
            // A lecture or a unit is one row of its type, so the type's records answer both.
            if (current.kind === 'type' || current.kind === 'lecture' || current.kind === 'unit') {
                this.loadRecords(current.kind === 'type' ? current.type : current.kind === 'lecture' ? 'lecture' : 'lecture_unit');
            }
            if (current.kind === 'collection') {
                this.loadContentObjects(current.unitId, current.key);
            }
        });
    }

    /** Which stored records are expanded, by their row key. Reset whenever a new selection loads. */
    protected readonly expandedRows = signal<ReadonlySet<string>>(new Set());

    /**
     * The in-flight records/content request, if any. loadRecords and loadContentObjects are mutually exclusive per
     * selection but a fast reselection can start a new one before the previous resolves; without cancelling it here, a
     * slower earlier response can arrive after a newer one and overwrite it with data for the wrong selection.
     */
    private pendingRequest?: Subscription;

    /**
     * A compact label for a stored content object, per the design record: a page number where the object has one,
     * otherwise a segment start time, otherwise its position in the list. Translated here rather than in the template
     * because labelledContent numbers repeated labels against each other and needs the resolved text to compare.
     */
    private labelOf(object: IndexedContentObject, index: number): string {
        const properties: Record<string, unknown> = object.properties ?? {};
        const page = properties['page_number'] ?? properties['display_page_number'];
        if (typeof page === 'number') {
            return this.translateService.instant('artemisApp.courseIngestionDashboard.browser.contentLabel.page', { page });
        }
        const segmentStart = properties['segment_start_time'];
        if (typeof segmentStart === 'number') {
            return this.translateService.instant('artemisApp.courseIngestionDashboard.browser.contentLabel.segment', { seconds: segmentStart });
        }
        return this.translateService.instant('artemisApp.courseIngestionDashboard.browser.contentLabel.position', { position: index + 1 });
    }

    protected onRecordsPageChange(page: number): void {
        this.recordsPage.set(page);
        this.expandedRows.set(new Set());
    }

    protected onContentPageChange(page: number): void {
        this.contentPage.set(page);
        this.expandedRows.set(new Set());
    }

    /** Changing the page size returns to the first page, since the old page number indexes a different-sized list. */
    protected onPageSizeChange(size: number): void {
        this.pageSize.set(size);
        this.recordsPage.set(0);
        this.contentPage.set(0);
        this.expandedRows.set(new Set());
    }

    protected toggleRow(key: string): void {
        const expanded = new Set(this.expandedRows());
        if (!expanded.delete(key)) {
            expanded.add(key);
        }
        this.expandedRows.set(expanded);
    }

    /** Opens the Artemis page behind the current selection. */
    openInArtemis(): void {
        const target = this.openTarget();
        if (target) {
            void this.router.navigate(target.link);
        }
    }

    /** Moves the selection to a breadcrumb, which the tree picks up and reveals. */
    select(selection: BrowserSelection): void {
        this.selection.set(selection);
    }

    private loadRecords(type: string): void {
        this.pendingRequest?.unsubscribe();
        this.loading.set(true);
        this.error.set(false);
        this.expandedRows.set(new Set());
        this.recordsPage.set(0);
        this.contentObjects.set([]);
        this.pendingRequest = this.dashboardService
            .getIndexedEntityRecords(this.courseId(), type)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (records) => {
                    this.records.set(records);
                    this.loading.set(false);
                },
                error: () => {
                    this.records.set([]);
                    this.error.set(true);
                    this.loading.set(false);
                },
            });
    }

    private loadContentObjects(unitId: number, key: string): void {
        this.pendingRequest?.unsubscribe();
        this.loading.set(true);
        this.error.set(false);
        this.expandedRows.set(new Set());
        this.contentPage.set(0);
        this.pendingRequest = this.dashboardService
            .getUnitContent(this.courseId(), unitId, key)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (objects) => {
                    this.contentObjects.set(objects);
                    this.loading.set(false);
                },
                error: () => {
                    this.contentObjects.set([]);
                    this.error.set(true);
                    this.loading.set(false);
                },
            });
    }
}

/** The page-sized window into a list. */
function slice<T>(items: T[], page: number, pageSize: number): T[] {
    const start = page * pageSize;
    return items.slice(start, start + pageSize);
}

/**
 * Where a content object sits within its unit: its page number, else its segment start time. The two never mix within
 * one collection, so comparing the raw values orders each collection correctly. Objects without either sort last.
 */
function positionOf(object: IndexedContentObject): number | undefined {
    const properties: Record<string, unknown> = object.properties ?? {};
    const page = properties['page_number'] ?? properties['display_page_number'];
    if (typeof page === 'number') {
        return page;
    }
    const segmentStart = properties['segment_start_time'];
    return typeof segmentStart === 'number' ? segmentStart : undefined;
}
