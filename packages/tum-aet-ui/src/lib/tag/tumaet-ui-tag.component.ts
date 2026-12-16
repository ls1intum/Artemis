import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input } from '@angular/core';

export type TumAetUiTagSeverity = 'secondary' | 'success' | 'info' | 'warn' | 'danger' | 'contrast';

/**
 * `md` is the standalone tag. `sm` is for a tag that annotates something else, such as a row of status
 * markers above a card, where the default weight competes with the content it is describing.
 */
export type TumAetUiTagSize = 'sm' | 'md';

const TAG_BASE = 'tumaet:inline-flex tumaet:items-center tumaet:gap-1';

const TAG_SIZE: Record<TumAetUiTagSize, string> = {
    sm: 'tumaet:px-2 tumaet:py-0.5 tumaet:text-xs tumaet:font-semibold',
    md: 'tumaet:px-2 tumaet:py-1 tumaet:text-sm tumaet:font-bold',
};

const TAG_SEVERITY: Record<TumAetUiTagSeverity, string> = {
    secondary: 'tumaet:bg-hover-background tumaet:text-text',
    success: '',
    info: '',
    warn: '',
    danger: '',
    contrast: 'tumaet:bg-contrast-background tumaet:text-contrast',
};

/**
 * Small label for a status or a category, such as Draft or Overdue. Give the text as `value` or project content, such as an icon
 * followed by text. The color only supports the text, which has to name the status on its own.
 */
@Component({
    selector: 'tumaet-ui-tag',
    templateUrl: './tumaet-ui-tag.component.html',
    styleUrl: './tumaet-ui-tag.component.css',
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiTagComponent {
    readonly severity = input<TumAetUiTagSeverity>('secondary');
    /** `sm` is lighter, for a tag that annotates other content, such as a row of status markers above a card. */
    readonly size = input<TumAetUiTagSize>('md');
    /** Text of the tag. While it is empty, the projected content is shown instead. */
    readonly value = input<string>();
    /** Draws the tag as a pill instead of with slightly rounded corners. */
    readonly rounded = input(false, { transform: booleanAttribute });

    protected readonly tagClasses = computed(() =>
        `${TAG_BASE} ${TAG_SIZE[this.size()]} ${this.rounded() ? 'tumaet:rounded-full' : 'tumaet:rounded-md'} ${TAG_SEVERITY[this.severity()]}`.replace(/\s+/g, ' ').trim(),
    );
}
