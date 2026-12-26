/** Class that `layout.css` uses to let a sidebar page fill the course shell's content region. */
export const COURSE_BODY_FILL_CLASS = 'course-body-fill';

/**
 * Whether a direct child of the container (other than the router outlet and the refresh overlay) renders exactly one
 * element, the case in which the routed page may fill the course body.
 *
 * Mirrors the selector `:has(> *:not(router-outlet):not(.refresh-overlay) > *:only-child)`. `childElementCount` counts
 * element children only, exactly like `:only-child`, so text and comment nodes do not matter.
 *
 * @param container the `.course-body-container` element of a course shell
 * @returns true if one direct child other than the router outlet and the refresh overlay has exactly one element child
 */
export function courseBodyFills(container: HTMLElement): boolean {
    return Array.from(container.children).some((child) => child.localName !== 'router-outlet' && !child.classList.contains('refresh-overlay') && child.childElementCount === 1);
}

/**
 * Keeps {@link COURSE_BODY_FILL_CLASS} on the container in sync with {@link courseBodyFills}.
 *
 * The class replaces a `:has()` gate in `layout.css`: a `:has()` on this ancestor followed by descendant selectors makes
 * Firefox re-evaluate the page on every DOM insertion below the container, which froze it for minutes when a large
 * table was re-sorted. The observer only watches the container and its direct children, so changes deeper in a page
 * cost nothing. The class is toggled directly in the observer callback, which runs before the next rendering step.
 *
 * @param container the `.course-body-container` element of a course shell
 * @returns a function that stops observing
 */
export function observeCourseBodyFill(container: HTMLElement): () => void {
    const update = () => container.classList.toggle(COURSE_BODY_FILL_CLASS, courseBodyFills(container));
    const observeContainerAndChildren = () => {
        observer.observe(container, { childList: true });
        for (const child of Array.from(container.children)) {
            observer.observe(child, { childList: true, attributes: true, attributeFilter: ['class'] });
        }
    };
    const observer = new MutationObserver(() => {
        // Children may have been replaced, so observe the current ones instead of the ones present at setup.
        observer.disconnect();
        observeContainerAndChildren();
        update();
    });
    observeContainerAndChildren();
    update();
    return () => observer.disconnect();
}
