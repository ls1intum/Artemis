import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { COURSE_BODY_FILL_CLASS, courseBodyFills, observeCourseBodyFill } from 'app/course/shared/course-base-container/course-body-fill.util';

/** Lets pending MutationObserver callbacks run. */
const flushObserver = () => Promise.resolve();

/** Creates an element with the given number of element children. */
function elementWithChildren(childCount: number, tagName = 'div'): HTMLElement {
    const element = document.createElement(tagName);
    for (let i = 0; i < childCount; i++) {
        element.appendChild(document.createElement('div'));
    }
    return element;
}

describe('courseBodyFills', () => {
    let container: HTMLElement;

    beforeEach(() => {
        container = document.createElement('div');
    });

    it('should not fill without any routed root', () => {
        expect(courseBodyFills(container)).toBe(false);
    });

    it('should fill when one root renders exactly one element', () => {
        container.appendChild(elementWithChildren(1));
        expect(courseBodyFills(container)).toBe(true);
    });

    it('should not fill when the root renders several elements', () => {
        container.appendChild(elementWithChildren(2));
        expect(courseBodyFills(container)).toBe(false);
    });

    it('should ignore text and comment nodes like :only-child does', () => {
        const root = elementWithChildren(1);
        root.appendChild(document.createTextNode('text'));
        root.appendChild(document.createComment('comment'));
        container.appendChild(root);
        expect(courseBodyFills(container)).toBe(true);
    });

    it('should ignore a populated router outlet', () => {
        container.appendChild(elementWithChildren(1, 'router-outlet'));
        expect(courseBodyFills(container)).toBe(false);
    });

    it('should ignore the refresh overlay', () => {
        const overlay = elementWithChildren(1);
        overlay.classList.add('refresh-overlay');
        container.appendChild(overlay);
        expect(courseBodyFills(container)).toBe(false);
    });

    it('should fill when one of several roots qualifies', () => {
        container.appendChild(elementWithChildren(2));
        container.appendChild(elementWithChildren(1));
        expect(courseBodyFills(container)).toBe(true);
    });

    it('should match the :has() gate it replaces', () => {
        const gate = ':has(> *:not(router-outlet):not(.refresh-overlay) > *:only-child)';
        const layouts = [[], [1], [2], [0], [2, 1], [3, 0]];
        for (const childCounts of layouts) {
            const candidate = document.createElement('div');
            for (const childCount of childCounts) {
                candidate.appendChild(elementWithChildren(childCount));
            }
            candidate.appendChild(elementWithChildren(1, 'router-outlet'));
            expect(courseBodyFills(candidate)).toBe(candidate.matches(gate));
        }
    });
});

describe('observeCourseBodyFill', () => {
    let container: HTMLElement;
    let dispose: (() => void) | undefined;

    beforeEach(() => {
        container = document.createElement('div');
        container.appendChild(document.createElement('router-outlet'));
        document.body.appendChild(container);
    });

    afterEach(() => {
        dispose?.();
        dispose = undefined;
        container.remove();
    });

    const fills = () => container.classList.contains(COURSE_BODY_FILL_CLASS);

    it('should set the class immediately', () => {
        container.appendChild(elementWithChildren(1));
        dispose = observeCourseBodyFill(container);
        expect(fills()).toBe(true);
    });

    it('should not set the class without any routed root', () => {
        dispose = observeCourseBodyFill(container);
        expect(fills()).toBe(false);
    });

    it('should follow a root that gains and loses a second element', async () => {
        const root = elementWithChildren(1);
        container.appendChild(root);
        dispose = observeCourseBodyFill(container);

        const banner = document.createElement('div');
        root.appendChild(banner);
        await flushObserver();
        expect(fills()).toBe(false);

        banner.remove();
        await flushObserver();
        expect(fills()).toBe(true);
    });

    it('should remove the class when the last root is removed', async () => {
        const root = elementWithChildren(1);
        container.appendChild(root);
        dispose = observeCourseBodyFill(container);

        root.remove();
        await flushObserver();
        expect(fills()).toBe(false);
    });

    it('should observe a replaced routed root', async () => {
        const oldRoot = elementWithChildren(1);
        container.appendChild(oldRoot);
        dispose = observeCourseBodyFill(container);

        const newRoot = elementWithChildren(1);
        container.replaceChild(newRoot, oldRoot);
        await flushObserver();
        expect(fills()).toBe(true);

        newRoot.appendChild(document.createElement('div'));
        await flushObserver();
        expect(fills()).toBe(false);
    });

    it('should follow the refresh overlay class being added and removed', async () => {
        const root = elementWithChildren(1);
        container.appendChild(root);
        dispose = observeCourseBodyFill(container);

        root.classList.add('refresh-overlay');
        await flushObserver();
        expect(fills()).toBe(false);

        root.classList.remove('refresh-overlay');
        await flushObserver();
        expect(fills()).toBe(true);
    });

    it('should not react to changes deeper in the page', async () => {
        const root = elementWithChildren(1);
        const table = document.createElement('table');
        const firstRow = document.createElement('tr');
        const secondRow = document.createElement('tr');
        table.append(firstRow, secondRow);
        root.firstElementChild!.appendChild(table);
        container.appendChild(root);
        dispose = observeCourseBodyFill(container);
        const toggleSpy = vi.spyOn(container.classList, 'toggle');

        table.insertBefore(secondRow, firstRow);
        await flushObserver();
        expect(toggleSpy).not.toHaveBeenCalled();
        expect(fills()).toBe(true);
    });

    it('should stop updating after dispose', async () => {
        const root = elementWithChildren(1);
        container.appendChild(root);
        dispose = observeCourseBodyFill(container);

        dispose();
        root.appendChild(document.createElement('div'));
        await flushObserver();
        expect(fills()).toBe(true);
    });
});
