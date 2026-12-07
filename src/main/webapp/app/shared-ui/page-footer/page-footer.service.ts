import { Service, signal } from '@angular/core';
import { TemplatePortal } from '@angular/cdk/portal';

/**
 * Connects a page with the bar at the bottom of its shell.
 *
 * The scroll region of a course page is a single element, so a bar that is part of the page can only stick to the bottom of
 * that region: the text scrolls beneath it and the scrollbar runs behind it. A shell that has an outlet for the bar renders
 * it next to the scroll region instead, and the content ends at the bar, together with its scrollbar.
 */
@Service()
export class PageFooterService {
    /** Whether the shell around the page renders the footer next to its scroll region. */
    readonly hasOutlet = signal(false);

    /** The footer that the shell renders, if the current page provides one. */
    readonly portal = signal<TemplatePortal | undefined>(undefined);
}
