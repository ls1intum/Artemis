import { NgTemplateOutlet } from '@angular/common';
import { Component, inject } from '@angular/core';
import { CourseTitleBarService } from 'app/course/shared/services/course-title-bar.service';

/** Renders the title and the actions of a page like the title bar of the shell does. */
@Component({
    template: `
        <ng-container [ngTemplateOutlet]="titleBar.titleTemplate() ?? null" />
        <ng-container [ngTemplateOutlet]="titleBar.actionsTemplate() ?? null" />
    `,
    imports: [NgTemplateOutlet],
})
export class TitleBarTestComponent {
    readonly titleBar = inject(CourseTitleBarService);
}
