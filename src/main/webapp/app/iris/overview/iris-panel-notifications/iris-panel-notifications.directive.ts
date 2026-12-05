import { DestroyRef, Directive, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { distinctUntilChanged, filter, skip } from 'rxjs';
import { PanelDirective, PanelNotice } from 'app/shared-ui/components/resizable-panels/resizable-panels.component';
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
     * The text of the message as plain prose on one line: without citations, tables and code blocks, which do not fit into a few lines,
     * and with formulas as their TeX source. A quiz without text shows its first question under a bold title, anything else a generic line.
     */
    private toPreview(message: IrisMessage): PanelNotice {
        const contents = message.content ?? [];
        const markdown = removeCitationBlocks(
            contents
                .map((content) => getTextContent(content))
                .filter((text): text is string => !!text)
                .join('\n\n'),
        );
        // DOMParser builds an inert document, so images in the message are not loaded.
        const rendered = new DOMParser().parseFromString(htmlForMarkdown(markdown), 'text/html');
        rendered.querySelectorAll('table, pre').forEach((element) => element.remove());
        // KaTeX renders each formula twice, visually and for screen readers; its TeX source is the readable short form.
        rendered.querySelectorAll('.katex').forEach((formula) => formula.replaceWith(formula.querySelector('annotation')?.textContent ?? ''));
        const text = (rendered.body.textContent ?? '').replace(/\s+/g, ' ').trim();
        if (text) {
            return { text: text.length > PREVIEW_MAX_LENGTH ? `${text.slice(0, PREVIEW_MAX_LENGTH).trimEnd()}…` : text };
        }
        const question = contents.map((content) => getMcqData(content)?.question ?? getMcqSetData(content)?.questions[0]?.question).find((value) => !!value);
        if (question) {
            return { title: this.translateService.instant('artemisApp.iris.notification.quizQuestion'), text: question };
        }
        return { text: this.translateService.instant('artemisApp.iris.notification.newMessage') };
    }
}
