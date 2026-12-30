import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { OverlayModule } from '@angular/cdk/overlay';
import { DOCUMENT } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { DebugElement, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, RouterState, provideRouter } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateService } from '@ngx-translate/core';
import { ConversationService } from 'app/communication/conversations/service/conversation.service';
import { OneToOneChatService } from 'app/communication/conversations/service/one-to-one-chat.service';
import { CourseWideSearchConfig } from 'app/communication/course-conversations-components/course-wide-search/course-wide-search.component';
import { PageType } from 'app/communication/communication.util';
import { DisplayPriority } from 'app/openapi/model/display-priority';
import { SortingOrder } from 'app/openapi/model/sorting-order';
import { PostComponent } from 'app/communication/post/post.component';
import { ForwardedMessageComponent } from 'app/communication/forwarded-message/forwarded-message.component';
import { PostingContentComponent } from 'app/communication/posting-content/posting-content.components';
import { AnswerPostCreateEditModalComponent } from 'app/communication/posting-create-edit-modal/answer-post-create-edit-modal/answer-post-create-edit-modal.component';
import { PostingFooterComponent } from 'app/communication/posting-footer/posting-footer.component';
import { PostingHeaderComponent } from 'app/communication/posting-header/posting-header.component';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { CommunicationService } from 'app/communication/service/communication.service';
import { AnswerPost } from 'app/communication/shared/entities/answer-post.model';
import { OneToOneChatDTO } from 'app/communication/shared/entities/conversation/one-to-one-chat.model';
import { Post } from 'app/communication/shared/entities/post.model';
import { Posting } from 'app/communication/shared/entities/posting.model';
import { PostingType } from 'app/openapi/model/posting-type';
import { AccountService } from 'app/core/auth/account.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { of } from 'rxjs';
import { MockQueryParamsDirective, MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockConversationService } from 'test/helpers/mocks/service/mock-conversation.service';
import { MockCourseConversationsService } from 'test/helpers/mocks/service/mock-course-conversations.service';
import { MockCommunicationService } from 'test/helpers/mocks/service/mock-communication.service';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import {
    communicationChannel,
    communicationCourse,
    communicationPostExerciseUser1,
    communicationPostLectureUser1,
    communicationUser1,
    post,
    sortedAnswerArray,
    unsortedAnswerArray,
} from 'test/helpers/sample/communication-sample-data';
import { getElement } from 'test/helpers/utils/general-test.utils';

describe('PostComponent', () => {
    let component: PostComponent;
    let fixture: ComponentFixture<PostComponent>;
    let debugElement: DebugElement;
    let communicationService: CommunicationService;
    let communicationServiceGetLinkSpy: ReturnType<typeof vi.spyOn>;
    let communicationServiceGetQueryParamsSpy: ReturnType<typeof vi.spyOn>;
    let communicationServiceGetPageTypeStub: ReturnType<typeof vi.spyOn>;
    let router: MockRouter;
    let mainContainer: HTMLElement;
    let searchConfig: CourseWideSearchConfig;

    beforeEach(async () => {
        mainContainer = document.createElement('div');
        mainContainer.classList.add('posting-infinite-scroll-container');
        document.body.appendChild(mainContainer);

        searchConfig = {
            searchTerm: '',
            selectedConversations: [],
            selectedAuthors: [],
            filterToCourseWide: false,
            filterToUnresolved: false,
            filterToAnsweredOrReacted: false,
            filterToUnverifiedIris: false,
            sortingOrder: SortingOrder.Ascending,
        };

        await TestBed.configureTestingModule({
            imports: [
                OverlayModule,
                PostComponent,
                FaIconComponent, // we want to test the type of rendered icons, therefore we cannot mock the component
                MockDirective(MarkdownDirective),
                PostingHeaderComponent,
                MockComponent(PostingContentComponent),
                PostingFooterComponent,
                AnswerPostCreateEditModalComponent,
                MockRouterLinkDirective,
                MockQueryParamsDirective,
                ArtemisDatePipe,
                ArtemisTranslatePipe,
                MockDirective(TranslateDirective),
            ],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                provideRouter([]),
                { provide: CommunicationService, useClass: MockCommunicationService },
                { provide: Router, useClass: MockRouter },
                { provide: DOCUMENT, useValue: document },
                MockProvider(OneToOneChatService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                { provide: ConversationService, useClass: MockConversationService },
                { provide: CourseConversationsService, useClass: MockCourseConversationsService },
                { provide: TumAetUiDialogService, useValue: { open: vi.fn() } },
            ],
        }).overrideComponent(PostComponent, {
            remove: { imports: [PostingContentComponent] },
            add: { imports: [MockComponent(PostingContentComponent)] },
        });

        fixture = TestBed.createComponent(PostComponent);
        communicationService = TestBed.inject(CommunicationService);
        communicationService.setCourse(communicationCourse);

        component = fixture.componentInstance;
        debugElement = fixture.debugElement;
        communicationServiceGetPageTypeStub = vi.spyOn(communicationService, 'getPageType');
        router = TestBed.inject<MockRouter>(Router as any);
        const mockRouterState = {
            snapshot: {
                root: { firstChild: {}, data: {} },
            },
        } as RouterState;
        router.setRouterState(mockRouterState);
        global.ResizeObserver = MockResizeObserver;
    });

    afterEach(() => {
        // Clear any active timers to prevent test leaks
        if (component.deleteTimer) {
            clearTimeout(component.deleteTimer);
        }
        if (component.deleteInterval) {
            clearInterval(component.deleteInterval);
        }
        vi.restoreAllMocks();
    });

    it('should sort answers', () => {
        component.posting.set(post);
        component.posting()!.answers = unsortedAnswerArray;
        component.sortAnswerPosts();
        expect(component.sortedAnswerPosts()).toEqual(sortedAnswerArray);
    });

    it('should not sort empty array of answers', () => {
        component.posting.set(post);
        component.posting()!.answers = unsortedAnswerArray;
        component.posting()!.answers = undefined;
        component.sortAnswerPosts();
        expect(component.sortedAnswerPosts()).toEqual([]);
    });

    it('should set router link and query params', () => {
        communicationServiceGetLinkSpy = vi.spyOn(communicationService, 'getLinkForPost');
        communicationServiceGetQueryParamsSpy = vi.spyOn(communicationService, 'getQueryParamsForPost');

        component.posting.set(communicationPostExerciseUser1);
        fixture.detectChanges();

        expect(communicationServiceGetLinkSpy).toHaveBeenCalled();
        expect(communicationServiceGetQueryParamsSpy).toHaveBeenCalledWith(expect.objectContaining({ id: communicationPostExerciseUser1.id }));
        expect(component.routerLink).toEqual(['/courses', communicationPostExerciseUser1.conversation?.course?.id, 'discussion']);
        expect(component.queryParams).toEqual({ searchText: '#' + communicationPostExerciseUser1.id });
    });

    it('should initialize post without context information when shown in page section', () => {
        communicationServiceGetPageTypeStub.mockReturnValue(PageType.PAGE_SECTION);
        component.posting.set(communicationPostLectureUser1);
        component.ngOnInit();
        fixture.changeDetectorRef.detectChanges();
        const contextLink = getElement(fixture.debugElement, 'a.linked-context-information');
        expect(contextLink).toBeNull();
        component.posting.set(communicationPostExerciseUser1);
        fixture.detectChanges();
        fixture.changeDetectorRef.detectChanges();
        const context = getElement(fixture.debugElement, 'span.context-information');
        expect(context).toBeNull();
    });

    it('should contain the posting content', () => {
        component.posting.set(communicationPostExerciseUser1);
        fixture.changeDetectorRef.detectChanges();

        const header = getElement(debugElement, 'jhi-posting-content');
        expect(header).not.toBeNull();
    });

    it('should contain a post footer', () => {
        const footer = getElement(debugElement, 'jhi-posting-footer');
        expect(footer).not.toBeNull();
    });

    it('should have correct content and title', () => {
        component.posting.set(communicationPostExerciseUser1);
        component.ngOnInit();
        expect(component.content).toBe(communicationPostExerciseUser1.content);
        expect(component.posting()!.title).toBe(communicationPostExerciseUser1.title);
    });

    it('should open create answer post modal', () => {
        component.posting.set(communicationPostExerciseUser1);
        component.ngOnInit();
        fixture.changeDetectorRef.detectChanges();
        // @ts-ignore
        const postFooterOpenCreateAnswerPostModal = vi.spyOn(component.postFooterComponent(), 'openCreateAnswerPostModal');
        component.openCreateAnswerPostModal();
        expect(postFooterOpenCreateAnswerPostModal).toHaveBeenCalledOnce();
    });

    it('should close create answer post modal', () => {
        component.posting.set(communicationPostExerciseUser1);
        component.ngOnInit();
        fixture.changeDetectorRef.detectChanges();
        // @ts-ignore
        const postFooterOpenCreateAnswerPostModal = vi.spyOn(component.postFooterComponent(), 'closeCreateAnswerPostModal');
        component.closeCreateAnswerPostModal();
        expect(postFooterOpenCreateAnswerPostModal).toHaveBeenCalledOnce();
    });

    it('should create or navigate to oneToOneChat when not on messaging page', () => {
        const navigateSpy = vi.spyOn(router, 'navigate');
        const oneToOneChatService = TestBed.inject(OneToOneChatService);
        const createChatSpy = vi.spyOn(oneToOneChatService, 'create').mockReturnValue(of({ id: 1 } as OneToOneChatDTO));

        component.onUserReferenceClicked(communicationUser1.login!);

        expect(navigateSpy).toHaveBeenCalledWith(['courses', communicationCourse.id, 'communication'], {
            queryParams: {
                conversationId: 1,
            },
        });
        expect(createChatSpy).toHaveBeenCalledWith(communicationCourse.id, communicationUser1.login!);
    });

    it('should create or navigate to oneToOneChat when on messaging page', () => {
        const courseConversationsService = TestBed.inject(CourseConversationsService);
        const createOneToOneChatSpy = vi.fn().mockReturnValue(of({ id: 1 } as OneToOneChatDTO));
        Object.defineProperty(courseConversationsService, 'createOneToOneChat', { value: createOneToOneChatSpy });
        fixture.componentRef.setInput('isCommunicationPage', true);

        component.onUserReferenceClicked(communicationUser1.login!);

        expect(createOneToOneChatSpy).toHaveBeenCalledWith(communicationUser1.login!);
    });

    it('should navigate to channel when not on messaging page', () => {
        const navigateSpy = vi.spyOn(router, 'navigate');

        component.onChannelReferenceClicked(communicationChannel.id!);

        expect(navigateSpy).toHaveBeenCalledWith(['courses', communicationCourse.id, 'communication'], {
            queryParams: {
                conversationId: communicationChannel.id!,
            },
        });
    });

    it('should navigate to channel when on messaging page', () => {
        const courseConversationsService = TestBed.inject(CourseConversationsService);
        const setActiveConversationSpy = vi.fn();
        Object.defineProperty(courseConversationsService, 'setActiveConversation', { value: setActiveConversationSpy });
        fixture.componentRef.setInput('isCommunicationPage', true);

        component.onChannelReferenceClicked(communicationChannel.id!);

        expect(setActiveConversationSpy).toHaveBeenCalledWith(communicationChannel.id!);
    });

    it('should set isDeleted to true', () => {
        component.onDeleteEvent(true);
        expect(component.isDeleted).toBe(true);
    });

    it('should clear existing timers and intervals', () => {
        const clearTimeoutSpy = vi.spyOn(global, 'clearTimeout');
        const clearIntervalSpy = vi.spyOn(global, 'clearInterval');

        component.deleteTimer = setTimeout(() => {}, 1000);
        component.deleteInterval = setInterval(() => {}, 1000);
        component.onDeleteEvent(true);

        expect(clearIntervalSpy).toHaveBeenCalledOnce();
        expect(clearTimeoutSpy).toHaveBeenCalledOnce();
    });

    it('should clear existing timers and intervals on destroy', () => {
        const clearTimeoutSpy = vi.spyOn(global, 'clearTimeout');
        const clearIntervalSpy = vi.spyOn(global, 'clearInterval');

        component.deleteTimer = setTimeout(() => {}, 1000);
        component.deleteInterval = setInterval(() => {}, 1000);
        component.ngOnDestroy();

        expect(clearIntervalSpy).toHaveBeenCalledOnce();
        expect(clearTimeoutSpy).toHaveBeenCalledOnce();
    });

    it('should set deleteTimer and deleteInterval when isDelete is true', () => {
        component.onDeleteEvent(true);

        expect(component.deleteTimer).toBeDefined();
        expect(component.deleteInterval).toBeDefined();
        expect(component.deleteTimerInSeconds()).toBe(component.timeToDeleteInSeconds);
    });

    it('should not set timers when isDelete is false', () => {
        component.onDeleteEvent(false);

        expect(component.deleteTimer).toBeUndefined();
        expect(component.deleteInterval).toBeUndefined();
    });

    it('should return true if the post is pinned', () => {
        component.posting.set({ ...post, displayPriority: DisplayPriority.Pinned });
        expect(component.isPinned()).toBe(true);
    });

    it('should return false if the post is not pinned', () => {
        component.posting.set({ ...post, displayPriority: DisplayPriority.None });
        expect(component.isPinned()).toBe(false);
    });

    it('should close previous dropdown when another is opened', () => {
        const previousComponent = {
            showDropdown: signal(true),
            enableBodyScroll: vi.fn(),
        } as any as PostComponent;

        PostComponent.activeDropdownPost = previousComponent;

        const target = fixture.nativeElement;
        const event = new MouseEvent('contextmenu', { clientX: 100, clientY: 200 });
        Object.defineProperty(event, 'target', { value: target });
        component.onRightClick(event);

        expect(previousComponent.showDropdown()).toBe(false);
        expect(previousComponent.enableBodyScroll).toHaveBeenCalled();
        expect(PostComponent.activeDropdownPost).toBe(component);
        expect(component.showDropdown()).toBe(true);
    });

    it('should disable body scroll', () => {
        const setStyleSpy = vi.spyOn(component.renderer, 'setStyle');
        (component as any).disableBodyScroll();
        expect(setStyleSpy).toHaveBeenCalledWith(expect.objectContaining({ className: 'posting-infinite-scroll-container' }), 'overflow', 'hidden');
    });

    it('should enable body scroll', () => {
        const setStyleSpy = vi.spyOn(component.renderer, 'setStyle');
        (component as any).enableBodyScroll();
        expect(setStyleSpy).toHaveBeenCalledWith(expect.objectContaining({ className: 'posting-infinite-scroll-container' }), 'overflow-y', 'auto');
    });

    it('should handle click outside and hide dropdown', () => {
        component.showDropdown.set(true);
        const enableBodyScrollSpy = vi.spyOn(component, 'enableBodyScroll' as any);
        component.onClickOutside();
        expect(component.showDropdown()).toBe(false);
        expect(enableBodyScrollSpy).toHaveBeenCalled();
    });

    it('should handle onRightClick correctly based on cursor style', () => {
        const testCases = [
            {
                cursor: 'pointer',
                preventDefaultCalled: false,
                showDropdown: false,
                dropdownPosition: { x: 0, y: 0 },
            },
            {
                cursor: 'default',
                preventDefaultCalled: true,
                showDropdown: true,
                dropdownPosition: { x: 100, y: 200 },
            },
        ];

        testCases.forEach(({ cursor, preventDefaultCalled, showDropdown, dropdownPosition }) => {
            const event = new MouseEvent('contextmenu', { clientX: 100, clientY: 200 });

            const targetElement = document.createElement('div');
            Object.defineProperty(event, 'target', { value: targetElement });

            vi.spyOn(window, 'getComputedStyle').mockReturnValue({
                cursor,
            } as CSSStyleDeclaration);

            const preventDefaultSpy = vi.spyOn(event, 'preventDefault');

            component.onRightClick(event);

            expect(preventDefaultSpy).toHaveBeenCalledTimes(preventDefaultCalled ? 1 : 0);
            expect(component.showDropdown()).toBe(showDropdown);
            expect(component.dropdownPosition()).toEqual(dropdownPosition);

            vi.restoreAllMocks();
        });
    });

    it('should display forwardMessage button and invoke forwardMessage function when clicked', () => {
        const forwardMessageSpy = vi.spyOn(component, 'forwardMessage');
        component.showDropdown.set(true);
        component.posting.set(post);
        fixture.changeDetectorRef.detectChanges();

        const forwardButton = debugElement.query(By.css('[data-testid="posting-menu-forward"]'));
        expect(forwardButton).not.toBeNull();

        forwardButton.nativeElement.click();
        expect(forwardMessageSpy).toHaveBeenCalled();
    });

    it('should cast the post to Post on change', () => {
        const mockPost: Posting = {
            id: 1,
            author: {
                id: 1,
                name: 'Test Author',
                internal: false,
            },
            content: 'Test Content',
            postingType: PostingType.Post,
        };
        // @ts-ignore method is private
        const spy = vi.spyOn(component, 'assignPostingToPost');
        component.posting.set(mockPost);
        fixture.changeDetectorRef.detectChanges();

        expect(component.posting()).toBeInstanceOf(Post);
        expect(spy).toHaveBeenCalled();
    });

    it('should display post-time span when isConsecutive() returns true', () => {
        const fixedDate = dayjs('2024-12-06T23:39:27.080Z');
        component.posting.set({ ...communicationPostExerciseUser1, creationDate: fixedDate });

        vi.spyOn(component, 'isConsecutive').mockReturnValue(true);
        fixture.changeDetectorRef.detectChanges();

        const postTimeDebugElement = debugElement.query(By.css('span.post-time'));
        const postTimeElement = postTimeDebugElement.nativeElement as HTMLElement;

        expect(postTimeDebugElement).toBeTruthy();

        const expectedTime = dayjs(fixedDate).format('HH:mm');
        expect(postTimeElement.textContent?.trim()).toBe(expectedTime);
    });

    it('should not display post-time span when isConsecutive() returns false', () => {
        const fixedDate = dayjs('2024-12-06T23:39:27.080Z');
        component.posting.set({ ...communicationPostExerciseUser1, creationDate: fixedDate });

        vi.spyOn(component, 'isConsecutive').mockReturnValue(false);
        fixture.changeDetectorRef.detectChanges();

        const postTimeElement = debugElement.query(By.css('span.post-time'));
        expect(postTimeElement).toBeFalsy();
    });

    it.each(['forwardedPosts', 'forwardedAnswerPosts'])('should show %s received after initialization', (inputName) => {
        component.posting.set(communicationPostExerciseUser1);
        fixture.detectChanges();
        expect(debugElement.query(By.directive(ForwardedMessageComponent))).toBeNull();
        const original = { id: 11, content: 'Asynchronously loaded original message' };

        fixture.componentRef.setInput(inputName, [original]);
        fixture.detectChanges();

        expect(component.originalPostDetails()).toBe(original);
        expect(debugElement.query(By.directive(ForwardedMessageComponent))).not.toBeNull();
    });

    it.each(['forwardedPosts', 'forwardedAnswerPosts'])('should show a deleted placeholder for %s', (inputName) => {
        component.posting.set(communicationPostExerciseUser1);
        fixture.componentRef.setInput(inputName, [undefined]);
        fixture.detectChanges();

        const forwardedMessage = debugElement.query(By.directive(ForwardedMessageComponent));
        expect(forwardedMessage).not.toBeNull();
        expect(forwardedMessage.componentInstance.isSourceUnavailable()).toBe(true);
    });

    it('should display the selected answer when an unused forwarded post is deleted', () => {
        const answer = { id: 33, content: 'Available forwarded answer' } as AnswerPost;
        component.posting.set(communicationPostExerciseUser1);
        fixture.componentRef.setInput('forwardedPosts', [undefined]);
        fixture.componentRef.setInput('forwardedAnswerPosts', [answer]);
        fixture.detectChanges();

        expect(component.originalPostDetails()).toBe(answer);
        expect(component.hasUnavailableForwardedSource()).toBe(false);
        const forwardedMessage = debugElement.query(By.directive(ForwardedMessageComponent)).componentInstance as ForwardedMessageComponent;
        expect(forwardedMessage.originalPostDetails()).toBe(answer);
        expect(forwardedMessage.isSourceUnavailable()).toBe(false);
    });

    it('should keep deletion state aligned when switching from a deleted answer to an available post', () => {
        const post = { id: 11, content: 'Available forwarded post' } as Post;
        component.posting.set(communicationPostExerciseUser1);
        fixture.componentRef.setInput('forwardedPosts', [post]);
        fixture.componentRef.setInput('forwardedAnswerPosts', [undefined]);
        fixture.detectChanges();

        expect(component.originalPostDetails()).toBeUndefined();
        expect(component.hasUnavailableForwardedSource()).toBe(true);
        let forwardedMessage = debugElement.query(By.directive(ForwardedMessageComponent)).componentInstance as ForwardedMessageComponent;
        expect(forwardedMessage.isSourceUnavailable()).toBe(true);

        fixture.componentRef.setInput('forwardedAnswerPosts', []);
        fixture.detectChanges();

        expect(component.originalPostDetails()).toBe(post);
        expect(component.hasUnavailableForwardedSource()).toBe(false);
        forwardedMessage = debugElement.query(By.directive(ForwardedMessageComponent)).componentInstance as ForwardedMessageComponent;
        expect(forwardedMessage.originalPostDetails()).toBe(post);
        expect(forwardedMessage.isSourceUnavailable()).toBe(false);
    });

    it('should clear the forwarded preview when the original is removed', () => {
        component.posting.set(communicationPostExerciseUser1);
        fixture.componentRef.setInput('forwardedPosts', [{ id: 11, content: 'Original message' }]);
        fixture.detectChanges();
        expect(component.originalPostDetails()).toBeDefined();

        fixture.componentRef.setInput('forwardedPosts', []);
        fixture.detectChanges();

        expect(component.originalPostDetails()).toBeUndefined();
        expect(debugElement.query(By.directive(ForwardedMessageComponent))).toBeNull();
    });

    it.each(['post', 'answer'])('shows an inline placeholder for an unavailable forwarded %s', (sourceType) => {
        component.posting.set(communicationPostExerciseUser1);
        fixture.componentRef.setInput(sourceType === 'post' ? 'forwardedPosts' : 'forwardedAnswerPosts', [undefined]);
        fixture.detectChanges();
        const placeholder = fixture.nativeElement.querySelector('[data-testid="forwarded-message-unavailable"]');
        expect(placeholder).not.toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-forwarded-message button')).toBeNull();
    });

    it('updates a forwarded preview when its source becomes unavailable and returns', () => {
        component.posting.set(communicationPostExerciseUser1);
        fixture.componentRef.setInput('forwardedPosts', [{ id: 11, content: 'Original message' }]);
        fixture.detectChanges();
        expect(component.originalPostDetails()?.id).toBe(11);

        fixture.componentRef.setInput('forwardedPosts', [undefined]);
        fixture.detectChanges();
        expect(component.originalPostDetails()).toBeUndefined();
        expect(fixture.nativeElement.querySelector('[data-testid="forwarded-message-unavailable"]')).not.toBeNull();

        fixture.componentRef.setInput('forwardedPosts', [{ id: 12, content: 'Available again' }]);
        fixture.detectChanges();
        expect(component.originalPostDetails()?.id).toBe(12);
        expect(fixture.nativeElement.querySelector('[data-testid="forwarded-message-unavailable"]')).toBeNull();
    });

    it('should do nothing if both forwardedPosts and forwardedAnswerPosts are empty', () => {
        fixture.componentRef.setInput('forwardedPosts', []);
        fixture.componentRef.setInput('forwardedAnswerPosts', []);

        expect(component.originalPostDetails()).toBeUndefined();
    });

    it('should set originalPostDetails from first forwarded post if forwardedPosts is non-empty', () => {
        const forwardedPost1 = { id: 11, content: 'Forwarded Post 1' } as Post;
        const forwardedPost2 = { id: 22, content: 'Forwarded Post 2' } as Post;

        fixture.componentRef.setInput('forwardedPosts', [forwardedPost1, forwardedPost2]);
        fixture.componentRef.setInput('forwardedAnswerPosts', []);

        expect(component.originalPostDetails()).toEqual(forwardedPost1);
    });

    it('should set originalPostDetails from first forwarded answer if forwardedAnswerPosts is non-empty and forwardedPosts is empty', () => {
        const forwardedAnswer1 = { id: 33, content: 'Forwarded Answer 1' } as AnswerPost;
        const forwardedAnswer2 = { id: 44, content: 'Forwarded Answer 2' } as AnswerPost;

        fixture.componentRef.setInput('forwardedPosts', []);
        fixture.componentRef.setInput('forwardedAnswerPosts', [forwardedAnswer1, forwardedAnswer2]);

        expect(component.originalPostDetails()).toEqual(forwardedAnswer1);
    });

    it('should set originalPostDetails when a forwarded post is set', () => {
        const forwardedPost = { id: 77, content: 'Forwarded Post MarkCheck' } as Post;

        fixture.componentRef.setInput('forwardedPosts', [forwardedPost]);
        fixture.componentRef.setInput('forwardedAnswerPosts', []);

        expect(component.originalPostDetails()).toBe(forwardedPost);
    });

    it('should set originalPostDetails when a forwarded answer is set', () => {
        const forwardedAnswer = { id: 88, content: 'Forwarded Answer MarkCheck' } as AnswerPost;

        fixture.componentRef.setInput('forwardedPosts', []);
        fixture.componentRef.setInput('forwardedAnswerPosts', [forwardedAnswer]);

        expect(component.originalPostDetails()).toBe(forwardedAnswer);
    });

    it('should emit onNavigateToPost event when onTriggerNavigateToPost is called', () => {
        const spyOnNavigateToPost = vi.spyOn(component.onNavigateToPost, 'emit');
        const testPost = { id: 123, content: 'Test Content' } as Posting;

        (component as any).onTriggerNavigateToPost(testPost);

        expect(spyOnNavigateToPost).toHaveBeenCalledWith(testPost);
        expect(spyOnNavigateToPost).toHaveBeenCalledOnce();
    });

    it('should update showSearchResultInAnswersHint to true for search query matching answer content', () => {
        component.posting.set({ id: 123, content: 'Base Post', answers: [{ content: 'Answer' }] });
        fixture.componentRef.setInput('searchConfig', {
            searchTerm: 'answer',
            selectedConversations: [],
            selectedAuthors: [],
            filterToCourseWide: false,
            filterToUnresolved: false,
            filterToAnsweredOrReacted: false,
            filterToUnverifiedIris: false,
            sortingOrder: SortingOrder.Ascending,
        });
        component.showSearchResultInAnswersHint.set(false);
        fixture.detectChanges();

        expect(component.showSearchResultInAnswersHint()).toBe(true);
    });

    it('should update showSearchResultInAnswersHint to true for search query matching answer content and base post content', () => {
        component.posting.set({ id: 123, content: 'Base Post with answer', answers: [{ content: 'Answer' }] });
        searchConfig.searchTerm = 'answer';
        fixture.componentRef.setInput('searchConfig', searchConfig);
        component.showSearchResultInAnswersHint.set(false);
        fixture.detectChanges();

        expect(component.showSearchResultInAnswersHint()).toBe(true);
    });

    it('should update showSearchResultInAnswersHint to false for search query matching only base post content', () => {
        component.posting.set({ id: 123, content: 'Base Post', answers: [{ content: 'Answer' }] });
        searchConfig.searchTerm = 'base';
        fixture.componentRef.setInput('searchConfig', searchConfig);
        component.showSearchResultInAnswersHint.set(true);
        fixture.detectChanges();

        expect(component.showSearchResultInAnswersHint()).toBe(false);
    });

    it('should update showSearchResultInAnswersHint to false for empty search query', () => {
        component.posting.set({ id: 123, content: 'Base Post', answers: [{ content: 'Answer' }] });
        fixture.componentRef.setInput('searchConfig', searchConfig);
        component.showSearchResultInAnswersHint.set(true);
        fixture.detectChanges();

        expect(component.showSearchResultInAnswersHint()).toBe(false);
    });

    // update to true when selected author is in answers
    it('should update showSearchResultInAnswersHint to true for selected author in answers', () => {
        component.posting.set({ id: 123, content: 'Base Post', answers: [{ content: 'Answer', author: { id: 1, internal: true } }] });
        searchConfig.selectedAuthors = [{ id: 1 }];
        fixture.componentRef.setInput('searchConfig', searchConfig);
        component.showSearchResultInAnswersHint.set(true);
        fixture.detectChanges();

        expect(component.showSearchResultInAnswersHint()).toBe(true);
    });
});
