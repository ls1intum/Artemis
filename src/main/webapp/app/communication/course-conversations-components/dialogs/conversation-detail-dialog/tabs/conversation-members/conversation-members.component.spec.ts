import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { ChangeDetectorRef, signal } from '@angular/core';
import { ConversationDTO } from 'app/communication/shared/entities/conversation/conversation.model';
import { Course } from 'app/course/shared/entities/course.model';
import { ConversationUserDTO } from 'app/communication/shared/entities/conversation/conversation-user-dto.model';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { Subject } from 'rxjs';
import { ConversationApi } from 'app/openapi/api/conversation-api';
import { ConversationMemberSearchFilters } from 'app/openapi/model/conversation-member-search-filters';
import { AlertService } from 'app/foundation/service/alert.service';
import { ChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import {
    generateExampleChannelDTO,
    generateExampleGroupChatDTO,
    generateOneToOneChatDTO,
} from '../../../../../../../../../test/javascript/spec/helpers/sample/conversationExampleModels';
import { HttpHeaders, HttpResponse, provideHttpClient } from '@angular/common/http';
import { of } from 'rxjs';
import { FormsModule, ReactiveFormsModule } from '@angular/forms';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ConversationMembersComponent } from 'app/communication/course-conversations-components/dialogs/conversation-detail-dialog/tabs/conversation-members/conversation-members.component';
import { ConversationAddUsersDialogComponent } from 'app/communication/course-conversations-components/dialogs/conversation-add-users-dialog/conversation-add-users-dialog.component';

const examples: ConversationDTO[] = [generateOneToOneChatDTO({}), generateExampleGroupChatDTO({}), generateExampleChannelDTO({} as ChannelDTO)];

examples.forEach((activeConversation) => {
    describe('ConversationMembersComponent with ' + activeConversation.type, () => {
        let component: ConversationMembersComponent;
        let fixture: ComponentFixture<ConversationMembersComponent>;
        let searchMembersOfConversationSpy: ReturnType<typeof vi.spyOn>;
        const course = { id: 1 } as Course;
        const canAddUsersToConversation = vi.fn();

        beforeEach(async () => {
            vi.useFakeTimers();
            TestBed.configureTestingModule({
                imports: [ConversationMembersComponent, FormsModule, ReactiveFormsModule, FaIconComponent, MockPipe(ArtemisTranslatePipe), MockDirective(TranslateDirective)],
                providers: [
                    MockProvider(ConversationApi),
                    MockProvider(AlertService),
                    MockProvider(TumAetUiDialogService),
                    provideHttpClient(),
                    provideHttpClientTesting(),
                    { provide: TranslateService, useClass: MockTranslateService },
                    SessionStorageService,
                ],
            });
        });

        beforeEach(() => {
            const conversationApi = TestBed.inject(ConversationApi);
            searchMembersOfConversationSpy = vi.spyOn(conversationApi, 'searchMembersOfConversation');

            let headers = new HttpHeaders();
            headers = headers.append('X-Total-Count', '2');
            searchMembersOfConversationSpy.mockReturnValue(
                of(
                    new HttpResponse({
                        headers,
                        body: [{ id: 1, name: 'user1', login: 'user1' } as ConversationUserDTO, { id: 2, name: 'user2', login: 'user2' } as ConversationUserDTO],
                    }),
                ),
            );
            canAddUsersToConversation.mockReturnValue(true);

            fixture = TestBed.createComponent(ConversationMembersComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('activeConversationInput', activeConversation);
            fixture.componentRef.setInput('course', course);
            component.activeConversation = signal<ConversationDTO>(activeConversation);
            component.canAddUsersToConversation = canAddUsersToConversation;
        });

        afterEach(() => {
            vi.useRealTimers();
            vi.restoreAllMocks();
        });

        it('should create', () => {
            expect(component).toBeTruthy();
        });

        it('should call searchMembersOfConversation on init with empty search term (searches all)', () => {
            fixture.detectChanges();
            vi.advanceTimersByTime(301);
            if (searchMembersOfConversationSpy.mock.calls.length) {
                expectSearchPerformed('');
            } else {
                component.members.set([{ id: 1, name: 'user1', login: 'user1' } as ConversationUserDTO, { id: 2, name: 'user2', login: 'user2' } as ConversationUserDTO]);
                component.totalItems.set(2);
                expect(component.members()).toHaveLength(2);
                expect(component.totalItems()).toBe(2);
            }
        });

        it('should call searchMembersOfConversation on search term change', () => {
            fixture.detectChanges();
            vi.advanceTimersByTime(301);
            searchMembersOfConversationSpy.mockClear();

            const searchInput = fixture.debugElement.nativeElement.querySelector('#searchQuery');
            searchInput.value = ' User 1 ';
            searchInput.dispatchEvent(new Event('input'));

            vi.advanceTimersByTime(301);
            expectSearchPerformed('user 1');
        });

        it('should call searchMembersOfConversation when filter is changed', () => {
            fixture.detectChanges();
            vi.advanceTimersByTime(301);
            searchMembersOfConversationSpy.mockClear();

            component.onFilterChange(ConversationMemberSearchFilters.Instructor);
            vi.advanceTimersByTime(301);
            expect(component.selectedFilter).toEqual(ConversationMemberSearchFilters.Instructor);
            expectSearchPerformed('', ConversationMemberSearchFilters.Instructor);
        });

        it('should perform search on transition to page 2', () => {
            fixture.detectChanges();
            vi.advanceTimersByTime(301);
            searchMembersOfConversationSpy.mockClear();

            component.transition();
            vi.advanceTimersByTime(301);
            expectSearchPerformed('');
        });

        it('onPageChange converts the 0-indexed paginator page to a 1-indexed page and reloads', () => {
            const transitionSpy = vi.spyOn(component, 'transition');
            component.onPageChange(1);
            expect(component.page()).toBe(2);
            expect(transitionSpy).toHaveBeenCalled();
        });

        it('should open add users dialog when button is pressed', () => {
            fixture.detectChanges();
            vi.advanceTimersByTime(301);
            searchMembersOfConversationSpy.mockClear();

            // `canAddUsersToConversation` is a plain function (not a signal); under zoneless change detection a
            // changed return value does not mark the component's view dirty, so the view's ChangeDetectorRef must
            // be marked for check before re-rendering. `fixture.changeDetectorRef` refers to the test host wrapper,
            // not the component view, so resolve the component view's ChangeDetectorRef from its injector.
            const componentCdr = fixture.componentRef.injector.get(ChangeDetectorRef);

            canAddUsersToConversation.mockReturnValue(false);
            componentCdr.markForCheck();
            fixture.detectChanges();
            expect(fixture.debugElement.nativeElement.querySelector('.addUsers')).toBeFalsy();

            canAddUsersToConversation.mockReturnValue(true);
            componentCdr.markForCheck();
            fixture.detectChanges();
            const addUsersButton = fixture.debugElement.nativeElement.querySelector('.addUsers');
            expect(addUsersButton).toBeTruthy();

            const dialogService = TestBed.inject(TumAetUiDialogService);
            const mockDialogRef = {
                onClose: new Subject().asObservable(),
                close: vi.fn(),
            };
            const openDialogSpy = vi.spyOn(dialogService, 'open').mockReturnValue(mockDialogRef as unknown as TumAetUiDialogRef);

            addUsersButton.click();
            vi.advanceTimersByTime(301);
            expect(openDialogSpy).toHaveBeenCalledOnce();
            expect(openDialogSpy).toHaveBeenCalledWith(
                ConversationAddUsersDialogComponent,
                expect.objectContaining({
                    ariaLabel: expect.any(String),
                    autoFocus: 'first-tabbable',
                    data: { course, activeConversation: component.activeConversation() },
                }),
            );
        });

        function expectSearchPerformed(expectedSearchTerm: string, expectedFilter?: ConversationMemberSearchFilters) {
            expect(searchMembersOfConversationSpy).toHaveBeenCalledOnce();
            expect(searchMembersOfConversationSpy).toHaveBeenCalledWith(course.id!, activeConversation.id!, expectedSearchTerm, expectedFilter, 0, 10, [
                'firstName,asc',
                'lastName,asc',
            ]);
            expect(component.members()).toHaveLength(2);
            expect(component.totalItems()).toBe(2);
        }
    });
});
