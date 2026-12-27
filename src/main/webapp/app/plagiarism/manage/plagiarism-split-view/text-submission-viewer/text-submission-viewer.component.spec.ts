import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { Subject, of, throwError } from 'rxjs';
import { TextSubmissionViewerComponent } from 'app/plagiarism/manage/plagiarism-split-view/text-submission-viewer/text-submission-viewer.component';
import { CodeEditorRepositoryFileService } from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { TextSubmissionService } from 'app/text/overview/service/text-submission.service';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { DomainChange, DomainType, FileType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { PlagiarismSubmission } from 'app/plagiarism/shared/entities/PlagiarismSubmission';
import { SplitPaneHeaderComponent } from 'app/plagiarism/manage/plagiarism-split-view/split-pane-header/split-pane-header.component';
import { MockComponent, MockPipe } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { PlagiarismSubmissionElement } from 'app/plagiarism/shared/entities/PlagiarismSubmissionElement';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { PlagiarismFileElement } from '../../../shared/entities/PlagiarismFileElement';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { FromToElement } from 'app/plagiarism/shared/entities/PlagiarismSubmissionElement';
import { toPlagiarismCaseFromDetail } from 'app/plagiarism/shared/services/plagiarism-api.mapper';

describe('Text Submission Viewer Component', () => {
    let comp: TextSubmissionViewerComponent;
    let fixture: ComponentFixture<TextSubmissionViewerComponent>;
    let repositoryService: CodeEditorRepositoryFileService;
    let textSubmissionService: TextSubmissionService;

    const files = {
        'src/': FileType.FOLDER,
        'src/Main.java': FileType.FILE,
        'src/Utils.java': FileType.FILE,
        'src/Helper.java': FileType.FILE,
        'src/image.png': FileType.FILE,
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [TextSubmissionViewerComponent, MockComponent(SplitPaneHeaderComponent), MockPipe(ArtemisTranslatePipe)],
            providers: [
                LocalStorageService,
                SessionStorageService,
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(TextSubmissionViewerComponent);
        comp = fixture.componentInstance;
        repositoryService = TestBed.inject(CodeEditorRepositoryFileService);
        textSubmissionService = TestBed.inject(TextSubmissionService);

        fixture.componentRef.setInput('plagiarismSubmission', { id: 4, submissionId: 1 } as PlagiarismSubmission);
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);
        fixture.componentRef.setInput('fileSelectedSubject', new Subject<PlagiarismFileElement>());
        fixture.componentRef.setInput('showFilesSubject', new Subject<boolean>());
        fixture.componentRef.setInput('dropdownHoverSubject', new Subject<PlagiarismFileElement>());
        fixture.componentRef.setInput('matches', new Map());

        await fixture.whenStable();
    });

    afterEach(() => {
        vi.resetAllMocks();
    });

    it('fetches a text submission', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);
        vi.spyOn(textSubmissionService, 'getTextSubmission').mockReturnValue(of({ text: 'Test' }));

        // The constructor effect reloads whenever plagiarismSubmission() changes (replaces the former ngOnChanges).
        fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 2 } as PlagiarismSubmission);
        fixture.detectChanges();
        expect(textSubmissionService.getTextSubmission).toHaveBeenCalledWith(2, 'owner');
        expect(comp.isProgrammingExercise()).toBe(false);
    });

    it('fetches a programming submission', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        vi.spyOn(repositoryService, 'getRepositoryContentForPlagiarismView').mockReturnValue(of({}));

        // The constructor effect reloads whenever plagiarismSubmission() changes (replaces the former ngOnChanges).
        fixture.componentRef.setInput('plagiarismSubmission', { id: 5, submissionId: 2 } as PlagiarismSubmission);
        fixture.detectChanges();

        expect(repositoryService.getRepositoryContentForPlagiarismView).toHaveBeenCalledExactlyOnceWith([DomainType.PARTICIPATION, { id: 2 }], 5);
        expect(comp.isProgrammingExercise()).toBe(true);
        expect(comp.cannotLoadFiles()).toBe(false);
    });

    it('does not fetch a programming submission', () => {
        vi.spyOn(repositoryService, 'getRepositoryContentForPlagiarismView').mockReturnValue(of({}));
        fixture.componentRef.setInput('hideContent', true);

        // The constructor effect reloads whenever plagiarismSubmission() changes (replaces the former ngOnChanges).
        fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 2 } as PlagiarismSubmission);
        fixture.detectChanges();

        expect(repositoryService.getRepositoryContentForPlagiarismView).not.toHaveBeenCalled();
    });

    it('handles a programming submission fetch error', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        vi.spyOn(repositoryService, 'getRepositoryContentForPlagiarismView').mockReturnValue(throwError(() => {}));

        // The constructor effect reloads whenever plagiarismSubmission() changes (replaces the former ngOnChanges).
        fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 2 } as PlagiarismSubmission);
        fixture.detectChanges();

        expect(repositoryService.getRepositoryContentForPlagiarismView).toHaveBeenCalledOnce();
        expect(comp.cannotLoadFiles()).toBe(true);
    });

    it('sorts and filters the files when fetching a programming submission', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        fixture.componentRef.setInput('matches', new Map());

        const filesUnordered = {
            'a/': FileType.FOLDER,
            z: FileType.FILE,
            kContinuedName: FileType.FILE,
            'd/': FileType.FOLDER,
            b_file: FileType.FILE,
            e: FileType.FILE,
        };

        comp.matches()?.set('e', [{ from: new PlagiarismSubmissionElement(), to: new PlagiarismSubmissionElement() }]);
        comp.matches()?.set('kContinuedName', [{ from: new PlagiarismSubmissionElement(), to: new PlagiarismSubmissionElement() }]);

        vi.spyOn(repositoryService, 'getRepositoryContentForPlagiarismView').mockReturnValue(of(filesUnordered));

        // The constructor effect reloads whenever plagiarismSubmission() changes (replaces the former ngOnChanges).
        fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 2 } as PlagiarismSubmission);
        fixture.detectChanges();

        expect(repositoryService.getRepositoryContentForPlagiarismView).toHaveBeenCalledOnce();
        expect(comp.isProgrammingExercise()).toBe(true);

        // files with matches first, then the ones without match; each section ordered lexicographically
        const expectedFiles = [
            { file: 'e', hasMatch: true },
            { file: 'kContinuedName', hasMatch: true },
            { file: 'b_file', hasMatch: false },
            { file: 'z', hasMatch: false },
        ];
        expect(comp.files()).toEqual(expectedFiles);
    });

    it('filters files of type FILE', () => {
        const filtered = comp.filterFiles(files);

        expect(filtered).toHaveLength(4);
        expect(filtered).not.toContain('src/');
    });

    it('falls back to the exercise id when downloading a file without an exercise short name', () => {
        const downloadFileSpy = vi.spyOn(repositoryService, 'downloadFile');
        fixture.componentRef.setInput('exercise', { id: 234, type: ExerciseType.PROGRAMMING } as Exercise);
        fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 1, studentLogin: 'student' } as PlagiarismSubmission);
        comp.currentFile.set('Main.java');

        comp.downloadCurrentFile();

        expect(downloadFileSpy).toHaveBeenCalledWith('Main.java', '234_student_Main.java');
    });

    it.each([
        [undefined, '234_student_image.png'],
        ['short', 'short_student_image.png'],
    ])('names the download of a plagiarism case exercise with short name %s as %s', (shortName, expectedFileName) => {
        const downloadFileSpy = vi.spyOn(repositoryService, 'downloadFile');
        // The exercise of a plagiarism case reaches the viewer through the API mapper, so build it the same way.
        const plagiarismCase = toPlagiarismCaseFromDetail({
            id: 1,
            exercise: { id: 234, type: 'programming', shortName },
            plagiarismSubmissionCount: 1,
            createdByContinuousPlagiarismControl: false,
            verdictPointDeduction: 0,
        });
        fixture.componentRef.setInput('exercise', plagiarismCase.exercise);
        fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 1, studentLogin: 'student' } as PlagiarismSubmission);
        comp.currentFile.set('image.png');

        comp.downloadCurrentFile();

        expect(downloadFileSpy).toHaveBeenCalledWith('image.png', expectedFileName);
    });

    it('handles file selection', async () => {
        const submissionId = 1;

        fixture.changeDetectorRef.detectChanges();

        const fileName = Object.keys(files)[1];

        vi.spyOn(repositoryService, 'getFileForPlagiarismView').mockReturnValue(of({ fileContent: 'if(current>max)' }));

        comp.handleFileSelect(fileName);
        await fixture.whenStable();
        fixture.changeDetectorRef.detectChanges();

        const expectedDomain: DomainChange = [DomainType.PARTICIPATION, { id: submissionId }];
        expect(repositoryService.getFileForPlagiarismView).toHaveBeenCalledWith(fileName, expectedDomain, 4);
        expect(comp.currentFile()).toEqual(fileName);
        expect(comp.fileContent()).toBe('if(current&gt;max)');
    });

    it('handles binary file selection', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 1 } as PlagiarismSubmission);
        fixture.changeDetectorRef.detectChanges();
        const fileName = Object.keys(files)[4];
        vi.spyOn(repositoryService, 'getFileForPlagiarismView').mockReturnValue(of({ fileContent: 'Test' }));

        comp.handleFileSelect(fileName);

        expect(repositoryService.getFileForPlagiarismView).not.toHaveBeenCalled();
        expect(comp.currentFile()).toEqual(fileName);
    });

    it('should insert exact match tokens', () => {
        const mockMatches = [
            {
                from: {
                    column: 1,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 13,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
            {
                from: {
                    column: 1,
                    line: 2,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 23,
                    line: 2,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);

        const fileContent = `Lorem ipsum dolor sit amet.\nConsetetur sadipscing elitr.`;
        const expectedFileContent = `<span class="plagiarism-match">Lorem ipsum dolor </span>sit amet.\n<span class="plagiarism-match">Consetetur sadipscing elitr.</span>`;
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('uses the reported end position when the last token of a match spans a line break', () => {
        // `length` counts characters without line breaks, so column + length would put the end on the first line and
        // stop the highlight early. JPlag reports the real end, and the highlight has to follow that instead.
        // endColumn is exclusive, the same convention column + length already had, so the trailing space is included.
        const mockMatches = [
            {
                from: { column: 1, line: 1, length: 5 } as PlagiarismSubmissionElement,
                to: { column: 19, line: 1, length: 14, endLine: 2, endColumn: 11 } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);

        const fileContent = `Lorem ipsum dolor sit amet.\nConsetetur sadipscing elitr.`;
        const expectedFileContent = `<span class="plagiarism-match">Lorem ipsum dolor sit amet.\nConsetetur </span>sadipscing elitr.`;
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('falls back to the token length when a result carries no end position', () => {
        // Results computed before the end position was recorded cannot be backfilled, so they keep the old derivation.
        const mockMatches = [
            {
                from: { column: 1, line: 1, length: 5 } as PlagiarismSubmissionElement,
                to: { column: 13, line: 1, length: 5 } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);

        const fileContent = `Lorem ipsum dolor sit amet.`;
        const expectedFileContent = `<span class="plagiarism-match">Lorem ipsum dolor </span>sit amet.`;
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should insert full line match tokens', () => {
        const mockMatches = [
            {
                from: {
                    column: 1,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 13,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
            {
                from: {
                    column: 1,
                    line: 2,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 23,
                    line: 2,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);

        const fileContent = `Lorem ipsum dolor sit amet.\nConsetetur sadipscing elitr.\nAt vero eos et accusam et justo duo.`;
        const expectedFileContent = `<span class="plagiarism-match">Lorem ipsum dolor sit amet.</span>\n<span class="plagiarism-match">Consetetur sadipscing elitr.</span>\nAt vero eos et accusam et justo duo.`;
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should escape the text if no matches are present', () => {
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue([]);
        const fileContent = 'Lorem ipsum dolor sit amet.\n<test>';
        const expectedFileContent = 'Lorem ipsum dolor sit amet.\n&lt;test&gt;';

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should escape and insert exact tokens', () => {
        const mockMatches = [
            {
                from: {
                    column: 6,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 13,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
            {
                from: {
                    column: 1,
                    line: 2,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 23,
                    line: 2,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);
        const fileContent = 'Lorem ipsum <fake-token>dolor sit amet.\n<test> test text for inserting tokens';
        const expectedFileContent =
            'Lorem<span class="plagiarism-match"> ipsum &lt;fake-</span>token&gt;dolor sit amet.\n' +
            '<span class="plagiarism-match">&lt;test&gt; test text for inserti</span>ng tokens';
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should escape and insert full line tokens', () => {
        const mockMatches = [
            {
                from: {
                    column: 6,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 13,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
            {
                from: {
                    column: 1,
                    line: 2,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 23,
                    line: 2,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);
        const fileContent = 'Lorem ipsum <fake-token>dolor sit amet.\n<test> test text for inserting tokens';
        const expectedFileContent =
            '<span class="plagiarism-match">Lorem ipsum &lt;fake-token&gt;dolor sit amet.</span>\n' +
            '<span class="plagiarism-match">&lt;test&gt; test text for inserting tokens</span>';
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should insert exact tokens for multiple matches in one line', () => {
        const mockMatches = [
            {
                from: {
                    column: 20,
                    line: 1,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 30,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
            {
                from: {
                    column: 1,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 5,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);
        const fileContent = 'Lorem ipsum <fake-token>dolor sit amet.';
        const expectedFileContent = '<span class="plagiarism-match">Lorem ipsu</span>m &lt;fake-t<span class="plagiarism-match">oken&gt;dolor sit a</span>met.';
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should insert full line tokens for multiple matches in one line', () => {
        const mockMatches = [
            {
                from: {
                    column: 20,
                    line: 1,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 30,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
            {
                from: {
                    column: 1,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 5,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);
        const fileContent = 'Lorem ipsum <fake-token>dolor sit amet.';
        const expectedFileContent = '<span class="plagiarism-match">Lorem ipsum &lt;fake-token&gt;dolor sit amet.</span>';
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should insert exact tokens for multiple line matches', () => {
        const mockMatches = [
            {
                from: {
                    column: 20,
                    line: 1,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: {
                    column: 30,
                    line: 2,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);
        const fileContent = 'Lorem ipsum <fake-token>dolor sit amet.\nLorem ipsum <fake-token>dolor sit amet';
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);
        const expectedFileContent = 'Lorem ipsum &lt;fake-t<span class="plagiarism-match">oken&gt;dolor sit amet.\nLorem ipsum &lt;fake-token&gt;dolor sit a</span>met';

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should return a non-empty string even if matches have undefined "from" and "to" values for exact matches', () => {
        const mockMatches = [
            {
                from: undefined as unknown as PlagiarismSubmissionElement,
                to: {
                    column: 13,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
            {
                from: {
                    column: 1,
                    line: 2,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: undefined as unknown as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);
        fixture.changeDetectorRef.detectChanges();

        const fileContent = `Lorem ipsum dolor sit amet.\nConsetetur sadipscing elitr.`;
        const expectedFileContent = `Lorem ipsum dolor sit amet.\nConsetetur sadipscing elitr.`;

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });

    it('should return a non-empty string even if matches have undefined "from" and "to" values for full line matches', () => {
        const mockMatches = [
            {
                from: undefined as unknown as PlagiarismSubmissionElement,
                to: {
                    column: 13,
                    line: 1,
                    length: 5,
                } as PlagiarismSubmissionElement,
            },
            {
                from: {
                    column: 1,
                    line: 2,
                    length: 10,
                } as PlagiarismSubmissionElement,
                to: undefined as unknown as PlagiarismSubmissionElement,
            },
        ];
        vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue(mockMatches);
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        fixture.changeDetectorRef.detectChanges();

        const fileContent = `Lorem ipsum dolor sit amet.\nConsetetur sadipscing elitr.`;
        const expectedFileContent = `Lorem ipsum dolor sit amet.\nConsetetur sadipscing elitr.`;

        const updatedFileContent = comp.insertMatchTokens(fileContent);

        expect(updatedFileContent).toEqual(expectedFileContent);
    });
    it.each(['owner', 'staff-preview'] as const)('dispatches the explicit %s plagiarism purpose', (purpose) => {
        fixture.componentRef.setInput('viewingPurpose', purpose);
        const load = vi.spyOn(textSubmissionService, 'getTextSubmission').mockReturnValue(of({ text: 'Test' }));
        fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 2 } as PlagiarismSubmission);
        fixture.detectChanges();
        expect(load).toHaveBeenCalledWith(2, purpose);
    });

    describe('loading states and edge cases', () => {
        const position = (line: number, column: number, length = 1) => ({ line, column, length }) as PlagiarismSubmissionElement;

        const render = () => {
            fixture.detectChanges();
            return fixture.nativeElement as HTMLElement;
        };

        it('starts idle before any submission is loaded', () => {
            const freshFixture = TestBed.createComponent(TextSubmissionViewerComponent);

            expect(freshFixture.componentInstance.loading()).toBe(false);
            expect(freshFixture.componentInstance.isProgrammingExercise()).toBe(false);
            expect(freshFixture.componentInstance.cannotLoadFiles()).toBe(false);
        });

        it('shows a spinner while a text submission loads and renders its highlighted text afterwards', () => {
            const pending = new Subject<TextSubmission>();
            vi.spyOn(textSubmissionService, 'getTextSubmission').mockReturnValue(pending);
            fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 3 } as PlagiarismSubmission);

            const element = render();

            expect(comp.loading()).toBe(true);
            expect(element.querySelector('.plagiarism-submission-loader')).not.toBeNull();

            pending.next({ text: 'a < b' } as TextSubmission);
            render();

            expect(comp.loading()).toBe(false);
            expect(comp.fileContent()).toBe('a &lt; b');
            expect(element.querySelector('.plagiarism-submission-loader')).toBeNull();
            expect(element.querySelector('.text-submission-viewer')!.textContent).toBe('a < b');
        });

        it('shows empty content for a text submission without text', () => {
            vi.spyOn(textSubmissionService, 'getTextSubmission').mockReturnValue(of({} as TextSubmission));
            fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 3 } as PlagiarismSubmission);

            render();

            expect(comp.fileContent()).toBe('');
            expect(comp.loading()).toBe(false);
        });

        it('stops loading when the text submission cannot be fetched', () => {
            vi.spyOn(textSubmissionService, 'getTextSubmission').mockReturnValue(throwError(() => new Error('failed')));
            fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 3 } as PlagiarismSubmission);

            render();

            expect(comp.loading()).toBe(false);
            expect(comp.fileContent()).toBeUndefined();
        });

        it('loads the submission as text when the exercise is unknown', () => {
            fixture.componentRef.setInput('exercise', undefined);
            const textSpy = vi.spyOn(textSubmissionService, 'getTextSubmission').mockReturnValue(of({ text: 'plain' } as TextSubmission));
            const repositorySpy = vi.spyOn(repositoryService, 'getRepositoryContentForPlagiarismView');
            fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 4 } as PlagiarismSubmission);

            render();

            expect(textSpy).toHaveBeenCalledWith(4, 'owner');
            expect(repositorySpy).not.toHaveBeenCalled();
            expect(comp.fileContent()).toBe('plain');
        });

        it('does not load a text submission when the content is hidden', () => {
            const textSpy = vi.spyOn(textSubmissionService, 'getTextSubmission');
            fixture.componentRef.setInput('hideContent', true);
            comp.loading.set(false);

            fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 5 } as PlagiarismSubmission);
            render();

            expect(textSpy).not.toHaveBeenCalled();
            expect(comp.loading()).toBe(false);
        });

        it('requests the repository of the submission participation and stops loading once the files arrive', () => {
            fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
            const pending = new Subject<{ [fileName: string]: FileType }>();
            const repositorySpy = vi.spyOn(repositoryService, 'getRepositoryContentForPlagiarismView').mockReturnValue(pending);
            fixture.componentRef.setInput('plagiarismSubmission', { id: 4, submissionId: 6 } as PlagiarismSubmission);

            render();

            const expectedDomain: DomainChange = [DomainType.PARTICIPATION, { id: 6 }];
            expect(repositorySpy).toHaveBeenCalledWith(expectedDomain, 4);
            expect(comp.loading()).toBe(true);

            pending.next({ 'Main.java': FileType.FILE });

            expect(comp.loading()).toBe(false);
            expect(comp.files()).toEqual([{ file: 'Main.java', hasMatch: false }]);
        });

        it('marks no file as matching when there are no matches at all', () => {
            fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
            fixture.componentRef.setInput('matches', undefined);
            vi.spyOn(repositoryService, 'getRepositoryContentForPlagiarismView').mockReturnValue(of({ 'B.java': FileType.FILE, 'A.java': FileType.FILE }));
            fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 6 } as PlagiarismSubmission);

            render();

            expect(comp.files()).toEqual([
                { file: 'A.java', hasMatch: false },
                { file: 'B.java', hasMatch: false },
            ]);
        });

        it('shows a warning instead of the content when the files cannot be loaded', () => {
            fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
            vi.spyOn(repositoryService, 'getRepositoryContentForPlagiarismView').mockReturnValue(throwError(() => new Error('failed')));
            fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 6 } as PlagiarismSubmission);

            const element = render();

            expect(comp.loading()).toBe(false);
            expect(element.querySelector('.text-submission-viewer-warning')).not.toBeNull();
            expect(element.querySelector('.plagiarism-submission-loader')).toBeNull();
        });

        it('keeps loading a selected text file until its content arrives', () => {
            const pending = new Subject<{ fileContent: string }>();
            vi.spyOn(repositoryService, 'getFileForPlagiarismView').mockReturnValue(pending);
            comp.binaryFile.set(true);

            comp.handleFileSelect('src/Main.java');

            expect(comp.loading()).toBe(true);
            expect(comp.binaryFile()).toBe(false);

            pending.next({ fileContent: 'class Main {}' });

            expect(comp.loading()).toBe(false);
            expect(comp.fileContent()).toBe('class Main {}');
        });

        it('stops loading when a selected text file cannot be fetched', () => {
            vi.spyOn(repositoryService, 'getFileForPlagiarismView').mockReturnValue(throwError(() => new Error('failed')));

            comp.handleFileSelect('src/Main.java');

            expect(comp.loading()).toBe(false);
        });

        it('requests a selected file without a participation when no submission is set', () => {
            fixture.componentRef.setInput('plagiarismSubmission', undefined);
            const fileSpy = vi.spyOn(repositoryService, 'getFileForPlagiarismView').mockReturnValue(of({ fileContent: '' }));

            comp.handleFileSelect('src/Main.java');

            const expectedDomain: DomainChange = [DomainType.PARTICIPATION, { id: undefined }];
            expect(fileSpy).toHaveBeenCalledWith('src/Main.java', expectedDomain, undefined);
        });

        it('offers a download instead of rendering a selected binary file', () => {
            const element = render();

            comp.handleFileSelect('src/image.png');
            render();

            expect(comp.binaryFile()).toBe(true);
            expect(comp.loading()).toBe(false);
            expect(element.querySelector('.binaryFileDialogue')).not.toBeNull();
            expect(element.querySelector('.text-submission-viewer')).toBeNull();
        });

        it('names a downloaded file after the exercise short name and the student', () => {
            const downloadFileSpy = vi.spyOn(repositoryService, 'downloadFile').mockImplementation(() => {});
            fixture.componentRef.setInput('exercise', { id: 234, shortName: 'sorting', type: ExerciseType.PROGRAMMING } as Exercise);
            fixture.componentRef.setInput('plagiarismSubmission', { submissionId: 1, studentLogin: 'student' } as PlagiarismSubmission);
            comp.currentFile.set('Main.java');

            comp.downloadCurrentFile();

            expect(downloadFileSpy).toHaveBeenCalledWith('Main.java', 'sorting_student_Main.java');
        });

        it('uses a generic name for a downloaded file when neither exercise nor submission are known', () => {
            const downloadFileSpy = vi.spyOn(repositoryService, 'downloadFile').mockImplementation(() => {});
            fixture.componentRef.setInput('exercise', undefined);
            fixture.componentRef.setInput('plagiarismSubmission', undefined);
            comp.currentFile.set('Main.java');

            comp.downloadCurrentFile();

            expect(downloadFileSpy).toHaveBeenCalledWith('Main.java', 'exercise_undefined_Main.java');
        });

        it('returns only the matches of the selected file', () => {
            const matchesOfMain: FromToElement[] = [{ from: position(1, 1), to: position(1, 4) }];
            fixture.componentRef.setInput('matches', new Map([['Main.java', matchesOfMain]]));

            expect(comp.getMatchesForCurrentFile()).toEqual([]);

            comp.currentFile.set('Main.java');

            expect(comp.getMatchesForCurrentFile()).toBe(matchesOfMain);

            comp.currentFile.set('Other.java');

            expect(comp.getMatchesForCurrentFile()).toEqual([]);
        });

        it('returns no matches when no matches are known', () => {
            fixture.componentRef.setInput('matches', undefined);
            comp.currentFile.set('Main.java');

            expect(comp.getMatchesForCurrentFile()).toEqual([]);
        });

        it('highlights exact matches when the exercise is unknown', () => {
            fixture.componentRef.setInput('exercise', undefined);
            vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue([{ from: position(1, 1), to: position(1, 3, 2) }]);

            expect(comp.insertMatchTokens('abcdef\nsecond')).toBe('<span class="plagiarism-match">abcde</span>f\nsecond');
        });

        it('keeps the lines before a match that starts later in the text', () => {
            vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue([{ from: position(3, 3), to: position(3, 3, 1) }]);

            expect(comp.insertMatchTokens('first\nsecond\nthird')).toBe('first\nsecond\nth<span class="plagiarism-match">ir</span>d');
        });

        it('highlights a match starting at the very first character', () => {
            vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue([{ from: position(1, 0), to: position(1, 2, 1) }]);

            expect(comp.insertMatchTokens('abcdef')).toBe('<span class="plagiarism-match">abc</span>def');
        });

        it('keeps the line breaks of a match spanning several whole lines', () => {
            vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue([{ from: position(1, 1), to: position(3, 2, 1) }]);

            expect(comp.insertMatchTokens('one\ntwo\nthree\nfour')).toBe('<span class="plagiarism-match">one\ntwo\nthr</span>ee\nfour');
        });

        it('keeps the lines between two matches on distant lines', () => {
            vi.spyOn(comp, 'getMatchesForCurrentFile').mockReturnValue([
                { from: position(1, 1), to: position(1, 2, 1) },
                { from: position(4, 2), to: position(4, 3, 1) },
            ]);

            expect(comp.insertMatchTokens('abcd\nline2\nline3\nwxyz')).toBe('<span class="plagiarism-match">abc</span>d\nline2\nline3\nw<span class="plagiarism-match">xyz</span>');
        });
    });
});
