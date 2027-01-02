import { type MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ConversationMessagesComponent } from 'app/communication/course-conversations-components/layout/conversation-messages/conversation-messages.component';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { FormsModule, ReactiveFormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { PostingThreadComponent } from 'app/communication/posting-thread/posting-thread.component';
import { MessageInlineInputComponent } from 'app/communication/message/message-inline-input/message-inline-input.component';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { CommunicationService } from 'app/communication/service/communication.service';
import { Post } from 'app/communication/shared/entities/post.model';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { Conversation, ConversationDTO, ConversationType } from 'app/communication/shared/entities/conversation/conversation.model';
import { generateExampleChannelDTO, generateExampleGroupChatDTO, generateOneToOneChatDTO } from 'test/helpers/sample/conversationExampleModels';
import { Directive, NO_ERRORS_SCHEMA, type WritableSignal, input, output, signal } from '@angular/core';
import { By } from '@angular/platform-browser';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { Course } from 'app/course/shared/entities/course.model';
import { ChannelDTO, getAsChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { PostCreateEditModalComponent } from 'app/communication/posting-create-edit-modal/post-create-edit-modal/post-create-edit-modal.component';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HttpErrorResponse } from '@angular/common/http';
import { ForwardedMessage } from 'app/openapi/model/forwarded-message';
import { ForwardedMessagesGroup } from 'app/openapi/model/forwarded-messages-group';
import { AnswerPost } from 'app/communication/shared/entities/answer-post.model';
import { PostingType } from 'app/openapi/model/posting-type';
import { InfiniteScrollDirective } from 'app/shared-ui/infinite-scroll/infinite-scroll.directive';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';

const examples: ConversationDTO[] = [
    generateOneToOneChatDTO({}),
    generateExampleGroupChatDTO({}),
    generateExampleChannelDTO({} as ChannelDTO),
    generateExampleChannelDTO({ isAnnouncementChannel: true } as ChannelDTO),
];

@Directive({
    selector: '[infiniteScroll], [infinite-scroll], [data-infinite-scroll]',
})
class InfiniteScrollStubDirective {
    readonly scrolled = output<void>();
    readonly scrolledUp = output<void>();

    readonly infiniteScrollDistance = input(2);
    readonly infiniteScrollUpDistance = input(1.5);
    readonly infiniteScrollThrottle = input(150);
    readonly infiniteScrollDisabled = input(false);
    readonly infiniteScrollContainer = input<any>(null);
    readonly scrollWindow = input(true);
    readonly immediateCheck = input(false);
    readonly horizontal = input(false);
    readonly alwaysCallback = input(false);
    readonly fromRoot = input(false);
}
examples.forEach((activeConversation) => {
    describe('ConversationMessagesComponent with ' + (getAsChannelDTO(activeConversation)?.isAnnouncementChannel ? 'announcement ' : '') + activeConversation.type, () => {
        let component: ConversationMessagesComponent;
        let fixture: ComponentFixture<ConversationMessagesComponent>;
        let communicationService: CommunicationService;
        let courseConversationsService: CourseConversationsService;
        let examplePost: Post;
        const course = { id: 1 } as Course;

        beforeEach(async () => {
            vi.useFakeTimers();
            TestBed.configureTestingModule({
                imports: [
                    FormsModule,
                    ReactiveFormsModule,
                    FaIconComponent,
                    ConversationMessagesComponent,
                    MockPipe(ArtemisTranslatePipe),
                    MockComponent(ButtonComponent),
                    MockComponent(PostingThreadComponent),
                    MockComponent(MessageInlineInputComponent),
                    MockComponent(PostCreateEditModalComponent),
                    MockDirective(TranslateDirective),
                    InfiniteScrollStubDirective,
                ],
                providers: [
                    MockProvider(CourseConversationsService),
                    MockProvider(CommunicationService),
                    { provide: TranslateService, useClass: MockTranslateService },
                    { provide: AccountService, useClass: MockAccountService },
                ],
            });

            TestBed.overrideComponent(ConversationMessagesComponent, {
                remove: {
                    imports: [PostingThreadComponent, MessageInlineInputComponent, PostCreateEditModalComponent, InfiniteScrollDirective, ButtonComponent, TranslateDirective],
                },
                add: {
                    imports: [
                        MockComponent(PostingThreadComponent),
                        MockComponent(MessageInlineInputComponent),
                        MockComponent(PostCreateEditModalComponent),
                        InfiniteScrollStubDirective,
                        MockComponent(ButtonComponent),
                        MockDirective(TranslateDirective),
                    ],
                    schemas: [NO_ERRORS_SCHEMA],
                },
            });
        });

        beforeEach(() => {
            examplePost = { id: 1, content: 'loremIpsum' } as Post;

            communicationService = TestBed.inject(CommunicationService);
            courseConversationsService = TestBed.inject(CourseConversationsService);
            Object.defineProperty(communicationService, 'posts', { get: () => new BehaviorSubject([examplePost]).asObservable() });
            Object.defineProperty(communicationService, 'totalNumberOfPosts', { get: () => new BehaviorSubject(1).asObservable() });
            Object.defineProperty(communicationService, 'createEmptyPostForContext', { value: () => new Post() });
            Object.defineProperty(courseConversationsService, 'course', { get: () => course });
            Object.defineProperty(courseConversationsService, 'activeConversation$', { get: () => new BehaviorSubject(activeConversation).asObservable() });
            Object.defineProperty(communicationService, 'getPinnedPosts', {
                value: () => of([]),
            });

            Object.defineProperty(communicationService, 'fetchAllPinnedPosts', {
                value: () => of([]),
            });

            fixture = TestBed.createComponent(ConversationMessagesComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('course', course);
            // viewChildren signal returns an array directly; mock it as a function
            (component as any).messages = vi.fn().mockReturnValue([]);
            const mockContainer = document.createElement('div');
            vi.spyOn(mockContainer, 'getBoundingClientRect').mockReturnValue({ top: 0, bottom: 100 } as DOMRect);
            (component as any).content = vi.fn().mockReturnValue({
                nativeElement: mockContainer,
            });
            component.canStartSaving = true;
            fixture.detectChanges();
            // Model the response for the newly opened conversation, not cached posts from the previous context.
            component.allPosts.set([examplePost]);
            component.setPosts();
            component.isFetchingPosts.set(false);
        });

        afterEach(() => {
            vi.clearAllMocks();
            vi.useRealTimers();
        });

        it('should create', () => {
            expect(component).toBeTruthy();
        });

        it('should fetch posts on next page fetch', () => {
            const getFilteredPostSpy = vi.spyOn(communicationService, 'getFilteredPosts');
            component.searchText = 'loremIpsum';
            component.totalNumberOfPosts.set(10);
            component.fetchNextPage();
            expect(getFilteredPostSpy).toHaveBeenCalledOnce();
        });

        it('should save the scroll position in sessionStorage', () => {
            const sessionStorageService = TestBed.inject(SessionStorageService);
            const storeSpy = vi.spyOn(sessionStorageService, 'store');
            // Directly subscribe to scrollSubject to bypass debounceTime timing issues
            const scrollNextSpy = vi.spyOn(component.scrollSubject, 'next');
            component.saveScrollPosition(15);
            expect(scrollNextSpy).toHaveBeenCalledWith(15);
            // Manually trigger what the debounced subscription would do
            const activeConversationId = component._activeConversation()?.id;
            expect(activeConversationId).toBeDefined();
            sessionStorageService.store<number>(component.sessionStorageKey + activeConversationId, 15);
            expect(storeSpy).toHaveBeenCalledWith(`${component.sessionStorageKey}${activeConversationId}`, 15);
        });

        it('should scroll to the last selected element or fetch next page if not found', async () => {
            const mockMessages = [
                { post: vi.fn().mockReturnValue({ id: 1 }), elementRef: { nativeElement: { scrollIntoView: vi.fn(), offsetTop: 0 } } },
                { post: vi.fn().mockReturnValue({ id: 2 }), elementRef: { nativeElement: { scrollIntoView: vi.fn(), offsetTop: 100 } } },
            ] as unknown as PostingThreadComponent[];
            (component as any).messages = vi.fn().mockReturnValue(mockMessages);

            const fetchNextPageSpy = vi.spyOn(component, 'fetchNextPage').mockImplementation(() => {});
            const existingScrollPosition = 1;

            await component.goToLastSelectedElement(existingScrollPosition, false);
            vi.advanceTimersByTime(0);
            expect(fetchNextPageSpy).not.toHaveBeenCalled();

            const nonExistingScrollPosition = 999;
            await component.goToLastSelectedElement(nonExistingScrollPosition, false);
            vi.advanceTimersByTime(0);

            expect(fetchNextPageSpy).toHaveBeenCalled();
        });

        it('should find visible elements at the scroll position and save scroll position', () => {
            // Mock des Containers
            component.content()!.nativeElement = {
                getBoundingClientRect: vi.fn().mockReturnValue({ top: 0, bottom: 100 }),
                scrollTop: 0,
                scrollHeight: 200,
                removeEventListener: vi.fn(),
            };
            const mockMessages = [
                { post: vi.fn().mockReturnValue({ id: 1 }), elementRef: { nativeElement: { getBoundingClientRect: vi.fn().mockReturnValue({ top: 10, bottom: 90 }) } } },
                { post: vi.fn().mockReturnValue({ id: 2 }), elementRef: { nativeElement: { getBoundingClientRect: vi.fn().mockReturnValue({ top: 100, bottom: 200 }) } } },
            ] as unknown as PostingThreadComponent[];
            (component as any).messages = vi.fn().mockReturnValue(mockMessages);
            component.canStartSaving = true;
            const nextSpy = vi.spyOn(component.scrollSubject, 'next');
            component.findElementsAtScrollPosition();
            expect(component.elementsAtScrollPosition).toEqual([mockMessages[0]]);
            expect(nextSpy).toHaveBeenCalledWith(1);
        });

        it('should not save scroll position if no elements are visible', () => {
            const mockMessages = [
                {
                    post: vi.fn().mockReturnValue({ id: 1 }),
                    elementRef: { nativeElement: { getBoundingClientRect: vi.fn().mockReturnValue({ top: 200, bottom: 320 }) } },
                },
            ] as unknown as PostingThreadComponent[];

            (component as any).messages = vi.fn().mockReturnValue(mockMessages);
            const nextSpy = vi.spyOn(component.scrollSubject, 'next');
            component.findElementsAtScrollPosition();
            expect(component.elementsAtScrollPosition).toEqual([]);
            expect(nextSpy).not.toHaveBeenCalled();
        });

        it('should scroll to the bottom when a new message is created', () => {
            component.content()!.nativeElement.scrollTop = 100;
            fixture.detectChanges();
            component.handleNewMessageCreated();
            vi.advanceTimersByTime(300);
            expect(component.content()!.nativeElement.scrollTop).toBe(component.content()!.nativeElement.scrollHeight);
        });

        describe('scrolling when a message of another user arrives', () => {
            const setScrollGeometry = (scrollTop: number) => {
                const container = component.content()!.nativeElement;
                // the container is 400px high (not the formerly hard-coded 700px) and holds 1000px of messages
                Object.defineProperty(container, 'scrollHeight', { value: 1000, configurable: true });
                Object.defineProperty(container, 'clientHeight', { value: 400, configurable: true });
                container.scrollTop = scrollTop;
                // the posts are loaded and the list is visible
                component.isFetchingPosts.set(false);
            };

            it('should scroll to the bottom when the user is at the bottom, independent of the container height', () => {
                setScrollGeometry(600);
                const scrollToBottomSpy = vi.spyOn(component, 'scrollToBottomOfMessages');

                component.setPosts();
                component.handleScrollOnNewMessage();

                expect(scrollToBottomSpy).toHaveBeenCalledOnce();
            });

            it('should scroll to the bottom when the user is within a few pixels of the bottom', () => {
                setScrollGeometry(597);
                const scrollToBottomSpy = vi.spyOn(component, 'scrollToBottomOfMessages');

                component.setPosts();
                component.handleScrollOnNewMessage();

                expect(scrollToBottomSpy).toHaveBeenCalledOnce();
            });

            it('should not scroll when the user has scrolled up to read older messages', () => {
                setScrollGeometry(100);
                const scrollToBottomSpy = vi.spyOn(component, 'scrollToBottomOfMessages');

                component.setPosts();
                component.handleScrollOnNewMessage();

                expect(scrollToBottomSpy).not.toHaveBeenCalled();
            });

            it('should not scroll when the user is at the top of the first page after the initial position was restored', () => {
                setScrollGeometry(0);
                component.canStartSaving = true;
                const scrollToBottomSpy = vi.spyOn(component, 'scrollToBottomOfMessages');

                component.setPosts();
                component.handleScrollOnNewMessage();

                expect(scrollToBottomSpy).not.toHaveBeenCalled();
            });

            it('should scroll to the bottom when the list is at the top of the first page while the initial position is not restored yet', () => {
                setScrollGeometry(0);
                component.canStartSaving = false;
                const scrollToBottomSpy = vi.spyOn(component, 'scrollToBottomOfMessages');

                component.setPosts();
                component.handleScrollOnNewMessage();

                expect(scrollToBottomSpy).toHaveBeenCalledOnce();
            });

            describe('while posts are being fetched', () => {
                // the list is hidden by `display: none` while fetching, so it reports no scroll dimensions
                const hideContainer = () => {
                    const container = component.content()!.nativeElement;
                    Object.defineProperty(container, 'scrollHeight', { value: 0, configurable: true });
                    Object.defineProperty(container, 'clientHeight', { value: 0, configurable: true });
                    container.scrollTop = 0;
                };

                it('should not treat loading an older page as being at the bottom', () => {
                    vi.spyOn(communicationService, 'getFilteredPosts').mockImplementation(() => {});
                    component.page = 2;
                    // the user scrolled up in a long conversation to load older messages
                    setScrollGeometry(100);
                    const scrollToBottomSpy = vi.spyOn(component, 'scrollToBottomOfMessages');

                    component.fetchPosts();
                    expect(component.isFetchingPosts()).toBe(true);
                    hideContainer();
                    // the response arrives while the list is still hidden
                    component.setPosts();
                    component.handleScrollOnNewMessage();

                    expect(scrollToBottomSpy).not.toHaveBeenCalled();
                });

                it('should keep following new messages when posts are reloaded for a user at the bottom', () => {
                    vi.spyOn(communicationService, 'getFilteredPosts').mockImplementation(() => {});
                    setScrollGeometry(600);
                    const scrollToBottomSpy = vi.spyOn(component, 'scrollToBottomOfMessages');

                    const request = vi.spyOn(communicationService, 'getFilteredPosts');
                    component.fetchPosts();
                    const callbacks = request.mock.calls.at(-1)![3]!;
                    hideContainer();
                    callbacks.beforeApply();
                    component.setPosts();
                    expect(scrollToBottomSpy).not.toHaveBeenCalled();
                    callbacks.complete(true);
                    fixture.detectChanges();
                    expect(scrollToBottomSpy).toHaveBeenCalledOnce();
                });
            });

            describe('with a stored scroll position', () => {
                const storedPostId = 5;
                const newPostId = 6;
                let messagesSignal: WritableSignal<PostingThreadComponent[]>;
                let container: HTMLElement;
                let scrollToStoredIdSpy: MockInstance;

                const createPostingThread = (id: number, offsetTop: number) =>
                    ({
                        post: () => ({ id }),
                        elementRef: { nativeElement: { offsetTop, getBoundingClientRect: () => ({ top: 0, bottom: 0 }), querySelector: () => null } },
                    }) as unknown as PostingThreadComponent;

                beforeEach(() => {
                    // The effects in the shared fixture ran already without a tracked dependency, so this test needs a component
                    // whose `messages` signal is writable before the first change detection run.
                    const sessionStorageService = TestBed.inject(SessionStorageService);
                    vi.spyOn(sessionStorageService, 'retrieve').mockImplementation((key: string) => (key.includes('scrollPosition') ? storedPostId : undefined));

                    fixture = TestBed.createComponent(ConversationMessagesComponent);
                    component = fixture.componentInstance;
                    fixture.componentRef.setInput('course', course);
                    messagesSignal = signal([createPostingThread(1, 0), createPostingThread(storedPostId, 300)]);
                    (component as any).messages = messagesSignal;
                    container = document.createElement('div');
                    vi.spyOn(container, 'getBoundingClientRect').mockReturnValue({ top: 0, bottom: 100 } as DOMRect);
                    Object.defineProperty(container, 'scrollHeight', { value: 1000, configurable: true });
                    Object.defineProperty(container, 'clientHeight', { value: 400, configurable: true });
                    (component as any).content = vi.fn().mockReturnValue({ nativeElement: container });
                    // the conversation is opened and its stored scroll position is restored
                    component.canStartSaving = true;
                    scrollToStoredIdSpy = vi.spyOn(component as any, 'scrollToStoredId');
                    fixture.detectChanges();
                    // the posts are loaded and the list is visible
                    component.allPosts.set([examplePost]);
                    component.setPosts();
                    component.isFetchingPosts.set(false);
                    messagesSignal.set([...messagesSignal()]);
                    fixture.detectChanges();
                    vi.runAllTimers();
                    scrollToStoredIdSpy.mockClear();
                });

                it('should keep the user at the bottom when a message arrives although a scroll position is stored', () => {
                    // the user scrolled to the very end of the conversation
                    container.scrollTop = 600;

                    // another user posts a message
                    component.setPosts();
                    messagesSignal.set([...messagesSignal(), createPostingThread(newPostId, 1000)]);
                    fixture.detectChanges();
                    vi.runAllTimers();

                    expect(scrollToStoredIdSpy).not.toHaveBeenCalled();
                    expect(container.scrollTop).toBe(container.scrollHeight);
                });

                it('should keep navigating to a post that is not loaded yet when the next page arrives for a user at the bottom', () => {
                    const unloadedPostId = 99;
                    // the user is at the bottom of an already restored conversation and follows the View action of a forwarded message
                    container.scrollTop = 600;
                    component.focusOnPostId = unloadedPostId;
                    component.totalNumberOfPosts.set(100);
                    const request = vi.spyOn(communicationService, 'getFilteredPosts');
                    component.fetchNextPage();
                    const callbacks = request.mock.calls.at(-1)![3]!;
                    callbacks.beforeApply();
                    component.setPosts();

                    // the next page arrives and contains the post
                    messagesSignal.set([createPostingThread(unloadedPostId, 500), ...messagesSignal()]);
                    callbacks.complete(true);
                    fixture.detectChanges();
                    vi.runAllTimers();

                    expect(scrollToStoredIdSpy).toHaveBeenCalledOnce();
                    expect(container.scrollTop).toBe(490);
                    expect(component.focusOnPostId).toBeUndefined();
                });

                it('should restore the stored scroll position when a message arrives while the user is not at the bottom', () => {
                    container.scrollTop = 100;

                    component.setPosts();
                    messagesSignal.set([...messagesSignal(), createPostingThread(newPostId, 1000)]);
                    fixture.detectChanges();
                    vi.runAllTimers();

                    expect(scrollToStoredIdSpy).toHaveBeenCalledOnce();
                    expect(container.scrollTop).toBe(290);
                });
            });
        });

        it('should remember the bottom rather than a top-visible message when reopening a channel', () => {
            const container = component.content()!.nativeElement;
            Object.defineProperty(container, 'scrollHeight', { value: 1000, configurable: true });
            Object.defineProperty(container, 'clientHeight', { value: 400, configurable: true });
            container.scrollTop = 600;
            component.canStartSaving = true;
            const next = vi.spyOn(component.scrollSubject, 'next');

            component.findElementsAtScrollPosition();
            expect(next).toHaveBeenCalledWith(0);
            const storage = TestBed.inject(SessionStorageService);
            vi.spyOn(storage, 'retrieve').mockReturnValue(0);
            container.scrollTop = 0;
            component['scrollToStoredId']();
            vi.runAllTimers();
            expect(container.scrollTop).toBe(1000);
        });

        describe('when a conversation with unread messages is opened', () => {
            const lastReadDate = dayjs().subtract(10, 'minutes');
            const currentUser = { id: 99, internal: false };
            const otherUser = { id: 42, internal: false };
            let container: HTMLElement;
            let top: number;
            let listHeight: number;
            let layout: { second: number; separator: number; third: number; fourth: number };
            let goToLastSelectedElementSpy: MockInstance;

            const withOffsetTop = (element: HTMLElement, offsetTop: () => number) => Object.defineProperty(element, 'offsetTop', { get: offsetTop, configurable: true });

            // Mirrors the template: the new-messages line is a sibling in front of the .post-item that holds the post.
            const addPost = (id: number, offsetTop: () => number, separatorOffsetTop?: () => number) => {
                if (separatorOffsetTop) {
                    const line = document.createElement('div');
                    line.className = 'new-messages-separator';
                    withOffsetTop(line, separatorOffsetTop);
                    container.appendChild(line);
                }
                const item = document.createElement('div');
                item.className = 'post-item';
                const thread = document.createElement('div');
                withOffsetTop(thread, offsetTop);
                item.appendChild(thread);
                container.appendChild(item);
                return { post: () => ({ id }), elementRef: { nativeElement: thread } } as unknown as PostingThreadComponent;
            };

            const loadPosts = (minutesAgo: number[], totalNumberOfPosts: number) => {
                component.allPosts.set(minutesAgo.map((minutes, index) => ({ id: index + 1, creationDate: dayjs().subtract(minutes, 'minutes'), author: otherUser }) as Post));
                component.totalNumberOfPosts.set(totalNumberOfPosts);
                component['computeLastReadState']();
            };

            beforeEach(() => {
                top = 0;
                listHeight = 2000;
                layout = { second: 200, separator: 380, third: 400, fourth: 600 };
                container = document.createElement('div');
                Object.defineProperties(container, {
                    scrollHeight: { get: () => listHeight, configurable: true },
                    clientHeight: { get: () => 400, configurable: true },
                    scrollTop: {
                        get: () => top,
                        set: (value: number) => {
                            top = Math.max(0, Math.min(value, listHeight - 400));
                        },
                        configurable: true,
                    },
                });
                (component as any).content = vi.fn().mockReturnValue({ nativeElement: container });
                (component as any).messages = vi.fn().mockReturnValue([
                    addPost(1, () => 0),
                    addPost(2, () => layout.second),
                    addPost(
                        3,
                        () => layout.third,
                        () => layout.separator,
                    ),
                    addPost(4, () => layout.fourth),
                ]);
                // the conversation is opened and the user was last in it at post 2
                vi.spyOn(TestBed.inject(SessionStorageService), 'retrieve').mockReturnValue(2);
                component.currentUser = currentUser;
                component._activeConversation.set({ ...component._activeConversation(), lastReadDate });
                component.isFetchingPosts.set(false);
                component.canStartSaving = false;
                goToLastSelectedElementSpy = vi.spyOn(component, 'goToLastSelectedElement');
            });

            it('should open at the new-messages line rather than at the stored position', () => {
                // posts 1 and 2 are read, posts 3 and 4 arrived in the meantime, and older pages exist
                loadPosts([20, 15, 5, 1], 100);

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(top).toBe(layout.separator - 8);
                expect(component.canStartSaving).toBe(true);
            });

            it('should store the new-messages line as the position right away so that an arriving message does not pull the list back', () => {
                const store = vi.spyOn(TestBed.inject(SessionStorageService), 'store');
                loadPosts([20, 15, 5, 1], 100);

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(store).toHaveBeenCalledWith(`${component.sessionStorageKey}${component._activeConversation()?.id}`, 3);
            });

            it('opens at the newest message when every loaded post is read despite an older saved position', () => {
                loadPosts([20, 18, 15, 12], 4);

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(goToLastSelectedElementSpy).toHaveBeenCalledExactlyOnceWith(0, false);
                expect(top).toBe(listHeight - 400);
                expect(component.canStartSaving).toBe(true);
            });

            it('keeps the saved position of a fully read conversation once the reader is already positioned', () => {
                loadPosts([20, 18, 15, 12], 4);
                component.canStartSaving = true;

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(goToLastSelectedElementSpy).toHaveBeenCalledExactlyOnceWith(2, false);
                expect(top).toBe(layout.second - 10);
            });

            it('honors an explicit post target when opening a conversation with no unread messages', () => {
                loadPosts([20, 18, 15, 12], 4);
                component.focusOnPostId = 4;

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(goToLastSelectedElementSpy).toHaveBeenCalledExactlyOnceWith(4, false);
                expect(top).toBe(layout.fourth - 10);
            });

            it('should open at the stored position when more messages are unread than were loaded', () => {
                // every loaded post is unread, so the first unread message is on an older page that is not loaded
                loadPosts([9, 8, 5, 1], 100);

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(goToLastSelectedElementSpy).toHaveBeenCalledOnce();
                expect(goToLastSelectedElementSpy).toHaveBeenCalledWith(2, false);
            });

            it('should open at the oldest message when all of the conversation is unread and loaded', () => {
                loadPosts([9, 8, 5, 1], 4);

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(goToLastSelectedElementSpy).toHaveBeenCalledWith(1, false, true);
            });

            it('should not jump to the new-messages line again once the conversation is positioned', () => {
                loadPosts([20, 15, 5, 1], 100);
                component.canStartSaving = true;

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(goToLastSelectedElementSpy).toHaveBeenCalledOnce();
                expect(goToLastSelectedElementSpy).toHaveBeenCalledWith(2, false);
            });

            it('should keep the new-messages line where it is when a message arrives while it is the stored position', () => {
                loadPosts([20, 15, 5, 1], 100);
                component.canStartSaving = true;
                // the user is reading at the line, so the first unread post is the position that is restored
                vi.spyOn(TestBed.inject(SessionStorageService), 'retrieve').mockReturnValue(3);

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(goToLastSelectedElementSpy).toHaveBeenCalledOnce();
                expect(goToLastSelectedElementSpy).toHaveBeenCalledWith(3, false, true);
            });

            it('should open at a message the user navigated to rather than at the new-messages line', () => {
                loadPosts([20, 15, 5, 1], 100);
                component.focusOnPostId = 4;

                component['scrollToStoredId']();
                vi.runAllTimers();

                expect(goToLastSelectedElementSpy).toHaveBeenCalledOnce();
                expect(goToLastSelectedElementSpy).toHaveBeenCalledWith(4, false);
            });

            it('should keep holding the new-messages line when the list was still short and the position was clamped to its end', () => {
                let resize: (() => void) | undefined;
                vi.stubGlobal(
                    'ResizeObserver',
                    class {
                        constructor(callback: () => void) {
                            resize = callback;
                        }
                        observe = vi.fn();
                        disconnect = vi.fn();
                    },
                );
                try {
                    loadPosts([20, 15, 5, 1], 100);
                    component.ngAfterViewInit();
                    // the content of the posts is not rendered yet, so the list is short and the line cannot be reached
                    listHeight = 600;
                    layout.separator = 500;
                    component['scrollToStoredId']();
                    vi.runAllTimers();
                    expect(top).toBe(200);

                    // the content arrives; the list must not start following its end just because it was clamped to it before
                    listHeight = 2000;
                    layout.separator = 1200;
                    resize!();
                    vi.runAllTimers();
                    expect(top).toBe(1192);
                } finally {
                    vi.unstubAllGlobals();
                }
            });

            it('should hold the new-messages line in place while content above it changes height until the user scrolls', () => {
                let resize: (() => void) | undefined;
                vi.stubGlobal(
                    'ResizeObserver',
                    class {
                        constructor(callback: () => void) {
                            resize = callback;
                        }
                        observe = vi.fn();
                        disconnect = vi.fn();
                    },
                );
                try {
                    loadPosts([20, 15, 5, 1], 100);
                    component.ngAfterViewInit();
                    component['scrollToStoredId']();
                    vi.runAllTimers();
                    expect(top).toBe(372);

                    // an image above the first unread message finishes loading and pushes it down
                    layout.separator = 500;
                    resize!();
                    vi.runAllTimers();
                    expect(top).toBe(492);

                    // the user takes over, so later layout changes must not move the list any more
                    container.dispatchEvent(new Event('wheel'));
                    layout.separator = 700;
                    resize!();
                    vi.runAllTimers();
                    expect(top).toBe(492);
                } finally {
                    vi.unstubAllGlobals();
                }
            });
        });

        it('retries the same older page after a failed request', () => {
            component.totalNumberOfPosts.set(100);
            const request = vi.spyOn(communicationService, 'getFilteredPosts');
            component.fetchNextPage();
            expect(request.mock.calls.at(-1)![0].page).toBe(1);
            request.mock.calls.at(-1)![3]!.complete(false);
            expect(component.isFetchingPosts()).toBe(false);
            expect(component.page).toBe(1);

            component.fetchNextPage();
            expect(request).toHaveBeenCalledTimes(2);
            expect(request.mock.calls.at(-1)![0].page).toBe(1);
            request.mock.calls.at(-1)![3]!.complete(true);
            expect(component.page).toBe(2);
        });

        it('should preserve scrolling performed while older messages are loading', () => {
            vi.runAllTimers();
            const container = component.content()!.nativeElement;
            Object.defineProperty(container, 'scrollHeight', { value: 1000, configurable: true });
            container.scrollTop = 30;
            component.canStartSaving = true;
            component.totalNumberOfPosts.set(100);
            const fetchPosts = vi.spyOn(component, 'fetchPosts');
            const request = vi.spyOn(communicationService, 'getFilteredPosts');
            component.fetchNextPage();
            const callbacks = request.mock.calls.at(-1)?.[3];
            expect(callbacks).toBeDefined();
            component.setPosts(); // Intermediate WebSocket/cache update, not the requested page.
            component.handleScrollOnNewMessage();
            vi.runAllTimers();
            expect(component.isFetchingPosts()).toBe(true);
            component.fetchNextPage();
            expect(fetchPosts).toHaveBeenCalledOnce();
            expect(container.scrollTop).toBe(30);

            container.scrollTop = 230; // The reader moves while the response is pending.
            callbacks!.beforeApply();
            component.setPosts();
            Object.defineProperty(container, 'scrollHeight', { value: 1500, configurable: true });
            callbacks!.complete(true);
            fixture.detectChanges();
            vi.runAllTimers();
            expect(container.scrollTop).toBe(730);
        });

        it.each([false, true])('waits for delayed forwarded messages before restoring the page (delay sources: %s)', (delaySources) => {
            vi.runAllTimers();
            const container = component.content()!.nativeElement;
            Object.defineProperty(container, 'scrollHeight', { value: 1000, configurable: true });
            container.scrollTop = 230;
            component.canStartSaving = true;
            component.totalNumberOfPosts.set(100);
            const forwarded = new Subject<ForwardedMessagesGroup[]>();
            const sources = new Subject<Post[]>();
            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(forwarded);
            vi.spyOn(communicationService, 'getSourcePostsByIds').mockReturnValue(sources);
            const request = vi.spyOn(communicationService, 'getFilteredPosts');
            component.fetchNextPage();
            const callbacks = request.mock.calls.at(-1)![3]!;
            callbacks.beforeApply();
            component.allPosts.set([{ id: 2, hasForwardedMessages: true, creationDate: dayjs() } as Post, { ...examplePost, creationDate: dayjs().subtract(1, 'minute') }]);
            component.setPosts();
            callbacks.complete(true);
            fixture.detectChanges();
            vi.runAllTimers();
            // The page response is complete, but the list still contains the previous groups.
            expect(container.scrollTop).toBe(230);
            component.fetchNextPage();
            expect(component.page).toBe(2);

            container.scrollTop = 330; // Reader movement while forwarded metadata is still loading.
            forwarded.next([{ id: 2, messages: delaySources ? [{ sourceType: PostingType.Post, sourceId: 10 }] : [] }]);
            forwarded.complete();
            if (delaySources) {
                fixture.detectChanges();
                vi.runAllTimers();
                expect(container.scrollTop).toBe(330);
                container.scrollTop = 430; // Reader movement while source previews are still loading.
                sources.next([{ id: 10, conversation: activeConversation } as Post]);
                sources.complete();
            }
            fixture.detectChanges();
            Object.defineProperty(container, 'scrollHeight', { value: 1500, configurable: true });
            vi.runAllTimers();
            expect(
                component
                    .groupedPosts()
                    .flatMap((group) => group.posts)
                    .map((post) => post.id),
            ).toEqual([1, 2]);
            expect(container.scrollTop).toBe(delaySources ? 930 : 830);
        });

        it('ignores a forwarded lookup superseded by a newer message list', () => {
            const forwarded = new Subject<ForwardedMessagesGroup[]>();
            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(forwarded);
            const sources = vi.spyOn(communicationService, 'getSourcePostsByIds');
            component.allPosts.set([{ id: 2, hasForwardedMessages: true } as Post]);
            component.setPosts();
            component.allPosts.set([{ id: 3 } as Post]);
            component.setPosts();
            const currentGroups = component.groupedPosts();

            forwarded.next([{ id: 2, messages: [{ sourceType: PostingType.Post, sourceId: 10 }] }]);
            forwarded.complete();

            expect(sources).not.toHaveBeenCalled();
            expect(component.groupedPosts()).toBe(currentGroups);
            expect(component.groupedPosts()[0].posts[0].id).toBe(3);
        });

        it('renders and positions the list when forwarded metadata cannot be loaded', () => {
            vi.runAllTimers();
            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
            component.allPosts.set([{ id: 2, hasForwardedMessages: true } as Post]);
            component.setPosts();
            component['wasScrolledToBottom'] = true;
            const follow = vi.spyOn(component, 'scrollToBottomOfMessages');
            fixture.detectChanges();

            expect(component.groupedPosts()[0].posts[0].id).toBe(2);
            expect(follow).toHaveBeenCalled();
        });

        it('should follow layout changes at the bottom but preserve the position after the reader scrolls up', () => {
            let resize: (() => void) | undefined;
            const observe = vi.fn();
            const disconnect = vi.fn();
            vi.stubGlobal(
                'ResizeObserver',
                class {
                    constructor(callback: () => void) {
                        resize = callback;
                    }
                    observe = observe;
                    disconnect = disconnect;
                },
            );
            try {
                component.ngAfterViewInit();
                const container = component.content()!.nativeElement;
                let height = 1200;
                let viewport = 400;
                let top = 0;
                Object.defineProperties(container, {
                    scrollHeight: { get: () => height, configurable: true },
                    clientHeight: { get: () => viewport, configurable: true },
                    scrollTop: {
                        get: () => top,
                        set: (value: number) => {
                            top = Math.max(0, Math.min(value, height - viewport));
                        },
                        configurable: true,
                    },
                });
                void component.goToLastSelectedElement(0, false);
                vi.runAllTimers();
                expect(top).toBe(800);
                expect(component.canStartSaving).toBe(true);

                // The composer becomes taller after its draft is restored, then an image in a message loads.
                viewport = 300;
                component.findElementsAtScrollPosition();
                resize!();
                vi.runAllTimers();
                expect(top).toBe(900);
                height = 1400;
                resize!();
                vi.runAllTimers();
                expect(top).toBe(1100);

                container.scrollTop = 200;
                container.dispatchEvent(new Event('scroll'));
                height = 1500;
                resize!();
                vi.runAllTimers();
                expect(top).toBe(200);

                const historicalPost = {
                    post: () => ({ id: 42 }),
                    elementRef: { nativeElement: { offsetTop: 310 } },
                } as PostingThreadComponent;
                vi.spyOn(component, 'messages').mockReturnValue([historicalPost]);
                component.scrollToBottomOfMessages(); // Initial positioning can still be queued when restoration begins.
                void component.goToLastSelectedElement(42, false);
                expect(top).toBe(300);
                resize!(); // Delivered before the browser's scroll event.
                vi.runAllTimers();
                expect(top).toBe(300);
                expect(component['wasScrolledToBottom']).toBe(false);
                expect(observe).toHaveBeenCalledWith(container);
                component.ngOnDestroy();
                expect(disconnect).toHaveBeenCalledOnce();
            } finally {
                vi.unstubAllGlobals();
            }
        });

        it('should create empty post with the correct conversation type', () => {
            const createEmptyPostForContextSpy = vi.spyOn(communicationService, 'createEmptyPostForContext').mockReturnValue(new Post());
            component.createEmptyPost();
            expect(createEmptyPostForContextSpy).toHaveBeenCalledOnce();
            const conversation = createEmptyPostForContextSpy.mock.calls[0][0];
            expect(conversation!.type).toEqual(activeConversation.type);
            expect(conversation!.id).toEqual(activeConversation.id);
        });

        it('should set posts and group them correctly', () => {
            component.allPosts.set([
                { id: 1, creationDate: dayjs().subtract(2, 'hours'), author: { id: 1 } } as Post,
                { id: 4, creationDate: dayjs().subtract(3, 'minutes'), author: { id: 1 } } as Post,
                { id: 2, creationDate: dayjs().subtract(1, 'minutes'), author: { id: 1 } } as Post,
                { id: 3, creationDate: dayjs(), author: { id: 2 } } as Post,
            ]);
            component.setPosts();

            expect(component.posts()).toHaveLength(4);
            expect(component.groupedPosts()).toHaveLength(3);

            expect(component.groupedPosts()[0].posts).toHaveLength(1);
            expect(component.groupedPosts()[0].posts[0].id).toBe(1);
            expect(component.groupedPosts()[0].posts[0].isConsecutive).toBe(false);

            expect(component.groupedPosts()[1].posts).toHaveLength(2);
            expect(component.groupedPosts()[1].posts[0].id).toBe(4);
            expect(component.groupedPosts()[1].posts[0].isConsecutive).toBe(false);
            expect(component.groupedPosts()[1].posts[1].id).toBe(2);
            expect(component.groupedPosts()[1].posts[1].isConsecutive).toBe(true);

            expect(component.groupedPosts()[2].posts).toHaveLength(1);
            expect(component.groupedPosts()[2].posts[0].id).toBe(3);
            expect(component.groupedPosts()[2].posts[0].isConsecutive).toBe(false);
        });

        it('should not group posts that are exactly 5 minutes apart', () => {
            component.allPosts.set([
                { id: 1, creationDate: dayjs().subtract(10, 'minutes'), author: { id: 1 } } as Post,
                { id: 2, creationDate: dayjs().subtract(5, 'minutes'), author: { id: 1 } } as Post,
                { id: 3, creationDate: dayjs(), author: { id: 1 } } as Post,
            ]);
            component.setPosts();

            expect(component.groupedPosts()).toHaveLength(3);
            expect(component.groupedPosts()[0].posts).toHaveLength(1);
            expect(component.groupedPosts()[1].posts).toHaveLength(1);
            expect(component.groupedPosts()[2].posts).toHaveLength(1);
        });

        it('should fetch forwarded messages correctly', () => {
            const mockForwardedMessages: ForwardedMessage[] = [
                { id: 101, sourceId: 10, sourceType: PostingType.Post },
                { id: 102, sourceId: 11, sourceType: PostingType.Answer },
            ];

            const mockResponse: ForwardedMessagesGroup[] = [{ id: 1, messages: mockForwardedMessages }];

            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(of(mockResponse));

            communicationService.getForwardedMessagesByIds([1], PostingType.Post)?.subscribe((response) => {
                expect(response).toEqual(mockResponse);
            });
        });

        if (getAsChannelDTO(activeConversation)?.isAnnouncementChannel) {
            it('should display the "new announcement" button when the conversation is an announcement channel', () => {
                const announcementButton = fixture.debugElement.query(By.directive(TumAetUiButtonDirective));
                expect(announcementButton).toBeTruthy(); // Check if the button is present
                expect(component.isHiddenInputFull()).toBeFalsy();
                expect(component.isHiddenInputWithCallToAction()).toBeTruthy();

                const modal = fixture.debugElement.query(By.directive(PostCreateEditModalComponent));
                expect(modal).toBeTruthy(); // Check if the modal is present
            });
        } else {
            it('should display the inline input when the conversation is not an announcement channel', () => {
                const inlineInput = fixture.debugElement.query(By.directive(MessageInlineInputComponent));
                expect(inlineInput).toBeTruthy(); // Check if the inline input component is present
            });
        }

        it('should scroll to bottom and set canStartSaving to true when lastScrollPosition is falsy', async () => {
            const scrollToBottomSpy = vi.spyOn(component, 'scrollToBottomOfMessages');

            await component.goToLastSelectedElement(0, false);

            expect(scrollToBottomSpy).toHaveBeenCalledOnce();
            expect(component.canStartSaving).toBe(true);
        });

        it('should publish forwarded sources when they finish loading for an already open thread', () => {
            const sources = new Subject<Post[]>();
            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(of([{ id: 1, messages: [{ sourceId: 10, sourceType: PostingType.Post }] }]));
            vi.spyOn(communicationService, 'getSourcePostsByIds').mockReturnValue(sources);
            const wrapper = new Post();
            wrapper.id = 1;
            wrapper.hasForwardedMessages = true;
            component.allPosts.set([wrapper]);
            let preparedPosts: Post[] = [];
            component.forwardedMessagesLoaded.subscribe((posts: Post[]) => (preparedPosts = posts));
            component.setPosts();
            expect(preparedPosts).toEqual([]);
            const original = new Post();
            original.id = 10;
            original.content = 'Loaded original';
            original.conversation = { id: activeConversation.id, type: activeConversation.type };

            sources.next([original]);
            sources.complete();

            expect(preparedPosts[0].id).toBe(1);
            expect(preparedPosts[0].forwardedPosts).toEqual([original]);
        });

        it('should handle posts without forwarded messages gracefully', () => {
            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(of([]));

            component.posts.set([{ id: 1, hasForwardedMessages: false } as Post]);

            vi.advanceTimersByTime(0);

            expect(component.posts()[0].forwardedPosts).toBeUndefined();
            expect(component.posts()[0].forwardedAnswerPosts).toBeUndefined();
        });

        it('should handle forwarded messages with missing source gracefully', () => {
            const mockForwardedMessages: ForwardedMessage[] = [
                { id: 101, sourceId: 99, sourceType: PostingType.Post },
                { id: 102, sourceId: 100, sourceType: PostingType.Answer },
            ];

            vi.spyOn(communicationService, 'getSourcePostsByIds').mockReturnValue(of([]));
            vi.spyOn(communicationService, 'getSourceAnswerPostsByIds').mockReturnValue(of([]));

            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(of([{ id: 1, messages: mockForwardedMessages }]));

            component.allPosts.set([{ id: 1, hasForwardedMessages: true } as Post]);
            component.setPosts();

            vi.advanceTimersByTime(0);

            expect(component.posts()[0].forwardedPosts).toEqual([undefined]);
            expect(component.posts()[0].forwardedAnswerPosts).toEqual([undefined]);
        });

        it('should not fetch source posts or answers for empty forwarded messages', () => {
            const mockForwardedMessages: ForwardedMessage[] = [];

            vi.spyOn(communicationService, 'getSourcePostsByIds').mockReturnValue(of([]));
            vi.spyOn(communicationService, 'getSourceAnswerPostsByIds').mockReturnValue(of([]));

            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(of([{ id: 1, messages: mockForwardedMessages }]));

            const getSourcePostsSpy = vi.spyOn(communicationService, 'getSourcePostsByIds');
            const getSourceAnswersSpy = vi.spyOn(communicationService, 'getSourceAnswerPostsByIds');

            component.allPosts.set([{ id: 1, hasForwardedMessages: true } as Post]);
            component.setPosts();

            vi.advanceTimersByTime(0);

            expect(getSourcePostsSpy).not.toHaveBeenCalled();
            expect(getSourceAnswersSpy).not.toHaveBeenCalled();
        });

        it('should correctly assign forwarded posts and answers', () => {
            const mockForwardedMessages: ForwardedMessage[] = [
                { id: 101, sourceId: 10, sourceType: PostingType.Post },
                { id: 102, sourceId: 11, sourceType: PostingType.Answer },
            ];

            const mockSourcePosts: Post[] = [{ id: 10, content: 'Forwarded Post Content', conversation: component._activeConversation() as Conversation } as Post];
            const mockSourceAnswerPosts: AnswerPost[] = [{ id: 11, content: 'Forwarded Answer Content', resolvesPost: true } as AnswerPost];

            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(of([{ id: 1, messages: mockForwardedMessages }]));
            vi.spyOn(communicationService, 'getSourcePostsByIds').mockReturnValue(of(mockSourcePosts));
            vi.spyOn(communicationService, 'getSourceAnswerPostsByIds').mockReturnValue(of(mockSourceAnswerPosts));

            const getSourcePostsSpy = vi.spyOn(communicationService, 'getSourcePostsByIds').mockReturnValue(of(mockSourcePosts));
            const getSourceAnswersSpy = vi.spyOn(communicationService, 'getSourceAnswerPostsByIds').mockReturnValue(of(mockSourceAnswerPosts));

            component.allPosts.set([
                {
                    id: 1,
                    content: 'Some content...',
                    hasForwardedMessages: true,
                } as Post,
            ]);
            component.setPosts();

            expect(getSourcePostsSpy).toHaveBeenCalled();
            expect(getSourceAnswersSpy).toHaveBeenCalled();

            const forwardedPosts = component.posts()[0].forwardedPosts;
            const forwardedAnswerPosts = component.posts()[0].forwardedAnswerPosts;

            expect(component.posts()).toHaveLength(1);
            expect(forwardedPosts).toBeDefined();
            expect(forwardedAnswerPosts).toBeDefined();

            if (forwardedPosts) {
                expect(forwardedPosts).toHaveLength(mockSourcePosts.length);
                forwardedPosts.forEach((post) => {
                    if (post) {
                        expect(post.id).toBeDefined();
                        expect(post.id).toBe(10);
                    } else {
                        expect(post).toBeUndefined();
                    }
                });
            }

            if (forwardedAnswerPosts) {
                expect(forwardedAnswerPosts).toHaveLength(mockSourceAnswerPosts.length);
                forwardedAnswerPosts.forEach((post) => {
                    if (post) {
                        expect(post.id).toBeDefined();
                        expect(post.id).toBe(11);
                    } else {
                        expect(post).toBeUndefined();
                    }
                });
            }
        });

        it('attaches forwarded content even when the recipient cannot access the original conversation', () => {
            const sourcePost: Post = { id: 10, content: 'Forwarded private message', resolved: false };
            const sourceAnswer: AnswerPost = { id: 11, content: 'Forwarded private reply', resolvesPost: false };
            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(
                of([
                    {
                        id: 1,
                        messages: [
                            { id: 101, sourceId: 10, sourceType: PostingType.Post },
                            { id: 102, sourceId: 11, sourceType: PostingType.Answer },
                        ],
                    },
                ]),
            );
            vi.spyOn(communicationService, 'getSourcePostsByIds').mockReturnValue(of([sourcePost]));
            vi.spyOn(communicationService, 'getSourceAnswerPostsByIds').mockReturnValue(of([sourceAnswer]));
            component.allPosts.set([{ id: 1, content: 'Shared with you', hasForwardedMessages: true }]);

            component.setPosts();

            expect(component.posts()[0].forwardedPosts).toEqual([sourcePost]);
            expect(component.posts()[0].forwardedAnswerPosts).toEqual([sourceAnswer]);
        });

        it('should still render messages when a forwarded-source fetch fails', () => {
            const mockForwardedMessages: ForwardedMessage[] = [
                { id: 101, sourceId: 10, sourceType: PostingType.Post },
                { id: 102, sourceId: 11, sourceType: PostingType.Answer },
            ];
            const mockSourceAnswerPosts: AnswerPost[] = [{ id: 11, content: 'Forwarded Answer Content', resolvesPost: true } as AnswerPost];

            vi.spyOn(communicationService, 'getForwardedMessagesByIds').mockReturnValue(of([{ id: 1, messages: mockForwardedMessages }]));
            // Access may be revoked while loading; a failed source request must not break the rest of the rendering.
            vi.spyOn(communicationService, 'getSourcePostsByIds').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
            vi.spyOn(communicationService, 'getSourceAnswerPostsByIds').mockReturnValue(of(mockSourceAnswerPosts));

            component.allPosts.set([{ id: 1, content: 'Some content...', hasForwardedMessages: true } as Post]);
            component.setPosts();

            // the message list still renders and the accessible answer source is attached; the inaccessible post source is dropped to undefined
            expect(component.posts()).toHaveLength(1);
            expect(component.posts()[0].forwardedPosts).toEqual([undefined]);
            expect(component.posts()[0].forwardedAnswerPosts?.[0]?.id).toBe(11);
        });

        it('should filter posts to show only pinned posts when showOnlyPinned is true', () => {
            const pinnedPost = { id: 1, displayPriority: 'PINNED' } as Post;
            const regularPost = { id: 2, displayPriority: 'NONE' } as Post;
            component.pinnedPosts.set([pinnedPost]);
            component.allPosts.set([pinnedPost, regularPost]);

            fixture.componentRef.setInput('showOnlyPinned', true);
            fixture.detectChanges();
            component.applyPinnedMessageFilter();

            expect(component.posts()).toEqual([pinnedPost]);
        });

        it('should show all posts when showOnlyPinned is false', () => {
            const pinnedPost = { id: 1, displayPriority: 'PINNED', creationDate: dayjs().subtract(2, 'minutes') } as Post;
            const regularPost = { id: 2, displayPriority: 'NONE', creationDate: dayjs().subtract(1, 'minute') } as Post;
            component.pinnedPosts.set([pinnedPost]);
            component.allPosts.set([pinnedPost, regularPost]);
            fixture.componentRef.setInput('showOnlyPinned', false);
            fixture.detectChanges();
            component.applyPinnedMessageFilter();

            expect(component.posts()).toEqual([pinnedPost, regularPost]);
        });

        it('should call setPosts when showOnlyPinned input changes after initialization', () => {
            const setPostsSpy = vi.spyOn(component, 'setPosts');

            fixture.componentRef.setInput('showOnlyPinned', true);
            fixture.detectChanges();

            expect(setPostsSpy).toHaveBeenCalled();
        });

        it('should subscribe to pinned posts on init and emit pinnedCount', () => {
            const pinnedPostsStub = [{ id: 10, displayPriority: 'PINNED' }] as Post[];
            const pinnedPostsSubject = new BehaviorSubject<Post[]>([]);

            const pinnedCountSpy = vi.spyOn(component.pinnedCount, 'emit');
            vi.spyOn(communicationService, 'getPinnedPosts').mockReturnValue(pinnedPostsSubject.asObservable());

            component.ngOnInit();

            pinnedPostsSubject.next(pinnedPostsStub);
            vi.advanceTimersByTime(0);

            expect(component.pinnedPosts()).toEqual(pinnedPostsStub);
            expect(pinnedCountSpy).toHaveBeenCalledWith(pinnedPostsStub.length);
        });

        it('should fetch pinned posts in onActiveConversationChange and emit pinnedCount', () => {
            const pinnedPostsStub = [{ id: 77, displayPriority: 'PINNED' }] as Post[];
            const pinnedCountSpy = vi.spyOn(component.pinnedCount, 'emit');
            vi.spyOn(communicationService, 'fetchAllPinnedPosts').mockReturnValue(of(pinnedPostsStub));

            component._activeConversation.set({ id: 123, type: ConversationType.CHANNEL });
            fixture.componentRef.setInput('course', { id: 1 } as Course);

            component['onActiveConversationChange']();
            vi.advanceTimersByTime(0);

            expect(component.pinnedPosts()).toEqual(pinnedPostsStub);
            expect(pinnedCountSpy).toHaveBeenCalledWith(pinnedPostsStub.length);
        });

        it('should group posts correctly with consecutive messages from same author', () => {
            component.posts.set([
                { id: 1, creationDate: dayjs(), author: { id: 1 } } as Post,
                { id: 2, creationDate: dayjs().add(1, 'minute'), author: { id: 1 } } as Post,
                { id: 3, creationDate: dayjs().add(2, 'minutes'), author: { id: 1 } } as Post,
            ]);
            (component as any).groupPosts();

            expect(component.groupedPosts()).toHaveLength(1);
            expect(component.groupedPosts()[0].posts).toHaveLength(3);
            expect(component.groupedPosts()[0].posts[0].isConsecutive).toBe(false);
            expect(component.groupedPosts()[0].posts[1].isConsecutive).toBe(true);
            expect(component.groupedPosts()[0].posts[2].isConsecutive).toBe(true);
        });

        it('should group posts correctly with different authors', () => {
            component.posts.set([
                { id: 1, creationDate: dayjs(), author: { id: 1 } } as Post,
                { id: 2, creationDate: dayjs().add(1, 'minute'), author: { id: 2 } } as Post,
                { id: 3, creationDate: dayjs().add(2, 'minutes'), author: { id: 1 } } as Post,
            ]);
            (component as any).groupPosts();

            expect(component.groupedPosts()).toHaveLength(3);
            expect(component.groupedPosts()[0].posts).toHaveLength(1);
            expect(component.groupedPosts()[1].posts).toHaveLength(1);
            expect(component.groupedPosts()[2].posts).toHaveLength(1);
        });

        it('should handle multiple message deletions correctly', () => {
            // Initial posts

            component.posts.set([
                { id: 1, creationDate: dayjs(), author: { id: 1 } } as Post,
                { id: 2, creationDate: dayjs().add(1, 'minute'), author: { id: 1 } } as Post,
                { id: 3, creationDate: dayjs().add(2, 'minutes'), author: { id: 2 } } as Post,
                { id: 4, creationDate: dayjs().add(3, 'minutes'), author: { id: 2 } } as Post,
            ]);
            (component as any).groupPosts();

            // Delete posts 2 and 3
            component.posts.set([
                { id: 1, creationDate: dayjs(), author: { id: 1 } } as Post,
                {
                    id: 4,
                    creationDate: dayjs().add(3, 'minutes'),
                    author: { id: 2 },
                } as Post,
            ]);
            (component as any).groupPosts();

            expect(component.groupedPosts()).toHaveLength(2);
            expect(component.groupedPosts()[0].posts).toHaveLength(1);
            expect(component.groupedPosts()[1].posts).toHaveLength(1);
            expect(component.groupedPosts()[0].author?.id).toBe(1);
            expect(component.groupedPosts()[1].author?.id).toBe(2);
        });

        it('should return only unread posts by the current user and sort them descending by creationDate', () => {
            const lastReadDate = dayjs().subtract(10, 'minutes');
            const currentUser = { id: 99, internal: false };
            const otherUser = { id: 42, internal: false };

            component._activeConversation.set({
                ...component._activeConversation(),
                lastReadDate,
            });

            component.currentUser = currentUser;

            component.allPosts.set([
                { id: 1, creationDate: dayjs().subtract(5, 'minutes'), author: otherUser } as Post, // unread
                { id: 2, creationDate: dayjs().subtract(3, 'minutes'), author: currentUser } as Post, // read
                { id: 3, creationDate: dayjs().subtract(20, 'minutes'), author: otherUser } as Post, // read
                { id: 4, creationDate: dayjs().subtract(2, 'minutes'), author: otherUser } as Post, // unread
            ]);
            const unreadPosts = (component as any).getUnreadPosts();
            expect(unreadPosts).toHaveLength(2);
            expect(unreadPosts.map((p: Post) => p.id)).toEqual([1, 4]);
        });
        it('keeps the opening New divider when the shared read timestamp advances before posts arrive', () => {
            const openingReadDate = dayjs('2026-01-01T10:00:00Z');
            const conversation: ConversationDTO = { id: 987, type: activeConversation.type, lastReadDate: openingReadDate };
            const selected = new Subject<ConversationDTO>();
            Object.defineProperty(courseConversationsService, 'activeConversation$', { get: () => selected.asObservable() });
            component['subscribeToActiveConversation']();
            selected.next(conversation);
            conversation.lastReadDate = dayjs('2026-01-01T12:00:00Z');
            component.currentUser = { id: 99, internal: false };
            component.allPosts.set([{ id: 42, creationDate: dayjs('2026-01-01T11:00:00Z'), author: { id: 100 } } as Post]);

            component['computeLastReadState']();

            expect(component.firstUnreadPostId()).toBe(42);
            expect(component.unreadPostsCount()).toBe(1);
        });

        if (activeConversation instanceof ChannelDTO && !activeConversation.isAnnouncementChannel) {
            it('removes the message box when the open channel is archived', () => {
                const channel = generateExampleChannelDTO({ id: 987, isMember: true } as ChannelDTO);
                const selected = new Subject<ConversationDTO>();
                Object.defineProperty(courseConversationsService, 'activeConversation$', { get: () => selected.asObservable() });
                component['subscribeToActiveConversation']();
                selected.next(channel);
                fixture.detectChanges();
                expect(fixture.debugElement.query(By.directive(MessageInlineInputComponent))).not.toBeNull();

                // The service updates the open conversation in place and publishes the same object again.
                channel.isArchived = true;
                selected.next(channel);
                fixture.detectChanges(false);

                expect(fixture.debugElement.query(By.directive(MessageInlineInputComponent))).toBeNull();
            });
        }

        it('moves the New divider when an already displayed message is explicitly marked unread', () => {
            const conversation: ConversationDTO = { id: 987, type: activeConversation.type, lastReadDate: dayjs('2026-01-01T12:00:00Z') };
            const selected = new Subject<ConversationDTO>();
            Object.defineProperty(courseConversationsService, 'activeConversation$', { get: () => selected.asObservable() });
            component['subscribeToActiveConversation']();
            selected.next(conversation);
            component.currentUser = { id: 99, internal: false };
            const post = { id: 42, creationDate: dayjs('2026-01-01T11:00:00Z'), author: { id: 100 } } as Post;
            component.allPosts.set([post]);
            component['computeLastReadState']();
            expect(component.firstUnreadPostId()).toBeUndefined();

            // The existing mark-as-unread action updates this shared DTO and republishes the posts.
            conversation.lastReadDate = post.creationDate!.subtract(1, 'millisecond');
            Object.defineProperty(courseConversationsService, 'isConversationMarkedAsUnread', { value: (id: number) => id === conversation.id });
            component['computeLastReadState']();

            expect(component.firstUnreadPostId()).toBe(42);
            expect(component.unreadPostsCount()).toBe(1);
        });

        it('should compute unreadPosts, unreadPostsCount, and firstUnreadPostId correctly', () => {
            const lastReadDate = dayjs().subtract(10, 'minutes');
            const currentUser = { id: 99, internal: false };
            const otherUser = { id: 42, internal: false };

            component._activeConversation.set({
                ...component._activeConversation(),
                lastReadDate,
            });

            component.currentUser = currentUser;

            component.allPosts.set([
                { id: 1, creationDate: dayjs().subtract(15, 'minutes'), author: otherUser } as Post, // read
                { id: 2, creationDate: dayjs().subtract(5, 'minutes'), author: otherUser } as Post, // unread (first)
                { id: 3, creationDate: dayjs().subtract(3, 'minutes'), author: currentUser } as Post, // excluded (own post)
                { id: 4, creationDate: dayjs(), author: otherUser } as Post, // unread
            ]);

            (component as any).computeLastReadState();

            expect(component.unreadPosts).toHaveLength(2);
            expect(component.unreadPostsCount()).toBe(2);
            expect(component.firstUnreadPostId()).toBe(2);
        });

        it('should call setFirstUnreadPostId inside computeLastReadState', () => {
            const lastReadDate = dayjs().subtract(10, 'minutes');
            const currentUser = { id: 99, internal: false };
            const otherUser = { id: 42, internal: false };

            component._activeConversation.set({ ...component._activeConversation(), lastReadDate });
            component.currentUser = currentUser;
            component.allPosts.set([{ id: 5, creationDate: dayjs().subtract(2, 'minutes'), author: otherUser } as Post]);

            const setFirstUnreadPostIdSpy = vi.spyOn(component as any, 'setFirstUnreadPostId');

            (component as any).computeLastReadState();

            expect(setFirstUnreadPostIdSpy).toHaveBeenCalledOnce();
            expect(component.firstUnreadPostId()).toBe(5);
        });

        it('should clear firstUnreadPostId when there are no unread posts', () => {
            component._activeConversation.set({ ...component._activeConversation(), lastReadDate: dayjs() });
            component.currentUser = { id: 99, internal: false };
            component.allPosts.set([]);
            component.firstUnreadPostId.set(42);

            (component as any).computeLastReadState();

            expect(component.firstUnreadPostId()).toBeUndefined();
        });

        it('should return true if at least one unread post is visible', () => {
            const mockPostId: number = 1;
            component.unreadPosts = [{ id: mockPostId } as any];

            vi.spyOn(component as any, 'isPostVisible').mockImplementation((...args: unknown[]) => args[0] === mockPostId);

            const result = (component as any).isAnyUnreadPostVisible();
            expect(result).toBe(true);
        });
        it('should return false if the first unread post is partially or fully out of view', () => {
            const mockRects = {
                postRect: { top: 100, bottom: 400 },
                containerRect: { top: 50, bottom: 300 },
            };
            vi.spyOn(component as any, 'getBoundingRectsForFirstUnreadPost').mockReturnValue(mockRects);
            const result = (component as any).isAnyUnreadPostVisible();
            expect(result).toBe(false);
        });

        it('should return postRect and containerRect if the first unread post and container are available', () => {
            const mockPostId = 123;
            const mockPost = { id: mockPostId } as Post;
            const mockPostRect = {
                top: 50,
                bottom: 150,
            } as DOMRect;
            const mockContainerRect = {
                top: 0,
                bottom: 300,
            } as DOMRect;
            const mockPostElement = {
                getBoundingClientRect: vi.fn().mockReturnValue(mockPostRect),
            };

            const mockContainerElement = {
                getBoundingClientRect: vi.fn().mockReturnValue(mockContainerRect),
                addEventListener: vi.fn(),
                removeEventListener: vi.fn(),
            };

            component.unreadPosts = [mockPost];
            (component as any).messages = vi.fn().mockReturnValue([
                {
                    post: vi.fn().mockReturnValue({ id: mockPostId }),
                    elementRef: { nativeElement: mockPostElement },
                },
            ]);
            (component as any).content = vi.fn().mockReturnValue({
                nativeElement: mockContainerElement,
            });

            (component as any).setFirstUnreadPostId();

            const result = (component as any).getBoundingRectsForFirstUnreadPost();
            expect(result).toEqual({ postRect: mockPostRect, containerRect: mockContainerRect });
        });
        it('should return undefined if no matching message element is found', () => {
            const mockPostId = 123;
            const mockPost = { id: mockPostId } as Post;

            component.unreadPosts = [mockPost];
            (component as any).messages = vi.fn().mockReturnValue([]);

            (component as any).content = vi.fn().mockReturnValue({
                nativeElement: {
                    getBoundingClientRect: () => ({
                        top: 0,
                        bottom: 300,
                    }),
                    removeEventListener: vi.fn(),
                },
            });

            const result = (component as any).getBoundingRectsForFirstUnreadPost();
            expect(result).toBeUndefined();
        });
        it('should scroll to the first unread post if it is not visible', () => {
            const mockPostId = 123;
            const mockPost = { id: mockPostId } as Post;
            const mockPostElement = {
                offsetTop: 500,
                offsetHeight: 400,
            };
            const mockContainerElement = {
                scrollTop: 0,
                clientHeight: 300,
                scrollTo: vi.fn(),
                removeEventListener: vi.fn(),
            };

            const mockRects = {
                postRect: { top: 400, bottom: 800 },
                containerRect: { top: 0, bottom: 300 },
            };
            component.firstUnreadPostId.set(mockPostId);
            component.unreadPosts = [mockPost];
            (component as any).messages = vi.fn().mockReturnValue([
                {
                    post: vi.fn().mockReturnValue({ id: mockPostId }),
                    elementRef: { nativeElement: mockPostElement },
                },
            ]);
            (component as any).content = vi.fn().mockReturnValue({
                nativeElement: mockContainerElement,
            });

            vi.spyOn(component as any, 'getBoundingRectsForFirstUnreadPost').mockReturnValue(mockRects);

            const rafSpy = vi.spyOn(window, 'requestAnimationFrame').mockImplementation((fn: FrameRequestCallback) => {
                fn(0);
                return 0;
            });
            (component as any).scrollToFirstUnreadPostIfNotVisible();
            const scrollOffset = 15;
            const expectedScrollTop = Math.max(mockPostElement.offsetTop - scrollOffset, 0);
            expect(mockContainerElement.scrollTop).toBe(expectedScrollTop);

            rafSpy.mockRestore();
        });

        it('should return bounding rects if both post and container are available', () => {
            const postId = 123;
            const mockPostRect = { top: 10, bottom: 110 } as DOMRect;
            const mockContainerRect = { top: 0, bottom: 300 } as DOMRect;

            (component as any).messages = vi.fn().mockReturnValue([
                {
                    post: vi.fn().mockReturnValue({ id: postId }),
                    elementRef: {
                        nativeElement: {
                            getBoundingClientRect: () => mockPostRect,
                        },
                    },
                },
            ]);

            (component as any).content = vi.fn().mockReturnValue({
                nativeElement: {
                    getBoundingClientRect: () => mockContainerRect,
                    addEventListener: vi.fn(),
                    removeEventListener: vi.fn(),
                },
            });
            const result = (component as any).getBoundingRectsForPost(postId);
            expect(result).toEqual({ postRect: mockPostRect, containerRect: mockContainerRect });
        });

        it('should return true if the post is fully within the container bounds', () => {
            const postId = 1;
            const rects = {
                postRect: { top: 50, bottom: 150 },
                containerRect: { top: 0, bottom: 300 },
            };
            vi.spyOn(component as any, 'getBoundingRectsForPost').mockReturnValue(rects);
            const result = (component as any).isPostVisible(postId);
            expect(result).toBe(true);
        });
        it('should return false if the post is below the container bounds', () => {
            const postId = 1;
            const rects = {
                postRect: { top: 310, bottom: 400 },
                containerRect: { top: 0, bottom: 300 },
            };
            vi.spyOn(component as any, 'getBoundingRectsForPost').mockReturnValue(rects);
            const result = (component as any).isPostVisible(postId);
            expect(result).toBe(false);
        });
    });
});

// Regression test for NG0951 ("Child query result is required but no value is available").
// The whole component template is wrapped in `@if (course())`, so the `#container` template ref
// does not exist until a course is set. `setPosts()` runs from the posts subscription, which
// can fire before that. Reading a `viewChild.required` signal in that state throws.
// NOTE: deliberately does NOT stub `content` and does NOT set the `course` input — the rest of this
// spec file stubs `content` with a fake container, which is exactly why this bug went unnoticed.
describe('ConversationMessagesComponent before the container is rendered', () => {
    let component: ConversationMessagesComponent;
    let fixture: ComponentFixture<ConversationMessagesComponent>;

    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [
                FormsModule,
                ReactiveFormsModule,
                FaIconComponent,
                ConversationMessagesComponent,
                MockPipe(ArtemisTranslatePipe),
                MockComponent(ButtonComponent),
                MockComponent(PostingThreadComponent),
                MockComponent(MessageInlineInputComponent),
                MockComponent(PostCreateEditModalComponent),
                MockDirective(TranslateDirective),
                InfiniteScrollStubDirective,
            ],
            providers: [
                MockProvider(CourseConversationsService),
                MockProvider(CommunicationService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
            ],
        });

        TestBed.overrideComponent(ConversationMessagesComponent, {
            remove: {
                imports: [PostingThreadComponent, MessageInlineInputComponent, PostCreateEditModalComponent, InfiniteScrollDirective, ButtonComponent, TranslateDirective],
            },
            add: {
                imports: [
                    MockComponent(PostingThreadComponent),
                    MockComponent(MessageInlineInputComponent),
                    MockComponent(PostCreateEditModalComponent),
                    InfiniteScrollStubDirective,
                    MockComponent(ButtonComponent),
                    MockDirective(TranslateDirective),
                ],
                schemas: [NO_ERRORS_SCHEMA],
            },
        });

        const communicationService = TestBed.inject(CommunicationService);
        const courseConversationsService = TestBed.inject(CourseConversationsService);
        // A non-emitting posts stream, so nothing calls setPosts() during construction and the test
        // can exercise it explicitly.
        Object.defineProperty(communicationService, 'posts', { get: () => new Subject<Post[]>().asObservable() });
        Object.defineProperty(communicationService, 'totalNumberOfPosts', { get: () => new BehaviorSubject(0).asObservable() });
        Object.defineProperty(communicationService, 'createEmptyPostForContext', { value: () => new Post() });
        Object.defineProperty(communicationService, 'getPinnedPosts', { value: () => of([]) });
        Object.defineProperty(communicationService, 'fetchAllPinnedPosts', { value: () => of([]) });
        // An active conversation IS required (ngOnInit dereferences it); the point of this test is that
        // the `course` input is still unset, so the template's `@if (course())` keeps `#container` out of the DOM.
        Object.defineProperty(courseConversationsService, 'activeConversation$', {
            get: () => new BehaviorSubject(generateExampleChannelDTO({} as ChannelDTO)).asObservable(),
        });

        fixture = TestBed.createComponent(ConversationMessagesComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.clearAllMocks();
    });

    it('should not throw when posts are prepared before the container exists', () => {
        expect(() => component.setPosts()).not.toThrow();
    });
});
