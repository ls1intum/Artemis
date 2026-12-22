import { afterEach, describe, expect, it, vi } from 'vitest';
import { findActiveSection, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';

describe('findActiveSection', () => {
    const headings = [
        { title: 'a', top: -300 },
        { title: 'b', top: 90 },
        { title: 'c', top: 400 },
    ];

    it('takes the last section whose heading passed the top', () => expect(findActiveSection(headings, 60, false)).toBe('b'));
    it('takes the first section before any heading passed', () => expect(findActiveSection([{ title: 'a', top: 500 }], 60, false)).toBe('a'));
    it('takes the last section at the end of the page', () => expect(findActiveSection(headings, 60, true)).toBe('c'));
    it('takes no section without headings', () => expect(findActiveSection([], 60, true)).toBeUndefined());
    it('counts a heading as passed up to 48px below the top', () => {
        expect(findActiveSection(headings, 42, false)).toBe('b');
        expect(findActiveSection(headings, 41, false)).toBe('a');
    });
});

describe('scrollToFormSection', () => {
    afterEach(() => {
        document.body.replaceChildren();
        vi.restoreAllMocks();
    });

    function renderSection(parent: Element) {
        const section = document.createElement('section');
        const heading = document.createElement('h3');
        heading.id = 'some.section';
        heading.tabIndex = -1;
        section.append(heading);
        parent.append(section);
        vi.spyOn(section, 'getBoundingClientRect').mockReturnValue({ top: 500 } as DOMRect);
        vi.spyOn(heading, 'getBoundingClientRect').mockReturnValue({ top: 520 } as DOMRect);
        return { section, heading, focus: vi.spyOn(heading, 'focus') };
    }

    it('aligns the panel of the section with the top of the scroll area and focuses its heading', () => {
        // The navigation bar lies above the scroll area, so its height must not move the section down.
        const navbar = document.createElement('jhi-navbar');
        vi.spyOn(navbar, 'getBoundingClientRect').mockReturnValue({ height: 68 } as DOMRect);
        const content = document.createElement('div');
        content.className = 'page-scroll-layout__content';
        content.scrollTop = 40;
        content.scrollTo = vi.fn();
        vi.spyOn(content, 'getBoundingClientRect').mockReturnValue({ top: 100 } as DOMRect);
        document.body.append(navbar, content);
        const { heading, focus } = renderSection(content);

        scrollToFormSection('some.section');

        expect(content.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: 440, behavior: 'smooth' });
        expect(focus).toHaveBeenCalledExactlyOnceWith({ preventScroll: true });
        expect(document.activeElement).toBe(heading);
    });

    it('scrolls the section into view when the page has no scroll area', () => {
        const { section, heading } = renderSection(document.body);
        section.scrollIntoView = vi.fn();
        scrollToFormSection('some.section');
        expect(section.scrollIntoView).toHaveBeenCalledOnce();
        expect(document.activeElement).toBe(heading);
    });

    it('ignores a section that is not in the page', () => expect(() => scrollToFormSection('missing')).not.toThrow());
});
