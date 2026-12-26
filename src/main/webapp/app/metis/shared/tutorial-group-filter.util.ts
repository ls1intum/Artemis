/** One option of a tutorial group filter. */
interface TutorialGroupFilterOption {
    label: string;
    value: string;
}

/**
 * The options of a tutorial group filter: the option that stands for every group first, then each tutorial group once, sorted by its title.
 * @param titles the tutorial groups of the students, in any order and as often as they occur; a student without one adds no option
 * @param allGroups the option that stands for every group, with its translated label
 */
export function tutorialGroupFilterOptions(titles: (string | undefined)[], allGroups: TutorialGroupFilterOption): TutorialGroupFilterOption[] {
    const groups = [...new Set(titles.filter((title): title is string => !!title))].sort((a, b) => a.localeCompare(b));
    return [allGroups, ...groups.map((group) => ({ label: group, value: group }))];
}
