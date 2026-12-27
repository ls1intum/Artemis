import { Component, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BehaviorSubject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { PanelDirective, ResizablePanelsComponent } from 'app/shared-ui/components/resizable-panels/resizable-panels.component';
import { IrisChatService } from 'app/iris/overview/services/iris-chat.service';
import { IrisPanelNotificationsDirective } from 'app/iris/overview/iris-panel-notifications/iris-panel-notifications.directive';
import { IrisAssistantMessage, IrisMessage, IrisSender } from 'app/iris/shared/entities/iris-message.model';
import { IrisJsonMessageContent, IrisTextMessageContent } from 'app/iris/shared/entities/iris-content-type.model';

@Component({
    template: `
        <jhi-resizable-panels>
            <ng-template jhiPanel [label]="'left'">Left</ng-template>
            <ng-template jhiPanel [label]="'details'">Details</ng-template>
            <ng-template jhiPanel jhiIrisPanelNotifications [label]="'iris'">Iris</ng-template>
        </jhi-resizable-panels>
    `,
    imports: [ResizablePanelsComponent, PanelDirective, IrisPanelNotificationsDirective],
})
class HostComponent {
    readonly panels = viewChild.required(ResizablePanelsComponent);
    readonly notifications = viewChild.required(IrisPanelNotificationsDirective);
}

const assistantMessage = (text: string): IrisAssistantMessage => {
    const message = new IrisAssistantMessage();
    message.sender = IrisSender.LLM;
    message.content = [new IrisTextMessageContent(text)];
    return message;
};

describe('IrisPanelNotificationsDirective', () => {
    let fixture: ComponentFixture<HostComponent>;
    let newIrisMessage: BehaviorSubject<IrisMessage | undefined>;
    let currentSessionId: BehaviorSubject<number | undefined>;

    beforeEach(async () => {
        vi.useFakeTimers();
        vi.stubGlobal(
            'ResizeObserver',
            class {
                observe = vi.fn();
                disconnect = vi.fn();
            },
        );
        newIrisMessage = new BehaviorSubject<IrisMessage | undefined>(assistantMessage('An answer from before this page'));
        currentSessionId = new BehaviorSubject<number | undefined>(1);
        await TestBed.configureTestingModule({
            imports: [HostComponent],
            providers: [
                { provide: IrisChatService, useValue: { newIrisMessage, currentSessionId: () => currentSessionId } },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(HostComponent);
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.unstubAllGlobals();
    });

    /** The preview as one string, with bold labels in double asterisks. */
    const previewText = () =>
        fixture.componentInstance
            .notifications()
            .preview()
            ?.map((part) => (part.bold ? `**${part.text}**` : part.text))
            .join(' ');

    // The details tab is active at first, so the Iris tab is hidden until it is selected.
    const showIrisPanel = () => {
        fixture.componentInstance.panels().setActiveRight(1);
        fixture.detectChanges();
    };

    it('counts messages that arrive while the panel is hidden, but not the one replayed on subscribe, and previews the latest', async () => {
        const notifications = fixture.componentInstance.notifications();
        expect(notifications.unreadCount()).toBe(0);

        newIrisMessage.next(assistantMessage('First'));
        newIrisMessage.next(assistantMessage('Second'));

        expect(notifications.unreadCount()).toBe(2);
        await vi.waitFor(() => expect(previewText()).toBe('Second'), 5000);
    });

    it('hides the preview after a few seconds or on dismiss but keeps the count', async () => {
        const notifications = fixture.componentInstance.notifications();
        newIrisMessage.next(assistantMessage('Hello'));
        await vi.waitFor(() => expect(previewText()).toBe('Hello'), 5000);
        vi.advanceTimersByTime(7000);
        expect(notifications.preview()).toBeUndefined();

        newIrisMessage.next(assistantMessage('Hello again'));
        notifications.dismissPreview();
        expect(notifications.preview()).toBeUndefined();
        expect(notifications.unreadCount()).toBe(2);
    });

    it('marks everything read when the panel becomes visible and ignores messages while it is visible', () => {
        const notifications = fixture.componentInstance.notifications();
        newIrisMessage.next(assistantMessage('Hello'));

        showIrisPanel();
        expect(notifications.unreadCount()).toBe(0);
        expect(notifications.preview()).toBeUndefined();

        newIrisMessage.next(assistantMessage('Seen right away'));
        expect(notifications.unreadCount()).toBe(0);
        expect(notifications.preview()).toBeUndefined();
    });

    it('forgets what was unread when another session is opened', () => {
        const notifications = fixture.componentInstance.notifications();
        newIrisMessage.next(assistantMessage('Hello'));

        currentSessionId.next(2);

        expect(notifications.unreadCount()).toBe(0);
        expect(notifications.preview()).toBeUndefined();
    });

    it.each([
        ['Markdown and citations', '## Hint\n\nUse **recursion** here [cite:L:1:2:::keyword:summary]', 'Hint Use recursion here'],
        [
            'formulas, tables and code blocks',
            'Try $x^2$ and `foo()` next.\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n```java\nint x = 1;\n```\n\nDone.',
            'Try x^2 and foo() next. **artemisApp.iris.notification.table** **artemisApp.iris.notification.codeBlock** Done.',
        ],
        ['a code block inside a list', '1. Run this:\n\n   ```java\n   int x = 1;\n   ```\n\n2. Done.', 'Run this: **artemisApp.iris.notification.codeBlock** Done.'],
        ['inline code beside a code block in a list item', '- Call `f()`.\n  ```java\n  int x = 1;\n  ```', 'Call f(). **artemisApp.iris.notification.codeBlock**'],
        ['a long text', 'word '.repeat(100), `${'word '.repeat(40).trimEnd()}…`],
        ['nothing to preview', '', 'artemisApp.iris.notification.newMessage'],
    ])('reduces %s to a short preview', async (_, text, expected) => {
        newIrisMessage.next(assistantMessage(text));

        await vi.waitFor(() => expect(previewText()).toBe(expected), 5000);
    });

    it('puts a bold label where a quiz question stands between texts', async () => {
        const message = assistantMessage('Try this one:');
        message.content.push(
            new IrisJsonMessageContent({
                type: 'mcq',
                question: 'What is a loop invariant?',
                options: [
                    { text: 'A', correct: true },
                    { text: 'B', correct: false },
                ],
                explanation: 'Because.',
            }),
            new IrisTextMessageContent('Good luck.'),
        );

        newIrisMessage.next(message);

        await vi.waitFor(() => expect(previewText()).toBe('Try this one: **artemisApp.iris.notification.quizQuestion** Good luck.'), 5000);
    });
});
