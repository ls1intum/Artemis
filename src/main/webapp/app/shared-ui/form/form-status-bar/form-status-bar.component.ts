import { AfterViewInit, Component, ElementRef, input, viewChild } from '@angular/core';
import { updateHeaderHeight } from 'app/foundation/util/navbar.util';
import { ChecklistCheckComponent } from 'app/shared-ui/components/checklist-check/checklist-check.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { scrollElementToTop } from 'app/shared-ui/form/form-section/form-section-scroll';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';

@Component({
    selector: 'jhi-form-status-bar',
    templateUrl: './form-status-bar.component.html',
    styleUrl: './form-status-bar.component.css',
    imports: [ChecklistCheckComponent, ArtemisTranslatePipe],
    host: {
        '(window:resize)': 'onResizeAddDistanceFromStatusBarToNavbar()',
    },
})
export class FormStatusBarComponent implements AfterViewInit {
    formStatusSections = input.required<FormSectionStatus[]>();

    statusBar = viewChild<ElementRef>('statusBar');

    onResizeAddDistanceFromStatusBarToNavbar() {
        updateHeaderHeight();
    }

    ngAfterViewInit() {
        this.onResizeAddDistanceFromStatusBarToNavbar();
    }

    scrollToHeadline(id: string) {
        const headlineElement = document.getElementById(id);
        if (!headlineElement) return;

        const navbarElement = document.querySelector('jhi-navbar');
        const navbarHeightPx = navbarElement?.getBoundingClientRect().height ?? 0;
        const statusBarHeightPx = this.statusBar()?.nativeElement?.getBoundingClientRect().height ?? 0;

        // Total vertical offset so the headline is not hidden behind the status bar. A small extra margin keeps the
        // headline fully clear of the sticky status bar despite sub-pixel rounding.
        scrollElementToTop(headlineElement, navbarHeightPx + statusBarHeightPx + 4);
    }
}
