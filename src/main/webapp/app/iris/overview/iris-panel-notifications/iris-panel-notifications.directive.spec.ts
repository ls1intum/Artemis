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
import { IrisTextMessageContent } from 'app/iris/shared/entities/iris-content-type.model';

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

const assistantMessage = (text: string): IrisMessage => {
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

    // The details tab is active at first, so the Iris tab is hidden until it is selected.
    const showIrisPanel = () => {
        fixture.componentInstance.panels().setActiveRight(1);
        fixture.detectChanges();
    };

    it('ignores the message replayed on subscribe', () => {
        expect(fixture.componentInstance.notifications().unreadCount()).toBe(0);
        expect(fixture.componentInstance.notifications().preview()).toBeUndefined();
    });

    it('counts messages that arrive while the panel is hidden and previews the latest as plain text', () => {
        const notifications = fixture.componentInstance.notifications();
        newIrisMessage.next(assistantMessage('First'));
        newIrisMessage.next(assistantMessage('## Hint\n\nUse **recursion** here [cite:L:1:2:::keyword:summary]'));

        expect(notifications.unreadCount()).toBe(2);
        expect(notifications.preview()).toBe('Hint Use recursion here');
    });

    it('hides the preview after a few seconds but keeps the count', () => {
        const notifications = fixture.componentInstance.notifications();
        newIrisMessage.next(assistantMessage('Hello'));

        vi.advanceTimersByTime(7000);

        expect(notifications.preview()).toBeUndefined();
        expect(notifications.unreadCount()).toBe(1);
    });

    it('cuts a long preview', () => {
        newIrisMessage.next(assistantMessage('word '.repeat(100)));

        const preview = fixture.componentInstance.notifications().preview()!;
        expect(preview.length).toBeLessThanOrEqual(201);
        expect(preview.endsWith('…')).toBe(true);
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

    it('closes the preview on dismiss but keeps the count', () => {
        const notifications = fixture.componentInstance.notifications();
        newIrisMessage.next(assistantMessage('Hello'));

        notifications.dismissPreview();

        expect(notifications.preview()).toBeUndefined();
        expect(notifications.unreadCount()).toBe(1);
    });

    it('forgets what was unread when another session is opened', () => {
        const notifications = fixture.componentInstance.notifications();
        newIrisMessage.next(assistantMessage('Hello'));

        currentSessionId.next(2);

        expect(notifications.unreadCount()).toBe(0);
        expect(notifications.preview()).toBeUndefined();
    });

    it('replaces an older preview with nothing when a message without text arrives', () => {
        const notifications = fixture.componentInstance.notifications();
        newIrisMessage.next(assistantMessage('Hello'));
        const quiz = assistantMessage('');
        quiz.content = [];

        newIrisMessage.next(quiz);

        expect(notifications.preview()).toBeUndefined();
        expect(notifications.unreadCount()).toBe(2);
    });
});
