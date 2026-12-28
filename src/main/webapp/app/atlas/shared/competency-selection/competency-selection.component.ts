import { NgTemplateOutlet } from '@angular/common';
import { Component, ElementRef, OnInit, afterRenderEffect, computed, forwardRef, inject, input, linkedSignal, output, signal, viewChild } from '@angular/core';
import { ControlValueAccessor, FormsModule, NG_VALUE_ACCESSOR } from '@angular/forms';
import { toSignal } from '@angular/core/rxjs-interop';
import {
    CompetencyLearningObjectLink,
    CompetencyTaxonomy,
    CourseCompetency,
    HIGH_COMPETENCY_LINK_WEIGHT,
    LOW_COMPETENCY_LINK_WEIGHT,
    LOW_COMPETENCY_LINK_WEIGHT_CUT_OFF,
    MEDIUM_COMPETENCY_LINK_WEIGHT,
    MEDIUM_COMPETENCY_LINK_WEIGHT_CUT_OFF,
    getIcon,
} from 'app/atlas/shared/entities/competency.model';
import { ActivatedRoute } from '@angular/router';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { TranslateService } from '@ngx-translate/core';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_ATLAS } from 'app/app.constants';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { IconProp } from '@fortawesome/fontawesome-svg-core';
import { faBullseye } from '@fortawesome/free-solid-svg-icons/faBullseye';
import { faLayerGroup } from '@fortawesome/free-solid-svg-icons/faLayerGroup';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';

type LevelFilter = CompetencyTaxonomy | 'all' | 'none';

type Relevance = number | 'notLinked';
let nextPickerId = 0;

@Component({
    selector: 'jhi-competency-selection',
    templateUrl: './competency-selection.component.html',
    providers: [
        {
            provide: NG_VALUE_ACCESSOR,
            multi: true,
            useExisting: forwardRef(() => CompetencySelectionComponent),
        },
    ],
    imports: [
        NgTemplateOutlet,
        TumAetUiButtonDirective,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiPaginatorComponent,
        TumAetUiCheckboxComponent,
        TumAetUiRadioButtonComponent,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiSelectComponent,
        TumAetUiTooltipDirective,
        FaIconComponent,
        FormsModule,
        ArtemisTranslatePipe,
    ],
})
export class CompetencySelectionComponent implements OnInit, ControlValueAccessor {
    private route = inject(ActivatedRoute);
    private courseStorageService = inject(CourseStorageService);
    private courseCompetencyService = inject(CourseCompetencyService);
    private profileService = inject(ProfileService);
    private translateService = inject(TranslateService);

    labelName = input<string>('');
    description = input<string>('');

    valueChange = output<CompetencyLearningObjectLink[] | undefined>();
    availableCount = output<number>();

    readonly disabled = signal(false);
    readonly selectedCompetencyLinks = signal<CompetencyLearningObjectLink[] | undefined>(undefined);
    readonly competencyLinks = signal<CompetencyLearningObjectLink[] | undefined>(undefined);
    protected readonly linkedIds = computed(() => new Set(this.selectedCompetencyLinks()?.map((link) => link.competency?.id)));
    protected readonly pickerId = 'competency-picker-' + nextPickerId++;
    protected readonly pageSize = signal(10);
    protected readonly search = signal('');
    protected readonly level = signal<LevelFilter>('all');
    protected readonly linkedOnly = signal(false);
    protected readonly largeList = computed(() => (this.competencyLinks()?.length ?? 0) > 10);
    private readonly languageChange = toSignal(this.translateService.onLangChange);
    private readonly searchInput = viewChild<ElementRef<HTMLInputElement>>('query');
    private cachedCourseId?: number;
    protected readonly levelOptions = computed(() => {
        this.languageChange();
        const present = new Set(this.competencyLinks()?.map((link) => link.competency?.taxonomy));
        const options: { value: LevelFilter; label: string; icon: IconProp }[] = Object.values(CompetencyTaxonomy)
            .filter((level) => present.has(level))
            .map((value) => ({
                value,
                icon: getIcon(value),
                label: this.translateService.instant('artemisApp.courseCompetency.taxonomies.' + value),
            }));
        if (present.has(undefined)) {
            options.push({ value: 'none', icon: getIcon(), label: this.translateService.instant('artemisApp.courseCompetency.taxonomies.none') });
        }
        return [{ value: 'all', icon: faLayerGroup, label: this.translateService.instant('artemisApp.competency.link.allLevels') }, ...options];
    });
    protected readonly filteredLinks = computed(() => {
        const links = this.competencyLinks() ?? [];
        if (!this.largeList()) {
            return links;
        }
        const term = this.search().trim().toLowerCase();
        const level = this.level();
        const linkedOnly = this.linkedOnly();
        const selected = this.linkedIds();
        return links.filter(
            ({ competency }) =>
                competency?.id &&
                (!linkedOnly || selected.has(competency.id)) &&
                (level === 'all' || (competency.taxonomy ?? 'none') === level) &&
                (!term || competency.title?.toLowerCase().includes(term) || competency.description?.toLowerCase().includes(term)),
        );
    });
    protected readonly page = linkedSignal<number, number>({
        source: () => Math.max(0, Math.ceil(this.filteredLinks().length / this.pageSize()) - 1),
        computation: (lastPage, previous) => Math.min(previous?.value ?? 0, lastPage),
    });
    protected readonly visibleLinks = computed(() => {
        const start = this.page() * this.pageSize();
        return this.filteredLinks().slice(start, start + this.pageSize());
    });
    protected clearFilters(): void {
        this.searchInput()?.nativeElement.focus();
        this.search.set('');
        this.level.set('all');
        this.linkedOnly.set(false);
        this.page.set(0);
    }

    /** Pending links received via refreshWithLinks before competency loading finished. */
    private pendingRefreshLinks?: CompetencyLearningObjectLink[];

    getIcon = getIcon;

    _onChange = (_value: CompetencyLearningObjectLink[] | undefined) => {};
    private onTouched = () => {};

    protected readonly faBullseye = faBullseye;
    /** `color` fills the radio button. As a small label it would be too weak on some areas, so `textColor` is mixed with the text color. */
    protected readonly relevanceOptions = [
        { key: 'notLinked', bars: [], color: 'var(--tumaet-ui-muted-color)', textColor: undefined, value: 'notLinked' },
        {
            key: 'low',
            bars: [6],
            color: 'var(--category-slate)',
            textColor: 'color-mix(in srgb, var(--category-slate) 60%, var(--body-color))',
            value: LOW_COMPETENCY_LINK_WEIGHT,
        },
        {
            key: 'medium',
            bars: [6, 10],
            color: 'var(--category-teal)',
            textColor: 'color-mix(in srgb, var(--category-teal) 60%, var(--body-color))',
            value: MEDIUM_COMPETENCY_LINK_WEIGHT,
        },
        {
            key: 'high',
            bars: [6, 10, 14],
            color: 'var(--category-pink)',
            textColor: 'color-mix(in srgb, var(--category-pink) 60%, var(--body-color))',
            value: HIGH_COMPETENCY_LINK_WEIGHT,
        },
    ] as const;

    private readonly table = viewChild<ElementRef<HTMLTableElement>>('table');

    constructor() {
        afterRenderEffect(() => {
            this.page();
            this.pageSize();
            this.search();
            this.level();
            this.linkedOnly();
            const scrollBody = this.table()?.nativeElement.parentElement;
            if (scrollBody) {
                scrollBody.scrollTop = 0;
            }
        });
    }

    protected changePageSize(size: number): void {
        const firstRow = this.page() * this.pageSize();
        this.pageSize.set(size);
        this.page.set(Math.floor(firstRow / size));
    }

    protected relevanceOf(link: CompetencyLearningObjectLink): Relevance {
        if (!this.linkedIds().has(link.competency?.id)) {
            return 'notLinked';
        }
        if (link.weight < LOW_COMPETENCY_LINK_WEIGHT_CUT_OFF) {
            return LOW_COMPETENCY_LINK_WEIGHT;
        }
        return link.weight < MEDIUM_COMPETENCY_LINK_WEIGHT_CUT_OFF ? MEDIUM_COMPETENCY_LINK_WEIGHT : HIGH_COMPETENCY_LINK_WEIGHT;
    }

    ngOnInit(): void {
        // it's an explicit design decision to not clutter every component that uses this component with the need to check if the atlas profile is enabled
        if (this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLAS)) {
            this.initialize();
        } else {
            this.availableCount.emit(0);
        }
    }

    initialize(): void {
        const courseId = Number(this.route.snapshot.paramMap.get('courseId'));
        if (!this.competencyLinks() && courseId) {
            const course = this.courseStorageService.getCourse(courseId);
            // an empty array is used as fallback, if a course is cached, where no competencies have been queried
            if (course?.competencies?.length || course?.prerequisites?.length) {
                this.cachedCourseId = courseId;
                this.setCompetencyLinks([...(course.competencies ?? []), ...(course.prerequisites ?? [])]);
            } else {
                this.loadCourseCompetencies(courseId);
            }
        }
    }

    private loadCourseCompetencies(courseId: number): void {
        this.courseCompetencyService.getAllForCourse(courseId).subscribe({
            next: (competencies) => {
                this.setCompetencyLinks(competencies);
                // Apply links received while the request was pending.
                if (this.pendingRefreshLinks) {
                    this.refreshWithLinks(this.pendingRefreshLinks);
                    this.pendingRefreshLinks = undefined;
                }
            },
            error: () => {
                this.disabled.set(true);
                // Without the competencies there is nothing to choose, so a host must not show an empty group.
                this.availableCount.emit(0);
            },
        });
    }

    /**
     * Set the available competencyLinks for selection
     * @param competencies The competencies of the course
     */
    setCompetencyLinks(competencies: CourseCompetency[]) {
        this.availableCount.emit(competencies.length);
        const competencyLinks = competencies.map((competency) => {
            // Remove unnecessary properties
            competency.course = undefined;
            competency.userProgress = undefined;
            return new CompetencyLearningObjectLink(competency, MEDIUM_COMPETENCY_LINK_WEIGHT);
        });
        this.competencyLinks.set(competencyLinks);
        const selected = this.selectedCompetencyLinks();
        if (selected) {
            // A form can write its saved links before the cached course is initialized.
            this.writeValue(selected);
        }
    }

    setRelevance(link: CompetencyLearningObjectLink, relevance: Relevance): void {
        const id = link.competency?.id;
        if (!id || this.disabled() || this.relevanceOf(link) === relevance) {
            return;
        }

        const selected = this.selectedCompetencyLinks() ?? [];
        if (relevance === 'notLinked') {
            if (this.linkedOnly()) {
                this.searchInput()?.nativeElement.focus();
            }
            const remaining = selected.filter((item) => item.competency?.id !== id);
            this.selectedCompetencyLinks.set(remaining.length ? remaining : undefined);
        } else {
            const alreadyLinked = this.linkedIds().has(id);
            if (!alreadyLinked) {
                link.generatedByAi = false;
            }
            link.weight = relevance;
            this.selectedCompetencyLinks.set(alreadyLinked ? [...selected] : [...selected, link]);
        }

        this.onTouched();
        this._onChange(this.selectedCompetencyLinks());
        this.valueChange.emit(this.selectedCompetencyLinks());
    }

    writeValue(value?: CompetencyLearningObjectLink[]): void {
        const competencyLinks = this.competencyLinks();
        if (!competencyLinks) {
            this.selectedCompetencyLinks.set(value ?? []);
            return;
        }
        const availableIds = new Set(competencyLinks.map((link) => link.competency?.id));
        if (this.cachedCourseId && value?.some((link) => link.competency?.id && !availableIds.has(link.competency.id))) {
            // A partial course cache and an import from another course both contain unknown IDs.
            // Reconcile against this course before exposing editable links.
            const courseId = this.cachedCourseId;
            this.cachedCourseId = undefined;
            this.selectedCompetencyLinks.set(value);
            this.competencyLinks.set(undefined);
            this.loadCourseCompetencies(courseId);
            return;
        }
        const selectedById = new Map(value?.map((link) => [link.competency?.id, link]));
        const selected: CompetencyLearningObjectLink[] = [];
        for (const link of competencyLinks) {
            const id = link.competency?.id;
            if (!id) {
                continue;
            }
            const saved = selectedById.get(id);
            link.weight = saved?.weight ?? MEDIUM_COMPETENCY_LINK_WEIGHT;
            link.generatedByAi = saved?.generatedByAi ?? false;
            if (saved) {
                selected.push(link);
            }
        }
        // Keep the form and the visible rows on the same link objects, including after paging.
        this.selectedCompetencyLinks.set(selected);
        this.competencyLinks.set([...competencyLinks]);
    }

    /**
     * Merges new competencies from the given links into the available list and rebuilds the current selection.
     * This is a programmatic refresh, so it must not emit valueChange: the caller already knows the links, and
     * echoing them back to a parent that refreshes on valueChange loops forever.
     */
    refreshWithLinks(links: CompetencyLearningObjectLink[]): void {
        if (!links) return;

        // If competencies haven't loaded yet, store the links so they can be applied once loading finishes
        if (!this.competencyLinks()) {
            this.pendingRefreshLinks = links;
            return;
        }

        // Add any new competencies to the available list that aren't there yet
        const availableIds = new Set(
            this.competencyLinks()!
                .map((l) => l.competency?.id)
                .filter(Boolean),
        );
        const newLinks = links
            .filter((link) => link.competency?.id && !availableIds.has(link.competency.id))
            .map((link) => new CompetencyLearningObjectLink(link.competency, link.weight ?? MEDIUM_COMPETENCY_LINK_WEIGHT));
        if (newLinks.length > 0) {
            const updatedLinks = [...this.competencyLinks()!, ...newLinks];
            this.competencyLinks.set(updatedLinks);
            this.availableCount.emit(updatedLinks.length);
        }

        // Update selection state
        this.writeValue(links);

        // Notify the form control of the change to maintain ControlValueAccessor contract
        if (this._onChange) {
            this._onChange(this.selectedCompetencyLinks());
        }
    }

    registerOnChange(fn: (value: CompetencyLearningObjectLink[] | undefined) => void): void {
        this._onChange = fn;
    }

    registerOnTouched(fn: () => void): void {
        this.onTouched = fn;
    }

    setDisabledState?(isDisabled: boolean): void {
        this.disabled.set(isDisabled);
    }
}
