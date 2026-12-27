import { APIRequestContext, Browser, Page } from '@playwright/test';

/** The optional module features that the server runs with, e.g. `iris`. */
export async function activeModuleFeatures(request: APIRequestContext): Promise<string[]> {
    const response = await request.get('management/info', { failOnStatusCode: true });
    return (await response.json()).activeModuleFeatures ?? [];
}

/** The same for `beforeAll`, which has no page: a suite that needs an optional module skips itself when the server does not run it. */
export async function probeActiveModuleFeatures(browser: Browser): Promise<string[]> {
    const context = await browser.newContext();
    try {
        return await activeModuleFeatures(context.request);
    } finally {
        await context.close();
    }
}

/** Makes the client show the user interface of the given module features although the server does not run them. Call it before the page loads. */
export async function showModuleFeatures(page: Page, ...features: string[]): Promise<void> {
    await page.route('**/management/info', async (route) => {
        const response = await route.fetch();
        const info = await response.json();
        info.activeModuleFeatures = [...new Set([...(info.activeModuleFeatures ?? []), ...features])];
        await route.fulfill({ response, json: info });
    });
}
