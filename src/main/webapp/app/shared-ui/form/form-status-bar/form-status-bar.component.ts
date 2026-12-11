import { AfterViewInit, Component, ElementRef, input, viewChild } from '@angular/core';
import { updateHeaderHeight } from 'app/foundation/util/navbar.util';
import { ChecklistCheckComponent } from 'app/shared-ui/components/checklist-check/checklist-check.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

export type FormSectionStatus = {
    title: string;
    valid: boolean;
    empty?: boolean;
};

@Component({
    selector: 'jhi-form-status-bar',
    templateUrl: './form-status-bar.component.html',
    styleUrl: './form-status-bar.component.css',
    imports: [ChecklistCheckComponent, ArtemisTranslatePipe],
    host: {
        '(window:resize)': 'onResizeAddDistanceFromStatusBarToNavbar()',
    },
})
export class FormStatusBarComponent implements AfterViewInit {
    formStatusSections = input.required<FormSectionStatus[]>();

    statusBar = viewChild<ElementRef>('statusBar');

    onResizeAddDistanceFromStatusBarToNavbar() {
        updateHeaderHeight();
    }

    ngAfterViewInit() {
        this.onResizeAddDistanceFromStatusBarToNavbar();
    }

    scrollToHeadline(id: string) {
        const headlineElement = document.getElementById(id);
        if (!headlineElement) return;

        // In this view the page scrolls inside a dedicated container (not via window scrolling): the scroll area of the page,
        // or the content card of the shell for a page that does not have one.
        const scrollContainerElement = headlineElement.closest<HTMLElement>('.page-scroll-layout__content') ?? document.getElementById('course-body-container');
        if (!scrollContainerElement) {
            // Fallback for future layout changes where the main scroll container might not exist.
            headlineElement.scrollIntoView({ behavior: 'smooth', block: 'start', inline: 'nearest' });
            return;
        }

        const navbarElement = document.querySelector('jhi-navbar');
        const navbarHeightPx = navbarElement?.getBoundingClientRect().height ?? 0;
        const statusBarHeightPx = this.statusBar()?.nativeElement?.getBoundingClientRect().height ?? 0;

        // Total vertical offset so the headline is not hidden behind the status bar. A small extra margin keeps the
        // headline fully clear of the sticky status bar despite sub-pixel rounding.
        const headerOverlapOffsetPx = navbarHeightPx + statusBarHeightPx + 4;

        // Convert viewport coordinates into "scroll container content coordinates" to compute an exact scrollTop.
        const scrollContainerViewportTopPx = scrollContainerElement.getBoundingClientRect().top;
        const headlineViewportTopPx = headlineElement.getBoundingClientRect().top;

        // Current vertical scroll position inside the scroll container.
        const scrollContainerScrollTopPx = scrollContainerElement.scrollTop;

        // Headline's top position within the scroll container's scrollable content.
        const headlineTopInScrollContainerPx = headlineViewportTopPx - scrollContainerViewportTopPx + scrollContainerScrollTopPx;

        scrollContainerElement.scrollTo({
            top: Math.max(0, headlineTopInScrollContainerPx - headerOverlapOffsetPx),
            behavior: 'smooth',
        });
    }
}
