import { Locator, Page, expect } from '@playwright/test';

/** The accessible names of the two buttons in the title bar, in the languages the tests use. */
const MODE_NAMES = {
    en: { Simple: 'Simple mode', Advanced: 'Advanced mode' },
    de: { Simple: 'Einfacher Modus', Advanced: 'Erweiterter Modus' },
} as const;

/** What the create, edit and import forms of all exercise types share: the mode switch, the sections with their navigation, and the folds. */
export class ExerciseFormPage {
    constructor(private readonly page: Page) {}

    get modeSwitch(): Locator {
        return this.page.getByTestId('editor-mode-switch');
    }

    /** The first visible control in the sections that offers a few values side by side, e.g. the difficulty. */
    get segmentedControl(): Locator {
        return this.page
            .locator('tumaet-ui-select-button')
            .filter({ has: this.page.getByTestId('picker-option'), visible: true })
            .first();
    }

    async switchMode(mode: 'Simple' | 'Advanced', language: keyof typeof MODE_NAMES = 'en'): Promise<void> {
        const button = this.modeSwitch.getByRole('button', { name: MODE_NAMES[language][mode], exact: true });
        await button.click();
        await expect(button).toHaveAttribute('aria-pressed', 'true');
    }

    /** The heading of a section. It does not match a fold with the same name, whose heading is one level below. */
    getSectionHeading(name: string): Locator {
        return this.page.getByRole('heading', { name, exact: true, level: 3 });
    }

    private getSectionLink(name: string): Locator {
        return this.page.getByTestId('form-section-link').filter({ has: this.page.getByText(name, { exact: true }) });
    }

    /** Where the visible part of a section starts and ends in the line below its title, from 0 to 1, measured on the pseudo element that the stylesheet draws. */
    async getVisiblePart(name: string): Promise<{ start: number; end: number }> {
        return this.getSectionLink(name)
            .getByTestId('form-section-line')
            .evaluate((line) => {
                const style = getComputedStyle(line, '::before');
                const [left, width, right] = [style.left, style.width, style.right].map(parseFloat);
                return { start: left / (left + width + right), end: (left + width) / (left + width + right) };
            });
    }

    /**
     * Opens a section through the bar above the form. The page may still be scrolling afterwards, see {@link expectSectionInView}.
     */
    async openSection(name: string): Promise<void> {
        await this.getSectionLink(name).click();
        await expect(this.getSectionHeading(name)).toBeFocused();
    }

    /** Expects the heading of the section to be completely on screen, with nothing on top of it. */
    async expectSectionInView(name: string): Promise<void> {
        const heading = this.getSectionHeading(name);
        // 0.99 instead of 1: a heading whose box ends between two pixels is reported at about 0.995, although it is completely on screen.
        await expect(heading).toBeInViewport({ ratio: 0.99 });
        await expect
            .poll(
                () =>
                    heading.evaluate((element) => {
                        const box = element.getBoundingClientRect();
                        return element.contains(element.ownerDocument.elementFromPoint(box.left + box.width / 2, box.top + box.height / 2));
                    }),
                { message: `nothing covers the heading "${name}"` },
            )
            .toBe(true);
    }

    /** Opens a fold, a group of rarely used settings, by its title. Does nothing if it is open already. */
    async openFold(name: string): Promise<void> {
        const toggle = this.page
            .getByRole('heading', { level: 4 })
            .getByRole('button')
            .filter({ has: this.page.getByText(name, { exact: true }) });
        if ((await toggle.getAttribute('aria-expanded')) !== 'true') {
            await toggle.click();
        }
        await expect(toggle).toHaveAttribute('aria-expanded', 'true');
    }
}
