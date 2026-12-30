import { beforeEach, describe, expect, it } from 'vitest';
import { Component, input } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { GitDiffFileComponent } from 'app/programming/shared/git-diff-report/git-diff-file/git-diff-file.component';
import { DiffInformation, FileStatus } from 'app/programming/shared/utils/diff.utils';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { SandboxReviewDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-review-dialog.component';

const PREVIEW: SandboxPolicyPreview = {
    verdict: 'COMPATIBLE',
    frameworkVersion: '2.2.1',
    files: [
        { path: 'SecurityPolicy.yaml', before: 'a: 1\nb: 2\n', after: 'a: 1\nb: 3\n' },
        { path: 'Unchanged.yaml', before: 'x\n', after: 'x\n' },
        { path: 'Stress.yaml', after: 'c: 1\n' },
        // A renamed file without other changes is listed as well.
        { path: 'Renamed.yaml', previousPath: 'Old.yaml', before: 'r\n', after: 'r\n' },
        { path: 'Deleted.yaml', previousPath: 'Deleted.yaml', before: 'd\n' },
    ],
};

/** Stands in for the diff editor, which needs a browser. */
@Component({ selector: 'jhi-git-diff-file', template: '' })
class GitDiffFileStubComponent {
    readonly diffInformation = input.required<DiffInformation>();
}

describe('SandboxReviewDialogComponent', () => {
    let fixture: ComponentFixture<SandboxReviewDialogComponent>;
    let comp: SandboxReviewDialogComponent;
    let saves: string[];

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        TestBed.overrideComponent(SandboxReviewDialogComponent, { remove: { imports: [GitDiffFileComponent] }, add: { imports: [GitDiffFileStubComponent] } });
        fixture = TestBed.createComponent(SandboxReviewDialogComponent);
        comp = fixture.componentInstance;
        saves = [];
        comp.saveRequested.subscribe((message) => saves.push(message));
        fixture.componentRef.setInput('preview', PREVIEW);
        fixture.componentRef.setInput('defaultMessage', 'Update the security policies');
        fixture.componentRef.setInput('descriptions', new Map([['Stress.yaml', 'Stress · new file']]));
        fixture.componentRef.setInput('assignments', [
            { sign: '+', entry: 'de.a.StressTest', file: 'Stress.yaml' },
            { sign: '−', entry: 'de.a.SortingTest#sorts', file: 'SecurityPolicy.yaml' },
        ]);
        comp.visible.set(true);
        fixture.detectChanges();
    });

    function save(): void {
        (comp as unknown as { save(): void }).save();
    }

    function root(): Document {
        return (fixture.nativeElement as HTMLElement).ownerDocument;
    }

    it('diffs the changed files only, lists the assignments and saves with the edited message', () => {
        expect(comp.diffs().map((diff) => [diff.path, diff.description, diff.diffInformation.originalPath, diff.diffInformation.fileStatus])).toEqual([
            ['SecurityPolicy.yaml', '', 'SecurityPolicy.yaml', FileStatus.UNCHANGED],
            ['Stress.yaml', 'Stress · new file', 'Stress.yaml', FileStatus.CREATED],
            ['Renamed.yaml', '', 'Old.yaml', FileStatus.RENAMED],
            ['Deleted.yaml', '', 'Deleted.yaml', FileStatus.DELETED],
        ]);
        expect(root().querySelectorAll('[data-testid="sandbox-review-file"]')).toHaveLength(4);
        expect(root().querySelector('[data-testid="sandbox-review-assignments"]')?.textContent).toContain('de.a.SortingTest.sorts');
        expect(comp.assignmentsAdded()).toBe(1);
        expect(comp.assignmentsRemoved()).toBe(1);
        expect(comp.message()).toBe('Update the security policies');

        comp.message.set('  Allow reading the input  ');
        fixture.detectChanges();
        root().querySelector<HTMLButtonElement>('[data-testid="sandbox-review-save"]')!.click();

        expect(saves).toEqual(['Allow reading the input']);
    });

    it('uses the texts of the policy editor unless the review shows a change from elsewhere', () => {
        const text = (testId: string) => root().querySelector(`[data-testid="${testId}"]`)?.textContent;
        expect(text('sandbox-review-explanation')).toContain('artemisApp.sandbox.editor.review.explanation');
        expect(text('sandbox-review-back')).toContain('artemisApp.sandbox.editor.review.back');

        fixture.componentRef.setInput('explanationKey', 'suggestion.explanation');
        fixture.componentRef.setInput('backKey', 'suggestion.back');
        fixture.detectChanges();

        expect(text('sandbox-review-explanation')).toContain('suggestion.explanation');
        expect(text('sandbox-review-back')).toContain('suggestion.back');
    });

    it('creates the diff of a file only once the file is opened', () => {
        const files = root().querySelectorAll<HTMLDetailsElement>('[data-testid="sandbox-review-file"]');
        const toggle = (file: HTMLDetailsElement, open: boolean) => {
            file.open = open;
            file.dispatchEvent(new Event('toggle'));
            fixture.detectChanges();
        };
        toggle(files[0], true);
        expect(root().querySelectorAll('jhi-git-diff-file')).toHaveLength(1);

        toggle(files[1], true);
        expect(files[1].querySelector('jhi-git-diff-file')).not.toBeNull();

        // Closing a file keeps its diff.
        toggle(files[1], false);
        expect(root().querySelectorAll('jhi-git-diff-file')).toHaveLength(2);
    });

    it('names the test cases a split class releases, or that all of them stay assigned', () => {
        fixture.componentRef.setInput('assignments', [
            { sign: '+', entry: 'de.a.SortingTest#sorts', file: 'SecurityPolicy.yaml' },
            { sign: '−', entry: 'de.a.SortingTest', file: 'SecurityPolicy.yaml', released: ['merges', 'inherited'] },
            { sign: '−', entry: 'de.a.MergeTest', file: 'SecurityPolicy.yaml', released: [] },
        ]);
        fixture.detectChanges();

        const notes = Array.from(root().querySelectorAll('[data-testid="sandbox-review-released"]')).map((note) => note.textContent?.trim());
        expect(notes).toEqual(['artemisApp.sandbox.editor.review.releasedCases.other', 'artemisApp.sandbox.editor.review.splitCases']);
        // The class counts once, like in the summary of the save bar.
        expect(comp.assignmentsAdded()).toBe(1);
        expect(comp.assignmentsRemoved()).toBe(2);
    });

    it('does not save while a problem or an incompatible version blocks it, while busy or without a message', () => {
        comp.message.set(' ');
        save();
        fixture.componentRef.setInput('problems', ['Stress has no test case.']);
        comp.message.set('Update');
        save();
        fixture.componentRef.setInput('problems', []);
        fixture.componentRef.setInput('busy', true);
        save();
        fixture.componentRef.setInput('busy', false);
        fixture.componentRef.setInput('preview', { ...PREVIEW, verdict: 'INCOMPATIBLE', problems: ['SecurityPolicy.yaml: regardingTheSupervisedCode'] });
        fixture.detectChanges();
        save();

        expect(saves).toEqual([]);
        expect(comp.blocked()).toBe(true);
        const problems = root().querySelector('[data-testid="sandbox-review-problems"]');
        expect(problems?.textContent).toContain('artemisApp.sandbox.editor.review.incompatible');
        expect(problems?.textContent).toContain('regardingTheSupervisedCode');
    });

    it('does not save assignments whose annotations the commit would refuse to rewrite, and names why', () => {
        // E.g. a reload onto a commit that added an overload of a test case the change keeps: the preview shows the policy, but no rewritten class.
        fixture.componentRef.setInput('assignments', [{ sign: '+', entry: 'de.a.SortingTest#sorts', file: 'SecurityPolicy.yaml' }]);
        fixture.componentRef.setInput('preview', { ...PREVIEW, assignmentProblem: 'The overloads of de.a.SortingTest#merges would lose their policy.' });
        fixture.detectChanges();
        save();

        expect(saves).toEqual([]);
        expect(comp.blocked()).toBe(true);
        expect(root().querySelector('[data-testid="sandbox-review-assignment-problem"]')?.textContent).toContain('would lose their policy');

        fixture.componentRef.setInput('preview', PREVIEW);
        fixture.detectChanges();
        save();
        expect(saves).toEqual(['Update the security policies']);
        expect(root().querySelector('[data-testid="sandbox-review-assignment-problem"]')).toBeNull();
    });

    it('does not save a change without a changed file or assignment', () => {
        fixture.componentRef.setInput('preview', { verdict: 'COMPATIBLE', files: [{ path: 'Unchanged.yaml', before: 'x\n', after: 'x\n' }] });
        fixture.componentRef.setInput('assignments', []);

        expect(comp.canSave()).toBe(false);
    });

    it('says that the version is checked once the problems are fixed instead of showing a verdict without a check', () => {
        const verdictLine = () => root().querySelector('[data-testid="sandbox-review-verdict"]');
        const uncheckedLine = () => root().querySelector('[data-testid="sandbox-review-version-unchecked"]');
        expect(verdictLine()?.textContent).toContain('artemisApp.sandbox.editor.review.compatible');
        expect(uncheckedLine()).toBeNull();

        fixture.componentRef.setInput('preview', { ...PREVIEW, verdict: 'UNVERIFIED' });
        fixture.detectChanges();
        expect(verdictLine()?.textContent).toContain('artemisApp.sandbox.editor.review.unverified');

        fixture.componentRef.setInput('problems', ['Stress has no test case.']);
        fixture.componentRef.setInput('preview', { files: [], frameworkVersion: '2.2.1' });
        fixture.detectChanges();

        expect(verdictLine()).toBeNull();
        expect(uncheckedLine()?.textContent).toContain('artemisApp.sandbox.editor.review.versionUnchecked');
    });

    it('saves a split only once its released test cases are listed, and asks for them again on Retry', () => {
        let retries = 0;
        comp.assignmentsRetry.subscribe(() => retries++);
        fixture.componentRef.setInput('assignmentsState', 'loading');
        fixture.detectChanges();
        expect(root().querySelector('[data-testid="sandbox-review-assignments-loading"]')).not.toBeNull();
        save();

        fixture.componentRef.setInput('assignmentsState', 'failed');
        fixture.detectChanges();
        root().querySelector<HTMLButtonElement>('[data-testid="sandbox-review-assignments-retry"]')!.click();
        save();
        expect(retries).toBe(1);
        expect(saves).toEqual([]);

        fixture.componentRef.setInput('assignmentsState', 'ready');
        save();
        expect(saves).toEqual(['Update the security policies']);
    });

    it('shows the rendering state while the preview loads', () => {
        fixture.componentRef.setInput('preview', undefined);
        fixture.detectChanges();

        expect(comp.canSave()).toBe(false);
        expect(comp.diffs()).toEqual([]);
        expect(root().querySelector('[data-testid="sandbox-review-loading"]')).not.toBeNull();
    });
});
