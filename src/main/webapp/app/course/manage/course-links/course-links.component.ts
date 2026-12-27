import { Component, DestroyRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { EMPTY, Observable, Subject, Subscription, catchError, debounceTime, distinctUntilChanged, forkJoin, map, of, switchMap, takeUntil } from 'rxjs';
import { PreviousCourseOption, toPreviousCourseOptions } from 'app/course/request/course-request.model';
import { CourseForImportDTOPagingService } from 'app/course/shared/services/course-for-import-dto-paging-service';
import { SortingOrder } from 'app/foundation/pagination/pageable-table';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseLinks } from './course-links.model';
import { CourseLinksService } from './course-links.service';

/** How many courses are offered at once. Typing in the select searches the courses of the user on the server. */
const COURSE_OPTION_LIMIT = 100;

/** How long the select waits after a keystroke before it searches. */
const COURSE_SEARCH_DEBOUNCE_MS = 300;

/**
 * Shows how a course is linked to other courses and lets an instructor change it: the previous instance of a recurring
 * course, or, for a test course, the course it exists for.
 */
@Component({
    selector: 'jhi-course-links',
    templateUrl: './course-links.component.html',
    imports: [FormsModule, RouterLink, HelpIconComponent, TumAetUiButtonDirective, TumAetUiSelectComponent, TranslateDirective],
})
export class CourseLinksComponent {
    private readonly linksService = inject(CourseLinksService);
    private readonly courseSearchService = inject(CourseForImportDTOPagingService);
    private readonly alertService = inject(AlertService);
    private readonly destroyRef = inject(DestroyRef);

    readonly courseId = input.required<number>();

    /** Whether the course is a test course. A test course has a main course instead of a previous instance. */
    readonly testCourse = input(false);

    protected readonly links = signal<CourseLinks>({});

    /** The other courses of the user, the courses related to this one first. */
    protected readonly options = signal<PreviousCourseOption[]>([]);

    /** The options of the select: the courses of the user, and the previous instance if the user has no role in it. */
    protected readonly choices = computed(() => {
        const current = this.selected();
        const options = this.options();
        return current !== null && !options.some((option) => option.id === current) ? [...options, { id: current, label: this.labelOf(current) }] : options;
    });

    /** The previous course chosen in the select. */
    protected readonly selected = signal<number | null>(null);

    protected readonly isSaving = signal(false);

    /** Whether the links of the course have been read, so a choice cannot be saved just to be overwritten by the late answer of the read. */
    protected readonly loaded = signal(false);

    private readonly searchTerms = new Subject<string>();

    /** Emits when the course changes, so a search for the earlier course cannot replace the options of the current one. */
    private readonly courseChanged = new Subject<void>();

    /** Whether a typed search has answered since the course was loaded, so the initial options do not replace its result. */
    private searchedSinceLoad = false;

    /** The labels of every course seen so far, so a course keeps its name when a search no longer lists it. */
    private readonly knownLabels = new Map<number, string>();

    private loadSubscription?: Subscription;

    /** Counts the loads, so the answer of a save that started before the course was loaded again is ignored. */
    private loadGeneration = 0;

    /** Counts the saves that started or were answered, so a read of the links that started before a save may have been stored is not shown. */
    private saveRevision = 0;

    /** Whether a course other than the current previous instance is chosen. The settings around this component save it together with the course. */
    readonly hasUnsavedChoice = computed(() => !this.testCourse() && this.loaded() && this.selected() !== null && this.selected() !== (this.links().previousCourseId ?? null));

    constructor() {
        effect(() => {
            const courseId = this.courseId();
            untracked(() => this.load(courseId));
        });
        this.searchTerms
            .pipe(
                debounceTime(COURSE_SEARCH_DEBOUNCE_MS),
                // The same text is searched again for another course, since a search for the earlier course was cancelled
                map((searchTerm) => ({ courseId: this.courseId(), searchTerm })),
                distinctUntilChanged((previous, current) => previous.courseId === current.courseId && previous.searchTerm === current.searchTerm),
                // A failed search keeps the options that are shown
                switchMap(({ courseId, searchTerm }) =>
                    this.searchCourses(courseId, searchTerm).pipe(
                        takeUntil(this.courseChanged),
                        catchError(() => EMPTY),
                    ),
                ),
                takeUntilDestroyed(),
            )
            .subscribe((options) => {
                this.searchedSinceLoad = true;
                this.setOptions(options);
            });
    }

    /**
     * Searches the courses of the user for the text typed into the select.
     *
     * @param searchTerm the text typed into the search field
     */
    protected onSearch(searchTerm: string): void {
        this.searchTerms.next(searchTerm);
    }

    private load(courseId: number): void {
        // The settings stay open when the user moves to another course, so a slow response of the earlier course must not overwrite the current one
        this.loadSubscription?.unsubscribe();
        this.courseChanged.next();
        this.searchedSinceLoad = false;
        this.loaded.set(false);
        this.loadGeneration++;
        // Nothing of the earlier course is kept, so a failed load cannot offer its choice or its way out of the series for this course
        this.links.set({});
        this.selected.set(null);
        this.options.set([]);
        // A save of the earlier course ignores its answer from now on, so it no longer keeps the buttons busy
        this.isSaving.set(false);
        // A failed search for the first options does not discard the links that were read
        const initialOptions = this.searchCourses(courseId, '').pipe(catchError(() => of(null)));
        this.loadSubscription = forkJoin({ links: this.linksService.getLinks(courseId), options: initialOptions })
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: ({ links, options }) => {
                    // A search that finished while the links were loading shows what the user asked for, which the initial options must not replace
                    if (options && !this.searchedSinceLoad) {
                        this.setOptions(options);
                    }
                    this.links.set(links);
                    this.selected.set(links.previousCourseId ?? null);
                    this.loaded.set(true);
                },
                // The links are an addition to the settings, so a failure to load them does not get in the way of the rest of the form.
                // Nothing can be changed without knowing the current links, so saving stays unavailable.
                error: () => this.links.set({}),
            });
    }

    /**
     * Searches the courses of the user other than this one, the courses related to this one first.
     *
     * @param courseId   this course
     * @param searchTerm the text to find in the course titles, empty for the first courses
     */
    private searchCourses(courseId: number, searchTerm: string): Observable<PreviousCourseOption[]> {
        const page = { searchTerm, page: 1, pageSize: COURSE_OPTION_LIMIT, sortedColumn: 'TITLE', sortingOrder: SortingOrder.ASCENDING };
        return this.courseSearchService.search(page, { courseId }).pipe(map((result) => toPreviousCourseOptions(result.resultsOnPage, courseId)));
    }

    private setOptions(options: PreviousCourseOption[]): void {
        options.forEach((option) => this.knownLabels.set(option.id, option.label));
        this.options.set(options);
    }

    /**
     * The name of a course for the links of this course.
     *
     * @param courseId the course
     */
    protected labelOf(courseId: number): string {
        return this.knownLabels.get(courseId) ?? String(courseId);
    }

    /**
     * Makes this course an instance of the same recurring course as the chosen one. A refused choice stays selected.
     *
     * @param onDone called with whether the link was saved, once the server has answered
     */
    save(onDone?: (saved: boolean) => void): void {
        const previousCourseId = this.selected();
        if (previousCourseId === null) {
            return;
        }
        this.change(previousCourseId, onDone);
    }

    /** Takes this course out of its series, so it is no longer linked to the earlier instances. */
    protected removeFromSeries(): void {
        this.change(null);
    }

    /**
     * Reads the links again when a save of the course that is shown again was answered after the course was loaded. That load may have read the links before the save
     * was stored, so they could show the earlier previous course. The choice and the busy state are left as they are, unless the user did not change the choice.
     *
     * @param courseId the course the save was for
     */
    private refreshLinksOfShownCourse(courseId: number): void {
        if (this.destroyRef.destroyed || this.courseId() !== courseId) {
            return;
        }
        if (!this.loaded()) {
            // The links may already have arrived before the save while forkJoin still waits for the options.
            // Cancel that read so it cannot publish the old links after the save.
            this.load(courseId);
            return;
        }
        const generation = this.loadGeneration;
        const revision = this.saveRevision;
        this.linksService.getLinks(courseId).subscribe({
            next: (links) => {
                if (this.loadGeneration !== generation || this.saveRevision !== revision) {
                    // The course was loaded again, or a save started or was answered since, so these links can be older than the ones shown
                    return;
                }
                const choiceUnchanged = this.selected() === (this.links().previousCourseId ?? null);
                this.links.set(links);
                if (choiceUnchanged) {
                    this.selected.set(links.previousCourseId ?? null);
                }
            },
            // The links that are shown stay, and the next load or save corrects them
            error: () => undefined,
        });
    }

    private change(previousCourseId: number | null, onDone?: (saved: boolean) => void): void {
        const courseId = this.courseId();
        const generation = this.loadGeneration;
        this.saveRevision++;
        this.isSaving.set(true);
        this.linksService.setPreviousCourse(courseId, previousCourseId).subscribe({
            next: (links) => {
                if (this.loadGeneration !== generation) {
                    // The course was loaded again since, so the answer must not change what is shown now. The change itself is saved.
                    this.refreshLinksOfShownCourse(courseId);
                    return;
                }
                this.saveRevision++;
                this.links.set(links);
                this.selected.set(links.previousCourseId ?? null);
                this.isSaving.set(false);
                if (previousCourseId !== null && links.previousCourseId !== previousCourseId) {
                    // The previous instance is derived from the start dates, so the chosen course can lie further back in the same series
                    this.alertService.warning('artemisApp.course.links.notDirectPrevious');
                } else {
                    this.alertService.success('artemisApp.course.links.saved');
                }
                onDone?.(true);
            },
            // The server explains a refused link, for example that the courses are in different series, in the alert of the error key
            error: () => {
                if (this.loadGeneration === generation) {
                    this.isSaving.set(false);
                    onDone?.(false);
                }
            },
        });
    }
}
