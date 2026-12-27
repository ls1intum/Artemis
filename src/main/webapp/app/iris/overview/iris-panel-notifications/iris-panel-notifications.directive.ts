import { DestroyRef, Directive, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { distinctUntilChanged, filter, skip } from 'rxjs';
import { PanelDirective, PanelNotice, PanelNoticePart } from 'app/shared-ui/components/resizable-panels/resizable-panels.component';
import { IrisChatService } from 'app/iris/overview/services/iris-chat.service';
import { IrisMessage } from 'app/iris/shared/entities/iris-message.model';
import { getMcqData, getMcqSetData, getTextContent } from 'app/iris/shared/entities/iris-content-type.model';
import { TranslateService } from '@ngx-translate/core';
import { removeCitationBlocks } from 'app/iris/overview/citation-text/iris-citation-text.util';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';
import { replaceFormulasByText } from 'app/foundation/util/formula-text.util';

/** How long the preview bubble stays before it disappears on its own. */
const PREVIEW_DURATION_MS = 7000;
/** The bubble shows three lines at most; longer text is cut here so the live region does not read a whole answer. */
const PREVIEW_MAX_LENGTH = 200;
/** Blocks that do not fit into a few lines, by tag name, with the key of the bold label that stands in their place. */
const BLOCK_LABELS: Record<string, string> = { PRE: 'codeBlock', TABLE: 'table' };
/** Encloses the label key of such a block in the text of the message; a control character that Markdown text does not contain. */
const LABEL_MARK = '\u001f';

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
    private readonly markdownRenderer = inject(MarkdownRenderService);

    private readonly unreadCountState = signal(0);
    readonly unreadCount = this.unreadCountState.asReadonly();

    private readonly previewState = signal<PanelNotice | undefined>(undefined);
    readonly preview = this.previewState.asReadonly();

    private previewTimeout?: ReturnType<typeof setTimeout>;
    private previewedMessage?: IrisMessage;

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

        this.destroyRef.onDestroy(() => this.dismissPreview());
    }

    dismissPreview(): void {
        this.previewedMessage = undefined;
        clearTimeout(this.previewTimeout);
        this.previewState.set(undefined);
    }

    private async onNewMessage(message: IrisMessage): Promise<void> {
        if (this.panel.visible()) {
            return;
        }
        this.unreadCountState.update((count) => count + 1);
        this.previewedMessage = message;
        const preview = await this.toPreview(message);
        // The user may have opened the panel, or a newer message may have arrived.
        if (this.previewedMessage !== message) {
            return;
        }
        clearTimeout(this.previewTimeout);
        this.previewState.set(preview);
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
    private async toPreview(message: IrisMessage): Promise<PanelNotice> {
        const partsOfContents = await Promise.all(
            (message.content ?? []).map((content): PanelNoticePart[] | Promise<PanelNoticePart[]> => {
                if (getMcqData(content) || getMcqSetData(content)) {
                    return [this.label('quizQuestion')];
                }
                const markdown = getTextContent(content);
                return markdown ? this.textParts(markdown) : [];
            }),
        );
        const parts = partsOfContents.flat();
        if (!parts.length) {
            return [{ text: this.translateService.instant('artemisApp.iris.notification.newMessage') }];
        }
        return this.shorten(parts);
    }

    private async textParts(markdown: string): Promise<PanelNoticePart[]> {
        // DOMParser builds an inert document, so images in the message are not loaded.
        const rendered = new DOMParser().parseFromString(await this.markdownRenderer.render(removeCitationBlocks(markdown)), 'text/html');
        replaceFormulasByText(rendered);
        // Markdown puts a line break between blocks, so the text of the whole message keeps them apart; every labelled block, also one
        // inside a list, is swapped for its label key between two marks, and splitting there leaves label keys at the odd positions.
        rendered.querySelectorAll('pre, table').forEach((block) => block.replaceWith(`${LABEL_MARK}${BLOCK_LABELS[block.tagName]}${LABEL_MARK}`));
        return (rendered.body.textContent ?? '')
            .split(LABEL_MARK)
            .map((piece, index) => (index % 2 ? this.label(piece) : { text: piece.replace(/\s+/g, ' ').trim() }))
            .filter((part) => part.text);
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
