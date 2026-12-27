import { type MockInstance, afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { IrisBaseChatbotComponent } from 'app/iris/overview/base-chatbot/iris-base-chatbot.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ChatStatusBarComponent } from 'app/iris/overview/base-chatbot/chat-status-bar/chat-status-bar.component';
import { IrisLogoComponent } from 'app/iris/overview/iris-logo/iris-logo.component';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { HttpClient, HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { UserService } from 'app/account/user/shared/user.service';
import { IrisStatusService } from 'app/iris/overview/services/iris-status.service';
import { IrisChatHttpService } from 'app/iris/overview/services/iris-chat-http.service';
import { ChatServiceMode, IrisChatService } from 'app/iris/overview/services/iris-chat.service';
import { IrisWebsocketService } from 'app/iris/overview/services/iris-websocket.service';
import { Subject, of, throwError } from 'rxjs';
import { signal } from '@angular/core';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import {
    mockClientMessage,
    mockServerMessage,
    mockServerMessage2,
    mockServerSessionHttpResponse,
    mockServerSessionHttpResponseWithEmptyConversation,
    mockServerSessionHttpResponseWithId,
    mockUserMessageWithContent,
    mockWebsocketServerMessage,
} from 'test/helpers/sample/iris-sample-data';
import { By } from '@angular/platform-browser';
import { Clipboard } from '@angular/cdk/clipboard';
import { MenuHarness } from '@angular/aria/menu/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { TestKey, manualChangeDetection } from '@angular/cdk/testing';
import { IrisAssistantMessage, IrisSender, IrisUserMessage } from 'app/iris/shared/entities/iris-message.model';
import { IrisMessageResponseDTO } from 'app/iris/shared/entities/iris-message-response-dto.model';
import { IrisJsonMessageContent, IrisMessageContentType, IrisTextMessageContent, getMcqData, isMcqContent } from 'app/iris/shared/entities/iris-content-type.model';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { IrisSessionDTO } from 'app/iris/shared/entities/iris-session-dto.model';
import { IrisActivityItem, IrisActivityKind, IrisActivityState, IrisRunState } from 'app/iris/shared/entities/iris-activity.model';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { User } from 'app/account/user/user.model';
import { LLMSelectionDecision, LLM_MODAL_DISMISSED } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { LLMSelectionModalService } from 'app/logos/llm-selection-popup.service';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { AboutIrisModalComponent } from 'app/iris/overview/about-iris-modal/about-iris-modal.component';
import { IrisOnboardingService } from 'app/iris/overview/iris-onboarding-modal/iris-onboarding.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ContextSelectionComponent } from 'app/iris/overview/context-selection/context-selection.component';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { COURSE_SUGGESTION_CHIPS } from 'app/iris/overview/base-chatbot/iris-chatbot-suggestion-chips';
import { IrisChatWebsocketPayloadType } from 'app/iris/shared/entities/iris-chat-websocket-dto.model';

// Must match the constants in the component
const PLACEHOLDER_CYCLE_INTERVAL_MS = 5000;
const PLACEHOLDER_FADE_DURATION_MS = 300;

describe('IrisBaseChatbotComponent', () => {
    let component: IrisBaseChatbotComponent;
    let fixture: ComponentFixture<IrisBaseChatbotComponent>;

    let chatService: IrisChatService;
    let httpService: IrisChatHttpService;
    let wsMock: IrisWebsocketService;
    let accountService: AccountService;

    const statusMock = {
        currentRatelimitInfo: vi.fn().mockReturnValue(of({})),
        handleRateLimitInfo: vi.fn(),
        getActiveStatus: vi.fn().mockReturnValue(of({})),
        setCurrentCourse: vi.fn(),
    } as any;
    const mockLLMModalService = {
        open: vi.fn().mockResolvedValue(LLM_MODAL_DISMISSED),
    } as any;
    const mockUserService = {
        updateLLMSelectionDecision: vi.fn().mockReturnValue(of(new HttpResponse<void>())),
    } as any;
    const mockOnboardingService = {
        showOnboardingIfNeeded: vi.fn().mockResolvedValue(undefined),
        currentStep: signal(0),
        onboardingEvent$: new Subject<any>(),
    } as any;

    /** Gives the chat service a loaded session, which sending a message requires. */
    function loadChatSession(): void {
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));
        chatService.openChat(ChatServiceMode.COURSE, 123);
    }

    beforeEach(async () => {
        statusMock.currentRatelimitInfo.mockReturnValue(of({}));
        statusMock.getActiveStatus.mockReturnValue(of(true));
        statusMock.handleRateLimitInfo.mockClear();
        statusMock.setCurrentCourse.mockClear();

        await TestBed.configureTestingModule({
            imports: [
                IrisBaseChatbotComponent,
                FontAwesomeModule,
                RouterModule,
                MockPipe(ArtemisTranslatePipe, (key) => key ?? ''),
                MockDirective(MarkdownDirective),
                MockDirective(TranslateDirective),
                MockComponent(ChatStatusBarComponent),
                MockComponent(IrisLogoComponent),
                MockComponent(ContextSelectionComponent),
            ],
            providers: [
                LocalStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                SessionStorageService,
                { provide: HttpClient, useValue: {} },
                { provide: AccountService, useClass: MockAccountService },
                { provide: UserService, useValue: mockUserService },
                { provide: IrisStatusService, useValue: statusMock },
                { provide: LLMSelectionModalService, useValue: mockLLMModalService },
                { provide: IrisOnboardingService, useValue: mockOnboardingService },
                MockProvider(AlertService),
                MockProvider(ActivatedRoute),
                MockProvider(IrisChatHttpService),
                MockProvider(IrisWebsocketService),
                MockProvider(CourseStorageService),
            ],
        })
            .compileComponents()
            .then(() => {
                vi.spyOn(console, 'error').mockImplementation(() => {});
                global.window ??= window;
                window.scroll = vi.fn();
                window.HTMLElement.prototype.scrollTo = vi.fn();
                window.HTMLElement.prototype.scrollIntoView = vi.fn();

                // Set up services BEFORE creating component
                chatService = TestBed.inject(IrisChatService);
                chatService.setCourseId(456);
                // The onboarding effect gates on initialLoadComplete$. In production this flips
                // to true once the chat service finishes its first session-load, but the
                // mocked HTTP/WebSocket layer here never drives that, so we synthesise the
                // signal so onboarding-related gating logic actually runs in tests.
                Object.defineProperty(chatService, 'initialLoadComplete$', { value: of(true), configurable: true });
                httpService = TestBed.inject(IrisChatHttpService);
                wsMock = TestBed.inject(IrisWebsocketService);
                // The chat service subscribes to the per-session command channel alongside the message channel;
                // give it a default subscribeable stream so session loads do not throw in tests that don't care.
                vi.spyOn(wsMock, 'subscribeToSessionCommands').mockReturnValue(of());
                accountService = TestBed.inject(AccountService);
                mockOnboardingService.showOnboardingIfNeeded.mockResolvedValue(undefined);

                // Set user identity BEFORE creating component (constructor reads this)
                accountService.userIdentity.set({ selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as User);
                vi.spyOn(accountService, 'getAuthenticationState').mockReturnValue(of());

                // Now create component
                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;

                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('sends the choice and keeps the clicked button pressed', () => {
        const choice = 'SHOW_SOLUTION';
        const testId = `iris-choice-${choice}`;
        const question = cloneWith(mockClientMessage, { id: 1, content: [new IrisTextMessageContent('Give me the solution.')] });
        const offer = cloneWith(mockServerMessage, {
            id: 10,
            content: [
                new IrisTextMessageContent('How would you like to continue?'),
                new IrisJsonMessageContent({ type: 'solution-offer', chatMode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42, choices: ['TRY_MYSELF', 'SHOW_SOLUTION'] }),
            ],
        });
        chatService.messages.next([question, offer]);
        fixture.detectChanges();
        const choose = vi.spyOn(chatService, 'chooseSolution').mockReturnValue(of(undefined));
        fixture.nativeElement.querySelector(`[data-testid="${testId}"]`).click();
        expect(choose).toHaveBeenCalledExactlyOnceWith(10, choice);

        const answeredOffer = cloneWith(offer, {
            content: [
                offer.content[0],
                new IrisJsonMessageContent({ type: 'solution-offer', choices: ['TRY_MYSELF', 'SHOW_SOLUTION'], response: { via: 'CLICK', outcome: choice } }),
            ],
        });
        chatService.messages.next([question, answeredOffer]);
        fixture.detectChanges();
        const selected = fixture.nativeElement.querySelector(`[data-testid="${testId}"]`) as HTMLButtonElement;
        expect(selected.getAttribute('aria-pressed')).toBe('true');
        expect(selected.disabled).toBe(true);
        expect(fixture.nativeElement.querySelectorAll('[data-testid="iris-solution-choice"] button')).toHaveLength(1);
    });

    it.each([[['TRY_MYSELF', 'SHOW_SOLUTION']], [undefined]])('sends a typed message normally whether an offer is open (%s)', (choices) => {
        const latest = choices
            ? cloneWith(mockServerMessage, {
                  id: 10,
                  content: [
                      new IrisTextMessageContent('How would you like to continue?'),
                      new IrisJsonMessageContent({ type: 'solution-offer', chatMode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42, choices }),
                  ],
              })
            : cloneWith(mockServerMessage, { id: 10, content: [new IrisTextMessageContent('Anything else?')] });
        loadChatSession();
        chatService.messages.next([latest]);
        const send = vi.spyOn(chatService, 'sendMessage').mockReturnValue(of(undefined));
        component.newMessageTextContent.set('yes please');
        component.onSend();
        expect(send).toHaveBeenCalledExactlyOnceWith('yes please', {}, undefined);
    });

    it('keeps the skip button available at the response limit', () => {
        statusMock.currentRatelimitInfo.mockReturnValue(of({ currentMessageCount: 100, rateLimit: 100, rateLimitTimeframeHours: 1 }));
        fixture = TestBed.createComponent(IrisBaseChatbotComponent);
        fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
        const offer = cloneWith(mockServerMessage, {
            id: 10,
            content: [
                new IrisTextMessageContent('Here is the solution.'),
                new IrisJsonMessageContent({ type: 'solution-offer', chatMode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42, choices: ['SUMMARIZE', 'SKIP_SUMMARY'] }),
            ],
        });
        chatService.messages.next([offer, cloneWith(mockServerMessage, { id: 11, final: false })]);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="iris-choice-SUMMARIZE"]').disabled).toBe(true);
        expect(fixture.nativeElement.querySelector('[data-testid="iris-choice-SKIP_SUMMARY"]').disabled).toBe(false);
    });

    it.each([
        [IrisSender.LLM, false],
        [IrisSender.USER, true],
    ])('keeps the offer answerable after a later message of %s only if Iris wrote it', (sender, disabled) => {
        const offer = cloneWith(mockServerMessage, {
            id: 10,
            content: [
                new IrisTextMessageContent('Trying it yourself is worth it here.'),
                new IrisJsonMessageContent({ type: 'solution-offer', chatMode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42, choices: ['TRY_MYSELF', 'SHOW_SOLUTION'] }),
            ],
        });
        chatService.messages.next([offer, cloneWith(mockServerMessage, { id: 11, sender, content: [new IrisTextMessageContent('Your tests still fail.')] })]);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="iris-choice-SHOW_SOLUTION"]').disabled).toBe(disabled);
    });

    it('names the native icon controls and keeps the composer as a TUM textarea', () => {
        fixture.componentRef.setInput('fullSize', false);
        fixture.componentRef.setInput('showCloseButton', true);
        chatService.messages.next([mockServerMessage]);
        fixture.detectChanges();

        const buttons = Array.from(fixture.nativeElement.querySelectorAll('tumaet-ui-button button')) as HTMLButtonElement[];
        const labels = buttons.map((button) => button.getAttribute('aria-label'));
        expect(labels).toEqual(
            expect.arrayContaining([
                'artemisApp.iris.chatHistory.newChat',
                'global.generic.expand',
                'artemisApp.iris.chatHistory.closeChat',
                'artemisApp.exerciseChatbot.actions.send',
                'artemisApp.exerciseChatbot.actions.copy',
                'artemisApp.exerciseChatbot.actions.goodResponse',
                'artemisApp.exerciseChatbot.actions.badResponse',
            ]),
        );
        expect(buttons.every((button) => !!button.getAttribute('aria-label'))).toBe(true);
        const textarea = fixture.nativeElement.querySelector('textarea') as HTMLTextAreaElement;
        expect(textarea.hasAttribute('tumAetUiTextarea')).toBe(true);
        expect(textarea.getAttribute('aria-label')).toBe('accessibility.message');
        textarea.focus();
        expect(document.activeElement).toBe(textarea);

        fixture.componentRef.setInput('fullSize', true);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('button[aria-label="global.generic.collapse"]')).not.toBeNull();
    });

    it('sends through the native TUM send button and respects its disabled state', () => {
        loadChatSession();
        const send = vi.spyOn(component, 'onSend').mockImplementation(() => {});
        component.newMessageTextContent.set('A question');
        fixture.detectChanges();
        const button = fixture.nativeElement.querySelector('#irisSendButton button') as HTMLButtonElement;
        button.click();
        expect(send).toHaveBeenCalledOnce();

        component.isLoading.set(true);
        fixture.detectChanges();
        expect(button.disabled).toBe(true);
        button.click();
        expect(send).toHaveBeenCalledOnce();
    });

    it('keeps rating selection disabled and pressed while allowing the opposite rating', () => {
        const message = deepClone(mockServerMessage);
        message.helpful = undefined;
        chatService.messages.next([message]);
        const rate = vi.spyOn(chatService, 'rateMessage').mockReturnValue(of(undefined));
        fixture.detectChanges();
        const good = fixture.nativeElement.querySelector('button[aria-label="artemisApp.exerciseChatbot.actions.goodResponse"]') as HTMLButtonElement;
        const bad = fixture.nativeElement.querySelector('button[aria-label="artemisApp.exerciseChatbot.actions.badResponse"]') as HTMLButtonElement;
        good.click();
        fixture.detectChanges();
        expect(rate).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ id: message.id, helpful: true }), true);
        expect(good.disabled).toBe(true);
        expect(good.getAttribute('aria-pressed')).toBe('true');
        expect(bad.disabled).toBe(false);
        good.click();
        expect(rate).toHaveBeenCalledOnce();

        bad.click();
        fixture.detectChanges();
        expect(rate).toHaveBeenLastCalledWith(expect.objectContaining({ id: message.id, helpful: false }), false);
        expect(bad.disabled).toBe(true);
        expect(bad.getAttribute('aria-pressed')).toBe('true');
        expect(good.disabled).toBe(false);
    });

    it('copies from the TUM copy control and shows its confirmation icon', () => {
        const copy = vi.spyOn(TestBed.inject(Clipboard), 'copy').mockReturnValue(true);
        chatService.messages.next([mockServerMessage]);
        fixture.detectChanges();
        const button = fixture.nativeElement.querySelector('button[aria-label="artemisApp.exerciseChatbot.actions.copy"]') as HTMLButtonElement;
        button.click();
        fixture.detectChanges();
        expect(copy).toHaveBeenCalledOnce();
        expect(button.querySelector('.fa-check')).not.toBeNull();
    });

    it('reveals streamed text immediately and scrolls without motion for reduced motion', async () => {
        component['reducedMotion'].set(true);
        chatService.liveAssistantDraft.next({ runId: 'reduced-motion', text: 'The streamed answer' });
        fixture.detectChanges();
        expect(component.displayedLiveAssistantDraftText()).toBe('The streamed answer');
        expect(component['liveDraftAnimationIntervalId']).toBeUndefined();
        expect(fixture.nativeElement.querySelector('.streaming-draft-meta .fa-spin')).toBeNull();

        component.scrollToBottom('smooth');
        await new Promise((resolve) => setTimeout(resolve, 0));
        const messages = fixture.nativeElement.querySelector('.messages') as HTMLElement;
        expect(messages.scrollTo).toHaveBeenLastCalledWith({ top: messages.scrollHeight, behavior: 'instant' });
    });

    it('responds to OS motion preference changes and releases its listener on destroy', () => {
        const query = window.matchMedia('(prefers-reduced-motion: reduce)');
        const add = vi.spyOn(query, 'addEventListener');
        const remove = vi.spyOn(query, 'removeEventListener');
        vi.spyOn(window, 'matchMedia').mockReturnValue(query);
        fixture = TestBed.createComponent(IrisBaseChatbotComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
        expect(add).toHaveBeenCalledWith('change', expect.any(Function));
        const listener = add.mock.calls[0][1] as (event: MediaQueryListEvent) => void;
        chatService.liveAssistantDraft.next({ runId: 'motion-toggle', text: 'A complete answer' });
        fixture.detectChanges();
        listener({ matches: true } as MediaQueryListEvent);
        expect(component['reducedMotion']()).toBe(true);
        expect(component.displayedLiveAssistantDraftText()).toBe('A complete answer');
        expect(component['liveDraftAnimationIntervalId']).toBeUndefined();
        fixture.destroy();
        expect(remove).toHaveBeenCalledWith('change', listener);
    });

    describe('chat history on a narrow viewport', () => {
        const NARROW_VIEWPORT_QUERY = '(max-width: 767.98px)';

        let matchMediaSpy: MockInstance<typeof window.matchMedia> | undefined;

        afterEach(() => matchMediaSpy?.mockRestore());

        /**
         * Replaces `window.matchMedia` with fresh query objects of its own (an earlier test in this file leaves its spy on
         * `window.matchMedia`, so its objects must not be reused): the narrow-viewport query answers `matches` and exposes
         * its listener spies, every other query never matches.
         */
        function mockNarrowViewport(matches: boolean) {
            const add = vi.fn<MediaQueryList['addEventListener']>();
            const remove = vi.fn<MediaQueryList['removeEventListener']>();
            const createQuery = (query: string): MediaQueryList => {
                const isNarrowQuery = query === NARROW_VIEWPORT_QUERY;
                return {
                    matches: isNarrowQuery && matches,
                    media: query,
                    onchange: null,
                    // The MediaQueryList interface still requires the deprecated pair, so a typed stand-in has to list them.
                    // eslint-disable-next-line @typescript-eslint/no-deprecated
                    addListener: vi.fn(),
                    // eslint-disable-next-line @typescript-eslint/no-deprecated
                    removeListener: vi.fn(),
                    addEventListener: isNarrowQuery ? add : vi.fn(),
                    removeEventListener: isNarrowQuery ? remove : vi.fn(),
                    dispatchEvent: vi.fn().mockReturnValue(false),
                };
            };
            matchMediaSpy = vi.spyOn(window, 'matchMedia').mockImplementation(createQuery);
            return { add, remove };
        }

        it('keeps the history open on a wide viewport', () => {
            mockNarrowViewport(false);
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            fixture.componentRef.setInput('isChatHistoryAvailable', true);
            fixture.detectChanges();

            expect(fixture.componentInstance.isChatHistoryOpen()).toBe(true);
            expect(fixture.nativeElement.querySelector('.chat-history-container')).toBeTruthy();
            expect(fixture.nativeElement.querySelector('.chat-history-collapsed')).toBeNull();
        });

        it('starts with the history collapsed to its icon rail so the chat keeps the width', () => {
            mockNarrowViewport(true);
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            fixture.componentRef.setInput('isChatHistoryAvailable', true);
            fixture.detectChanges();

            expect(fixture.componentInstance.isChatHistoryOpen()).toBe(false);
            expect(fixture.nativeElement.querySelector('.chat-history-collapsed')).toBeTruthy();
            expect(fixture.nativeElement.querySelector('.chat-history-container')).toBeNull();
        });

        it('focuses the search input when opening history from the search button and keeps it focused on chat updates', () => {
            mockNarrowViewport(true);
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            fixture.componentRef.setInput('isChatHistoryAvailable', true);
            fixture.detectChanges();

            fixture.nativeElement.querySelector('[data-testid="search-chat-history"] button').click();
            fixture.detectChanges();

            const input = fixture.nativeElement.querySelector('jhi-search-filter input');
            expect(document.activeElement).toBe(input);
            fixture.componentInstance['focusChatInput']('update');
            expect(document.activeElement).toBe(input);
            input.value = 'Question';
            input.dispatchEvent(new Event('input'));
            expect(fixture.componentInstance.searchValue()).toBe('question');
        });

        it('lets the user open the history again on a narrow viewport', () => {
            mockNarrowViewport(true);
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            fixture.componentRef.setInput('isChatHistoryAvailable', true);
            fixture.detectChanges();

            fixture.componentInstance.setChatHistoryVisibility(true);
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('.chat-history-container')).toBeTruthy();
        });

        it('collapses the open history when the viewport shrinks below the breakpoint, keeps it when it grows, and releases its listener', () => {
            const { add, remove } = mockNarrowViewport(false);
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            fixture.componentRef.setInput('isChatHistoryAvailable', true);
            fixture.detectChanges();
            const instance = fixture.componentInstance;
            expect(add).toHaveBeenCalledWith('change', expect.any(Function));
            const listener = add.mock.calls[0][1] as (event: MediaQueryListEvent) => void;
            expect(instance.isChatHistoryOpen()).toBe(true);

            listener({ matches: true } as MediaQueryListEvent);
            expect(instance.isChatHistoryOpen()).toBe(false);

            // Growing past the breakpoint again must not reopen what the user may have collapsed on purpose.
            listener({ matches: false } as MediaQueryListEvent);
            expect(instance.isChatHistoryOpen()).toBe(false);

            fixture.destroy();
            expect(remove).toHaveBeenCalledWith('change', listener);
        });
    });

    it('should hide the context selector when context selection is not available', () => {
        expect(fixture.nativeElement.querySelector('jhi-context-selection')).toBeTruthy();

        fixture.componentRef.setInput('isContextSelectionAvailable', false);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('jhi-context-selection')).toBeFalsy();
        expect(fixture.nativeElement.querySelector('.textarea-controls--send-only')).toBeTruthy();
    });

    it('should set userAccepted to CLOUD_AI if user has accepted the external LLM usage policy', () => {
        expect(component.userAccepted()).toBe(LLMSelectionDecision.CLOUD_AI);
    });

    it('should trigger onboarding flow once gating signals are satisfied', () => {
        // The effect runs during change detection, which already ran in beforeEach.
        expect(mockOnboardingService.showOnboardingIfNeeded).toHaveBeenCalled();
    });

    describe('message input focus', () => {
        let focusedFixture: ComponentFixture<IrisBaseChatbotComponent>;
        let outside: HTMLDivElement;

        const messageInput = () => focusedFixture.nativeElement.querySelector('textarea');

        /** Adds an element to the page outside the chat. */
        function addOutside(tagName: string, attributes: Record<string, string> = {}): HTMLElement {
            const element = outside.appendChild(document.createElement(tagName));
            Object.entries(attributes).forEach(([name, value]) => element.setAttribute(name, value));
            return element;
        }

        function receiveMessages(messages: IrisAssistantMessage[]): void {
            chatService.messages.next(messages);
            focusedFixture.detectChanges();
        }

        beforeEach(() => {
            // The chat of the outer setup scheduled its focus on real timers, which could fire in the middle of a test
            fixture.destroy();
            vi.useFakeTimers();
            outside = document.body.appendChild(document.createElement('div'));
            focusedFixture = TestBed.createComponent(IrisBaseChatbotComponent);
            focusedFixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            document.body.appendChild(focusedFixture.nativeElement);
            focusedFixture.detectChanges();
        });

        afterEach(() => {
            focusedFixture.nativeElement.remove();
            outside.remove();
            vi.useRealTimers();
        });

        it('focuses the message input when nothing else is focused', () => {
            vi.advanceTimersByTime(150);
            expect(document.activeElement).toBe(messageInput());
        });

        it('takes the focus from the link outside the chat that led to it, e.g. in the course sidebar', () => {
            const link = addOutside('a', { href: '#' });
            link.focus();
            vi.advanceTimersByTime(150);
            expect(document.activeElement).toBe(messageInput());
        });

        it('keeps the focus in the tab list that opened the chat, so the arrow keys still move between its tabs', () => {
            const tab = addOutside('div', { role: 'tablist' }).appendChild(document.createElement('button'));
            tab.setAttribute('role', 'tab');
            tab.focus();
            vi.advanceTimersByTime(150);
            expect(document.activeElement).toBe(tab);
        });

        it.each([
            ['a textarea', 'textarea', {}],
            ['a code editor', 'div', { role: 'textbox', tabindex: '0' }],
            ['the message editor', 'div', { contenteditable: 'true', tabindex: '0' }],
        ])('keeps the focus in %s outside the chat as the chat opens', (_editor, tagName, attributes) => {
            const editor = addOutside(tagName, attributes);
            editor.focus();
            vi.advanceTimersByTime(150);
            expect(document.activeElement).toBe(editor);
        });

        it('keeps the focus in a dialog that hides the chat as it opens', () => {
            const dialogButton = addOutside('button');
            focusedFixture.nativeElement.setAttribute('aria-hidden', 'true');
            dialogButton.focus();
            vi.advanceTimersByTime(150);
            expect(document.activeElement).toBe(dialogButton);
        });

        it('keeps the welcome dialog focus while it hides the chat, then takes the focus from the trigger the dialog returned it to', () => {
            const trigger = addOutside('a', { href: '#' });
            const dialogButton = addOutside('button');
            trigger.focus();
            // The dialog hides the rest of the page from assistive technology and moves the focus into itself
            focusedFixture.nativeElement.setAttribute('aria-hidden', 'true');
            dialogButton.focus();
            receiveMessages([mockServerMessage]);
            vi.advanceTimersByTime(100);
            expect(document.activeElement).toBe(dialogButton);

            // Closing it shows the page again and returns the focus to the element that had it before
            focusedFixture.nativeElement.removeAttribute('aria-hidden');
            dialogButton.remove();
            trigger.focus();
            vi.advanceTimersByTime(50);
            expect(document.activeElement).toBe(messageInput());
        });

        it.each([
            ['takes the focus from the trigger link', () => addOutside('a', { href: '#' }), true],
            ['leaves the focus in the tab list', () => addOutside('div', { role: 'tablist' }).appendChild(document.createElement('button')), false],
        ])('%s once a welcome dialog that stayed open past the opening closes', async (_case, createTrigger, inputGetsFocus) => {
            let closeDialog!: () => void;
            const callsBefore = mockOnboardingService.showOnboardingIfNeeded.mock.calls.length;
            mockOnboardingService.showOnboardingIfNeeded.mockReturnValueOnce(new Promise((resolve) => (closeDialog = () => resolve(undefined))));
            focusedFixture.destroy();
            focusedFixture.nativeElement.remove();
            focusedFixture = TestBed.createComponent(IrisBaseChatbotComponent);
            focusedFixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            document.body.appendChild(focusedFixture.nativeElement);
            focusedFixture.detectChanges();
            expect(mockOnboardingService.showOnboardingIfNeeded.mock.calls.length).toBe(callsBefore + 1);

            const trigger = createTrigger();
            const dialogButton = addOutside('button');
            // The dialog hides the rest of the page from assistive technology and keeps the focus past the opening
            focusedFixture.nativeElement.setAttribute('aria-hidden', 'true');
            dialogButton.focus();
            vi.advanceTimersByTime(150);
            expect(document.activeElement).toBe(dialogButton);

            // Closing it shows the page again and returns the focus to the element that had it before
            focusedFixture.nativeElement.removeAttribute('aria-hidden');
            dialogButton.remove();
            trigger.focus();
            closeDialog();
            await vi.advanceTimersByTimeAsync(0);
            expect(document.activeElement).toBe(inputGetsFocus ? messageInput() : trigger);
        });

        it('takes the focus for a new message only while nothing outside the chat has it', () => {
            receiveMessages([mockServerMessage]);
            vi.advanceTimersByTime(10);
            expect(document.activeElement).toBe(messageInput());

            // e.g. the student went on to work on the exercise while Iris answers
            const button = addOutside('button');
            button.focus();
            receiveMessages([mockServerMessage, { ...mockServerMessage, id: 999 }]);
            vi.advanceTimersByTime(10);
            expect(document.activeElement).toBe(button);
        });
    });

    describe('when user has not accepted LLM usage policy', () => {
        it('should set userAccepted to undefined', async () => {
            accountService.userIdentity.set({ selectedLLMUsage: undefined } as User);
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;

            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();
            // Flush the pending setTimeout from the constructor that triggers showAISelectionModal
            await new Promise((resolve) => setTimeout(resolve, 0));
            await fixture.whenStable();
            expect(component.userAccepted()).toBeUndefined();
        });
    });

    it('should call API when user accept the policy', () => {
        const chatServiceSpy = vi.spyOn(chatService, 'updateLLMUsageConsent').mockImplementation(() => {});

        component.acceptPermission(LLMSelectionDecision.CLOUD_AI);

        expect(chatServiceSpy).toHaveBeenCalledOnce();
        expect(chatServiceSpy).toHaveBeenCalledWith(LLMSelectionDecision.CLOUD_AI);
        expect(component.userAccepted()).toBe(LLMSelectionDecision.CLOUD_AI);
    });

    it('should add user message on send', async () => {
        // given
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        const getChatSessionsSpy = vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        const content = 'Hello';
        const createdMessage = mockUserMessageWithContent(content);
        vi.spyOn(httpService, 'createMessage').mockReturnValueOnce(of({ body: createdMessage } as HttpResponse<IrisMessageResponseDTO>));

        vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});

        const stub = vi.spyOn(chatService, 'sendMessage');
        component.newMessageTextContent.set(content);
        chatService.openChat(ChatServiceMode.COURSE, 123);

        // when
        component.onSend();

        await fixture.whenStable();

        // then
        expect(component.messages()).toContainEqual(createdMessage);
        expect(stub).toHaveBeenCalledWith(content, {}, undefined);
        expect(getChatSessionsSpy).toHaveBeenCalledOnce();
    });

    it('should resend message', async () => {
        // given
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        const getChatSessionsSpy = vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        const content = 'Hello';
        const createdMessage = mockUserMessageWithContent(content);
        createdMessage.id = 2;
        vi.spyOn(httpService, 'resendMessage').mockReturnValueOnce(of({ body: createdMessage } as HttpResponse<IrisMessageResponseDTO>));
        vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});

        const stub = vi.spyOn(chatService, 'resendMessage');
        component.newMessageTextContent.set(content);
        chatService.openChat(ChatServiceMode.COURSE, 123);

        // when
        component.resendMessage(createdMessage);

        await fixture.whenStable();

        // then
        expect(component.messages()).toContainEqual(createdMessage);
        expect(stub).toHaveBeenCalledWith(createdMessage);
        expect(getChatSessionsSpy).toHaveBeenCalledOnce();
    });

    it('should rate message', async () => {
        // given
        const id = 123;
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponseWithId(id)));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        vi.spyOn(httpService, 'rateMessage').mockReturnValueOnce(of({} as HttpResponse<IrisMessageResponseDTO>));
        vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});
        const getChatSessionsSpy = vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        const message = mockServerMessage;
        const stub = vi.spyOn(chatService, 'rateMessage');
        chatService.openChat(ChatServiceMode.COURSE, id);

        // when
        component.rateMessage(message, true);

        await fixture.whenStable();

        //then
        expect(stub).toHaveBeenCalledWith(message, true);
        expect(httpService.rateMessage).toHaveBeenCalledWith(id, message.id, true);
        expect(getChatSessionsSpy).toHaveBeenCalledOnce();
    });

    /** Copies the shared assistant fixture before overriding `final`, so tests never alias its dayjs/content fields. */
    const intermediateServerMessage = (): IrisAssistantMessage => {
        const message = deepClone(mockServerMessage);
        message.final = false;
        return message;
    };

    it('should not expose the toolbox for an intermediate assistant message', () => {
        chatService.messages.next([intermediateServerMessage()]);
        fixture.detectChanges();

        // An intermediate message is not an answer — neither copy nor rating is offered, regardless of run state.
        expect(fixture.nativeElement.querySelector('.iris-chat__message-actions')).toBeFalsy();
        expect(fixture.nativeElement.querySelector('.fa-copy')).toBeFalsy();
        expect(fixture.nativeElement.querySelector('.fa-thumbs-up')).toBeFalsy();
        expect(fixture.nativeElement.querySelector('.fa-thumbs-down')).toBeFalsy();
    });

    it('should render the copy/rate toolbox only under the last assistant message', () => {
        chatService.messages.next([mockServerMessage, mockUserMessageWithContent('follow-up question'), mockServerMessage2]);
        fixture.detectChanges();

        // Two assistant messages in the conversation, but only one toolbox (under the last one)
        const toolboxes = fixture.nativeElement.querySelectorAll('.iris-chat__message-actions');
        expect(toolboxes).toHaveLength(1);

        const lastAssistant = fixture.nativeElement.querySelector(`[data-message-id="${mockServerMessage2.id}"]`);
        expect(lastAssistant.querySelector('.iris-chat__message-actions')).toBeTruthy();
        const firstAssistant = fixture.nativeElement.querySelector(`[data-message-id="${mockServerMessage.id}"]`);
        expect(firstAssistant.querySelector('.iris-chat__message-actions')).toBeFalsy();
    });

    it('should hide the copy/rate toolbox while a new response is being generated', () => {
        chatService.messages.next([mockUserMessageWithContent('question'), mockServerMessage]);
        fixture.detectChanges();
        // Toolbox is present once the previous answer is final
        expect(fixture.nativeElement.querySelector('.iris-chat__message-actions')).toBeTruthy();

        // A new response starts streaming: the run is RUNNING again → toolbox disappears
        chatService.runInfo.next({ runId: 'run-next', state: IrisRunState.RUNNING });
        fixture.detectChanges();
        expect(component.awaitingAnswer()).toBe(true);
        expect(fixture.nativeElement.querySelector('.iris-chat__message-actions')).toBeFalsy();
    });

    it('should not expose the toolbox for an intermediate assistant message left after a failed run', () => {
        // The newest assistant message is intermediate (final: false) — e.g. a tool call whose run then failed.
        chatService.messages.next([mockUserMessageWithContent('question'), intermediateServerMessage()]);
        chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.FAILED });
        fixture.detectChanges();

        // The failed run cleared awaitingAnswer, but no final answer was ever produced → no toolbox.
        expect(component.awaitingAnswer()).toBe(false);
        expect(fixture.nativeElement.querySelector('.iris-chat__message-actions')).toBeFalsy();
    });

    it('should not expose the toolbox for a persisted intermediate assistant message without run info', () => {
        // Reloaded history: the newest assistant message is intermediate and there is no run info at all.
        chatService.messages.next([mockUserMessageWithContent('question'), intermediateServerMessage()]);
        fixture.detectChanges();

        expect(component.runInfo()).toBeUndefined();
        expect(fixture.nativeElement.querySelector('.iris-chat__message-actions')).toBeFalsy();
    });

    it('should not expose the toolbox for an intermediate assistant message after a finished run', () => {
        // Terminal but non-failed run state must not re-enable the toolbox for a non-final message.
        chatService.messages.next([mockUserMessageWithContent('question'), intermediateServerMessage()]);
        chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.FINISHED });
        fixture.detectChanges();

        expect(component.awaitingAnswer()).toBe(false);
        expect(fixture.nativeElement.querySelector('.iris-chat__message-actions')).toBeFalsy();
    });

    it('should expose the toolbox for a final assistant message following an intermediate one', () => {
        // The intermediate message is superseded by a final answer → only the final answer gets the toolbox.
        chatService.messages.next([mockUserMessageWithContent('question'), intermediateServerMessage(), mockServerMessage2]);
        chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.FINISHED });
        fixture.detectChanges();

        const toolboxes = fixture.nativeElement.querySelectorAll('.iris-chat__message-actions');
        expect(toolboxes).toHaveLength(1);
        const lastAssistant = fixture.nativeElement.querySelector(`[data-message-id="${mockServerMessage2.id}"]`);
        expect(lastAssistant.querySelector('.iris-chat__message-actions')).toBeTruthy();
    });

    it('should not rate intermediate assistant messages defensively', async () => {
        const message = intermediateServerMessage();
        const stub = vi.spyOn(chatService, 'rateMessage');

        component.rateMessage(message, true);

        expect(stub).not.toHaveBeenCalled();
    });

    it('should clear newMessage on send', async () => {
        // given
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        const getChatSessionsSpy = vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        const content = 'Hello';
        const createdMessage = mockUserMessageWithContent(content);
        vi.spyOn(httpService, 'createMessage').mockReturnValueOnce(of({ body: createdMessage } as HttpResponse<IrisMessageResponseDTO>));

        vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});

        component.newMessageTextContent.set(content);
        chatService.openChat(ChatServiceMode.COURSE, 123);

        // when
        component.onSend();
        await fixture.whenStable();

        // then
        expect(component.newMessageTextContent()).toBe('');
        expect(getChatSessionsSpy).toHaveBeenCalledOnce();
    });

    it('restores a rejected draft when another tab switched the context', async () => {
        loadChatSession();
        const draft = '  How do I solve this?\n';
        const conflict = new HttpErrorResponse({ status: 409, error: { errorKey: 'irisContextChanged' } });
        vi.spyOn(httpService, 'createMessage').mockReturnValueOnce(throwError(() => conflict));
        component.newMessageTextContent.set(draft);

        component.onSend();

        await fixture.whenStable();
        expect(fixture.nativeElement.querySelector('textarea').value).toBe(draft);
        expect(component.isLoading()).toBe(false);
        expect(httpService.createMessage).toHaveBeenCalledOnce();
    });

    it('does not offer to send a duplicate after a conflict that may have happened after saving', () => {
        loadChatSession();
        const conflict = new HttpErrorResponse({ status: 409, error: { errorKey: 'irisDisabled' } });
        vi.spyOn(httpService, 'createMessage').mockReturnValueOnce(throwError(() => conflict));
        component.newMessageTextContent.set('Already saved');

        component.onSend();

        expect(component.newMessageTextContent()).toBe('');
    });

    it('keeps a newer draft when a delayed send reports a context conflict', () => {
        loadChatSession();
        const pending = new Subject<HttpResponse<IrisMessageResponseDTO>>();
        vi.spyOn(httpService, 'createMessage').mockReturnValueOnce(pending);
        component.newMessageTextContent.set('First question');
        component.onSend();
        component.newMessageTextContent.set('Next question');

        pending.error(new HttpErrorResponse({ status: 409, error: { errorKey: 'irisContextChanged' } }));

        expect(component.newMessageTextContent()).toBe('Next question');
    });

    it('should not send a message if newMessageTextContent is empty', async () => {
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        vi.spyOn(httpService, 'createMessage');

        chatService.openChat(ChatServiceMode.COURSE, 123);

        component.onSend();

        expect(httpService.createMessage).not.toHaveBeenCalled();
        expect(component.newMessageTextContent()).toBe('');
    });

    it('should keep the message and not send it while the chat session has not loaded yet', () => {
        vi.spyOn(httpService, 'createMessage');

        // no chatService.openChat(): there is no session to send the message to
        component.newMessageTextContent.set('Hello Iris');

        expect(component.isSendDisabled()).toBe(true);

        component.onSend();

        expect(httpService.createMessage).not.toHaveBeenCalled();
        expect(component.newMessageTextContent()).toBe('Hello Iris');
    });

    it('should enable sending once the chat session has loaded', () => {
        component.newMessageTextContent.set('Hello Iris');
        expect(component.isSendDisabled()).toBe(true);

        loadChatSession();

        expect(component.isSendDisabled()).toBe(false);
    });

    it('should anchor the sent user message at the top of the chat body without using ancestor scrolling', async () => {
        vi.useFakeTimers();
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        const content = 'Hello';
        const createdMessage = mockUserMessageWithContent(content);
        vi.spyOn(httpService, 'createMessage').mockReturnValueOnce(of({ body: createdMessage } as HttpResponse<IrisMessageResponseDTO>));
        const bottomScrollSpy = vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});
        const scrollIntoViewSpy = vi.fn();
        (Element.prototype as any).scrollIntoView = scrollIntoViewSpy;
        (HTMLElement.prototype as any).scrollIntoView = scrollIntoViewSpy;

        try {
            component.newMessageTextContent.set(content);
            chatService.openChat(ChatServiceMode.COURSE, 123);
            fixture.detectChanges();
            bottomScrollSpy.mockClear();

            component.onSend();
            fixture.detectChanges();

            const messagesElement = fixture.nativeElement.querySelector('.messages') as HTMLElement;
            const anchorElement = messagesElement.querySelector(`[data-message-id="${createdMessage.id}"]`) as HTMLElement;
            const spacerElement = messagesElement.querySelector('.stream-exchange-spacer') as HTMLElement;
            const containerScrollSpy = vi.fn();
            messagesElement.scrollTo = containerScrollSpy;
            messagesElement.scrollTop = 40;
            Object.defineProperty(messagesElement, 'clientHeight', { value: 500, configurable: true });
            Object.defineProperty(messagesElement, 'scrollHeight', { value: 600, configurable: true });
            Object.defineProperty(spacerElement, 'offsetHeight', { value: 0, configurable: true });
            messagesElement.getBoundingClientRect = vi.fn(() => ({ top: 10 }) as DOMRect);
            anchorElement.getBoundingClientRect = vi.fn(() => ({ top: 210 }) as DOMRect);

            vi.advanceTimersByTime(0);

            expect(bottomScrollSpy).not.toHaveBeenCalled();
            expect(containerScrollSpy).toHaveBeenCalledWith({ top: 240, behavior: 'smooth' });
            expect(component.exchangeSpacerPx()).toBe(140);
            expect(scrollIntoViewSpy).not.toHaveBeenCalled();
        } finally {
            delete (Element.prototype as any).scrollIntoView;
            delete (HTMLElement.prototype as any).scrollIntoView;
            vi.useRealTimers();
        }
    });

    describe('live assistant draft streaming UX', () => {
        const pushDraft = (runId: string, text: string) => {
            chatService.liveAssistantDraft.next({ runId, text });
            fixture.detectChanges();
        };

        const displayedDraftText = () => ((component as any).displayedLiveAssistantDraftText?.() ?? '') as string;

        const finalAssistantMessage = (text: string): IrisAssistantMessage =>
            ({
                ...mockServerMessage,
                id: 9876,
                sender: IrisSender.LLM,
                content: [new IrisTextMessageContent(text)],
            }) as IrisAssistantMessage;

        afterEach(() => {
            vi.useRealTimers();
        });

        it('should animate displayed draft text toward the latest partial and never shrink during the same run', () => {
            vi.useFakeTimers();

            const firstSnapshot = 'Hello streaming answer';
            pushDraft('run-1', firstSnapshot);

            expect(displayedDraftText()).toBe('');

            vi.advanceTimersByTime(50);
            const firstTickText = displayedDraftText();
            expect(firstTickText.length).toBeGreaterThan(0);
            expect(firstTickText.length).toBeLessThan(firstSnapshot.length);

            const secondSnapshot = 'Hello streaming answer with a longer continuation';
            pushDraft('run-1', secondSnapshot);
            const beforeCatchUpLength = displayedDraftText().length;

            vi.advanceTimersByTime(100);
            expect(displayedDraftText().length).toBeGreaterThanOrEqual(beforeCatchUpLength);

            vi.advanceTimersByTime(3000);
            expect(displayedDraftText()).toBe(secondSnapshot);

            pushDraft('run-1', 'Hello');
            expect(displayedDraftText()).toBe(secondSnapshot);
        });

        it('should cancel draft animation and expose the final message immediately on finalization', () => {
            vi.useFakeTimers();

            pushDraft('run-1', 'This partial answer is intentionally much longer than one animation tick.');
            vi.advanceTimersByTime(50);
            expect(displayedDraftText().length).toBeGreaterThan(0);

            const finalText = 'This final answer should be rendered in full.';
            chatService.liveAssistantDraft.next(undefined);
            chatService.messages.next([finalAssistantMessage(finalText)]);
            fixture.detectChanges();

            expect(displayedDraftText()).toBe('');
            expect(component.messages().at(-1)?.content?.[0]).toMatchObject({ textContent: finalText });
            expect(fixture.nativeElement.querySelector('.streaming-draft-wrapper')).toBeNull();

            vi.advanceTimersByTime(1000);
            expect(displayedDraftText()).toBe('');
        });

        it('should cancel the draft animation interval on destroy', () => {
            vi.useFakeTimers();
            const clearIntervalSpy = vi.spyOn(globalThis, 'clearInterval');

            pushDraft('run-1', 'This partial answer is long enough to keep the animation interval active.');

            expect(component['liveDraftAnimationIntervalId']).toBeDefined();

            fixture.destroy();

            expect(clearIntervalSpy).toHaveBeenCalled();
            expect(component['liveDraftAnimationIntervalId']).toBeUndefined();
        });

        it('should not scroll at all when the draft appears', () => {
            vi.useFakeTimers();
            const bottomScrollSpy = vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});
            const scrollIntoViewSpy = vi.fn();
            (Element.prototype as any).scrollIntoView = scrollIntoViewSpy;
            (HTMLElement.prototype as any).scrollIntoView = scrollIntoViewSpy;

            try {
                pushDraft('run-1', 'First partial');
                const messagesContainer: HTMLElement = fixture.nativeElement.querySelector('.messages');
                const containerScrollSpy = vi.fn();
                messagesContainer.scrollTo = containerScrollSpy;
                vi.advanceTimersByTime(0);

                expect(containerScrollSpy).not.toHaveBeenCalled();
                expect(bottomScrollSpy).not.toHaveBeenCalled();
                expect(scrollIntoViewSpy).not.toHaveBeenCalled();
            } finally {
                delete (Element.prototype as any).scrollIntoView;
                delete (HTMLElement.prototype as any).scrollIntoView;
            }
        });

        it('should size the exchange spacer exactly while anchored and shrink only after finalization', () => {
            const userMessage = mockUserMessageWithContent('Anchored question');
            chatService.messages.next([userMessage]);
            fixture.detectChanges();

            const messagesElement = fixture.nativeElement.querySelector('.messages') as HTMLElement;
            const anchorElement = messagesElement.querySelector(`[data-message-id="${userMessage.id}"]`) as HTMLElement;
            const spacerElement = messagesElement.querySelector('.stream-exchange-spacer') as HTMLElement;
            messagesElement.scrollTop = 40;
            Object.defineProperty(messagesElement, 'clientHeight', { value: 500, configurable: true });
            Object.defineProperty(messagesElement, 'scrollHeight', { value: 600, configurable: true });
            messagesElement.getBoundingClientRect = vi.fn(() => ({ top: 10 }) as DOMRect);
            anchorElement.getBoundingClientRect = vi.fn(() => ({ top: 210 }) as DOMRect);
            Object.defineProperty(spacerElement, 'offsetHeight', { value: 0, configurable: true });
            component['anchoredMessageId'] = userMessage.id;
            component['exchangeAnchorActive'] = true;

            component['updateExchangeSpacer']();

            expect(component.exchangeSpacerPx()).toBe(140);

            Object.defineProperty(messagesElement, 'scrollHeight', { value: 560, configurable: true });
            Object.defineProperty(spacerElement, 'offsetHeight', { value: 140, configurable: true });

            component['updateExchangeSpacer']();

            expect(component.exchangeSpacerPx()).toBe(320);

            component['exchangeAnchorActive'] = false;
            Object.defineProperty(messagesElement, 'scrollHeight', { value: 760, configurable: true });
            Object.defineProperty(spacerElement, 'offsetHeight', { value: 320, configurable: true });

            component['updateExchangeSpacer']();

            expect(component.exchangeSpacerPx()).toBe(300);

            Object.defineProperty(messagesElement, 'scrollHeight', { value: 700, configurable: true });
            Object.defineProperty(spacerElement, 'offsetHeight', { value: 300, configurable: true });

            component['updateExchangeSpacer']();

            expect(component.exchangeSpacerPx()).toBe(300);
        });

        it('should not bottom-scroll when the thinking bubble would update while a draft is visible', () => {
            vi.useFakeTimers();
            const bottomScrollSpy = vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});

            pushDraft('run-1', 'Visible draft');
            vi.advanceTimersByTime(0);
            bottomScrollSpy.mockClear();

            chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.RUNNING });
            fixture.detectChanges();

            expect(bottomScrollSpy).not.toHaveBeenCalled();
        });

        it('should not give the entrance animation to the message that finalizes the streamed draft', () => {
            component['shouldAnimate'] = true;
            pushDraft('run-1', 'Streaming answer');

            // Same order as the service's MESSAGE handler: apply the final message first, then clear the draft.
            chatService.messages.next([finalAssistantMessage('Streaming answer, finalized.')]);
            chatService.liveAssistantDraft.next(undefined);
            fixture.detectChanges();

            expect(component.animatingMessageIds().has(9876)).toBe(false);
        });

        it('should still give the entrance animation to a new message when no draft was streaming', () => {
            component['shouldAnimate'] = true;

            chatService.messages.next([finalAssistantMessage('A fresh answer without streaming.')]);
            fixture.detectChanges();

            expect(component.animatingMessageIds().has(9876)).toBe(true);
        });

        it('should treat an intermediate message after a draft as a normal append, not as a final draft swap', () => {
            component['shouldAnimate'] = true;
            pushDraft('run-1', 'Let me check the course details first');
            const preserveScrollSpy = vi.spyOn(component as any, 'preserveScrollAcrossDraftSwap');

            chatService.messages.next([{ ...finalAssistantMessage('Let me check the course details first'), id: 4321, final: false } as IrisAssistantMessage]);
            chatService.liveAssistantDraft.next(undefined);
            fixture.detectChanges();

            expect(preserveScrollSpy).not.toHaveBeenCalled();
            expect(component.animatingMessageIds().has(4321)).toBe(true);
            expect(component['pendingFinalizedLiveAssistantDraftRunId']).toBeUndefined();
        });

        it('should release the exchange anchor when a non-streamed answer completes without a live draft', () => {
            vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});

            const userMessage = mockUserMessageWithContent('Anchored question');
            chatService.messages.next([userMessage]);
            fixture.detectChanges();

            // Simulate the state right after the sent user message was anchored to the top of the chat body.
            component['anchoredMessageId'] = userMessage.id;
            component['exchangeAnchorActive'] = true;

            // The final assistant message lands with no live draft ever having existed (response streaming
            // disabled, or a legacy Pyris that only sends the final MESSAGE), so the draft-finalization path
            // never runs. The anchor/spacer must still be released to avoid blank space below the exchange.
            chatService.messages.next([userMessage, finalAssistantMessage('A non-streamed answer.')]);
            fixture.detectChanges();

            expect(component['exchangeAnchorActive']).toBe(false);
        });
    });

    it('should set the appropriate message styles based on the sender', async () => {
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});
        const getChatSessionsSpy = vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        component.userAccepted.set(LLMSelectionDecision.CLOUD_AI);
        chatService.openChat(ChatServiceMode.COURSE, 123);

        component.ngAfterViewInit();
        fixture.detectChanges();
        await fixture.whenStable();

        const chatBodyElement: HTMLElement = fixture.nativeElement.querySelector('.chat-body');
        const clientChats = chatBodyElement.querySelectorAll('.bubble-left');
        const myChats = chatBodyElement.querySelectorAll('.bubble-right');

        expect(clientChats).toHaveLength(1);
        expect(myChats).toHaveLength(1);
        expect(getChatSessionsSpy).toHaveBeenCalledOnce();
    });

    describe('persisted activity trail', () => {
        const persistedActivities: IrisActivityItem[] = [
            {
                id: 'act-1',
                kind: IrisActivityKind.TOOL,
                name: 'lecture_content_retrieval',
                state: IrisActivityState.FINISHED,
                durationMillis: 3100,
            },
            {
                id: 'act-2',
                kind: IrisActivityKind.TOOL,
                name: 'faq_content_retrieval',
                state: IrisActivityState.FINISHED,
                durationMillis: 900,
            },
        ];

        /** Copies the shared assistant fixture before attaching the trail, so tests never alias its dayjs/content fields. */
        const messageWithPersistedActivities = (): IrisAssistantMessage => {
            const message = deepClone(mockServerMessage);
            message.activities = persistedActivities;
            return message;
        };

        it('should render the persisted trail collapsed by default, still expandable', () => {
            const instantSpy = vi.spyOn(component['translateService'], 'instant');
            chatService.messages.next([messageWithPersistedActivities()]);
            fixture.detectChanges();

            const trail = fixture.nativeElement.querySelector('details.activity-trail') as HTMLDetailsElement;
            expect(trail).toBeTruthy();
            // Collapsed by default: the tool history no longer stays open after the run finishes.
            expect(trail.open).toBe(false);
            // The summary is translated: MockTranslateService echoes the key, so assert the key is rendered with the count/duration params.
            expect(instantSpy).toHaveBeenCalledWith('artemisApp.iris.activities.trailSummaryPlural', { count: 2, duration: '4.0' });
            expect(trail.querySelector('summary')?.textContent?.trim()).toBe('artemisApp.iris.activities.trailSummaryPlural');
        });

        /** Renders a message whose only activity ran for the given number of milliseconds and returns the trail summary spy. */
        const renderSingleActivityOfDuration = (durationMillis: number) => {
            const instantSpy = vi.spyOn(component['translateService'], 'instant');
            const message = deepClone(mockServerMessage);
            message.activities = [cloneWith(persistedActivities[0], { durationMillis })];
            chatService.messages.next([message]);
            fixture.detectChanges();
            return instantSpy;
        };

        it.each([
            // Below the rounding boundary the duration formats as "0.0s", which is noise, so it is left out entirely.
            { durationMillis: 4, expectedDuration: undefined },
            // 10ms used to clear the old threshold but still rounds to "0.0s".
            { durationMillis: 10, expectedDuration: undefined },
            // 49ms is the largest duration that still rounds to "0.0s".
            { durationMillis: 49, expectedDuration: undefined },
            // 50ms is the first duration that rounds up to a visible "0.1s".
            { durationMillis: 50, expectedDuration: '0.1' },
        ])('should show the duration for $durationMillis ms only once it rounds above 0.0s', ({ durationMillis, expectedDuration }) => {
            const instantSpy = renderSingleActivityOfDuration(durationMillis);

            const expectedKey =
                expectedDuration === undefined ? 'artemisApp.iris.activities.trailSummaryWithoutDurationSingular' : 'artemisApp.iris.activities.trailSummarySingular';
            const expectedParams = expectedDuration === undefined ? { count: 1 } : { count: 1, duration: expectedDuration };

            const trail = fixture.nativeElement.querySelector('details.activity-trail') as HTMLDetailsElement;
            expect(instantSpy).toHaveBeenCalledWith(expectedKey, expectedParams);
            expect(trail.querySelector('summary')?.textContent?.trim()).toBe(expectedKey);
        });

        it('should use the singular summary key for a one-activity trail', () => {
            const instantSpy = renderSingleActivityOfDuration(3100);

            const trail = fixture.nativeElement.querySelector('details.activity-trail') as HTMLDetailsElement;
            expect(instantSpy).toHaveBeenCalledWith('artemisApp.iris.activities.trailSummarySingular', { count: 1, duration: '3.1' });
            expect(trail.querySelector('summary')?.textContent?.trim()).toBe('artemisApp.iris.activities.trailSummarySingular');
        });

        it('should expand the persisted trail to a read-only activity feed', () => {
            chatService.messages.next([messageWithPersistedActivities()]);
            fixture.detectChanges();

            const trail = fixture.nativeElement.querySelector('details.activity-trail') as HTMLDetailsElement;
            trail.open = true;
            fixture.detectChanges();

            expect(trail.querySelectorAll('.iris-activity-row')).toHaveLength(2);
        });

        it('should show each message its own steps, right before its text', () => {
            const interim = cloneWith(deepClone(mockServerMessage), { id: 501, final: false, activities: [persistedActivities[0]] }) as IrisAssistantMessage;
            const answer = cloneWith(deepClone(mockServerMessage), { id: 502, activities: [persistedActivities[1]] }) as IrisAssistantMessage;
            chatService.messages.next([interim, answer]);
            fixture.detectChanges();

            const wrappers = fixture.nativeElement.querySelectorAll('.llm-message-wrapper') as NodeListOf<HTMLElement>;
            expect(wrappers).toHaveLength(2);
            wrappers.forEach((wrapper, index) => {
                const rows = wrapper.querySelectorAll('details.activity-trail .iris-activity-row');
                expect(rows).toHaveLength(1);
                expect(rows[0].getAttribute('aria-label')).toContain(index === 0 ? 'Lecture content retrieval' : 'Faq content retrieval');
                // The group comes before the message text.
                const group = wrapper.querySelector('jhi-iris-activity-feed')!;
                const text = wrapper.querySelector('.bubble-left')!;
                expect(group.compareDocumentPosition(text) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
            });
        });

        it('should not render a persisted trail for messages without activities', () => {
            chatService.messages.next([mockServerMessage]);
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('details.activity-trail')).toBeFalsy();
        });
    });

    it('should not scroll to bottom when there is no new unread messages', async () => {
        // given
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponseWithEmptyConversation));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
        vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});
        const getChatSessionsSpy = vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        chatService.openChat(ChatServiceMode.COURSE, 123);

        // when
        component.ngAfterViewInit();
        await fixture.whenStable();

        // then
        expect(component.numNewMessages()).toBe(0);
        expect(component.scrollToBottom).not.toHaveBeenCalled();
        expect(getChatSessionsSpy).toHaveBeenCalledOnce();
    });

    it('should scroll to bottom when there is new unread messages', async () => {
        // given - set up mocks before component creation for proper toSignal initialization
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponseWithEmptyConversation));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of(mockWebsocketServerMessage));
        const getChatSessionsSpy = vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        // Recreate component with mocked services
        fixture = TestBed.createComponent(IrisBaseChatbotComponent);
        component = fixture.componentInstance;
        fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();

        fixture.detectChanges();

        // Queue the initial-load settle loop's rAF callbacks rather than running them
        // synchronously: the settle loop runs from inside an Angular effect, and re-entering it
        // synchronously from requestAnimationFrame trips the zoneless scheduler on teardown.
        const rafQueue: FrameRequestCallback[] = [];
        const rafSpy = vi.spyOn(window, 'requestAnimationFrame').mockImplementation((cb: FrameRequestCallback) => {
            rafQueue.push(cb);
            return rafQueue.length;
        });

        chatService.openChat(ChatServiceMode.COURSE, 123);

        // when
        component.ngAfterViewInit();
        await fixture.whenStable();

        // flush a bounded number of settle frames outside Angular's effect execution
        for (let i = 0; i < 2 && rafQueue.length > 0; i++) {
            rafQueue.shift()!(0);
        }

        // then – the initial batch settles the view at the bottom
        expect(component.numNewMessages()).toBe(1);
        expect(component.isScrolledToBottom()).toBe(true);
        expect(getChatSessionsSpy).toHaveBeenCalledOnce();

        rafSpy.mockRestore();
    });

    it('should settle exactly at the bottom on initial history load despite late layout growth', async () => {
        // given – an initial batch of messages arrives at once (e.g. after a page refresh)
        vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponseWithEmptyConversation));
        vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of(mockWebsocketServerMessage));
        vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

        fixture = TestBed.createComponent(IrisBaseChatbotComponent);
        component = fixture.componentInstance;
        fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
        fixture.detectChanges();

        const messagesElement = fixture.nativeElement.querySelector('.messages') as HTMLElement | undefined;

        // drive requestAnimationFrame synchronously; grow scrollHeight while the settle loop runs
        // to emulate content (markdown / code / KaTeX) laying out across several frames
        let scrollHeight = 500;
        let scrollTop = 0;
        if (messagesElement) {
            Object.defineProperty(messagesElement, 'scrollHeight', { get: () => scrollHeight, configurable: true });
            Object.defineProperty(messagesElement, 'scrollTop', {
                get: () => scrollTop,
                set: (v: number) => {
                    scrollTop = v;
                },
                configurable: true,
            });
        }
        // Queue the settle loop's rAF callbacks rather than running them synchronously (the loop
        // runs from inside an Angular effect; re-entering it synchronously trips the zoneless
        // scheduler on teardown). We flush them below, emulating late layout growth per frame.
        const rafQueue: FrameRequestCallback[] = [];
        const rafSpy = vi.spyOn(window, 'requestAnimationFrame').mockImplementation((cb: FrameRequestCallback) => {
            rafQueue.push(cb);
            return rafQueue.length;
        });

        // when – initial messages load
        component.isScrolledToBottom.set(true);
        chatService.openChat(ChatServiceMode.COURSE, 123);
        component.ngAfterViewInit();
        await fixture.whenStable();

        // flush the settle frames outside Angular's effect execution, growing scrollHeight each
        // frame to emulate content (markdown / code / KaTeX) laying out across several frames
        for (let i = 0; i < 25 && rafQueue.length > 0; i++) {
            scrollHeight += 100; // late layout growth between frames
            rafQueue.shift()!(0);
        }

        // then – the settle loop kept correcting, landing exactly at the final bottom
        if (messagesElement) {
            expect(scrollTop).toBe(scrollHeight);
        }
        expect(component.isScrolledToBottom()).toBe(true);

        rafSpy.mockRestore();
    });

    it('should disable enter key if isLoading and active', () => {
        // active() is true by default (initialValue: true in toSignal)
        component.isLoading.set(true);
        const event = new KeyboardEvent('keyup', { key: 'Enter', shiftKey: false });
        vi.spyOn(component, 'onSend');

        component.handleKey(event);

        expect(component.onSend).not.toHaveBeenCalled();
    });

    it('should call onSend if Enter key is pressed without Shift key', () => {
        const event = new KeyboardEvent('keyup', { key: 'Enter', shiftKey: false });
        vi.spyOn(component, 'onSend');

        vi.spyOn(event, 'preventDefault');

        component.handleKey(event);

        expect(event.preventDefault).toHaveBeenCalled();
        expect(component.onSend).toHaveBeenCalled();
    });

    it('should remove selected text and move cursor position if Enter key is pressed with Shift key', () => {
        const event = new KeyboardEvent('keyup', { key: 'Enter', shiftKey: true });
        const textAreaElement = document.createElement('textarea');
        const selectionStart = 6;
        const selectionEnd = 10;
        textAreaElement.value = 'Sample text';
        textAreaElement.selectionStart = selectionStart;
        textAreaElement.selectionEnd = selectionEnd;
        vi.spyOn(event, 'target', 'get').mockReturnValue(textAreaElement);

        component.handleKey(event);

        const expectedValue = 'Samplet';
        const expectedSelectionStart = selectionStart + 1;
        const expectedSelectionEnd = selectionStart + 1;

        // Trigger the appropriate input events to simulate user input
        const inputEvent = new Event('input', { bubbles: true, cancelable: true });
        textAreaElement.dispatchEvent(inputEvent);

        expect(textAreaElement.value).toBe(expectedValue);
        expect(textAreaElement.selectionStart).toBe(expectedSelectionStart);
        expect(textAreaElement.selectionEnd).toBe(expectedSelectionEnd);
    });

    it('should adjust textarea rows and call adjustChatBodyHeight', () => {
        // The textarea is only rendered when userAccepted is true
        component.userAccepted.set(LLMSelectionDecision.CLOUD_AI);
        fixture.detectChanges();

        const textarea = fixture.nativeElement.querySelector('textarea');
        const originalScrollHeightGetter = textarea.__lookupGetter__('scrollHeight');
        const originalGetComputedStyle = window.getComputedStyle;

        // Set some text content to avoid early return
        textarea.value = 'Some text content';

        const scrollHeightGetterSpy = vi.spyOn(textarea, 'scrollHeight', 'get').mockReturnValue(100);
        const getComputedStyleSpy = vi.spyOn(window, 'getComputedStyle').mockImplementation(
            () =>
                ({
                    lineHeight: '20px',
                }) as Partial<CSSStyleDeclaration> as any,
        );

        component.adjustTextareaRows();

        // The method caps height at min(scrollHeight, maxHeight=200), so with scrollHeight=100 it should be 100px
        expect(textarea.style.height).toBe('100px');

        // Restore original getters and methods
        scrollHeightGetterSpy.mockRestore();
        getComputedStyleSpy.mockRestore();
        textarea.__defineGetter__('scrollHeight', originalScrollHeightGetter);
        window.getComputedStyle = originalGetComputedStyle;
    });

    it('should disable submit button if isLoading is true', () => {
        component.isLoading.set(true);
        fixture.changeDetectorRef.detectChanges();
        const sendButton = fixture.debugElement.query(By.css('#irisSendButton')).componentInstance;

        expect(sendButton.disabled()).toBe(true);
    });

    it('should not render submit button if userAccepted is undefined or NO_AI', () => {
        component.userAccepted.set(undefined);
        component.isLoading.set(false);
        // error is from toSignal and readonly - but button visibility only depends on userAccepted
        fixture.changeDetectorRef.detectChanges();
        const sendButton = fixture.debugElement.query(By.css('#irisSendButton'));

        expect(sendButton).toBeNull();
    });

    it('should not disable submit button if isLoading is false and no error exists', () => {
        loadChatSession();
        component.userAccepted.set(LLMSelectionDecision.CLOUD_AI);
        component.isLoading.set(false);
        component.newMessageTextContent.set('test message');
        // error is from toSignal - button disabled state doesn't depend on error
        fixture.changeDetectorRef.detectChanges();
        const sendButton = fixture.debugElement.query(By.css('#irisSendButton')).componentInstance;

        expect(sendButton.disabled()).toBeFalsy();
    });

    it('should not disable submit button if isLoading is false and error is not fatal', () => {
        loadChatSession();
        component.userAccepted.set(LLMSelectionDecision.CLOUD_AI);
        component.isLoading.set(false);
        component.newMessageTextContent.set('test message');
        // error is from toSignal - button disabled state doesn't depend on error
        fixture.changeDetectorRef.detectChanges();
        const sendButton = fixture.debugElement.query(By.css('#irisSendButton')).componentInstance;

        expect(sendButton.disabled()).toBeFalsy();
    });

    it('should handle suggestion click correctly', () => {
        loadChatSession();
        const suggestion = 'test suggestion';
        vi.spyOn(component, 'onSend');
        vi.spyOn(chatService, 'sendMessage').mockReturnValue(of(undefined));

        component.onSuggestionClick(suggestion);

        expect(chatService.sendMessage).toHaveBeenCalledWith(suggestion, {}, undefined);
        expect(component.onSend).toHaveBeenCalled();
    });

    it('should set clickedSuggestion when clicking a suggestion', () => {
        const suggestion = 'test suggestion';
        vi.spyOn(component, 'onSend');
        vi.spyOn(chatService, 'sendMessage').mockReturnValue(of(undefined));

        component.onSuggestionClick(suggestion);

        expect(component.clickedSuggestion()).toEqual(suggestion);
    });

    describe('suggestions rendering', () => {
        const expectedSuggestions = ['suggestion1', 'suggestion2', 'suggestion3'];
        const mockMessages = [mockClientMessage, mockServerMessage];

        beforeEach(() => {
            // Mock observables before component creation for toSignal to pick up
            vi.spyOn(chatService, 'currentSuggestions').mockReturnValue(of(expectedSuggestions));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of(mockMessages));

            // Recreate component with mocked observables
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();
        });

        it('should render suggestions when suggestions array is not empty', () => {
            const suggestionsElement: HTMLElement = fixture.nativeElement.querySelector('.suggestions-container');
            const suggestionButtons = suggestionsElement.querySelectorAll('.iris-chat__suggestion');
            expect(suggestionButtons).toHaveLength(expectedSuggestions.length);
            suggestionButtons.forEach((button, index) => {
                expect(button.textContent).toBe(expectedSuggestions[index]);
            });
        });

        it('holds back suggestions while an offer waits for the choice', () => {
            const offer = cloneWith(mockServerMessage, {
                content: [
                    new IrisTextMessageContent('Here is the solution.'),
                    new IrisJsonMessageContent({ type: 'solution-offer', chatMode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42, choices: ['SUMMARIZE', 'SKIP_SUMMARY'] }),
                ],
            });
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mockClientMessage, offer]));
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelectorAll('.iris-chat__suggestion')).toHaveLength(0);
        });

        it('should disable suggestion buttons if isLoading is true', () => {
            component.isLoading.set(true);
            fixture.changeDetectorRef.detectChanges();

            const suggestionButtons = fixture.nativeElement.querySelectorAll('.iris-chat__suggestion');
            expect(suggestionButtons).toHaveLength(expectedSuggestions.length);
            suggestionButtons.forEach((button: HTMLButtonElement) => {
                expect(button.disabled).toBe(true);
            });
        });

        it('should not render suggestions if userAccepted is not CLOUD_AI or LOCAL_AI', () => {
            component.userAccepted.set(LLMSelectionDecision.NO_AI);
            fixture.changeDetectorRef.detectChanges();

            const suggestionButtons = fixture.nativeElement.querySelectorAll('.iris-chat__suggestion');
            expect(suggestionButtons).toHaveLength(0);
        });
    });

    describe('suggestions not rendered', () => {
        it('should not render suggestions when suggestions array is empty', () => {
            vi.spyOn(chatService, 'currentSuggestions').mockReturnValue(of([]));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mockClientMessage, mockServerMessage]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const suggestionButtons = fixture.nativeElement.querySelectorAll('.iris-chat__suggestion');
            expect(suggestionButtons).toHaveLength(0);
        });

        it('should not render suggestions if the rate limit is exceeded', () => {
            vi.spyOn(chatService, 'currentSuggestions').mockReturnValue(of(['suggestion1', 'suggestion2']));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mockClientMessage, mockServerMessage]));
            statusMock.currentRatelimitInfo.mockReturnValue(of({ currentMessageCount: 100, rateLimit: 100, rateLimitTimeframeHours: 1 }));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const suggestionButtons = fixture.nativeElement.querySelectorAll('.iris-chat__suggestion');
            expect(suggestionButtons).toHaveLength(0);
        });

        it('should not render suggestions if the user is not active', () => {
            vi.spyOn(chatService, 'currentSuggestions').mockReturnValue(of(['suggestion1', 'suggestion2']));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mockClientMessage, mockServerMessage]));
            statusMock.getActiveStatus.mockReturnValue(of(false));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const suggestionButtons = fixture.nativeElement.querySelectorAll('.iris-chat__suggestion');
            expect(suggestionButtons).toHaveLength(0);
        });

        it('should not render suggestions while awaiting an answer', () => {
            vi.spyOn(chatService, 'currentSuggestions').mockReturnValue(of(['suggestion1', 'suggestion2']));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mockClientMessage, mockServerMessage]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.RUNNING });
            fixture.detectChanges();

            const suggestionButtons = fixture.nativeElement.querySelectorAll('.iris-chat__suggestion');
            expect(suggestionButtons).toHaveLength(0);
        });
    });

    describe('clear chat session', () => {
        it('should start a fresh chat when the clear button is clicked', async () => {
            vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
            vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
            vi.spyOn(component, 'scrollToBottom').mockImplementation(() => {});
            const startFreshChatSpy = vi.spyOn(chatService, 'startFreshChat').mockReturnValueOnce();
            const getChatSessionsSpy = vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

            chatService.openChat(ChatServiceMode.COURSE, 123);

            fixture.detectChanges();
            await fixture.whenStable();
            const button: HTMLButtonElement = fixture.debugElement.nativeElement.querySelector('#clear-chat-button button');

            button.click();
            await fixture.whenStable();

            expect(startFreshChatSpy).toHaveBeenCalledOnce();
            expect(getChatSessionsSpy).toHaveBeenCalledOnce();
        });

        it('should not render clear chat button if the history is empty', () => {
            const button: HTMLButtonElement = fixture.debugElement.nativeElement.querySelector('#clear-chat-button button');
            expect(button).toBeNull();
        });
    });

    it('should leave newMessageTextContent empty when no irisQuestion provided in queryParams', () => {
        // newMessageTextContent starts empty by default
        expect(component.newMessageTextContent()).toBe('');
    });

    describe('irisQuestion from queryParams', () => {
        it('should set newMessageTextContent when irisQuestion is provided', () => {
            const activatedRoute = TestBed.inject(ActivatedRoute);
            (activatedRoute.queryParams as any) = of({ irisQuestion: 'Can you explain me the error I got?' });

            // Recreate component with mocked queryParams
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            expect(component.newMessageTextContent()).toBe('Can you explain me the error I got?');
        });
    });

    it('should start a fresh chat when the new-chat sentinel is clicked', () => {
        const newChatSession: IrisSessionDTO = {
            id: 2,
            title: 'New chat',
            creationDate: new Date(),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };
        const startFreshChatSpy = vi.spyOn(chatService, 'startFreshChat').mockReturnValue();
        const switchToSessionSpy = vi.spyOn(chatService, 'switchToSession').mockReturnValue();

        component.onSessionClick(newChatSession);

        expect(startFreshChatSpy).toHaveBeenCalledOnce();
        expect(switchToSessionSpy).not.toHaveBeenCalled();
    });

    it('should switch to the selected session on session click', () => {
        const mockSession: IrisSessionDTO = {
            id: 3,
            title: 'Course chat',
            creationDate: new Date(),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };
        const switchToSessionSpy = vi.spyOn(chatService, 'switchToSession').mockReturnValue();

        component.onSessionClick(mockSession);

        expect(switchToSessionSpy).toHaveBeenCalledWith(mockSession);
    });

    it('should set isChatHistoryOpen to true when called with true', () => {
        component.isChatHistoryOpen.set(false);
        component.setChatHistoryVisibility(true);
        expect(component.isChatHistoryOpen()).toBe(true);
    });

    it('should set isChatHistoryOpen to false when called with false', () => {
        component.isChatHistoryOpen.set(true);
        component.setChatHistoryVisibility(false);
        expect(component.isChatHistoryOpen()).toBe(false);
    });

    describe('openNewSession', () => {
        it('should call startFreshChat and not re-stage when no page context is set', () => {
            const startFreshChatSpy = vi.spyOn(chatService, 'startFreshChat').mockReturnValue();
            const stagePendingSpy = vi.spyOn(chatService, 'stagePendingContext').mockReturnValue();
            // pageContext defaults to undefined; do not seed it.

            component.openNewSession();

            expect(startFreshChatSpy).toHaveBeenCalledOnce();
            expect(stagePendingSpy).not.toHaveBeenCalled();
        });

        it('should delegate to startFreshChat without staging the page context itself', () => {
            const startFreshChatSpy = vi.spyOn(chatService, 'startFreshChat').mockReturnValue();
            const stagePendingSpy = vi.spyOn(chatService, 'stagePendingContext').mockReturnValue();
            // Seed a page context as a lecture/exercise page would have done.
            chatService['contextService']['_page'].set({ mode: ChatServiceMode.LECTURE, entityId: 7, entityName: 'Intro Lecture' });

            component.openNewSession();

            // startFreshChat re-applies the page context internally once the new session loads, so the
            // component must not stage it directly (doing so would make the chip blink).
            expect(startFreshChatSpy).toHaveBeenCalledOnce();
            expect(stagePendingSpy).not.toHaveBeenCalled();
        });
    });

    describe('search/filtering in chat history', () => {
        const mockDate = new Date('2025-10-06T12:00:00.000Z');
        const sessionToday: IrisSessionDTO = {
            id: 1,
            title: 'Greeting and study support',
            creationDate: new Date('2025-10-06T10:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };
        const sessionYesterday: IrisSessionDTO = {
            id: 2,
            title: 'Difference between strategy and bridge pattern',
            creationDate: new Date('2025-10-05T10:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };
        const sessionNoTitle: IrisSessionDTO = {
            id: 3,
            creationDate: new Date('2025-10-05T08:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };

        const sortedSessions = [sessionToday, sessionYesterday, sessionNoTitle];

        beforeAll(() => {
            vi.useFakeTimers();
            vi.setSystemTime(mockDate);
        });

        afterAll(() => {
            vi.useRealTimers();
        });

        beforeEach(() => {
            // Mock chatSessions before component creation (chatSessions is readonly from toSignal)
            vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([...sortedSessions]));
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();
        });

        it('filters by title (case-insensitive)', () => {
            component.setSearchValue('greet');
            const res = component.getSessionsBetween(0, 7);
            expect(res.map((s) => s.id)).toEqual([1]);
        });

        it('matches when the term appears in the middle of the title', () => {
            component.setSearchValue('strategy');
            const res = component.getSessionsBetween(0, 7);
            expect(res.map((s) => s.id)).toEqual([2]);
        });

        it('ignores sessions with null title when searching', () => {
            component.setSearchValue('anything');
            const res = component.getSessionsBetween(0, 7);
            expect(res.some((s) => s.id === 3)).toBe(false);
        });

        it('returns all sessions again when search is cleared', () => {
            component.setSearchValue('greet');
            expect(component.getSessionsBetween(0, 7)).toHaveLength(1);

            component.setSearchValue(''); // clear
            expect(component.getSessionsBetween(0, 7)).toHaveLength(3);
        });
    });

    describe('getSessionsBetween', () => {
        const mockDate = new Date('2025-06-23T12:00:00.000Z');
        const sessionToday: IrisSessionDTO = {
            id: 1,
            creationDate: new Date('2025-06-23T10:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };
        const sessionYesterday: IrisSessionDTO = {
            id: 2,
            creationDate: new Date('2025-06-22T12:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };
        const session7DaysAgo: IrisSessionDTO = {
            id: 3,
            creationDate: new Date('2025-06-16T12:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };
        const session8DaysAgo: IrisSessionDTO = {
            id: 4,
            creationDate: new Date('2025-06-15T12:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };
        const session30DaysAgo: IrisSessionDTO = {
            id: 5,
            creationDate: new Date('2025-05-24T12:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };

        const sortedSessions = [sessionToday, sessionYesterday, session7DaysAgo, session8DaysAgo, session30DaysAgo];

        beforeAll(() => {
            vi.useFakeTimers();
            vi.setSystemTime(mockDate);
        });

        afterAll(() => {
            vi.useRealTimers();
        });

        beforeEach(() => {
            // Mock chatSessions before component creation (chatSessions is readonly from toSignal)
            vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([...sortedSessions]));
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();
        });

        it('should handle invalid day ranges gracefully', () => {
            expect(component.getSessionsBetween(-1, 5)).toEqual([]);
            expect(component.getSessionsBetween(0, -5)).toEqual([]);
            expect(component.getSessionsBetween(7, 0)).toEqual([]);
        });

        it('should retrieve sessions from the last 7 days (0 to 7)', () => {
            const result = component.getSessionsBetween(0, 7);
            expect(result).toHaveLength(3);
            expect(result.map((s) => s.id)).toEqual([sessionToday.id, sessionYesterday.id, session7DaysAgo.id]);
        });

        it('should retrieve sessions from yesterday only (1 to 1)', () => {
            const result = component.getSessionsBetween(1, 1);
            expect(result).toHaveLength(1);
            expect(result[0].id).toBe(sessionYesterday.id);
        });

        it('should retrieve sessions from between 8 and 30 days ago and be sorted correctly', () => {
            const result = component.getSessionsBetween(8, 30);
            expect(result).toHaveLength(2);
            expect(result.map((s) => s.id)).toEqual([session8DaysAgo.id, session30DaysAgo.id]);
        });

        it('should return an empty array for a range with no sessions', () => {
            const result = component.getSessionsBetween(2, 5);
            expect(result).toEqual([]);
        });

        it('should retrieve all sessions on or before 7 days ago with ignoreOlderBoundary', () => {
            const result = component.getSessionsBetween(7, undefined, true);
            expect(result).toHaveLength(3);
            expect(result.map((s) => s.id)).toEqual([session7DaysAgo.id, session8DaysAgo.id, session30DaysAgo.id]);
        });

        it('should retrieve all sessions on or before yesterday with ignoreOlderBoundary', () => {
            const result = component.getSessionsBetween(1, undefined, true);
            expect(result).toHaveLength(4);
            expect(result.map((s) => s.id)).toEqual([sessionYesterday.id, session7DaysAgo.id, session8DaysAgo.id, session30DaysAgo.id]);
        });
    });

    describe('copyMessage', () => {
        it('should not copy if message has no content', () => {
            const message = { id: 1, content: undefined } as any;

            component.copyMessage(message);

            expect(component.copiedMessageKey()).toBeUndefined();
        });

        it('should not copy if message content is empty array', () => {
            const message = { id: 1, content: [] } as any;

            component.copyMessage(message);

            expect(component.copiedMessageKey()).toBeUndefined();
        });

        it('should not throw when clipboard API is not available', () => {
            const message = {
                id: 1,
                content: [{ type: 'TEXT', textContent: 'Hello world' }],
            } as any;

            // Should not throw regardless of clipboard availability
            expect(() => component.copyMessage(message)).not.toThrow();
        });

        it('should correctly identify copied message by id', () => {
            const message = { id: 42 } as any;

            component.copiedMessageKey.set(42);

            expect(component.isCopied(message)).toBe(true);
            expect(component.isCopied({ id: 99 } as any)).toBe(false);
        });

        it('should use messageIndex as key when message has no id', () => {
            const message = { id: undefined } as any;

            component.copiedMessageKey.set(5);

            expect(component.isCopied(message, 5)).toBe(true);
            expect(component.isCopied(message, 3)).toBe(false);
        });
    });

    describe('adjustTextareaRows', () => {
        it('should reset height and return early when textarea is empty', () => {
            component.userAccepted.set(LLMSelectionDecision.CLOUD_AI);
            fixture.detectChanges();

            const textarea = fixture.nativeElement.querySelector('textarea');
            textarea.value = '';

            component.adjustTextareaRows();

            expect(textarea.style.height).toBe('');
        });

        it('should reset height and return early when textarea has only whitespace', () => {
            component.userAccepted.set(LLMSelectionDecision.CLOUD_AI);
            fixture.detectChanges();

            const textarea = fixture.nativeElement.querySelector('textarea');
            textarea.value = '   ';

            component.adjustTextareaRows();

            expect(textarea.style.height).toBe('');
        });
    });

    describe('Related entity button', () => {
        it('should display correct related entity button when lecture session selected', async () => {
            // Mock the service observables before component creation
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.LECTURE, entityId: 55 });

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.componentRef.setInput('isChatHistoryAvailable', true);
            fixture.componentRef.setInput('fullSize', undefined);
            fixture.componentRef.setInput('showCloseButton', false);
            fixture.componentRef.setInput('isChatGptWrapper', false);
            fixture.detectChanges();
            await fixture.whenStable();

            const relatedEntityButton = fixture.nativeElement.querySelector('.related-entity-button') as HTMLAnchorElement;
            expect(relatedEntityButton).not.toBeNull();
            expect(relatedEntityButton.tagName).toBe('A');
            expect(relatedEntityButton.getAttribute('href')).toBe(component.relatedEntityRoute());
            expect(component.relatedEntityRoute()).toBe('/courses/456/lectures/55');
        });

        it('should display correct related entity button when programming exercise session selected', async () => {
            // Mock the service observables before component creation
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 99 });

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.componentRef.setInput('isChatHistoryAvailable', true);
            fixture.componentRef.setInput('fullSize', undefined);
            fixture.componentRef.setInput('showCloseButton', false);
            fixture.componentRef.setInput('isChatGptWrapper', false);
            fixture.detectChanges();
            await fixture.whenStable();

            const relatedEntityButton = fixture.nativeElement.querySelector('.related-entity-button') as HTMLAnchorElement;
            expect(relatedEntityButton).not.toBeNull();
            expect(relatedEntityButton.tagName).toBe('A');
            expect(relatedEntityButton.getAttribute('href')).toBe(component.relatedEntityRoute());
            expect(component.relatedEntityRoute()).toBe('/courses/456/exercises/99');
        });

        it('should display correct related entity button when text exercise session selected', async () => {
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.TEXT_EXERCISE, entityId: 77 });

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.componentRef.setInput('isChatHistoryAvailable', true);
            fixture.componentRef.setInput('fullSize', undefined);
            fixture.componentRef.setInput('showCloseButton', false);
            fixture.componentRef.setInput('isChatGptWrapper', false);
            fixture.detectChanges();
            await fixture.whenStable();

            const relatedEntityButton = fixture.nativeElement.querySelector('.related-entity-button') as HTMLAnchorElement;
            expect(relatedEntityButton).not.toBeNull();
            expect(relatedEntityButton.tagName).toBe('A');
            expect(relatedEntityButton.getAttribute('href')).toBe(component.relatedEntityRoute());
            expect(component.relatedEntityRoute()).toBe('/courses/456/exercises/77');
            expect(component.relatedEntityLinkButtonLabel()).toBe('artemisApp.exerciseChatbot.goToRelatedEntityButton.exerciseLabel');
        });
    });

    describe('LLM Selection Modal', () => {
        let mockLLMModalService: any;

        beforeEach(() => {
            mockLLMModalService = TestBed.inject(LLMSelectionModalService);
        });

        it('should show LLM selection modal when userAccepted is undefined', async () => {
            accountService.userIdentity.set({ selectedLLMUsage: undefined } as User);

            const openSpy = vi.spyOn(mockLLMModalService, 'open').mockResolvedValue(LLM_MODAL_DISMISSED);

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();
            // Flush the pending setTimeout from the constructor that triggers showAISelectionModal
            await new Promise((resolve) => setTimeout(resolve, 0));
            await fixture.whenStable();

            expect(component.userAccepted()).toBeUndefined();
            expect(openSpy).toHaveBeenCalled();
        });

        it('should not show LLM selection modal when userAccepted is already set', async () => {
            const mockUser = { selectedLLMUsage: LLMSelectionDecision.CLOUD_AI } as User;
            accountService.userIdentity.set(mockUser);
            vi.spyOn(accountService, 'userIdentity').mockReturnValue(mockUser as any);

            mockLLMModalService.open.mockClear();
            const openSpy = vi.spyOn(mockLLMModalService, 'open');

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            const chatBody = fixture.nativeElement.querySelector('.chat-body');
            if (chatBody) {
                chatBody.scrollTo = vi.fn();
            }
            fixture.detectChanges();

            await fixture.whenStable();

            expect(component.userAccepted()).toBe(LLMSelectionDecision.CLOUD_AI);
            expect(openSpy).not.toHaveBeenCalled();
        });

        it('should set userAccepted to CLOUD_AI when user selects cloud in modal', async () => {
            accountService.userIdentity.set({ selectedLLMUsage: undefined } as User);
            vi.spyOn(mockLLMModalService, 'open').mockResolvedValue(LLMSelectionDecision.CLOUD_AI);
            vi.spyOn(chatService, 'updateLLMUsageConsent').mockImplementation(() => {});

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            // Flush the pending setTimeout from the constructor and then call directly
            await new Promise((resolve) => setTimeout(resolve, 0));
            await component.showAISelectionModal();

            expect(component.userAccepted()).toBe(LLMSelectionDecision.CLOUD_AI);
        });

        it('should set userAccepted to LOCAL_AI when user selects local in modal', async () => {
            vi.spyOn(mockLLMModalService, 'open').mockResolvedValue(LLMSelectionDecision.LOCAL_AI);
            vi.spyOn(chatService, 'updateLLMUsageConsent').mockImplementation(() => {});

            await component.showAISelectionModal();

            expect(component.userAccepted()).toBe(LLMSelectionDecision.LOCAL_AI);
        });

        it('should close chat when user selects no_ai in modal', async () => {
            vi.spyOn(mockLLMModalService, 'open').mockResolvedValue(LLMSelectionDecision.NO_AI);
            vi.spyOn(chatService, 'updateLLMUsageConsent').mockImplementation(() => {});
            vi.spyOn(component.closeClicked, 'emit');

            await component.showAISelectionModal();

            expect(chatService.updateLLMUsageConsent).toHaveBeenCalledWith(LLMSelectionDecision.NO_AI);
            expect(component.closeClicked.emit).toHaveBeenCalledOnce();
        });

        it('should close chat when user dismisses modal (none)', async () => {
            vi.spyOn(mockLLMModalService, 'open').mockResolvedValue(LLM_MODAL_DISMISSED);
            vi.spyOn(component.closeClicked, 'emit');

            await component.showAISelectionModal();

            expect(component.closeClicked.emit).toHaveBeenCalledOnce();
        });
    });

    describe('LLM Selection rendering', () => {
        it('should render chat input when userAccepted is CLOUD_AI', () => {
            component.userAccepted.set(LLMSelectionDecision.CLOUD_AI);
            fixture.changeDetectorRef.detectChanges();

            const chatInput = fixture.nativeElement.querySelector('.chat-input');
            expect(chatInput).not.toBeNull();
        });

        it('should render chat input when userAccepted is LOCAL_AI', () => {
            component.userAccepted.set(LLMSelectionDecision.LOCAL_AI);
            fixture.changeDetectorRef.detectChanges();

            const chatInput = fixture.nativeElement.querySelector('.chat-input');
            expect(chatInput).not.toBeNull();
        });

        it('should show error message when userAccepted is NO_AI', () => {
            component.userAccepted.set(LLMSelectionDecision.NO_AI);
            fixture.changeDetectorRef.detectChanges();

            const errorMessages = fixture.nativeElement.querySelectorAll('.client-chat-error');
            expect(errorMessages.length).toBeGreaterThan(0);
            const allErrorText = Array.from(errorMessages)
                .map((msg: any) => msg.textContent)
                .join(' ');

            expect(allErrorText).toContain('aiUsageDeclined');
        });

        it('should not render chat input when userAccepted is NO_AI', () => {
            component.userAccepted.set(LLMSelectionDecision.NO_AI);
            fixture.changeDetectorRef.detectChanges();

            const chatInput = fixture.nativeElement.querySelector('.chat-input');
            expect(chatInput).toBeNull();
        });

        it('should not render chat input when userAccepted is undefined', () => {
            component.userAccepted.set(undefined);
            fixture.changeDetectorRef.detectChanges();

            const chatInput = fixture.nativeElement.querySelector('.chat-input');
            expect(chatInput).toBeNull();
        });
    });

    describe('suggestions with LLM selection', () => {
        const expectedSuggestions = ['suggestion1', 'suggestion2'];
        const mockMessages = [mockClientMessage, mockServerMessage];

        beforeEach(() => {
            vi.spyOn(chatService, 'currentSuggestions').mockReturnValue(of(expectedSuggestions));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of(mockMessages));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();
        });

        it('should not render suggestions when userAccepted is NO_AI', () => {
            component.userAccepted.set(LLMSelectionDecision.NO_AI);
            fixture.changeDetectorRef.detectChanges();

            const suggestionButtons = fixture.nativeElement.querySelectorAll('.iris-suggestion-buttons');
            expect(suggestionButtons).toHaveLength(0);
        });

        it('should not render suggestions when userAccepted is undefined', () => {
            component.userAccepted.set(undefined);
            fixture.changeDetectorRef.detectChanges();

            const suggestionButtons = fixture.nativeElement.querySelectorAll('.iris-suggestion-buttons');
            expect(suggestionButtons).toHaveLength(0);
        });
    });

    describe('Session switcher (widget layout)', () => {
        const mockDate = new Date('2025-10-06T12:00:00.000Z');
        const exerciseSession1: IrisSessionDTO = {
            id: 10,
            title: 'Help with recursion',
            creationDate: new Date('2025-10-06T09:00:00.000Z'),
            mode: ChatServiceMode.PROGRAMMING_EXERCISE,
            entityId: 42,
            entityName: 'Exercise 1',
        };
        const exerciseSession2: IrisSessionDTO = {
            id: 11,
            title: 'Array sorting question',
            creationDate: new Date('2025-10-05T09:00:00.000Z'),
            mode: ChatServiceMode.PROGRAMMING_EXERCISE,
            entityId: 42,
            entityName: 'Exercise 1',
        };
        const otherEntitySession: IrisSessionDTO = {
            id: 12,
            title: 'Other exercise chat',
            creationDate: new Date('2025-10-06T08:00:00.000Z'),
            mode: ChatServiceMode.PROGRAMMING_EXERCISE,
            entityId: 99,
            entityName: 'Exercise 2',
        };
        const lectureSession: IrisSessionDTO = {
            id: 13,
            title: 'Lecture question',
            creationDate: new Date('2025-10-06T07:00:00.000Z'),
            mode: ChatServiceMode.LECTURE,
            entityId: 42,
            entityName: 'Lecture 1',
        };

        beforeAll(() => {
            vi.useFakeTimers();
            vi.setSystemTime(mockDate);
        });

        afterAll(() => {
            vi.useRealTimers();
        });

        beforeEach(() => {
            vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([exerciseSession1, exerciseSession2, otherEntitySession, lectureSession]));
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 });
            vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(10));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mockClientMessage, mockServerMessage]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('layout', 'widget');
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();
        });

        it('should display current session title', () => {
            expect(component.currentSessionTitle()).toBe('Help with recursion');
        });

        it('should display "New Chat" when current session id is undefined', () => {
            vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(undefined));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('layout', 'widget');
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            // MockTranslateService returns the key as the translation
            expect(component.currentSessionTitle()).toBe('artemisApp.iris.chatHistory.newChat');
        });

        it('should render session title trigger in widget layout', () => {
            const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
            expect(trigger).not.toBeNull();
        });

        it('should not render session title trigger in client layout', () => {
            fixture.componentRef.setInput('layout', 'client');
            fixture.detectChanges();

            const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
            expect(trigger).toBeNull();
        });

        it('should group the sessions of the menu like the chat history', () => {
            const groups = component.sessionMenuGroups();

            // "Today" with 3 sessions and "Yesterday" with 1; the empty groups are left out
            expect(groups.map((group) => group.labelKey)).toEqual(['artemisApp.iris.chatHistory.today', 'artemisApp.iris.chatHistory.yesterday']);
            expect(groups[0].items.map((item) => item.label)).toEqual(['Help with recursion', 'Other exercise chat', 'Lecture question']);
            expect(groups[0].items[0].isActive).toBe(true); // Current session
            expect(groups[1].items.map((item) => item.label)).toEqual(['Array sorting question']);
            expect(groups[1].items[0].isActive).toBe(false);
        });

        it('should still group the menu when current session id is undefined', () => {
            vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(undefined));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('layout', 'widget');
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 });
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            // No session is active, but sessions are still grouped
            const items = component.sessionMenuGroups().flatMap((group) => group.items);
            expect(items).toHaveLength(4);
            expect(items.some((item) => item.isActive)).toBe(false);
        });

        // Keep the fixed session dates while manually advancing change detection around the harness.
        const openSessionMenu = async () => {
            fixture.debugElement.query(By.css('.session-title-trigger')).nativeElement.click();
            fixture.detectChanges();
            return TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(MenuHarness);
        };

        it('should render the grouped sessions as menu entries and mark the current one', async () => {
            await manualChangeDetection(async () => {
                const menu = await openSessionMenu();
                const entries = await menu.getItems();

                expect(await Promise.all(entries.map((entry) => entry.getText()))).toEqual([
                    'Help with recursion',
                    'Other exercise chat',
                    'Lecture question',
                    'Array sorting question',
                ]);
                expect(await (await entries[0].host()).getAttribute('aria-current')).toBe('true');
                expect(await (await entries[3].host()).getAttribute('aria-current')).toBeNull();
                expect(document.querySelectorAll('tumaet-ui-menu [role="group"]')).toHaveLength(2);
                expect(await menu.isOpen()).toBe(true);
                expect(component.sessionMenuOpen()).toBe(true);
            });
        });

        it.each([
            [0, 'today', () => exerciseSession1],
            [3, 'yesterday', () => exerciseSession2],
        ])('should switch to the chosen %s session and close the menu', async (index, _group, expectedSession) => {
            await manualChangeDetection(async () => {
                vi.spyOn(chatService, 'switchToSession').mockImplementation(() => {});
                const onSessionClickSpy = vi.spyOn(component, 'onSessionClick');
                const menu = await openSessionMenu();
                const entries = await menu.getItems();
                await entries[index].click();
                fixture.detectChanges();

                expect(onSessionClickSpy).toHaveBeenCalledExactlyOnceWith(expectedSession());
                expect(component.sessionMenuOpen()).toBe(false);
                expect(await TestbedHarnessEnvironment.documentRootLoader(fixture).getAllHarnesses(MenuHarness)).toHaveLength(0);
            });
        });

        it('should close the session menu with Escape and return focus to its trigger', async () => {
            await manualChangeDetection(async () => {
                const menu = await openSessionMenu();
                await (await menu.host()).sendKeys(TestKey.ESCAPE);
                fixture.detectChanges();

                const trigger = fixture.debugElement.query(By.css('.session-title-trigger')).nativeElement;
                expect(document.activeElement).toBe(trigger);
                expect(trigger.getAttribute('aria-expanded')).toBe('false');
                expect(component.sessionMenuOpen()).toBe(false);
            });
        });

        it('should have hasHeaderContent true for widget layout', () => {
            expect(component.hasHeaderContent()).toBe(true);
        });

        it('should have proper aria attributes on the trigger button', () => {
            const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
            expect(trigger.getAttribute('aria-haspopup')).toBe('menu');
            expect(trigger.getAttribute('aria-expanded')).toBe('false');
        });
    });

    describe('Session switcher (embedded layout)', () => {
        const embeddedSession: IrisSessionDTO = {
            id: 20,
            title: 'Embedded session',
            creationDate: new Date('2025-10-06T09:00:00.000Z'),
            mode: ChatServiceMode.PROGRAMMING_EXERCISE,
            entityId: 42,
            entityName: 'Exercise 1',
        };
        const embeddedPastSession: IrisSessionDTO = {
            id: 21,
            title: 'Older embedded session',
            creationDate: new Date('2025-10-05T09:00:00.000Z'),
            mode: ChatServiceMode.PROGRAMMING_EXERCISE,
            entityId: 42,
            entityName: 'Exercise 1',
        };
        const unrelatedSession: IrisSessionDTO = {
            id: 22,
            title: 'Unrelated session',
            creationDate: new Date('2025-10-05T08:00:00.000Z'),
            mode: ChatServiceMode.LECTURE,
            entityId: 99,
            entityName: 'Lecture 99',
        };

        it('should not render session title trigger in empty embedded mode without related sessions', () => {
            vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([embeddedSession]));
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 });
            vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(20));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('layout', 'embedded');
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
            expect(trigger).toBeNull();
        });

        it('should render session title trigger in empty embedded mode with related sessions', () => {
            vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([embeddedSession, embeddedPastSession]));
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 });
            vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(20));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('layout', 'embedded');
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
            expect(trigger).not.toBeNull();
        });

        it('should not render session title trigger when only unrelated past sessions exist in embedded mode', () => {
            vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([embeddedSession, unrelatedSession]));
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 });
            vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(20));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('layout', 'embedded');
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
            expect(trigger).toBeNull();
        });

        const freshCourseSession: IrisSessionDTO = {
            id: 30,
            title: undefined,
            creationDate: new Date('2025-10-06T10:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 7,
            entityName: '',
        };
        const pastCourseSession: IrisSessionDTO = {
            id: 31,
            title: 'Earlier course chat',
            creationDate: new Date('2025-10-05T10:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 7,
            entityName: 'Course 7',
        };

        it.each(['widget', 'embedded'] as const)('should not render session title trigger after switching to course context without past course sessions (%s layout)', (layout) => {
            vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([freshCourseSession]));
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.COURSE, entityId: 7 });
            vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(30));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('layout', layout);
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
            expect(trigger).toBeNull();
        });

        it.each(['widget', 'embedded'] as const)(
            'should render session title trigger after switching to course context when a past course session exists (%s layout)',
            (layout) => {
                vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([freshCourseSession, pastCourseSession]));
                chatService['contextService']['_committed'].set({ mode: ChatServiceMode.COURSE, entityId: 7 });
                vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(30));
                vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;
                fixture.componentRef.setInput('layout', layout);
                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();

                const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
                expect(trigger).not.toBeNull();
            },
        );

        it('should return an empty activeSuggestionChips list when currentChatMode is undefined', () => {
            chatService['contextService']['_committed'].set(undefined);
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            expect((component as any).activeSuggestionChips()).toEqual([]);
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            expect(chips).toHaveLength(0);
        });

        it.each(['widget', 'embedded'] as const)('should render session title trigger when current session has messages even without past sessions (%s layout)', (layout) => {
            const userMessage = {
                sender: IrisSender.USER,
                id: 99,
                content: [{ type: IrisMessageContentType.TEXT, textContent: 'hi' } as IrisTextMessageContent],
                sentAt: dayjs(),
            } as IrisUserMessage;

            vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([freshCourseSession]));
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.COURSE, entityId: 7 });
            vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(30));
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([userMessage]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('layout', layout);
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            expect(component.hasCurrentSessionContent()).toBe(true);
            expect(component.hasSessionSwitcher()).toBe(true);
            const trigger = fixture.nativeElement.querySelector('.session-title-trigger');
            expect(trigger).not.toBeNull();
        });
    });

    describe('onDeleteSession', () => {
        let confirmationService: TumAetUiConfirmationService;
        let alertService: AlertService;
        const mockSession: IrisSessionDTO = {
            id: 42,
            title: 'Test session',
            creationDate: new Date('2025-06-20T10:00:00.000Z'),
            mode: ChatServiceMode.COURSE,
            entityId: 1,
            entityName: 'Course 1',
        };

        beforeEach(() => {
            confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
            alertService = TestBed.inject(AlertService);
        });

        it('should show confirmation dialog with correct i18n keys', () => {
            const confirmSpy = vi.spyOn(confirmationService, 'confirm');

            component.onDeleteSession(mockSession);

            expect(confirmSpy).toHaveBeenCalledOnce();
            const callArgs = confirmSpy.mock.calls[0][0];
            expect(callArgs.header).toBe('artemisApp.iris.chatHistory.deleteSessionHeader');
            expect(callArgs.message).toContain('artemisApp.iris.chatHistory.deleteSessionQuestion');
            expect(callArgs.acceptLabel).toBe('entity.action.delete');
            expect(callArgs.rejectLabel).toBe('entity.action.cancel');
            expect(callArgs.acceptSeverity).toBe('danger');
        });

        it('should call chatService.deleteSession on accept', () => {
            vi.spyOn(confirmationService, 'confirm').mockImplementation((confirmation) => {
                confirmation.accept();
            });
            const deleteSessionSpy = vi.spyOn(chatService, 'deleteSession').mockReturnValue(of(undefined));

            component.onDeleteSession(mockSession);

            expect(deleteSessionSpy).toHaveBeenCalledWith(42);
        });

        it('should show success alert after successful deletion', () => {
            vi.spyOn(confirmationService, 'confirm').mockImplementation((confirmation) => {
                confirmation.accept();
            });
            vi.spyOn(chatService, 'deleteSession').mockReturnValue(of(undefined));
            const successSpy = vi.spyOn(alertService, 'success');

            component.onDeleteSession(mockSession);

            expect(successSpy).toHaveBeenCalledWith('artemisApp.iris.chatHistory.deleteSessionSuccess');
        });

        it('should report a failed deletion without showing success', () => {
            vi.spyOn(confirmationService, 'confirm').mockImplementation((confirmation) => confirmation.accept());
            vi.spyOn(chatService, 'deleteSession').mockReturnValue(throwError(() => new Error('Delete failed')));
            const error = vi.spyOn(alertService, 'error');
            const success = vi.spyOn(alertService, 'success');

            component.onDeleteSession(mockSession);

            expect(error).toHaveBeenCalledWith('artemisApp.iris.chatHistory.deleteSessionError');
            expect(success).not.toHaveBeenCalled();
        });

        it('should not call deleteSession on rejection', () => {
            vi.spyOn(confirmationService, 'confirm').mockImplementation((confirmation) => {
                confirmation.reject?.();
            });
            const deleteSessionSpy = vi.spyOn(chatService, 'deleteSession');

            component.onDeleteSession(mockSession);

            expect(deleteSessionSpy).not.toHaveBeenCalled();
        });
    });

    describe('MCQ content rendering', () => {
        it('persists a submitted answer for the active chat session', () => {
            const save = vi.spyOn(httpService, 'saveMcqResponse').mockReturnValue(of(new HttpResponse<void>()));
            vi.spyOn(component, 'currentSessionId').mockReturnValue(42);
            const sessionId = component.currentSessionId();
            const message = cloneWith(mockServerMessage, { id: 20 });

            component.onMcqAnswerChanged(message, { selectedIndex: 1, submitted: true });

            expect(save).toHaveBeenCalledWith(sessionId, 20, { selectedIndex: 1, submitted: true });
        });

        it('persists the selected question when a quiz response is saved', () => {
            const save = vi.spyOn(httpService, 'saveMcqResponse').mockReturnValue(of(new HttpResponse<void>()));
            vi.spyOn(component, 'currentSessionId').mockReturnValue(42);
            const response = { questionIndex: 2, selectedIndex: 0, submitted: true };
            const message = cloneWith(mockServerMessage, { id: 20 });

            component.onMcqResponseSaved(message, response);

            expect(save).toHaveBeenCalledWith(component.currentSessionId(), 20, response);
        });

        it('does not persist an answer before it is submitted', () => {
            const save = vi.spyOn(httpService, 'saveMcqResponse');
            vi.spyOn(component, 'currentSessionId').mockReturnValue(42);
            component.onMcqAnswerChanged(mockServerMessage, { selectedIndex: 1, submitted: false });
            component.onMcqResponseSaved(mockServerMessage, { selectedIndex: 1, submitted: false });
            expect(save).not.toHaveBeenCalled();
        });

        it('should identify MCQ content using isMcqContent helper', () => {
            const mcqContent = new IrisJsonMessageContent({
                type: 'mcq',
                question: 'Q?',
                options: [
                    { text: 'A', correct: false },
                    { text: 'B', correct: true },
                ],
                explanation: 'E',
            });
            const textContent = new IrisTextMessageContent('hello');

            expect(isMcqContent(mcqContent)).toBe(true);
            expect(isMcqContent(textContent)).toBe(false);
        });

        it('should extract MCQ data using getMcqData helper', () => {
            const mcqContent = new IrisJsonMessageContent({
                type: 'mcq',
                question: 'Q?',
                options: [
                    { text: 'A', correct: false },
                    { text: 'B', correct: true },
                ],
                explanation: 'E',
            });
            const textContent = new IrisTextMessageContent('hello');

            const data = getMcqData(mcqContent);
            expect(data).toBeDefined();
            expect(data?.question).toBe('Q?');
            expect(data?.options).toHaveLength(2);

            expect(getMcqData(textContent)).toBeUndefined();
        });

        it('should render MCQ component for MCQ messages', () => {
            const mcqContent = new IrisJsonMessageContent({
                type: 'mcq',
                question: 'What is 1+1?',
                options: [
                    { text: '2', correct: true },
                    { text: '3', correct: false },
                ],
                explanation: 'Math',
            });
            const mcqMessage = {
                sender: IrisSender.LLM,
                id: 20,
                content: [mcqContent],
                sentAt: dayjs(),
            } as IrisAssistantMessage;

            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mcqMessage]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const mcqElement = fixture.nativeElement.querySelector('jhi-iris-mcq-question');
            expect(mcqElement).toBeTruthy();

            const textBubble = fixture.nativeElement.querySelector('.bubble-left');
            expect(textBubble).toBeFalsy();
        });
    });

    describe('thinking bubble visibility', () => {
        const mockMessages = [mockClientMessage, mockServerMessage];

        it('should show the spinning donut thinking indicator while awaiting an answer without a running activity or draft', () => {
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of(mockMessages));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.RUNNING });
            fixture.detectChanges();

            expect(component.shouldShowThinkingBubble()).toBe(true);
            const thinkingBubble = fixture.debugElement.query(By.css('.thinking-indicator'));
            expect(thinkingBubble).toBeTruthy();
        });

        it('should not show thinking bubble while a running activity is visible', () => {
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of(mockMessages));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.RUNNING });
            chatService.activities.next([{ id: 'act-1', kind: IrisActivityKind.TOOL, name: 'lecture_content_retrieval', state: IrisActivityState.RUNNING }]);
            fixture.detectChanges();

            expect(component.shouldShowThinkingBubble()).toBe(false);
            const thinkingBubble = fixture.debugElement.query(By.css('.thinking-indicator'));
            expect(thinkingBubble).toBeFalsy();
        });

        it('should not show thinking bubble when a draft is visible', () => {
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of(mockMessages));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.RUNNING });
            chatService.liveAssistantDraft.next({ runId: 'run-1', text: 'Draft' });
            fixture.detectChanges();

            expect(component.shouldShowThinkingBubble()).toBe(false);
            const thinkingBubble = fixture.debugElement.query(By.css('.thinking-indicator'));
            expect(thinkingBubble).toBeFalsy();
        });

        it('should hide thinking bubble when the run is no longer awaiting an answer', () => {
            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of(mockMessages));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            chatService.runInfo.next({ runId: 'run-1', state: IrisRunState.FINISHED });
            fixture.detectChanges();

            expect(component.shouldShowThinkingBubble()).toBe(false);
            const thinkingBubble = fixture.debugElement.query(By.css('.thinking-indicator'));
            expect(thinkingBubble).toBeFalsy();
        });
    });

    describe('processMessages newline handling', () => {
        it('should not apply newline doubling to any messages', () => {
            const tableMarkdown = '| Item | Details |\n|------|--------|\n| Lang | Java |';
            const llmMessage = {
                sender: IrisSender.LLM,
                id: 10,
                content: [{ type: IrisMessageContentType.TEXT, textContent: tableMarkdown } as IrisTextMessageContent],
                sentAt: dayjs(),
            } as IrisAssistantMessage;

            const userText = 'Line1\nLine2\n\nLine3';
            const userMessage = {
                sender: IrisSender.USER,
                id: 11,
                content: [{ type: IrisMessageContentType.TEXT, textContent: userText } as IrisTextMessageContent],
                sentAt: dayjs(),
            } as IrisUserMessage;

            vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([userMessage, llmMessage]));

            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const processedMessages = component.messages();
            const userContent = processedMessages[0].content![0] as IrisTextMessageContent;
            const llmContent = processedMessages[1].content![0] as IrisTextMessageContent;
            // Neither message type should have newlines modified — line breaks are handled by markdown-it's breaks: true option
            expect(llmContent.textContent).toBe(tableMarkdown);
            expect(userContent.textContent).toBe(userText);
        });
    });

    describe('correctness invariants 1-8', () => {
        const runningActivity: IrisActivityItem = {
            id: 'act-1',
            kind: IrisActivityKind.TOOL,
            name: 'lecture_content_retrieval',
            state: IrisActivityState.RUNNING,
        };

        const failedActivity: IrisActivityItem = {
            ...runningActivity,
            state: IrisActivityState.FAILED,
        };

        const finishedActivity: IrisActivityItem = {
            ...runningActivity,
            state: IrisActivityState.FINISHED,
            durationMillis: 1200,
        };

        const emitFrame = (payload: any) => chatService['handleWebsocketMessage'](payload);

        it('invariant 1: input re-enables when awaitingAnswer clears through FAILED', () => {
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.RUNNING });
            fixture.detectChanges();
            expect(component.isInputDisabled()).toBe(true);

            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.FAILED, error: { message: 'failed' } });
            fixture.detectChanges();
            expect(component.isInputDisabled()).toBe(false);
        });

        it('invariant 2: frame ordering guards keep stale activity and partial snapshots out of the UI', () => {
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.RUNNING, activities: [runningActivity], activitySeq: 2 });
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.RUNNING, activities: [failedActivity], activitySeq: 1 });
            emitFrame({ type: IrisChatWebsocketPayloadType.PARTIAL, runId: 'run-1', partialResult: 'new', partialSeq: 2 });
            emitFrame({ type: IrisChatWebsocketPayloadType.PARTIAL, runId: 'run-1', partialResult: 'old', partialSeq: 1 });
            fixture.detectChanges();

            expect(component.activities()).toEqual([runningActivity]);
            expect(component.liveAssistantDraft()).toEqual({ runId: 'run-1', text: 'new' });
        });

        it('invariant 3: a zero-tool run renders thinking, then draft, then answer without an empty feed shell', () => {
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-zero', runState: IrisRunState.RUNNING });
            fixture.detectChanges();
            expect(component.shouldShowThinkingBubble()).toBe(true);
            expect(fixture.nativeElement.querySelector('.iris-activity-group')).toBeFalsy();

            emitFrame({ type: IrisChatWebsocketPayloadType.PARTIAL, runId: 'run-zero', partialResult: 'draft', partialSeq: 1 });
            fixture.detectChanges();
            expect(component.shouldShowThinkingBubble()).toBe(false);
            expect(component.liveAssistantDraft()).toEqual({ runId: 'run-zero', text: 'draft' });

            emitFrame({ ...mockWebsocketServerMessage, runId: 'run-zero' });
            fixture.detectChanges();
            expect(component.liveAssistantDraft()).toBeUndefined();
            expect(component.messages().some((message) => message.sender === IrisSender.LLM)).toBe(true);
        });

        it('invariant 4: a failed tool activity that recovers does not show a user-facing run error', () => {
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.RUNNING, activities: [failedActivity], activitySeq: 1 });
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.RUNNING, activities: [finishedActivity], activitySeq: 2 });
            fixture.detectChanges();

            expect(component.shouldShowStatusBar()).toBe(false);
            expect(component.activities()).toEqual([finishedActivity]);
        });

        it('invariant 5: FAILED after the answer keeps the answer, shows the error pill, and leaves input enabled', () => {
            emitFrame({ ...mockWebsocketServerMessage, runId: 'run-1' });
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.FAILED, error: { message: 'Suggestion failed' } });
            fixture.detectChanges();

            expect(component.messages().some((message) => message.sender === IrisSender.LLM)).toBe(true);
            expect(component.shouldShowStatusBar()).toBe(true);
            expect(component.isInputDisabled()).toBe(false);
        });

        it('invariant 6: live feed and persisted trail render in embedded and widget variants', () => {
            chatService.activities.next([runningActivity]);
            chatService.messages.next([{ ...mockServerMessage, activities: [finishedActivity] } as IrisAssistantMessage]);
            fixture.componentRef.setInput('layout', 'embedded');
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('jhi-iris-activity-feed')).toBeTruthy();
            expect(fixture.nativeElement.querySelector('details.activity-trail')).toBeTruthy();

            fixture.componentRef.setInput('layout', 'widget');
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('jhi-iris-activity-feed')).toBeTruthy();
            expect(fixture.nativeElement.querySelector('details.activity-trail')).toBeTruthy();
        });

        it('invariant 7: stale older-run frames do not mutate current run UI state', () => {
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-old', runState: IrisRunState.RUNNING, activities: [runningActivity], activitySeq: 1 });
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-new', runState: IrisRunState.RUNNING, activities: [finishedActivity], activitySeq: 1 });
            emitFrame({
                type: IrisChatWebsocketPayloadType.STATUS,
                runId: 'run-old',
                runState: IrisRunState.FAILED,
                error: { message: 'old failed' },
                activities: [failedActivity],
                activitySeq: 2,
                suggestions: ['stale'],
            });
            fixture.detectChanges();

            expect(component.runInfo()).toEqual({ runId: 'run-new', state: IrisRunState.RUNNING });
            expect(component.activities()).toEqual([finishedActivity]);
            expect(component.shouldShowStatusBar()).toBe(false);
            expect(component.suggestions()).toEqual([]);
        });

        it('invariant 8: terminal monotonicity prevents a run from re-entering RUNNING', () => {
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.FINISHED });
            emitFrame({ type: IrisChatWebsocketPayloadType.STATUS, runId: 'run-1', runState: IrisRunState.RUNNING, activities: [runningActivity], activitySeq: 1 });
            fixture.detectChanges();

            expect(component.runInfo()).toEqual({ runId: 'run-1', state: IrisRunState.FINISHED });
            expect(component.activities()).toEqual([]);
        });
    });

    describe('openAboutIrisModal', () => {
        it.each(['client', 'widget', 'embedded'] as const)('should show the About Iris dialog (layout: %s)', (layout) => {
            fixture.componentRef.setInput('layout', layout);
            fixture.detectChanges();
            const aboutIrisModal = fixture.debugElement.query(By.directive(AboutIrisModalComponent)).componentInstance as AboutIrisModalComponent;
            expect(aboutIrisModal.visible()).toBe(false);

            component.openAboutIrisModal();
            fixture.detectChanges();

            expect(aboutIrisModal.visible()).toBe(true);
            expect(aboutIrisModal.hideTryButton()).toBe(false);
        });
    });

    describe('suggestion chips', () => {
        beforeEach(() => {
            statusMock.getActiveStatus.mockReturnValue(of({}));
            statusMock.currentRatelimitInfo.mockReturnValue(of({}));
            chatService['contextService']['_committed'].set({ mode: ChatServiceMode.COURSE, entityId: 1 });
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
        });

        it('should render suggestion chips on empty general state', () => {
            fixture.detectChanges();
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            expect(chips).toHaveLength(3);
        });

        it('should disable suggestion chips when iris is unavailable', () => {
            statusMock.getActiveStatus.mockReturnValue(of(false));
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();

            const chips: NodeListOf<HTMLButtonElement> = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            expect(chips).toHaveLength(3);
            chips.forEach((chip) => expect(chip.disabled).toBe(true));
        });

        it('should not render suggestion chips when isEmbeddedChat is true', () => {
            fixture.componentRef.setInput('isEmbeddedChat', true);
            fixture.detectChanges();
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            expect(chips).toHaveLength(0);
        });

        it('should not render suggestion chips in embedded layout empty state', () => {
            fixture.componentRef.setInput('layout', 'embedded');
            fixture.detectChanges();
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            expect(chips).toHaveLength(0);
        });

        it('should not render suggestion chips in widget layout empty state', () => {
            fixture.componentRef.setInput('layout', 'widget');
            fixture.detectChanges();
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            expect(chips).toHaveLength(0);
        });

        it('should not render suggestion chips when messages exist', () => {
            vi.spyOn(httpService, 'getCurrentSessionOrCreateIfNotExists').mockReturnValueOnce(of(mockServerSessionHttpResponse));
            vi.spyOn(wsMock, 'subscribeToSession').mockReturnValueOnce(of());
            vi.spyOn(httpService, 'getChatSessions').mockReturnValue(of([]));

            chatService.openChat(ChatServiceMode.COURSE, 456);
            fixture.detectChanges();

            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            expect(chips).toHaveLength(0);
        });

        it('should call applyChipText with correct starter key when Learn chip is clicked', () => {
            fixture.detectChanges();
            const applyChipTextSpy = vi.spyOn(component, 'applyChipText');
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            chips[0].click();
            expect(applyChipTextSpy).toHaveBeenCalledWith('artemisApp.iris.chat.suggestions.learnStarter', 'artemisApp.iris.chat.suggestions.learn');
        });

        it('should call applyChipText with correct starter key when Quiz chip is clicked', () => {
            fixture.detectChanges();
            const applyChipTextSpy = vi.spyOn(component, 'applyChipText');
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            chips[1].click();
            expect(applyChipTextSpy).toHaveBeenCalledWith('artemisApp.iris.chat.suggestions.quizTopicStarter', 'artemisApp.iris.chat.suggestions.quiz');
        });

        it('should call applyChipText with correct starter key when Tips chip is clicked', () => {
            fixture.detectChanges();
            const applyChipTextSpy = vi.spyOn(component, 'applyChipText');
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            chips[2].click();
            expect(applyChipTextSpy).toHaveBeenCalledWith('artemisApp.iris.chat.suggestions.tipsStarter', 'artemisApp.iris.chat.suggestions.tips');
        });

        it('should set textarea content and focus when applyChipText is called', async () => {
            fixture.detectChanges();
            const starterKey = 'artemisApp.iris.chat.suggestions.learnStarter';
            component.applyChipText(starterKey);
            expect(component.newMessageTextContent()).toBe(starterKey);

            await new Promise((resolve) => setTimeout(resolve, 0));

            const textarea = fixture.debugElement.query(By.css('textarea'));
            expect(textarea).toBeTruthy();
        });

        it('should show preview text on chip hover', () => {
            fixture.detectChanges();
            const starterKey = 'artemisApp.iris.chat.suggestions.learnStarter';
            component.onChipMouseEnter(starterKey);
            expect(component.chipPreviewText()).toBe(starterKey);
        });

        it('should clear preview text on chip mouse leave', () => {
            fixture.detectChanges();
            component.onChipMouseEnter('artemisApp.iris.chat.suggestions.learnStarter');
            component.onChipMouseLeave();
            expect(component.chipPreviewText()).toBe('');
        });

        it('should not clear applied text on mouse leave after click', () => {
            fixture.detectChanges();
            const starterKey = 'artemisApp.iris.chat.suggestions.learnStarter';
            component.applyChipText(starterKey);
            component.onChipMouseLeave();
            expect(component.newMessageTextContent()).toBe(starterKey);
            expect(component.chipPreviewText()).toBe('');
        });

        it('should not show preview on hover after chip click', () => {
            fixture.detectChanges();
            component.applyChipText('artemisApp.iris.chat.suggestions.learnStarter');
            component.onChipMouseEnter('artemisApp.iris.chat.suggestions.quizTopicStarter');
            expect(component.chipPreviewText()).toBe('');
        });

        it('should render all three chips in fixed order: learn, quiz, tips', () => {
            fixture.detectChanges();
            const chipKeys = COURSE_SUGGESTION_CHIPS.map((chip) => chip.translationKey);
            expect(chipKeys).toEqual(['artemisApp.iris.chat.suggestions.learn', 'artemisApp.iris.chat.suggestions.quiz', 'artemisApp.iris.chat.suggestions.tips']);
        });

        it('should not show chip preview overlay when input is disabled', () => {
            fixture.detectChanges();
            component.onChipMouseEnter('artemisApp.iris.chat.suggestions.learnStarter');
            component.isLoading.set(true);
            fixture.detectChanges();
            const overlay = fixture.nativeElement.querySelector('.chip-preview-overlay');
            expect(overlay).toBeNull();
        });

        const recreateFixtureForMode = (mode: ChatServiceMode) => {
            chatService['contextService']['_committed'].set({ mode, entityId: 1 });
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            component = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            fixture.detectChanges();
        };

        it('should call applyChipText with lecture-specific quiz starter when Quiz chip is clicked in lecture mode', () => {
            recreateFixtureForMode(ChatServiceMode.LECTURE);
            const applyChipTextSpy = vi.spyOn(component, 'applyChipText');
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            chips[1].click();
            expect(applyChipTextSpy).toHaveBeenCalledWith('artemisApp.iris.chat.suggestions.quizLectureStarter', 'artemisApp.iris.chat.suggestions.quiz');
        });

        it('should call applyChipText with exercise-specific quiz starter when Quiz chip is clicked in programming exercise mode', () => {
            recreateFixtureForMode(ChatServiceMode.PROGRAMMING_EXERCISE);
            const applyChipTextSpy = vi.spyOn(component, 'applyChipText');
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            chips[1].click();
            expect(applyChipTextSpy).toHaveBeenCalledWith('artemisApp.iris.chat.suggestions.quizExerciseStarter', 'artemisApp.iris.chat.suggestions.quiz');
        });

        it('should call applyChipText with exercise-specific quiz starter when Quiz chip is clicked in text exercise mode', () => {
            recreateFixtureForMode(ChatServiceMode.TEXT_EXERCISE);
            const applyChipTextSpy = vi.spyOn(component, 'applyChipText');
            const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
            chips[1].click();
            expect(applyChipTextSpy).toHaveBeenCalledWith('artemisApp.iris.chat.suggestions.quizExerciseStarter', 'artemisApp.iris.chat.suggestions.quiz');
        });
    });

    describe('Cycling placeholder labels and ghost text', () => {
        const exerciseSession: IrisSessionDTO = {
            id: 10,
            title: 'Help with recursion',
            creationDate: new Date(),
            mode: ChatServiceMode.PROGRAMMING_EXERCISE,
            entityId: 42,
            entityName: 'Sorting Arrays',
        };
        const lectureSession: IrisSessionDTO = {
            id: 20,
            title: 'Lecture question',
            creationDate: new Date(),
            mode: ChatServiceMode.LECTURE,
            entityId: 55,
            entityName: 'Data Structures',
        };

        describe('exercise mode', () => {
            beforeEach(() => {
                vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([exerciseSession]));
                chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 });
                vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(10));
                vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;
                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();
            });

            // Restore real timers even if an assertion throws before a test's own vi.useRealTimers() runs
            afterEach(() => {
                vi.useRealTimers();
            });

            it('should detect exercise mode', () => {
                expect(component.isExerciseOrLectureMode()).toBeTruthy();
            });

            it('should interpolate exercise labels', () => {
                const labels = component.interpolatedLabels();
                expect(labels).toHaveLength(4);
                expect(labels).toContain('artemisApp.iris.chat.placeholders.exercise.whereToStart');
            });

            it('should provide a current placeholder', () => {
                const labels = component.interpolatedLabels();
                expect(labels).toContain(component.currentPlaceholder());
            });

            it('should show exercise suggestion chips on empty exercise screen in client layout', () => {
                const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
                expect(chips).toHaveLength(3);
            });

            it('should hide suggestion chips on exercise screen in widget layout', () => {
                fixture.componentRef.setInput('layout', 'widget');
                fixture.detectChanges();
                const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
                expect(chips).toHaveLength(0);
            });

            it('should not advance placeholder index immediately on blur with empty input', () => {
                expect(component.placeholderIndex()).toBe(0);

                // Simulate focus then blur; cycling should restart without immediate index change
                component.onTextareaFocus();
                component.onTextareaBlur();

                expect(component.placeholderIndex()).toBe(0);
            });

            it('should track focus state without immediate index change on blur', () => {
                component.onTextareaFocus();
                expect(component.isFocused()).toBeTruthy();
                const indexAtFocus = component.placeholderIndex();

                // Blur with empty input restarts cycling without jumping to next label
                component.onTextareaBlur();
                expect(component.isFocused()).toBeFalsy();
                expect(component.placeholderIndex()).toBe(indexAtFocus);
            });

            it('should not advance index on blur when input has text', () => {
                component.newMessageTextContent.set('some text');
                component.onTextareaFocus();
                const indexAtFocus = component.placeholderIndex();

                component.onTextareaBlur();
                expect(component.placeholderIndex()).toBe(indexAtFocus);
            });

            it('should cycle placeholder after interval', () => {
                vi.useFakeTimers();

                // Rotating placeholder only runs in widget/embedded layouts
                fixture.componentRef.setInput('layout', 'widget');
                fixture.detectChanges();

                // Trigger cycling by simulating blur with empty input
                component.onTextareaFocus();
                component.onTextareaBlur();

                const indexAfterBlur = component.placeholderIndex();

                // Advance past the cycle interval
                vi.advanceTimersByTime(PLACEHOLDER_CYCLE_INTERVAL_MS);
                expect(component.placeholderVisible()).toBe(false);

                // Advance past the fade duration to swap text
                vi.advanceTimersByTime(PLACEHOLDER_FADE_DURATION_MS);
                expect(component.placeholderIndex()).toBe((indexAfterBlur + 1) % component.interpolatedLabels().length);
                expect(component.placeholderVisible()).toBe(true);

                vi.useRealTimers();
            });

            it('should keep cycling placeholder labels while the textarea is focused and empty', () => {
                vi.useFakeTimers();
                fixture.componentRef.setInput('layout', 'widget');
                fixture.detectChanges();

                component.onTextareaFocus();
                fixture.detectChanges();
                const indexAtFocus = component.placeholderIndex();

                // While focused and empty the label still advances on the next interval
                vi.advanceTimersByTime(PLACEHOLDER_CYCLE_INTERVAL_MS + PLACEHOLDER_FADE_DURATION_MS);
                expect(component.placeholderIndex()).toBe((indexAtFocus + 1) % component.interpolatedLabels().length);

                vi.useRealTimers();
            });

            it('should resume cycling when text is cleared while the textarea stays focused', () => {
                vi.useFakeTimers();
                fixture.componentRef.setInput('layout', 'widget');
                fixture.detectChanges();

                // Focus and type: cycling halts and the placeholder is not shown
                component.onTextareaFocus();
                component.newMessageTextContent.set('some typed text');
                fixture.detectChanges();
                const indexWhileTyping = component.placeholderIndex();
                vi.advanceTimersByTime(PLACEHOLDER_CYCLE_INTERVAL_MS + PLACEHOLDER_FADE_DURATION_MS);
                expect(component.placeholderIndex()).toBe(indexWhileTyping);

                // Clear the text (still focused): cycling resumes and the label advances again
                component.newMessageTextContent.set('');
                fixture.detectChanges();
                vi.advanceTimersByTime(PLACEHOLDER_CYCLE_INTERVAL_MS + PLACEHOLDER_FADE_DURATION_MS);
                expect(component.placeholderIndex()).toBe((indexWhileTyping + 1) % component.interpolatedLabels().length);

                vi.useRealTimers();
            });
        });

        describe('exercise mode with existing messages', () => {
            beforeEach(() => {
                vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([exerciseSession]));
                chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 });
                vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(10));
                vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mockClientMessage]));

                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;
                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();
            });

            it('should show the default placeholder label', () => {
                expect(component.textareaPlaceholder()).toBe('artemisApp.exerciseChatbot.inputMessage');
            });

            it('should not cycle placeholder labels on blur', () => {
                vi.useFakeTimers();

                const indexAtStart = component.placeholderIndex();
                component.onTextareaFocus();
                component.onTextareaBlur();

                vi.advanceTimersByTime(PLACEHOLDER_CYCLE_INTERVAL_MS + PLACEHOLDER_FADE_DURATION_MS);
                expect(component.placeholderIndex()).toBe(indexAtStart);
                expect(component.placeholderVisible()).toBe(true);

                vi.useRealTimers();
            });
        });

        describe('lecture mode', () => {
            beforeEach(() => {
                vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([lectureSession]));
                chatService['contextService']['_committed'].set({ mode: ChatServiceMode.LECTURE, entityId: 55 });
                vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(20));
                vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;
                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();
            });

            it('should interpolate lecture labels', () => {
                const labels = component.interpolatedLabels();
                expect(labels).toHaveLength(2);
                expect(labels).toContain('artemisApp.iris.chat.placeholders.lecture.keyPoints');
            });

            it('should show lecture suggestion chips on empty lecture screen in client layout', () => {
                const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
                expect(chips).toHaveLength(3);
            });

            it('should hide suggestion chips on lecture screen in widget layout', () => {
                fixture.componentRef.setInput('layout', 'widget');
                fixture.detectChanges();
                const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
                expect(chips).toHaveLength(0);
            });
        });

        describe('lecture mode with existing messages', () => {
            beforeEach(() => {
                vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([lectureSession]));
                chatService['contextService']['_committed'].set({ mode: ChatServiceMode.LECTURE, entityId: 55 });
                vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(20));
                vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([mockClientMessage]));

                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;
                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();
            });

            it('should show the default placeholder label', () => {
                expect(component.textareaPlaceholder()).toBe('artemisApp.exerciseChatbot.inputMessage');
            });
        });

        describe('course mode (no cycling)', () => {
            beforeEach(() => {
                chatService['contextService']['_committed'].set({ mode: ChatServiceMode.COURSE, entityId: 1 });
                vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));
                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;
                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();
            });

            it('should not be in exercise or lecture mode', () => {
                expect(component.isExerciseOrLectureMode()).toBeFalsy();
            });

            it('should return empty interpolated labels', () => {
                expect(component.interpolatedLabels()).toHaveLength(0);
            });

            it('should show suggestion chips on course screen', () => {
                fixture.detectChanges();
                const chips = fixture.nativeElement.querySelectorAll('.prompt-suggestion-chip');
                expect(chips.length).toBeGreaterThan(0);
            });
        });

        describe('ghost text', () => {
            beforeEach(() => {
                vi.spyOn(chatService, 'availableChatSessions').mockReturnValue(of([exerciseSession]));
                chatService['contextService']['_committed'].set({ mode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 });
                vi.spyOn(chatService, 'currentSessionId').mockReturnValue(of(10));
                vi.spyOn(chatService, 'currentMessages').mockReturnValue(of([]));

                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;
                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();
            });

            it('should show ghost text when input matches a label prefix', () => {
                // MockTranslateService returns the key, so labels are translation keys
                const label = component.interpolatedLabels()[0];
                const prefix = label.substring(0, 10);
                component.newMessageTextContent.set(prefix);
                fixture.detectChanges();
                expect(component.ghostText()).toBe(label.substring(10));
            });

            it('should clear ghost text when input does not match any label', () => {
                component.newMessageTextContent.set('Something random');
                fixture.detectChanges();
                expect(component.ghostText()).toBe('');
            });

            it('should be case insensitive', () => {
                const label = component.interpolatedLabels()[0];
                const prefix = label.substring(0, 10).toLowerCase();
                component.newMessageTextContent.set(prefix);
                fixture.detectChanges();
                expect(component.ghostText()).toBe(label.substring(10));
            });

            it('should clear ghost text when input is empty and textarea is not focused', () => {
                component.newMessageTextContent.set('');
                component.isFocused.set(false);
                fixture.detectChanges();
                expect(component.ghostText()).toBe('');
            });

            it('should offer the current placeholder as ghost text when input is empty and textarea is focused', () => {
                // The rotating placeholder is only active outside the full-page 'client' layout
                fixture.componentRef.setInput('layout', 'widget');
                component.newMessageTextContent.set('');
                component.isFocused.set(true);
                fixture.detectChanges();
                expect(component.shouldUseRotatingPlaceholder()).toBe(true);
                expect(component.ghostText()).toBe(component.currentPlaceholder());
                // The native placeholder is suppressed so the phrase is not rendered twice
                expect(component.textareaPlaceholder()).toBe('');
            });

            it('should accept the placeholder ghost text on Tab when input is empty and focused', () => {
                fixture.componentRef.setInput('layout', 'widget');
                component.newMessageTextContent.set('');
                component.isFocused.set(true);
                fixture.detectChanges();
                const placeholder = component.currentPlaceholder();
                expect(placeholder).not.toBe('');

                const event = new KeyboardEvent('keydown', { key: 'Tab' });
                vi.spyOn(event, 'preventDefault');
                component.handleKey(event);

                expect(event.preventDefault).toHaveBeenCalled();
                expect(component.newMessageTextContent()).toBe(placeholder);
            });

            it('should keep completing the displayed placeholder after typing its first character', () => {
                // Regression: with the field empty and focused, the displayed rotating placeholder is
                // offered as the suggestion. Typing its first character(s) must keep completing that
                // exact phrase, not jump to a different label sharing the same prefix (labels is
                // shuffled and several phrases can start with the same word).
                fixture.componentRef.setInput('layout', 'widget');
                component.newMessageTextContent.set('');
                component.isFocused.set(true);
                fixture.detectChanges();
                const displayedPhrase = component.currentPlaceholder();
                expect(displayedPhrase).not.toBe('');

                // Type a prefix that several labels share (the first word of the displayed phrase).
                const firstWord = displayedPhrase.split(' ')[0];
                // Guard the regression is meaningful: more than one label starts with this word.
                const sharedPrefixLabels = component.interpolatedLabels().filter((label) => label.toLowerCase().startsWith(firstWord.toLowerCase()));
                if (sharedPrefixLabels.length > 1) {
                    const prefix = displayedPhrase.substring(0, firstWord.length);
                    component.newMessageTextContent.set(prefix);
                    fixture.detectChanges();
                    // Completion still resolves to the displayed phrase, not another matching label.
                    expect(prefix + component.ghostText()).toBe(displayedPhrase);
                }
            });

            it('should accept ghost text on Tab key', () => {
                const label = component.interpolatedLabels()[0];
                const prefix = label.substring(0, 10);
                component.newMessageTextContent.set(prefix);
                fixture.detectChanges();
                expect(component.ghostText()).toBe(label.substring(10));

                const event = new KeyboardEvent('keydown', { key: 'Tab' });
                vi.spyOn(event, 'preventDefault');
                component.handleKey(event);

                expect(event.preventDefault).toHaveBeenCalled();
                expect(component.newMessageTextContent()).toBe(label);
                expect(component.ghostText()).toBe('');
            });

            it('should accept ghost text on ArrowRight key when cursor is at end', () => {
                const label = component.interpolatedLabels()[1];
                const prefix = label.substring(0, 47);
                component.newMessageTextContent.set(prefix);
                fixture.detectChanges();
                expect(component.ghostText()).toBe(label.substring(47));

                // Place cursor at end of input (set value to sync JSDOM with Angular model)
                const textarea = fixture.debugElement.query(By.css('textarea')).nativeElement as HTMLTextAreaElement;
                textarea.value = prefix;
                textarea.setSelectionRange(prefix.length, prefix.length);

                const event = new KeyboardEvent('keydown', { key: 'ArrowRight' });
                vi.spyOn(event, 'preventDefault');
                component.handleKey(event);

                expect(event.preventDefault).toHaveBeenCalled();
                expect(component.newMessageTextContent()).toBe(label);
            });

            it('should not accept ghost text on ArrowRight key when cursor is in middle', () => {
                const label = component.interpolatedLabels()[1];
                const prefix = label.substring(0, 47);
                component.newMessageTextContent.set(prefix);
                fixture.detectChanges();
                expect(component.ghostText()).toBe(label.substring(47));

                // Place cursor in the middle of input (set value to sync JSDOM with Angular model)
                const textarea = fixture.debugElement.query(By.css('textarea')).nativeElement as HTMLTextAreaElement;
                textarea.value = prefix;
                textarea.setSelectionRange(5, 5);

                const event = new KeyboardEvent('keydown', { key: 'ArrowRight' });
                vi.spyOn(event, 'preventDefault');
                component.handleKey(event);

                expect(event.preventDefault).not.toHaveBeenCalled();
                expect(component.newMessageTextContent()).toBe(prefix);
            });

            it('should not show ghost text on course screen', () => {
                // Recreate with course mode
                chatService['contextService']['_committed'].set({ mode: ChatServiceMode.COURSE, entityId: 1 });
                fixture = TestBed.createComponent(IrisBaseChatbotComponent);
                component = fixture.componentInstance;
                fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
                fixture.detectChanges();

                component.newMessageTextContent.set('Help me');
                fixture.detectChanges();
                expect(component.ghostText()).toBe('');
            });
        });
    });

    describe('shouldShowStatusBar', () => {
        function createComponentWithRunState(runState?: IrisRunState): IrisBaseChatbotComponent {
            fixture = TestBed.createComponent(IrisBaseChatbotComponent);
            const comp = fixture.componentInstance;
            fixture.nativeElement.querySelector('.chat-body').scrollTo = vi.fn();
            if (runState) {
                chatService.runInfo.next({ runId: 'run-1', state: runState });
            }
            fixture.detectChanges();
            return comp;
        }

        it('should return false when no run info exists', () => {
            const comp = createComponentWithRunState();
            expect(comp.shouldShowStatusBar()).toBe(false);
        });

        it('should return false when the current run is RUNNING', () => {
            const comp = createComponentWithRunState(IrisRunState.RUNNING);
            expect(comp.shouldShowStatusBar()).toBe(false);
        });

        it('should return false when the current run is FINISHED', () => {
            const comp = createComponentWithRunState(IrisRunState.FINISHED);
            expect(comp.shouldShowStatusBar()).toBe(false);
        });

        it('should return true when the current run is FAILED', () => {
            const comp = createComponentWithRunState(IrisRunState.FAILED);
            expect(comp.shouldShowStatusBar()).toBe(true);
        });
    });
});
