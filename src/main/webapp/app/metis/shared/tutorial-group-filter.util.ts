import { MetisDashboardRowDTO } from 'app/metis/shared/entities/metis.model';

/** One option of a tutorial group filter. */
interface TutorialGroupFilterOption {
    label: string;
    value: string;
}

/**
 * The options of a tutorial group filter over the participations of an exercise: the option that stands for every group
 * first, then each tutorial group the rows name, once, sorted by its title. A student without a tutorial group adds no
 * option.
 * @param rows the participations the filter narrows
 * @param allGroups the option that stands for every group, with its translated label
 */
export function tutorialGroupFilterOptions(rows: MetisDashboardRowDTO[], allGroups: TutorialGroupFilterOption): TutorialGroupFilterOption[] {
    const titles = rows.map((row) => row.tutorialGroupTitle).filter((title): title is string => !!title);
    const groups = [...new Set(titles)].sort((a, b) => a.localeCompare(b));
    return [allGroups, ...groups.map((group) => ({ label: group, value: group }))];
}
