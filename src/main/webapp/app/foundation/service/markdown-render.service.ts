import { HttpClient, HttpContext } from '@angular/common/http';
import { Injector, Service, inject } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { MODULE_FEATURE_SERVER_STATEMENTS } from 'app/app.constants';
import { AccountService } from 'app/core/auth/account.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';
import type { MarkdownItPlugin } from 'app/foundation/util/markdown-it.types';
import { renderMarkdownToHtml } from 'app/foundation/util/markdown-render.util';
import type { HtmlRestrictions } from 'app/foundation/util/server-html.util';
import { firstValueFrom, timeout } from 'rxjs';

/**
 * How to read a text: as usual, with every line break of the author as in messages, with HTML shown as text, or only with paragraphs and code, so that all other characters
 * stay as they were typed.
 */
export type MarkdownFormat = 'STANDARD' | 'LINE_BREAKS' | 'NO_HTML' | 'CODE_ONLY';

export interface MarkdownOptions extends HtmlRestrictions {
    format?: MarkdownFormat;
    /** Renders the text in the browser, also if the server renders Markdown. Iris uses it, because its answers change several times per second while they are written. */
    inBrowser?: boolean;
}

interface RenderedMarkdown {
    html?: string;
    complete: boolean;
}

interface WaitingText {
    markdown: string;
    format: MarkdownFormat;
    resolve: (html: string | undefined) => void;
}

/**
 * Reduces Markdown to paragraphs, code in backticks and fenced code blocks; every other character stays as it was typed. These texts are about code, in which
 * Markdown would read `i<n and j>0` as HTML, `n*n*2` as emphasis, `arr[i](j)` as a link and `$$a + $$b` as a formula, and would drop the characters it took
 * for markup. The server does the same for the format CODE_ONLY.
 */
const onlyParagraphsAndCode: MarkdownItPlugin = (markdownIt) => {
    const parse = markdownIt.parse.bind(markdownIt);
    // The other plugins of the renderer add their rules after this one, so the rules are chosen when a text is parsed
    markdownIt.parse = (source, environment) => {
        markdownIt.core.ruler.enableOnly(['normalize', 'block', 'inline', 'text_join']);
        markdownIt.block.ruler.enableOnly(['fence', 'paragraph']);
        markdownIt.inline.ruler.enableOnly(['text', 'backticks']);
        return parse(source, environment);
    };
};

const MAX_TEXTS_PER_REQUEST = 100;
const MAX_CHARACTERS_PER_TEXT = 100_000;
const MAX_CHARACTERS_PER_REQUEST = 500_000;

/**
 * Renders Markdown on the server. All texts that a page shows at the same time travel in one request. The browser renders a text itself only if the server cannot, for example
 * without a connection or before the login, and for {@link MarkdownOptions.inBrowser}.
 */
@Service()
export class MarkdownRenderService {
    private readonly injector = inject(Injector);
    private waiting: WaitingText[] = [];

    /** Whether the server renders Markdown for this user. */
    enabled(): boolean {
        return (
            !!this.injector.get(ProfileService).getProfileInfo()?.activeModuleFeatures?.includes(MODULE_FEATURE_SERVER_STATEMENTS) &&
            this.injector.get(AccountService).isAuthenticated()
        );
    }

    /**
     * Renders a text. Call it in an effect to render the text again when the theme changes.
     *
     * @param markdown the text
     * @param options how to render it
     * @returns the sanitized HTML
     */
    async render(markdown: string | undefined, options: MarkdownOptions = {}): Promise<string> {
        if (!markdown) {
            return '';
        }
        const { allowedTags, allowedAttributes, format = 'STANDARD', inBrowser = false } = options;
        if (!inBrowser && this.enabled() && markdown.length <= MAX_CHARACTERS_PER_TEXT) {
            // Formulas are drawn for a theme, so an effect has to depend on it.
            this.injector.get(ThemeService).currentTheme();
            const rendered = await this.request(markdown, format);
            const html = rendered === undefined ? undefined : await this.prepare(rendered, options);
            if (html !== undefined) {
                return html;
            }
        }
        return renderMarkdownToHtml(
            markdown,
            format === 'CODE_ONLY' ? [onlyParagraphsAndCode] : [],
            allowedTags,
            allowedAttributes,
            format === 'LINE_BREAKS',
            format !== 'NO_HTML',
        );
    }

    /**
     * Cleans and formats HTML that the server rendered.
     *
     * @param html the HTML of the server
     * @param restrictions limits for texts that support only a part of Markdown
     * @returns the sanitized HTML, undefined if the code for it could not be loaded
     */
    async prepare(html: string, restrictions: HtmlRestrictions = {}): Promise<string | undefined> {
        try {
            const { formatServerHtml, needsFormat, sanitizeServerHtml } = await import('app/foundation/util/server-html.util');
            const sanitized = sanitizeServerHtml(html, undefined, restrictions);
            return needsFormat(sanitized) ? await formatServerHtml(sanitized) : sanitized;
        } catch {
            return undefined;
        }
    }

    private request(markdown: string, format: MarkdownFormat): Promise<string | undefined> {
        return new Promise((resolve) => {
            this.waiting.push({ markdown, format, resolve });
            if (this.waiting.length === 1) {
                // The other texts of the page follow in the same change detection.
                setTimeout(() => this.send());
            }
        });
    }

    private send(): void {
        const waiting = this.waiting;
        this.waiting = [];
        let batch: WaitingText[] = [];
        let characters = 0;
        for (const text of waiting) {
            if (batch.length === MAX_TEXTS_PER_REQUEST || characters + text.markdown.length > MAX_CHARACTERS_PER_REQUEST) {
                void this.sendBatch(batch);
                batch = [];
                characters = 0;
            }
            batch.push(text);
            characters += text.markdown.length;
        }
        void this.sendBatch(batch);
    }

    private async sendBatch(batch: WaitingText[]): Promise<void> {
        let rendered: RenderedMarkdown[] = [];
        if (navigator.onLine) {
            const body = {
                texts: batch.map(({ markdown, format }) => ({ markdown, format })),
                darkMode: this.injector.get(ThemeService).currentTheme() === Theme.DARK,
                locale: this.injector.get(TranslateService).getCurrentLang() ?? 'en',
            };
            const context = new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true);
            try {
                rendered = await firstValueFrom(this.injector.get(HttpClient).post<RenderedMarkdown[]>('api/core/markdown/render', body, { context }).pipe(timeout(10_000)));
            } catch {
                // The browser renders these texts itself.
            }
        }
        batch.forEach(({ resolve }, index) => resolve(rendered[index]?.complete ? (rendered[index].html ?? '') : undefined));
    }
}
