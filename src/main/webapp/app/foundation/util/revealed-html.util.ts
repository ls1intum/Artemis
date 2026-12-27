/**
 * Shows a text that is still being written step by step. The server renders every version of the text as a whole, so the reader sees the beginning of finished HTML and never half
 * of a formula or a link.
 */
export class RevealedHtml {
    /** @param tailClass a class for the newest characters, for example to fade them in */
    constructor(private readonly tailClass?: string) {}

    private html = '';
    private sourceLength = 0;
    private shownCharacters = 0;

    /**
     * Replaces the HTML by a newer version.
     *
     * @param html the sanitized HTML
     * @param sourceLength the length of the Markdown from which it was rendered
     */
    update(html: string, sourceLength: number): void {
        this.html = html;
        this.sourceLength = sourceLength;
    }

    /**
     * Returns the beginning of the HTML. What the reader has already seen stays visible, except after a call with 0, which starts again.
     *
     * @param sourceCharacters how many characters of the Markdown the reader may see
     * @returns the HTML up to about this position
     */
    upTo(sourceCharacters: number): string {
        if (sourceCharacters === 0) {
            this.shownCharacters = 0;
            return '';
        }
        const document = new DOMParser().parseFromString(this.html, 'text/html');
        const text = document.body.textContent ?? '';
        const before = this.shownCharacters;
        // The Markdown and its text have different lengths, so the position is the same share of both.
        let end = Math.min(text.length, Math.max(before, Math.round((text.length * sourceCharacters) / Math.max(1, this.sourceLength))));
        if (/[\uDC00-\uDFFF]/.test(text.charAt(end))) {
            end++;
        }
        this.shownCharacters = end;
        if (sourceCharacters >= this.sourceLength || end === text.length) {
            return this.html;
        }
        const newest = cutAfter(document, end, before);
        if (this.tailClass && newest && before > 0) {
            const tail = document.createElement('span');
            tail.className = this.tailClass;
            newest.replaceWith(tail);
            tail.append(newest);
        }
        return document.body.innerHTML;
    }
}

/** Removes everything after the character at `end` and returns the last text from the character at `before` on. */
function cutAfter(document: Document, end: number, before: number): Text | undefined {
    const texts = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    let start = 0;
    while (texts.nextNode()) {
        const node = texts.currentNode as Text;
        if (start + node.length >= end) {
            const rest = document.createRange();
            rest.setStart(node, end - start);
            rest.setEndAfter(document.body.lastChild!);
            rest.deleteContents();
            return end > before ? node.splitText(Math.max(0, before - start)) : undefined;
        }
        start += node.length;
    }
    return undefined;
}
