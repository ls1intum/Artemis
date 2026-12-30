import { PostPageRequestState } from 'app/communication/course-conversations-components/post-page-request-state';
import { AfterViewInit, Component, ElementRef, OnDestroy, OnInit, ViewEncapsulation, inject, input, output, signal, viewChild, viewChildren } from '@angular/core';
import { faChevronLeft } from '@fortawesome/free-solid-svg-icons/faChevronLeft';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faEnvelope } from '@fortawesome/free-solid-svg-icons/faEnvelope';
import { faFilter } from '@fortawesome/free-solid-svg-icons/faFilter';
import { faLongArrowAltDown } from '@fortawesome/free-solid-svg-icons/faLongArrowAltDown';
import { faLongArrowAltUp } from '@fortawesome/free-solid-svg-icons/faLongArrowAltUp';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { FormBuilder, FormGroup, FormsModule, ReactiveFormsModule } from '@angular/forms';
import { Subject, takeUntil } from 'rxjs';
import { toObservable } from '@angular/core/rxjs-interop';
import { Course } from 'app/course/shared/entities/course.model';
import { getAsChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { Post } from 'app/communication/shared/entities/post.model';
import { CommunicationService } from 'app/communication/service/communication.service';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { PostContextFilter } from 'app/communication/communication.util';
import { PostSortCriterion } from 'app/openapi/model/post-sort-criterion';
import { SortingOrder } from 'app/openapi/model/sorting-order';
import { ConversationDTO } from 'app/communication/shared/entities/conversation/conversation.model';
import { CourseSidebarService } from 'app/course/overview/services/course-sidebar.service';
import { NgClass } from '@angular/common';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { InfiniteScrollDirective } from 'app/shared-ui/infinite-scroll/infinite-scroll.directive';
import { PostingThreadComponent } from 'app/communication/posting-thread/posting-thread.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { Posting } from 'app/communication/shared/entities/posting.model';
import { UserPublicInfoDTO } from 'app/account/user/user.model';

@Component({
    selector: 'jhi-course-wide-search',
    templateUrl: './course-wide-search.component.html',
    styleUrls: ['./course-wide-search.component.css'],
    encapsulation: ViewEncapsulation.None,
    imports: [
        NgClass,
        TranslateDirective,
        FaIconComponent,
        FormsModule,
        ReactiveFormsModule,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiTooltipDirective,
        InfiniteScrollDirective,
        PostingThreadComponent,
        ArtemisTranslatePipe,
    ],
})
export class CourseWideSearchComponent implements OnInit, AfterViewInit, OnDestroy {
    private courseSidebarService = inject(CourseSidebarService);
    private communicationService = inject(CommunicationService);
    private courseConversationsService = inject(CourseConversationsService);
    private formBuilder = inject(FormBuilder);

    courseWideSearchConfig = input.required<CourseWideSearchConfig>();

    readonly messages = viewChildren<ElementRef>('postingThread');
    readonly messages$ = toObservable(this.messages);
    readonly content = viewChild<ElementRef>('container');
    private readonly resultContent = viewChild<ElementRef<HTMLElement>>('resultContent');

    readonly openThread = output<Post>();

    course?: Course;
    currentPostContextFilter?: PostContextFilter;
    readonly isAtLeastTutor = signal(false);

    readonly faPlus = faPlus;
    readonly faFilter = faFilter;
    readonly faLongArrowAltUp = faLongArrowAltUp;
    readonly faLongArrowAltDown = faLongArrowAltDown;
    readonly faTimes = faTimes;
    readonly faEnvelope = faEnvelope;
    readonly faCircleNotch = faCircleNotch;
    readonly faChevronLeft = faChevronLeft;

    readonly SortingOrder = SortingOrder;
    readonly onNavigateToPost = output<Posting>();
    // The list shows the oldest message of a page at the top and starts at its end, so the newest page is requested first.
    readonly sortingOrder = signal<SortingOrder>(SortingOrder.Descending);

    private ngUnsubscribe = new Subject<void>();
    readonly isFetchingPosts = signal(true);
    readonly totalNumberOfPosts = signal(0);
    readonly posts = signal<Post[]>([]);
    /** Ids of the conversations of the user, undefined until they have been loaded. */
    private allConversationIds: number[] | undefined = undefined;
    /** Whether a fetch waits for the conversations of the user, because the server needs at least one conversation id. */
    private fetchAwaitsConversations = false;
    private readonly postPageRequest = new PostPageRequestState();
    private initialScrollPositioned = false;
    private scrollFrame: number | undefined;
    private resizeObserver?: ResizeObserver;
    // The list starts at its end, but images load after that and push the newest messages out of view, so the end is held
    // until the user scrolls themselves.
    private holdsEnd = false;
    private readonly scrollInputEvents = ['wheel', 'touchmove', 'pointerdown', 'keydown'] as const;
    /** Release the end for scrolling input, leaving ordinary message interaction and editing alone. */
    private readonly releaseEnd = (event: Event) => {
        if (event.defaultPrevented) return;
        if (event.type === 'keydown') {
            const key = (event as KeyboardEvent).key;
            const target = event.target instanceof HTMLElement ? event.target : undefined;
            if (
                !['ArrowUp', 'ArrowDown', 'PageUp', 'PageDown', 'Home', 'End', ' '].includes(key) ||
                target?.closest('input, textarea, select, [contenteditable]:not([contenteditable="false"])') ||
                (key === ' ' && target?.closest('button, [role="button"]'))
            ) {
                return;
            }
        } else if (event.type === 'pointerdown') {
            const container = this.content()?.nativeElement;
            if (!container || event.target !== container) return;
            const pointer = event as PointerEvent;
            const bounds = container.getBoundingClientRect();
            const contentLeft = bounds.left + container.clientLeft;
            const contentRight = contentLeft + container.clientWidth;
            const inScrollbar = pointer.clientX >= bounds.left && pointer.clientX < bounds.right && (pointer.clientX < contentLeft || pointer.clientX >= contentRight);
            if (pointer.button !== 0 || pointer.clientY < bounds.top || pointer.clientY >= bounds.bottom || !inScrollbar) return;
        } else if (event.type === 'wheel' && (event as WheelEvent).ctrlKey) {
            return;
        }
        this.holdsEnd = false;
        // Reader input establishes their own position even if the initial positioning frame has not run yet.
        this.initialScrollPositioned = true;
    };
    /** Keep the newest result visible through delayed layout changes until the reader takes over. */
    private readonly onContentLoaded = () => {
        if (this.holdsEnd && !this.isFetchingPosts() && this.postPageRequest.pendingScrollDistance === undefined) {
            this.scrollToBottomOfMessages();
        }
    };
    page = 1;

    formGroup!: FormGroup; // set in resetFormGroup() from ngOnInit()

    getAsChannel = getAsChannelDTO;

    ngOnInit() {
        this.subscribeToPosts();
        this.isAtLeastTutor.set(this.communicationService.currentUserIsAtLeastTutorInCourse());
        this.resetFormGroup();
        this.fetchPosts(true);
    }

    /** Observe content growth and reader input separately so layout changes preserve the initial end anchor. */
    ngAfterViewInit() {
        this.messages$.pipe(takeUntil(this.ngUnsubscribe)).subscribe(this.handleScrollOnNewMessage);
        const container = this.content()?.nativeElement;
        // load events do not bubble, so they are caught on their way down to the image
        container?.addEventListener('load', this.onContentLoaded, true);
        this.scrollInputEvents.forEach((eventName) => container?.addEventListener(eventName, this.releaseEnd, { passive: true }));
        const resultContent = this.resultContent()?.nativeElement;
        if (container && resultContent) {
            // Rows can grow after their first render, without an image load event. Keep the newest result visible
            // through those changes and viewport resizing until the reader deliberately scrolls away.
            this.resizeObserver = new ResizeObserver(this.onContentLoaded);
            this.resizeObserver.observe(container);
            this.resizeObserver.observe(resultContent);
        }
    }

    /** Invalidate pending results and remove layout observers, frames and input listeners owned by this view. */
    ngOnDestroy() {
        this.postPageRequest.invalidate();
        this.resizeObserver?.disconnect();
        if (this.scrollFrame !== undefined) window.cancelAnimationFrame(this.scrollFrame);
        const container = this.content()?.nativeElement;
        container?.removeEventListener('load', this.onContentLoaded, true);
        this.scrollInputEvents.forEach((eventName) => container?.removeEventListener(eventName, this.releaseEnd));
        this.ngUnsubscribe.next();
        this.ngUnsubscribe.complete();
    }

    openSidebar() {
        this.courseSidebarService.openSidebar();
    }

    private subscribeToPosts() {
        this.communicationService.posts.pipe(takeUntil(this.ngUnsubscribe)).subscribe((posts: Post[]) => {
            if (this.currentPostContextFilter?.filterToUnresolved) {
                // Filters the posts if the unresolved filter is active so that the post is removed from the list when it is resolved, but the post itself doesn't get closed.
                posts = posts.filter((post) => post.resolved === false);
            }
            this.setPosts(posts);
        });
        this.communicationService.totalNumberOfPosts.pipe(takeUntil(this.ngUnsubscribe)).subscribe((totalNumberOfPosts: number) => {
            this.totalNumberOfPosts.set(totalNumberOfPosts);
        });
        this.courseConversationsService.conversationsOfUser$.pipe(takeUntil(this.ngUnsubscribe)).subscribe((conversations: ConversationDTO[]) => {
            this.allConversationIds = conversations.map((conversation) => conversation.id!);
            if (this.fetchAwaitsConversations) {
                this.fetchPosts(true);
            }
        });
    }

    setPosts(posts: Post[]): void {
        this.posts.set(posts.slice().reverse());
    }

    /** Position the initial newest page; after reader input preserve its distance when older results are prepended. */
    handleScrollOnNewMessage = () => {
        if (this.isFetchingPosts() || this.posts().length === 0 || !this.content()) return;
        if (this.scrollFrame !== undefined) window.cancelAnimationFrame(this.scrollFrame);
        this.scrollFrame = requestAnimationFrame(() => {
            this.scrollFrame = undefined;
            const element = this.content()?.nativeElement;
            if (!element) return;
            // Initial positioning and an end the reader has not released take precedence over automatic prefetch.
            if (!this.initialScrollPositioned || this.holdsEnd) {
                this.postPageRequest.pendingScrollDistance = undefined;
                this.scrollToBottomOfMessages();
                this.holdsEnd = true;
            } else if (this.postPageRequest.pendingScrollDistance !== undefined) {
                element.scrollTop = element.scrollHeight - this.postPageRequest.pendingScrollDistance;
                this.postPageRequest.pendingScrollDistance = undefined;
            }
            this.initialScrollPositioned = true;
        });
    };

    scrollToBottomOfMessages() {
        if (!this.content()) return;
        this.content()!.nativeElement.scrollTop = this.content()!.nativeElement.scrollHeight;
    }

    fetchNextPage() {
        if (this.isFetchingPosts() || this.posts().length >= this.totalNumberOfPosts()) return;
        this.postPageRequest.preserveScrollOnNextPage = true;
        const previousPage = this.page;
        this.page += 1;
        this.fetchPosts(false, previousPage);
    }

    public fetchPosts(forceUpdate = false, previousPage = this.page) {
        this.refreshConversationPostContextFilter();
        this.fetchAwaitsConversations = false;
        if (this.currentPostContextFilter && this.currentPostContextFilter.conversationIds?.length === 0) {
            this.postPageRequest.invalidate();
            // A search that is still pending must not publish its messages over this state either.
            this.communicationService.resetCachedPosts();
            if (this.allConversationIds === undefined) {
                // Keep loading until the conversations of the user arrive, then fetch with their ids.
                this.isFetchingPosts.set(true);
                this.fetchAwaitsConversations = true;
            } else {
                // A user without conversations has no messages to search.
                this.setPosts([]);
                this.totalNumberOfPosts.set(0);
                this.isFetchingPosts.set(false);
            }
            return;
        }
        if (this.currentPostContextFilter) {
            this.isFetchingPosts.set(true);
            this.communicationService.getFilteredPosts(
                this.currentPostContextFilter,
                forceUpdate,
                undefined,
                this.postPageRequest.callbacks(
                    () => this.content()?.nativeElement,
                    (applied) => {
                        this.isFetchingPosts.set(false);
                        if (!applied) {
                            this.page = previousPage;
                        }
                        if (applied) {
                            this.handleScrollOnNewMessage();
                        }
                    },
                ),
            );
        }
    }

    private refreshConversationPostContextFilter(): void {
        const searchConfig = this.courseWideSearchConfig();

        if (!searchConfig) return;

        let conversationIds = searchConfig.selectedConversations?.map((conversation) => conversation.id!);
        if (!conversationIds || conversationIds.length === 0) {
            conversationIds = this.allConversationIds ?? [];
        }

        this.currentPostContextFilter = {
            courseId: this.course?.id,
            searchText: searchConfig.searchTerm ? searchConfig.searchTerm.trim() : undefined,
            authorIds: searchConfig.selectedAuthors?.map((author) => author.id!),
            conversationIds: conversationIds,
            postSortCriterion: PostSortCriterion.CreationDate,
            filterToCourseWide: searchConfig.filterToCourseWide,
            filterToUnresolved: searchConfig.filterToUnresolved,
            filterToAnsweredOrReacted: searchConfig.filterToAnsweredOrReacted,
            filterToUnverifiedIris: this.isAtLeastTutor() && searchConfig.filterToUnverifiedIris,
            sortingOrder: searchConfig.sortingOrder,
            pagingEnabled: true,
            page: this.page - 1,
            pageSize: 50,
        };
    }

    postsTrackByFn = (index: number, post: Post): number => post.id!;

    setPostForThread(post: Post) {
        this.openThread.emit(post);
    }

    onSearch() {
        if (this.scrollFrame !== undefined) window.cancelAnimationFrame(this.scrollFrame);
        this.scrollFrame = undefined;
        this.page = 1;
        this.initialScrollPositioned = false;
        this.postPageRequest.pendingScrollDistance = undefined;
        this.postPageRequest.preserveScrollOnNextPage = false;
        this.fetchPosts(true);
    }

    /**
     * Monitor the search config for changes to selected conversations
     */
    onSearchConfigSelectionChange(): void {
        const config = this.courseWideSearchConfig();
        if (!config) return;

        const hasSelectedConversations = config.selectedConversations?.length > 0;

        const filterToCourseWideControl = this.formGroup?.get('filterToCourseWide');
        if (filterToCourseWideControl) {
            if (hasSelectedConversations) {
                // When conversations are selected, disable the courseWide checkbox and set to false
                filterToCourseWideControl.setValue(false);
                filterToCourseWideControl.disable();
            } else {
                filterToCourseWideControl.enable();
            }

            config.filterToCourseWide = filterToCourseWideControl.value;
        }
    }

    resetFormGroup(): void {
        this.formGroup = this.formBuilder.group({
            filterToCourseWide: false,
            filterToUnresolved: false,
            filterToAnsweredOrReacted: false,
            filterToUnverifiedIris: false,
        });
    }

    onChangeSortDir(): void {
        this.sortingOrder.update((order) => (order === SortingOrder.Descending ? SortingOrder.Ascending : SortingOrder.Descending));
        this.onSelectContext();
    }

    onSelectContext(): void {
        const searchConfig = this.courseWideSearchConfig();
        if (!searchConfig) return;
        searchConfig.filterToCourseWide = this.formGroup.get('filterToCourseWide')?.value;
        searchConfig.filterToUnresolved = this.formGroup.get('filterToUnresolved')?.value;
        searchConfig.filterToAnsweredOrReacted = this.formGroup.get('filterToAnsweredOrReacted')?.value;
        searchConfig.filterToUnverifiedIris = this.isAtLeastTutor() && this.formGroup.get('filterToUnverifiedIris')?.value;
        searchConfig.sortingOrder = this.sortingOrder();
        this.onSearch();
    }

    protected onTriggerNavigateToPost(post: Posting) {
        this.onNavigateToPost.emit(post);
    }
}

export class CourseWideSearchConfig {
    searchTerm = '';
    selectedConversations: ConversationDTO[] = [];
    selectedAuthors: UserPublicInfoDTO[] = [];
    filterToCourseWide = false;
    filterToUnresolved = false;
    filterToAnsweredOrReacted = false;
    filterToUnverifiedIris = false;
    sortingOrder: SortingOrder = SortingOrder.Descending;
}
