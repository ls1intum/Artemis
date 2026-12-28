import { Component, computed, input } from '@angular/core';

/** What the hidden columns of an import table hold, shown below the title of a row on small screens. */
@Component({
    selector: 'jhi-import-row-details',
    template: '{{ text() }}',
    host: { class: 'block font-normal text-muted-color sm:hidden' },
})
export class ImportRowDetailsComponent {
    readonly details = input.required<(string | undefined)[]>();
    protected readonly text = computed(() => this.details().filter(Boolean).join(' · '));
}
