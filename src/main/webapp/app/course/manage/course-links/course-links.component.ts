import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { forkJoin } from 'rxjs';
import { PreviousCourseOption, toPreviousCourseOption } from 'app/course/request/course-request.model';
import { CourseForImportDTO } from 'app/course/shared/entities/course.model';
import { CourseForImportDTOPagingService } from 'app/course/shared/services/course-for-import-dto-paging-service';
import { SortingOrder } from 'app/foundation/pagination/pageable-table';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseLinks } from './course-links.model';
import { CourseLinksService } from './course-links.service';

/** How many of the courses of the user are offered. The select can be filtered, so a long list stays usable. */
const COURSE_OPTION_LIMIT = 100;

/**
 * Shows how a course is linked to other courses and lets an instructor change it: the previous instance of a recurring
 * course, or, for a test course, the course it exists for.
 */
@Component({
    selector: 'jhi-course-links',
    templateUrl: './course-links.component.html',
    imports: [FormsModule, RouterLink, TumAetUiButtonDirective, TumAetUiSelectComponent, TranslateDirective],
})
export class CourseLinksComponent {
    private readonly linksService = inject(CourseLinksService);
    private readonly courseSearchService = inject(CourseForImportDTOPagingService);
    private readonly alertService = inject(AlertService);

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
        return current !== null && !options.some((option) => option.id === current) ? [...options, { id: current, label: String(current) }] : options;
    });

    /** The previous course chosen in the select. */
    protected readonly selected = signal<number | null>(null);

    protected readonly isSaving = signal(false);

    /** A change can be saved when a course other than the current previous instance is chosen. */
    protected readonly canSave = computed(() => this.selected() !== null && this.selected() !== (this.links().previousCourseId ?? null));

    constructor() {
        effect(() => {
            const courseId = this.courseId();
            untracked(() => this.load(courseId));
        });
    }

    private load(courseId: number): void {
        const firstPage = { searchTerm: '', page: 1, pageSize: COURSE_OPTION_LIMIT, sortedColumn: 'TITLE', sortingOrder: SortingOrder.ASCENDING };
        forkJoin({ links: this.linksService.getLinks(courseId), courses: this.courseSearchService.search(firstPage, { courseId }) }).subscribe({
            next: ({ links, courses }) => {
                this.links.set(links);
                this.selected.set(links.previousCourseId ?? null);
                this.options.set(
                    (courses.resultsOnPage ?? [])
                        .filter((course): course is CourseForImportDTO & { id: number } => course.id !== undefined && course.id !== courseId && !course.testCourse)
                        .map(toPreviousCourseOption),
                );
            },
            // The links are an addition to the settings, so a failure to load them does not get in the way of the rest of the form
            error: () => this.links.set({}),
        });
    }

    /**
     * The name of a course for the links of this course.
     *
     * @param courseId the course
     */
    protected labelOf(courseId: number): string {
        return this.options().find((option) => option.id === courseId)?.label ?? String(courseId);
    }

    /** Makes this course an instance of the same recurring course as the chosen one. */
    protected save(): void {
        const previousCourseId = this.selected();
        if (previousCourseId === null) {
            return;
        }
        this.change(previousCourseId);
    }

    /** Takes this course out of its series, so it is no longer linked to the earlier instances. */
    protected removeFromSeries(): void {
        this.change(null);
    }

    private change(previousCourseId: number | null): void {
        this.isSaving.set(true);
        this.linksService.setPreviousCourse(this.courseId(), previousCourseId).subscribe({
            next: (links) => {
                this.links.set(links);
                this.selected.set(links.previousCourseId ?? null);
                this.isSaving.set(false);
                if (previousCourseId !== null && links.previousCourseId !== previousCourseId) {
                    // The previous instance is derived from the start dates, so the chosen course can lie further back in the same series
                    this.alertService.warning('artemisApp.course.links.notDirectPrevious');
                } else {
                    this.alertService.success('artemisApp.course.links.saved');
                }
            },
            // The server explains a refused link, for example that the courses are in different series, in the alert of the error key
            error: () => this.isSaving.set(false),
        });
    }
}
