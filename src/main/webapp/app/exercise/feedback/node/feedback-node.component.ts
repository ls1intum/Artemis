import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { roundValueSpecifiedByCourseSettings } from 'app/foundation/util/utils';
import { Component, computed, inject, input } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { Course } from 'app/course/shared/entities/course.model';
import { faAngleDown } from '@fortawesome/free-solid-svg-icons/faAngleDown';
import { faAngleUp } from '@fortawesome/free-solid-svg-icons/faAngleUp';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { FeedbackGroup, isFeedbackGroup } from 'app/exercise/feedback/group/feedback-group';
import { FeedbackItem, FeedbackItemCodeReference, FeedbackItemCodeReferenceLine } from 'app/exercise/feedback/item/feedback-item';
import { FeedbackNode } from 'app/exercise/feedback/node/feedback-node';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';

import { FeedbackCollapseComponent } from '../collapse/feedback-collapse.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import hljs from 'app/foundation/util/highlight-languages.util';

@Component({
    selector: 'jhi-feedback-node',
    templateUrl: './feedback-node.component.html',
    styleUrls: ['./feedback-node.css'],
    imports: [TumAetUiTagComponent, TumAetUiTooltipDirective, TumAetUiMessageComponent, FaIconComponent, FeedbackCollapseComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class FeedbackNodeComponent {
    private readonly translateService = inject(TranslateService);

    readonly roundValueSpecifiedByCourseSettings = roundValueSpecifiedByCourseSettings;

    readonly feedbackItemNode = input<FeedbackNode>(undefined!);
    readonly snippetLines = input<ReadonlyMap<FeedbackItemCodeReference, FeedbackItemCodeReferenceLine[]>>();
    readonly course = input<Course>();
    /** While the exam summary is being printed, every group renders expanded regardless of its `open` flag. */
    readonly isPrinting = input(false);

    readonly feedbackItem = computed(() => (isFeedbackGroup(this.feedbackItemNode()) ? undefined : (this.feedbackItemNode() as FeedbackItem)));
    readonly feedbackItemGroup = computed(() => (isFeedbackGroup(this.feedbackItemNode()) ? (this.feedbackItemNode() as FeedbackGroup) : undefined));
    private readonly highlightedCodeCache = new Map<string, string>();

    // Icons
    faExclamationTriangle = faExclamationTriangle;
    faAngleUp = faAngleUp;
    faAngleDown = faAngleDown;

    /**
     * Whether the group's members should be shown. A group is expanded while printing (so the exam summary PDF
     * shows everything) or when the user opened it. Replaces the former parent-side mutate-then-restore of `open`.
     * Implemented as a method (not a computed) because `group.open` is a plain mutable property toggled on click;
     * the method re-evaluates each change-detection pass, so it tracks both the `isPrinting()` signal and the
     * synchronous click mutation — exactly like the previous direct `feedbackItemGroup().open` template read.
     */
    isGroupExpanded(): boolean {
        return this.isPrinting() || !!this.feedbackItemGroup()?.open;
    }

    /**
     * Maps the color name of a feedback item (`success` / `info` / `warning` / `danger`)
     * to the corresponding TUM AET UI message severity.
     */
    messageSeverity(color: string | undefined): 'success' | 'info' | 'warn' | 'error' | 'secondary' {
        switch (color) {
            case 'success':
                return 'success';
            case 'info':
                return 'info';
            case 'warning':
                return 'warn';
            case 'danger':
                return 'error';
            default:
                return 'secondary';
        }
    }

    /**
     * Toggles the open state of the feedback group. The group object is mutated in place; the click
     * handler runs synchronously, so change detection picks up the new open state.
     */
    toggleFeedbackItemGroupOpen(): void {
        const group = this.feedbackItemGroup()!;
        group.open = !group.open;
    }

    /**
     * The heading of a feedback item: its category, its title and, for feedback on code, where it points to, e.g.
     * "Reviewer · Missing null check · src/Foo.java at line 7". A legacy title that already names the file and line
     * (e.g. "File src/Foo.java at line 7", written before feedback had a title of its own) is not followed by the
     * location again.
     */
    headerText(item: FeedbackItem): string {
        const parts = [item.name, item.title];
        const reference = item.codeReference;
        if (reference && !item.title?.startsWith(`File ${reference.filePath} at line`)) {
            const lineText =
                reference.lineEnd === undefined
                    ? this.translateService.instant('artemisApp.result.detail.codeIssue.line', { line: reference.line })
                    : this.translateService.instant('artemisApp.result.detail.codeIssue.lines', { from: reference.line, to: reference.lineEnd });
            parts.push(`${reference.filePath} ${lineText}`);
        }
        return parts.filter((part) => !!part).join(' · ');
    }

    highlightCode(code: string | undefined, filePath: string): string {
        if (!code) {
            return '';
        }
        const cacheKey = `${filePath}\0${code}`;
        const cachedCode = this.highlightedCodeCache.get(cacheKey);
        if (cachedCode !== undefined) {
            return cachedCode;
        }

        const language = this.getHighlightLanguage(filePath);
        const highlightedCode = language ? hljs.highlight(code, { language, ignoreIllegals: true }).value : hljs.highlightAuto(code).value;
        this.highlightedCodeCache.set(cacheKey, highlightedCode);
        return highlightedCode;
    }

    private getHighlightLanguage(filePath: string): string | undefined {
        const extension = filePath.split('.').pop()?.toLowerCase();
        return extension && hljs.getLanguage(extension) ? extension : undefined;
    }
}
