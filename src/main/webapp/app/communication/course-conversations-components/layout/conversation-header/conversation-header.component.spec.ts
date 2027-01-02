import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ChangeDetectorRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ConversationHeaderComponent } from 'app/communication/course-conversations-components/layout/conversation-header/conversation-header.component';
import { Location } from '@angular/common';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { MockComponent, MockPipe, MockProvider } from 'ng-mocks';
import { ChannelIconComponent } from 'app/communication/course-conversations-components/other/channel-icon/channel-icon.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { By } from '@angular/platform-browser';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AccountService } from 'app/core/auth/account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { Course } from 'app/course/shared/entities/course.model';
import { Channel } from 'app/openapi/model/channel';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { ConversationDTO } from 'app/communication/shared/entities/conversation/conversation.model';
import { generateExampleChannelDTO, generateExampleGroupChatDTO, generateOneToOneChatDTO } from 'test/helpers/sample/conversationExampleModels';
import { BehaviorSubject, EMPTY, Subject } from 'rxjs';
import { ChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { ChannelSubType } from 'app/openapi/model/channel-sub-type';
import { CourseLectureDetailsComponent } from 'app/lecture/overview/course-lectures/details/course-lecture-details.component';
import { CourseExerciseDetailsComponent } from 'app/course/overview/exercise-details/course-exercise-details.component';
import { ExamDetailComponent } from 'app/exam/manage/exams/detail/exam-detail.component';
import { CommunicationService } from 'app/communication/service/communication.service';
import { MockCommunicationService } from 'test/helpers/mocks/service/mock-communication.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { TranslateService } from '@ngx-translate/core';
import { provideRouter } from '@angular/router';
import { ProfilePictureComponent } from 'app/shared-ui/profile-picture/profile-picture.component';
import { MockCourseConversationsService } from 'test/helpers/mocks/service/mock-course-conversations.service';
import { ConversationService } from 'app/communication/conversations/service/conversation.service';
import { ConversationAddUsersDialogComponent } from 'app/communication/course-conversations-components/dialogs/conversation-add-users-dialog/conversation-add-users-dialog.component';
import {
    ConversationDetailDialogComponent,
    ConversationDetailTabs,
} from 'app/communication/course-conversations-components/dialogs/conversation-detail-dialog/conversation-detail-dialog.component';

const examples: ConversationDTO[] = [
    generateOneToOneChatDTO({}),
    generateExampleGroupChatDTO({}),
    generateExampleChannelDTO({} as ChannelDTO),
    generateExampleChannelDTO({ subType: ChannelSubType.Exercise, subTypeReferenceId: 1 } as ChannelDTO),
    generateExampleChannelDTO({ subType: ChannelSubType.Lecture, subTypeReferenceId: 1 } as ChannelDTO),
    generateExampleChannelDTO({ subType: ChannelSubType.Exam, subTypeReferenceId: 1 } as ChannelDTO),
];
examples.forEach((activeConversation) => {
    describe('ConversationHeaderComponent with' + +(activeConversation instanceof ChannelDTO ? activeConversation.subType + ' ' : '') + activeConversation.type, () => {
        let component: ConversationHeaderComponent;
        let fixture: ComponentFixture<ConversationHeaderComponent>;
        let courseConversationsService: CourseConversationsService;
        let location: Location;
        const course = { id: 1 } as any;
        const canAddUsers = vi.fn();

        beforeEach(async () => {
            vi.useFakeTimers();
            TestBed.configureTestingModule({
                imports: [MockComponent(ChannelIconComponent), MockComponent(ProfilePictureComponent), MockComponent(FaIconComponent), MockPipe(ArtemisTranslatePipe)],
                providers: [
                    provideRouter([
                        { path: 'courses/:courseId/lectures/:lectureId', component: CourseLectureDetailsComponent },
                        { path: 'courses/:courseId/exercises/:exerciseId', component: CourseExerciseDetailsComponent },
                        { path: 'courses/:courseId/exams/:examId', component: ExamDetailComponent },
                    ]),
                    MockProvider(TumAetUiDialogService),
                    MockProvider(ConversationService),
                    { provide: CommunicationService, useClass: MockCommunicationService },
                    { provide: TranslateService, useClass: MockTranslateService },
                    { provide: CourseConversationsService, useClass: MockCourseConversationsService },
                    LocalStorageService,
                ],
            });
        });

        beforeEach(() => {
            canAddUsers.mockReturnValue(true);
            courseConversationsService = TestBed.inject(CourseConversationsService);
            Object.defineProperty(courseConversationsService, 'course', { get: () => course });
            Object.defineProperty(courseConversationsService, 'activeConversation$', { get: () => new BehaviorSubject(activeConversation).asObservable() });
            Object.defineProperty(courseConversationsService, 'forceRefresh', { value: () => EMPTY });

            location = TestBed.inject(Location);

            fixture = TestBed.createComponent(ConversationHeaderComponent);
            component = fixture.componentInstance;
            component.canAddUsers = canAddUsers;
            fixture.detectChanges();
        });

        afterEach(() => {
            vi.useRealTimers();
        });

        it('should create', () => {
            expect(component).toBeTruthy();
            expect(component.activeConversation()).toEqual(activeConversation);
        });

        it('should open the add users dialog', () => {
            // `canAddUsers` is a plain function (not a signal); under zoneless change detection a changed return
            // value does not mark the component's view dirty on its own, so the view's ChangeDetectorRef must be
            // marked for check before re-rendering. `fixture.changeDetectorRef` refers to the test host wrapper,
            // not the component view, so resolve the component view's ChangeDetectorRef from its injector.
            const componentCdr = fixture.componentRef.injector.get(ChangeDetectorRef);

            canAddUsers.mockReturnValue(false);
            componentCdr.markForCheck();
            fixture.detectChanges();
            expect(fixture.debugElement.nativeElement.querySelector('.addUsers')).toBeFalsy();

            canAddUsers.mockReturnValue(true);
            componentCdr.markForCheck();
            fixture.detectChanges();
            const addUsersButton = fixture.debugElement.nativeElement.querySelector('.addUsers');
            expect(addUsersButton).toBeTruthy();

            const dialogService = TestBed.inject(TumAetUiDialogService);
            const mockDialogRef = { onClose: new Subject(), close: vi.fn() } as unknown as TumAetUiDialogRef;
            const openDialogSpy = vi.spyOn(dialogService, 'open').mockReturnValue(mockDialogRef);
            addUsersButton.click();
            expect(openDialogSpy).toHaveBeenCalledOnce();
            expect(openDialogSpy).toHaveBeenCalledWith(
                ConversationAddUsersDialogComponent,
                expect.objectContaining({ autoFocus: 'first-tabbable', ariaLabel: expect.any(String), data: { course, activeConversation } }),
            );
        });

        it('should open dialog details dialog with members tab', () => {
            detailDialogTest('members', ConversationDetailTabs.MEMBERS);
        });

        it('should open dialog details dialog with info tab', () => {
            detailDialogTest('info', ConversationDetailTabs.INFO);
        });

        it('should toggle search when search button is pressed', () => {
            const searchButton = fixture.debugElement.nativeElement.querySelector('.search');
            expect(searchButton).toBeTruthy();

            const toggleSearchSpy = vi.spyOn(component, 'toggleSearchBar');
            fixture.detectChanges();
            searchButton.click();
            expect(toggleSearchSpy).toHaveBeenCalledOnce();
        });

        it('should set otherUser to the non-requesting user in a one-to-one conversation', () => {
            const oneToOneChat = generateOneToOneChatDTO({});
            oneToOneChat.members = [
                { id: 1, isRequestingUser: true },
                { id: 2, isRequestingUser: false },
            ];

            component.activeConversation.set(oneToOneChat);
            component.getOtherUser();

            expect(component.otherUser()).toEqual(oneToOneChat.members[1]);
        });

        it('should toggle pinned messages visibility', () => {
            const togglePinnedMessagesSpy = vi.spyOn(component, 'togglePinnedMessages');

            expect(component.showPinnedMessages()).toBe(false);

            component.togglePinnedMessages();
            expect(togglePinnedMessagesSpy).toHaveBeenCalled();
            expect(component.showPinnedMessages()).toBe(true);

            component.togglePinnedMessages();
            expect(component.showPinnedMessages()).toBe(false);
        });

        it('should emit togglePinnedMessage event', () => {
            const togglePinnedMessageSpy = vi.spyOn(component.togglePinnedMessage, 'emit');

            component.togglePinnedMessages();
            expect(togglePinnedMessageSpy).toHaveBeenCalled();
        });

        it('should set showPinnedMessages to false if pinnedMessageCount changes to 0 while it is currently showing pinned messages', () => {
            component.showPinnedMessages.set(true);
            fixture.componentRef.setInput('pinnedMessageCount', 3);
            fixture.detectChanges();

            fixture.componentRef.setInput('pinnedMessageCount', 0);
            fixture.detectChanges();

            expect(component.showPinnedMessages()).toBe(false);
        });

        it('should not change showPinnedMessages if pinnedMessageCount changes but is not 0', () => {
            component.showPinnedMessages.set(true);
            fixture.componentRef.setInput('pinnedMessageCount', 3);
            fixture.detectChanges();

            fixture.componentRef.setInput('pinnedMessageCount', 5);
            fixture.detectChanges();

            expect(component.showPinnedMessages()).toBe(true);
        });

        it('should correctly handle first change of pinnedMessageCount', () => {
            component.showPinnedMessages.set(false);
            fixture.componentRef.setInput('pinnedMessageCount', 2);
            fixture.detectChanges();

            expect(component.showPinnedMessages()).toBe(false);
        });

        if (activeConversation instanceof ChannelDTO && activeConversation.subType !== ChannelSubType.General) {
            it('should navigate to ' + activeConversation.subType, async () => {
                const button = fixture.debugElement.query(By.css('#subTypeReferenceRouterLink')).nativeElement;
                button.click();
                vi.advanceTimersByTime(0);
                vi.clearAllTimers();
                vi.useRealTimers();
                await fixture.whenStable();
                // Assert that the router has navigated to the correct link
                expect(location.path()).toBe('/courses/1/' + activeConversation.subType + 's/1');
            });
        }

        it('should open conversation detail dialog', () => {
            const dialogService = TestBed.inject(TumAetUiDialogService);
            const mockOnClose = new Subject<any>();
            const mockDialogRef = { onClose: mockOnClose.asObservable(), close: vi.fn() } as unknown as TumAetUiDialogRef;
            const openDialogSpy = vi.spyOn(dialogService, 'open').mockReturnValue(mockDialogRef);

            const event = new MouseEvent('click');
            component.openConversationDetailDialog(event, ConversationDetailTabs.INFO);
            vi.advanceTimersByTime(0);

            expect(openDialogSpy).toHaveBeenCalledOnce();
            expect(openDialogSpy).toHaveBeenCalledWith(
                ConversationDetailDialogComponent,
                expect.objectContaining({
                    showHeader: false,
                    ariaLabel: expect.any(String),
                    data: expect.objectContaining({
                        course,
                        activeConversation,
                        selectedTab: ConversationDetailTabs.INFO,
                        onUserNameClicked: expect.any(Function),
                    }),
                }),
            );
        });

        it('should close the conversation detail dialog and start a chat when a user name is clicked', () => {
            const dialogService = TestBed.inject(TumAetUiDialogService);
            const mockDialogRef = { onClose: new Subject<any>().asObservable(), close: vi.fn() } as unknown as TumAetUiDialogRef;
            const openDialogSpy = vi.spyOn(dialogService, 'open').mockReturnValue(mockDialogRef);
            const createChatSpy = vi.spyOn(courseConversationsService, 'createOneToOneChatWithId').mockReturnValue(EMPTY);

            component.openConversationDetailDialog(new MouseEvent('click'), ConversationDetailTabs.MEMBERS);
            const options = openDialogSpy.mock.calls[0][1] as { data: { onUserNameClicked: (userId: number) => void } };
            options.data.onUserNameClicked(7);

            expect(mockDialogRef.close).toHaveBeenCalledOnce();
            expect(createChatSpy).toHaveBeenCalledWith(7);
        });

        it('should emit onUpdateSidebar when conversation detail dialog is closed', () => {
            const dialogService = TestBed.inject(TumAetUiDialogService);
            const mockOnClose = new Subject<any>();
            const mockDialogRef = { onClose: mockOnClose.asObservable(), close: vi.fn() } as unknown as TumAetUiDialogRef;
            vi.spyOn(dialogService, 'open').mockReturnValue(mockDialogRef);

            const onUpdateSidebarSpy = vi.spyOn(component.onUpdateSidebar, 'emit');

            const event = new MouseEvent('click');
            component.openConversationDetailDialog(event, ConversationDetailTabs.INFO);
            mockOnClose.next(true);
            mockOnClose.complete();
            vi.advanceTimersByTime(0);

            expect(onUpdateSidebarSpy).toHaveBeenCalledOnce();
        });

        it('should emit collapseSearch when toggleSearchBar is called', () => {
            const collapseSearchSpy = vi.spyOn(component.onSearchClick, 'emit');
            component.toggleSearchBar();

            expect(collapseSearchSpy).toHaveBeenCalledOnce();
        });

        function detailDialogTest(className: string, tab: ConversationDetailTabs) {
            const detailButton = fixture.debugElement.nativeElement.querySelector('.' + className);
            expect(detailButton).toBeTruthy();

            const dialogService = TestBed.inject(TumAetUiDialogService);
            const mockOnClose = new Subject<any>();
            const mockDialogRef = { onClose: mockOnClose.asObservable(), close: vi.fn() } as unknown as TumAetUiDialogRef;
            const openDialogSpy = vi.spyOn(dialogService, 'open').mockReturnValue(mockDialogRef);
            fixture.changeDetectorRef.detectChanges();
            detailButton.click();
            expect(openDialogSpy).toHaveBeenCalledOnce();
            expect(openDialogSpy).toHaveBeenCalledWith(ConversationDetailDialogComponent, expect.anything());
        }
    });
});

describe('ConversationHeaderComponent with answers of the server', () => {
    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                CourseConversationsService,
                provideHttpClient(),
                provideHttpClientTesting(),
                provideRouter([]),
                MockProvider(WebsocketService, { subscribe: () => EMPTY }),
                MockProvider(AlertService),
                { provide: AccountService, useClass: MockAccountService },
                { provide: CommunicationService, useClass: MockCommunicationService },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('shows the new name and the lock after the channel was renamed and made private in the detail dialog', () => {
        const dialogClosed = new Subject<boolean>();
        vi.spyOn(TestBed.inject(TumAetUiDialogService), 'open').mockReturnValue({ onClose: dialogClosed } as unknown as TumAetUiDialogRef);
        const service = TestBed.inject(CourseConversationsService);
        const httpMock = TestBed.inject(HttpTestingController);
        const answerList = (channel: Channel) => httpMock.expectOne({ method: 'GET', url: '/api/communication/courses/1/conversations' }).flush([channel]);
        service.setUpConversationService({ id: 1 } as Course).subscribe();
        answerList({ type: 'channel', id: 3, name: 'project-kickoff', isPublic: true });
        service.setActiveConversation(3);

        const fixture = TestBed.createComponent(ConversationHeaderComponent);
        fixture.detectChanges();
        const title = fixture.nativeElement.querySelector('[data-testid="conversation-name"]') as HTMLElement;
        expect(title.textContent.trim()).toBe('project-kickoff');
        expect(title.querySelector('[data-icon="lock"]')).toBeNull();

        title.click();
        // The click renders the header while the dialog is still open, so only the refresh can bring the new state.
        fixture.detectChanges();
        dialogClosed.next(true);
        answerList({ type: 'channel', id: 3, name: 'sprint-planning', isPublic: false });
        fixture.detectChanges();

        expect(title.textContent.trim()).toBe('sprint-planning');
        expect(title.querySelector('[data-icon="lock"]')).not.toBeNull();
    });

    it('shows the new name after the channel was renamed and the detail dialog was closed with Escape', async () => {
        vi.useFakeTimers();
        const conversationsUrl = '/api/communication/courses/1/conversations';
        const service = TestBed.inject(CourseConversationsService);
        const dialogService = TestBed.inject(TumAetUiDialogService);
        const httpMock = TestBed.inject(HttpTestingController);
        service.setUpConversationService({ id: 1 } as Course).subscribe();
        httpMock.expectOne(conversationsUrl).flush([{ type: 'channel', id: 3, name: 'project-kickoff', isPublic: true, hasChannelModerationRights: true }]);
        service.setActiveConversation(3);
        const fixture = TestBed.createComponent(ConversationHeaderComponent);
        fixture.detectChanges();
        const title = fixture.nativeElement.querySelector('[data-testid="conversation-name"]') as HTMLElement;
        title.click();
        await vi.advanceTimersByTimeAsync(0);
        fixture.detectChanges();

        const nameInput = document.querySelector('#name-input') as HTMLInputElement;
        nameInput.value = 'sprint-planning';
        nameInput.dispatchEvent(new Event('input'));
        await vi.advanceTimersByTimeAsync(1000);
        httpMock.expectOne({ method: 'PUT', url: '/api/communication/courses/1/channels/3' }).flush({ type: 'channel', id: 3, name: 'sprint-planning' });
        document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        await vi.advanceTimersByTimeAsync(100);
        expect(dialogService.hasOpenDialogs()).toBe(false);
        httpMock
            .match({ method: 'GET', url: conversationsUrl })
            .forEach((request) => request.flush([{ type: 'channel', id: 3, name: 'sprint-planning', isPublic: true, hasChannelModerationRights: true }]));
        fixture.detectChanges();

        expect(title.textContent.trim()).toBe('sprint-planning');
    });
});
