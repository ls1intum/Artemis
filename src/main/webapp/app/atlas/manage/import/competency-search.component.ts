import { Component, model, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { faFilter } from '@fortawesome/free-solid-svg-icons/faFilter';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiSearchFieldComponent } from '@tumaet/ui-angular/search-field';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CourseCompetencyFilter } from 'app/foundation/pagination/pageable-table';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { getSemesters } from 'app/foundation/util/semester-utils';

@Component({
    selector: 'jhi-competency-search',
    templateUrl: './competency-search.component.html',
    imports: [TranslateDirective, FormsModule, TumAetUiButtonComponent, TumAetUiInputDirective, TumAetUiSearchFieldComponent, TumAetUiSelectComponent],
})
export class CompetencySearchComponent {
    search = model.required<CourseCompetencyFilter>();

    readonly advancedSearchEnabled = signal(false);

    protected readonly faFilter = faFilter;
    // an empty entry lets the select clear the semester filter, i.e. search across all semesters
    protected readonly semesters = [...getSemesters(), ''];

    /**
     * Shows or hides the fields besides the title. Hidden fields do not filter, so hiding them clears them.
     */
    toggleAdvancedSearch() {
        this.advancedSearchEnabled.update((enabled) => !enabled);
        const { title, description, courseTitle, semester } = this.search();
        if (!this.advancedSearchEnabled() && (description || courseTitle || semester)) {
            this.search.set({ title, description: '', courseTitle: '', semester: '' });
        }
    }

    /**
     * Update a single field on the search model. Used by template event bindings.
     */
    updateSearchField(field: 'title' | 'description' | 'courseTitle' | 'semester', value: string) {
        this.search.update((s) => cloneWith(s, { [field]: value }));
    }
}
