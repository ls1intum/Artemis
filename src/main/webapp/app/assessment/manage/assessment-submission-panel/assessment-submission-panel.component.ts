import { Component, input } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faFileAlt } from '@fortawesome/free-regular-svg-icons/faFileAlt';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

/** Frames a submission and projects its metadata, such as a word count or file type, into the header. */
@Component({
    selector: 'jhi-assessment-submission-panel',
    templateUrl: './assessment-submission-panel.component.html',
    styleUrls: ['./assessment-submission-panel.component.css'],
    imports: [FaIconComponent, TranslateDirective],
})
export class AssessmentSubmissionPanelComponent {
    /**
     * Whether the content gets padding and scrolls inside the panel, as text does. Off for content that fills the panel
     * and handles its own scrolling, such as a diagram editor.
     */
    readonly scrollContent = input(true);
    /** The panel's title; the student's view of an assessed submission names the assessment rather than the submission. */
    readonly titleKey = input('artemisApp.result.submission');
    /**
     * Whether the panel fills a surface that frames it already, such as the editor side of the exercise page: it then drops
     * its own border and rounded corners, which would otherwise sit inside the surface's and leave its background in the
     * corners.
     */
    readonly flush = input(false);

    protected readonly faSubmission = faFileAlt;
}
