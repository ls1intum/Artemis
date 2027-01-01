import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { CourseConversationsCodeOfConductComponent } from 'app/communication/course-conversations-components/code-of-conduct/course-conversations-code-of-conduct.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { ConversationApi } from 'app/openapi/api/conversation-api';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';
import { of } from 'rxjs';

describe('Course Conversations Code Of Conduct Component', () => {
    let fixture: ComponentFixture<CourseConversationsCodeOfConductComponent>;
    let conversationApi: ConversationApi;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [CourseConversationsCodeOfConductComponent, MockPipe(ArtemisTranslatePipe), MockDirective(MarkdownDirective)],
            providers: [MockProvider(AlertService), { provide: TranslateService, useClass: MockTranslateService }, provideHttpClient()],
        });
        fixture = TestBed.createComponent(CourseConversationsCodeOfConductComponent);
        conversationApi = TestBed.inject(ConversationApi);
        fixture.componentRef.setInput('course', { id: 1 });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        const getResponsibleUsersSpy = vi.spyOn(conversationApi, 'getResponsibleUsersForCodeOfConduct').mockReturnValue(of([]));
        fixture.detectChanges();
        expect(getResponsibleUsersSpy).toHaveBeenCalled();
    });
});
