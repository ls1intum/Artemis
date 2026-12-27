import hljs from 'app/foundation/util/highlight-languages.util';
import { ALERT_ICONS } from 'app/foundation/util/markdown-github-alerts.plugin';

/**
 * Adds the syntax colors of code blocks and the icons of alerts to a statement that the server rendered, so that it looks like locally rendered Markdown.
 * Load this file on demand, it contains the grammars of all supported languages.
 *
 * @param html the sanitized statement
 * @returns the statement with the additional markup, which contains no further text of the author
 */
export function formatServerStatement(html: string): string {
    const { body } = new DOMParser().parseFromString(html, 'text/html');
    for (const code of body.querySelectorAll('pre > code')) {
        const source = code.textContent ?? '';
        const language = /(?:^|\s)language-(\S+)/.exec(code.className)?.[1];
        code.classList.add('hljs');
        if (!language) {
            code.innerHTML = hljs.highlightAuto(source).value;
        } else if (hljs.getLanguage(language)) {
            code.innerHTML = hljs.highlight(source, { language, ignoreIllegals: true }).value;
        }
    }
    for (const [type, icon] of Object.entries(ALERT_ICONS)) {
        body.querySelectorAll(`.markdown-alert-${type} > .markdown-alert-title`).forEach((title) => title.insertAdjacentHTML('afterbegin', icon));
    }
    return body.innerHTML;
}
