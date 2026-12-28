import { Component, input } from '@angular/core';
import { CommonModule } from '@angular/common';

@Component({
    selector: 'jhi-course-notification-bubble',
    imports: [CommonModule],
    templateUrl: './course-notification-bubble.component.html',
    styleUrls: ['./course-notification-bubble.component.css'],
})
export class CourseNotificationBubbleComponent {
    totalAmount = input.required<number>();
    isSmall = input<boolean>(false);
}
