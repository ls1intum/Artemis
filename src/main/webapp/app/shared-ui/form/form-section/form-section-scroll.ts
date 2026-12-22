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
 * Moves the focus to a field of a form and scrolls it to the middle of the page. A closed fold around the field is opened first.
 * @param elementId the id of the input
 * @returns whether the field is in the page
 */
export function scrollToFormField(elementId: string): boolean {
    const field = document.getElementById(elementId);
    if (!field) {
        return false;
    }
    const opening = openFoldsAround(field);
    if (opening.length) {
        void waitUntilOpen(opening).then(() => focusInTheMiddle(field));
    } else {
        focusInTheMiddle(field);
    }
    return true;
}

/** Opens the closed folds around an element through their triggers, so that they keep track of their state, and returns the content of these folds. */
function openFoldsAround(element: HTMLElement): HTMLElement[] {
    const opened: HTMLElement[] = [];
    for (let parent = element.parentElement; parent; parent = parent.parentElement) {
        const trigger = parent.id ? document.querySelector<HTMLElement>(`[aria-controls="${parent.id}"][aria-expanded="false"]`) : null;
        if (trigger) {
            trigger.click();
            opened.push(parent);
        }
    }
    return opened;
}

/** The content of a closed fold cannot take the focus, and what is below it moves until the fold is open. */
async function waitUntilOpen(folds: HTMLElement[]): Promise<void> {
    // The view is updated by the next frame at the latest. Only then do the transitions of the folds exist.
    await new Promise((resolve) => requestAnimationFrame(resolve));
    // Only the folds themselves: an animation in their content, such as a blinking cursor, may never finish.
    await Promise.allSettled(folds.flatMap((fold) => fold.getAnimations?.() ?? []).map((animation) => animation.finished));
}

function focusInTheMiddle(field: HTMLElement): void {
    field.focus({ preventScroll: true });
    const scrollContainer = field.closest<HTMLElement>('.page-scroll-layout__content');
    if (!scrollContainer) {
        field.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'nearest' });
        return;
    }
    const container = scrollContainer.getBoundingClientRect();
    const { top, height } = field.getBoundingClientRect();
    const topInContent = top - container.top + scrollContainer.scrollTop;
    scrollContainer.scrollTo({ top: Math.max(0, topInContent - (container.height - height) / 2), behavior: 'smooth' });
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
