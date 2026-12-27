import { Page } from '@playwright/test';

/**
 * A class which encapsulates UI selectors and actions for the navigation bar at the top.
 */
export class NavigationBar {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    /**
     * Opens the consolidated courses page and waits until it is loaded.
     */
    async openCourseManagement() {
        const overviewLoaded = this.page.waitForResponse('**/api/course/courses/for-dashboard*');
        await this.page.goto('/courses');
        await overviewLoaded;
    }

    /**
     * Logs out via the menu at the top.
     */
    async logout() {
        await this.page.locator('#account-menu').click();
        await this.page.getByTestId('logout').click();
    }
}
