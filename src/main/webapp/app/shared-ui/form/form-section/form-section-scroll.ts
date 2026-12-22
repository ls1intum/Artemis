/** The distance below the top of the scroll area, in pixels, within which a heading counts as reached. It covers the padding of a section. */
const PASSED_HEADING_OFFSET_PX = 48;

/**
 * Scrolls the page so that an element is at the top of its scroll area.
 * @param element the element to scroll to
 * @param offsetPx the room to leave above the element, for example for a bar that sticks to the top
 */
export function scrollElementToTop(element: HTMLElement, offsetPx = 0): void {
    // The page scrolls inside a dedicated container (not via window scrolling): the scroll area of the page,
    // or the content card of the shell for a page that does not have one.
    const scrollContainer = element.closest<HTMLElement>('.page-scroll-layout__content') ?? document.getElementById('course-body-container');
    if (!scrollContainer) {
        // Fallback for future layout changes where the main scroll container might not exist.
        element.scrollIntoView({ behavior: 'smooth', block: 'start', inline: 'nearest' });
        return;
    }
    // Convert viewport coordinates into coordinates of the scrollable content to compute an exact scrollTop.
    const topInContent = element.getBoundingClientRect().top - scrollContainer.getBoundingClientRect().top + scrollContainer.scrollTop;
    scrollContainer.scrollTo({ top: Math.max(0, topInContent - offsetPx), behavior: 'smooth' });
}

/**
 * Scrolls to a section of a form and moves the focus to its heading, so keyboard and screen reader users continue there.
 * @param title the translation key of the title, which is the id of the heading
 */
export function scrollToFormSection(title: string): void {
    const heading = document.getElementById(title);
    if (!heading) {
        return;
    }
    scrollElementToTop(heading.closest('section') ?? heading);
    heading.focus({ preventScroll: true });
}

/**
 * Finds the section that is being read: the last one whose heading reached the top of the scroll area.
 * @param headings the headings in the order of the page, with their position in the window
 * @param contentTop the position of the scroll area in the window
 * @param atEnd whether the page is scrolled to its end, where the last sections may be too short to reach the top
 */
export function findActiveSection(headings: readonly { title: string; top: number }[], contentTop: number, atEnd: boolean): string | undefined {
    if (atEnd) {
        return headings.at(-1)?.title;
    }
    return (headings.findLast((heading) => heading.top <= contentTop + PASSED_HEADING_OFFSET_PX) ?? headings[0])?.title;
}
