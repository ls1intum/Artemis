import { Component, OnInit, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { onError } from 'app/foundation/util/global.utils';
import { AlertService } from 'app/foundation/service/alert.service';
import { Course } from 'app/course/shared/entities/course.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ConversationApi } from 'app/openapi/api/conversation-api';
import { ResponsibleUser } from 'app/openapi/model/responsible-user';

@Component({
    selector: 'jhi-course-conversations-code-of-conduct',
    templateUrl: './course-conversations-code-of-conduct.component.html',
    imports: [TranslateDirective, MarkdownDirective],
})
export class CourseConversationsCodeOfConductComponent implements OnInit {
    private alertService = inject(AlertService);
    private conversationApi = inject(ConversationApi);

    course = input.required<Course>();

    readonly responsibleContacts = signal<ResponsibleUser[]>([]);

    ngOnInit() {
        if (this.course().id) {
            this.conversationApi.getResponsibleUsersForCodeOfConduct(this.course().id!).subscribe({
                next: (contacts) => this.responsibleContacts.set(contacts),
                error: (res: HttpErrorResponse) => onError(this.alertService, res),
            });
        }
    }
}
