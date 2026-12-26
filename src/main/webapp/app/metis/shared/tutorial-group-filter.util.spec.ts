import { describe, expect, it } from 'vitest';
import { tutorialGroupFilterOptions } from 'app/metis/shared/tutorial-group-filter.util';

const ALL_GROUPS = { label: 'All tutorial groups', value: 'ALL' };

describe('tutorialGroupFilterOptions', () => {
    it('should list each tutorial group once, by title, after the option for every group', () => {
        const options = tutorialGroupFilterOptions(['Gruppe 2', 'Gruppe 1', 'Gruppe 2'], ALL_GROUPS);

        expect(options).toEqual([ALL_GROUPS, { label: 'Gruppe 1', value: 'Gruppe 1' }, { label: 'Gruppe 2', value: 'Gruppe 2' }]);
    });

    it('should add no option for a student without a tutorial group', () => {
        expect(tutorialGroupFilterOptions([undefined, '', 'Gruppe 1'], ALL_GROUPS)).toEqual([ALL_GROUPS, { label: 'Gruppe 1', value: 'Gruppe 1' }]);
    });

    it('should offer only the option for every group while there are no students', () => {
        expect(tutorialGroupFilterOptions([], ALL_GROUPS)).toEqual([ALL_GROUPS]);
    });
});
