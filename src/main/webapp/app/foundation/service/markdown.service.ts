import { Service, inject } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { htmlForMarkdown } from 'app/foundation/util/markdown.conversion.util';
import type { MarkdownItPlugin } from 'app/foundation/util/markdown-it.types';

@Service()
export class ArtemisMarkdownService {
    private sanitizer = inject(DomSanitizer);

    /**
     * Converts markdown into html, sanitizes it and then declares it as safe to bypass further security.
     *
     * @param {string} markdownText the original markdown text
     * @param {MarkdownItPlugin[]} extensions to use for markdown parsing
     * @param {string[]} allowedHtmlTags to allow during sanitization
     * @param {string[]} allowedHtmlAttributes to allow during sanitization
     * @returns {string} the resulting html as a SafeHtml object that can be inserted into the angular template
     */
    safeHtmlForMarkdown(
        markdownText?: string,
        extensions: MarkdownItPlugin[] = [],
        allowedHtmlTags: string[] | undefined = undefined,
        allowedHtmlAttributes: string[] | undefined = undefined,
        lineBreaks: boolean = false,
    ): SafeHtml {
        if (!markdownText || markdownText === '') {
            return '';
        }
        const convertedString = htmlForMarkdown(markdownText, extensions, allowedHtmlTags, allowedHtmlAttributes, lineBreaks);
        // Reviewed false positive (Sonar S6268): htmlForMarkdown sanitizes the rendered HTML with DOMPurify, so only sanitized markup is trusted here.
        return this.sanitizer.bypassSecurityTrustHtml(convertedString); // NOSONAR // nosemgrep
    }
}
