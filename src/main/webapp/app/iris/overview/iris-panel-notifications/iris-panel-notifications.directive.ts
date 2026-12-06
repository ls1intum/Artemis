import { DestroyRef, Directive, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { distinctUntilChanged, filter, skip } from 'rxjs';
import { PanelDirective, PanelNotice, PanelNoticePart } from 'app/shared-ui/components/resizable-panels/resizable-panels.component';
import { IrisChatService } from 'app/iris/overview/services/iris-chat.service';
import { IrisMessage } from 'app/iris/shared/entities/iris-message.model';
import { getMcqData, getMcqSetData, getTextContent } from 'app/iris/shared/entities/iris-content-type.model';
import { TranslateService } from '@ngx-translate/core';
import { removeCitationBlocks } from 'app/iris/overview/citation-text/iris-citation-text.util';
import { htmlForMarkdown } from 'app/foundation/util/markdown.conversion.util';

/** How long the preview bubble stays before it disappears on its own. */
const PREVIEW_DURATION_MS = 7000;
/** The bubble shows three lines at most; longer text is cut here so the live region does not read a whole answer. */
const PREVIEW_MAX_LENGTH = 200;
/** Blocks that do not fit into a few lines, by tag name, with the key of the bold label that stands in their place. */
const BLOCK_LABELS: Record<string, string> = { PRE: 'codeBlock', TABLE: 'table' };

/**
 * Counts the Iris messages that arrive while the Iris panel is not visible and keeps a short preview of the latest one.
 * Put it on the same template as the Iris `jhiPanel` and bind its state back to that panel:
 * `[badge]="irisNotifications.unreadCount()" [notice]="irisNotifications.preview()" (noticeDismiss)="irisNotifications.dismissPreview()"`.
 */
@Directive({ selector: 'ng-template[jhiIrisPanelNotifications]', exportAs: 'irisPanelNotifications' })
export class IrisPanelNotificationsDirective {
    private readonly panel = inject(PanelDirective, { self: true });
    private readonly chatService = inject(IrisChatService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    private readonly unreadCountState = signal(0);
    readonly unreadCount = this.unreadCountState.asReadonly();

    private readonly previewState = signal<PanelNotice | undefined>(undefined);
    readonly preview = this.previewState.asReadonly();

    private previewTimeout?: ReturnType<typeof setTimeout>;

    constructor() {
        // newIrisMessage replays the last message on subscribe; only messages that arrive from now on count.
        this.chatService.newIrisMessage
            .pipe(
                skip(1),
                filter((message): message is IrisMessage => !!message),
                takeUntilDestroyed(),
            )
            .subscribe((message) => this.onNewMessage(message));

        // The page can stay mounted while it opens another lecture's or exercise's chat; what was unread there does not belong here.
        this.chatService
            .currentSessionId()
            .pipe(distinctUntilChanged(), skip(1), takeUntilDestroyed())
            .subscribe(() => this.markAllRead());

        effect(() => {
            if (this.panel.visible()) {
                untracked(() => this.markAllRead());
            }
        });

        this.destroyRef.onDestroy(() => clearTimeout(this.previewTimeout));
    }

    dismissPreview(): void {
        clearTimeout(this.previewTimeout);
        this.previewState.set(undefined);
    }

    private onNewMessage(message: IrisMessage): void {
        if (this.panel.visible()) {
            return;
        }
        this.unreadCountState.update((count) => count + 1);
        clearTimeout(this.previewTimeout);
        this.previewState.set(this.toPreview(message));
        this.previewTimeout = setTimeout(() => this.previewState.set(undefined), PREVIEW_DURATION_MS);
    }

    private markAllRead(): void {
        this.unreadCountState.set(0);
        this.dismissPreview();
    }

    /**
     * The message as a short line in its own order: prose and inline code as text, formulas as their TeX source, citations left out, and
     * every block that does not fit into a few lines (code block, table, quiz question) as a bold label in its place.
     */
    private toPreview(message: IrisMessage): PanelNotice {
        const parts = (message.content ?? []).flatMap((content): PanelNoticePart[] => {
            if (getMcqData(content) || getMcqSetData(content)) {
                return [this.label('quizQuestion')];
            }
            const markdown = getTextContent(content);
            return markdown ? this.textParts(markdown) : [];
        });
        if (!parts.length) {
            return [{ text: this.translateService.instant('artemisApp.iris.notification.newMessage') }];
        }
        return this.shorten(parts);
    }

    private textParts(markdown: string): PanelNoticePart[] {
        // DOMParser builds an inert document, so images in the message are not loaded.
        const rendered = new DOMParser().parseFromString(htmlForMarkdown(removeCitationBlocks(markdown)), 'text/html');
        // KaTeX renders each formula twice, visually and for screen readers. The sanitizer drops the annotation element of the latter but keeps
        // its TeX source as a bare text node of the math element; that source is the readable short form.
        rendered.querySelectorAll('.katex').forEach((formula) => {
            const texSource = Array.from(formula.querySelector('math')?.childNodes ?? [])
                .filter((node) => node.nodeType === Node.TEXT_NODE)
                .map((node) => node.textContent)
                .join('');
            formula.replaceWith(texSource);
        });
        return Array.from(rendered.body.children)
            .flatMap((block) => this.blockParts(block))
            .map((part) => (part.bold ? part : { text: part.text.replace(/\s+/g, ' ').trim() }))
            .filter((part) => part.text);
    }

    /** A labelled block becomes its label, an element that holds one (a list with a code block, say) is taken apart, anything else is text. */
    private blockParts(node: Node): PanelNoticePart[] {
        const label = node instanceof Element ? BLOCK_LABELS[node.tagName] : undefined;
        if (label) {
            return [this.label(label)];
        }
        if (node instanceof Element && node.querySelector('pre, table')) {
            return this.joinText(Array.from(node.childNodes).flatMap((child) => this.blockParts(child)));
        }
        return [{ text: node.textContent ?? '' }];
    }

    /** Joins neighbouring text pieces as they stand, so inline code inside a taken-apart element keeps the punctuation right after it. */
    private joinText(parts: PanelNoticePart[]): PanelNoticePart[] {
        const joined: PanelNoticePart[] = [];
        for (const part of parts) {
            const last = joined.at(-1);
            if (last && !last.bold && !part.bold) {
                last.text += part.text;
            } else {
                joined.push(part);
            }
        }
        return joined;
    }

    private label(key: string): PanelNoticePart {
        return { text: this.translateService.instant(`artemisApp.iris.notification.${key}`), bold: true };
    }

    /** Keeps the parts up to the preview length and cuts the text part that crosses it. */
    private shorten(parts: PanelNoticePart[]): PanelNotice {
        const shortened: PanelNoticePart[] = [];
        let remaining = PREVIEW_MAX_LENGTH;
        for (const part of parts) {
            if (remaining <= 0) {
                break;
            }
            if (!part.bold && part.text.length > remaining) {
                shortened.push({ text: `${part.text.slice(0, remaining).trimEnd()}…` });
                break;
            }
            shortened.push(part);
            remaining -= part.text.length;
        }
        return shortened;
    }
}
