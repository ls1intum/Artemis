import { TranslateService } from '@ngx-translate/core';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { BreakpointObserver } from '@angular/cdk/layout';
import { toSignal } from '@angular/core/rxjs-interop';
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { map } from 'rxjs';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faFilter } from '@fortawesome/free-solid-svg-icons/faFilter';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiButtonGroupComponent } from '@tumaet/ui-angular/button-group';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiMultiSelectComponent } from '@tumaet/ui-angular/multi-select';
import { TumAetUiPopoverComponent, TumAetUiPopoverTriggerDirective } from '@tumaet/ui-angular/popover';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

let nextFilterDropdownId = 0;

/** From this viewport width the segmented groups (the results) are shown in the toolbar. */
export const SEGMENTED_FILTERS_INLINE_QUERY = '(min-width: 1024px)';
/** From this viewport width the multi-select groups (submissions, assessment type) are shown in the toolbar too. */
export const MULTI_SELECT_FILTERS_INLINE_QUERY = '(min-width: 1440px)';

export interface FilterGroup {
    labelKey: string;
    items: string[];
    segmented?: boolean;
}

type SelectedFilterGroup = FilterGroup & { selected: string[] };

/**
 * The filters of a table for its 40px toolbar. Groups with several options are shown in the toolbar when the screen is wide enough; the rest, and
 * every group on a narrow screen, are in the popover of the filter button on the right, which shows how many of its filters are active.
 */
@Component({
    selector: 'jhi-filter-dropdown',
    templateUrl: './filter-dropdown.component.html',
    host: { class: 'ms-2 flex min-w-0 flex-1 items-center gap-2' },
    imports: [
        ArtemisTranslatePipe,
        FaIconComponent,
        FormsModule,
        NgTemplateOutlet,
        TranslateDirective,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiButtonComponent,
        TumAetUiButtonGroupComponent,
        TumAetUiMultiSelectComponent,
        TumAetUiPopoverComponent,
        TumAetUiPopoverTriggerDirective,
        TumAetUiTagComponent,
        TumAetUiTooltipDirective,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FilterDropdownComponent {
    private readonly translateService = inject(TranslateService);
    private readonly breakpointObserver = inject(BreakpointObserver);
    protected readonly allValue = '';
    private readonly instanceId = nextFilterDropdownId++;
    protected readonly checkboxIdPrefix = `exercise-filter-${this.instanceId}-`;
    protected readonly groupIdPrefix = `exercise-filter-group-${this.instanceId}-`;
    protected readonly faFilter = faFilter;

    readonly groupedFilters = input.required<FilterGroup[]>();
    readonly activeFilters = input.required<string[]>();
    readonly filterChange = output<string[]>();

    private readonly segmentedInline = this.matches(SEGMENTED_FILTERS_INLINE_QUERY);
    private readonly multiSelectInline = this.matches(MULTI_SELECT_FILTERS_INLINE_QUERY);

    protected readonly groups = computed<SelectedFilterGroup[]>(() =>
        this.groupedFilters()
            .map((group) => ({
                segmented: group.segmented,
                labelKey: group.labelKey,
                items: group.items,
                selected: group.items.filter((item) => this.activeFilters().includes(item)),
            }))
            .sort((a, b) => Number(a.items.length === 1) - Number(b.items.length === 1)),
    );

    protected readonly toolbarGroups = computed(() => this.groups().filter((group) => this.isInToolbar(group)));
    protected readonly panelGroups = computed(() => this.groups().filter((group) => group.items.length > 1 && !this.isInToolbar(group)));
    protected readonly checkboxGroups = computed(() => this.groups().filter((group) => group.items.length === 1));

    /** The active filters that are only visible in the popover, counted on the button. */
    protected readonly panelFilterCount = computed(() => [...this.panelGroups(), ...this.checkboxGroups()].reduce((count, group) => count + group.selected.length, 0));

    private isInToolbar(group: FilterGroup): boolean {
        return group.items.length > 1 && (group.segmented ? this.segmentedInline() : this.multiSelectInline());
    }

    private matches(query: string) {
        return toSignal(this.breakpointObserver.observe(query).pipe(map((state) => state.matches)), { initialValue: this.breakpointObserver.isMatched(query) });
    }

    protected segmentedOptions(group: FilterGroup): { value: string; label: string }[] {
        return [
            {
                value: this.allValue,
                label: this.translateService.instant('artemisApp.exercise.showAll'),
            },
            ...group.items.map((value) => ({ value, label: this.translateService.instant('artemisApp.exercise.show' + value) })),
        ];
    }

    protected toggleGroupOption(group: SelectedFilterGroup, value: string): void {
        const selected = group.selected.includes(value) ? group.selected.filter((item) => item !== value) : [...group.selected, value];
        this.updateGroup(group, value === this.allValue ? [] : selected);
    }

    protected updateGroup(group: FilterGroup, values: unknown[]): void {
        this.filterChange.emit([...this.activeFilters().filter((value) => !group.items.includes(value)), ...group.items.filter((value) => values.includes(value))]);
    }
}
