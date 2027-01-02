import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockEntityDeletionService } from 'test/helpers/mocks/service/mock-entity-deletion.service';
import { EntityDeletionService } from 'app/shared-ui/delete-dialog/service/entity-deletion.service';
import { EntityDeletionProgress, EntityDeletionStatus, EntityDeletionType } from 'app/shared-ui/delete-dialog/entity-deletion-progress.model';
import { HyperionBriefDialogComponent } from 'app/hyperion/exercise-generation/create/hyperion-brief-dialog.component';
import { HyperionExerciseGenerationService } from 'app/hyperion/exercise-generation/hyperion-exercise-generation.service';
import { HyperionJobRegistryService } from 'app/hyperion/exercise-generation/state/hyperion-job-registry.service';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { DifficultyLevel } from 'app/exercise/shared/entities/exercise/exercise.model';
import { HyperionMetadataSuggestion } from 'app/hyperion/exercise-generation/hyperion-generation-stream.model';

const COURSE_ID = 7;
const BRIEF = 'a'.repeat(60);
const CREATED_EXERCISE = { id: 42, title: 'AI draft exercise' } as ProgrammingExercise;
const SUGGESTION: HyperionMetadataSuggestion = {
    title: 'Bounded Stack',
    shortName: 'boundedstack',
    packageName: 'de.tum.cit.aet.boundedstack',
    difficulty: 'EASY',
    maxPoints: 10,
};

describe('HyperionBriefDialogComponent', () => {
    let fixture: ComponentFixture<HyperionBriefDialogComponent>;
    let component: HyperionBriefDialogComponent;
    let programmingExerciseService: ProgrammingExerciseService;
    let generationService: HyperionExerciseGenerationService;
    let registry: { track: ReturnType<typeof vi.fn>; markSeen: ReturnType<typeof vi.fn> };
    let navigateSpy: ReturnType<typeof vi.spyOn>;
    let suggestMetadataSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(async () => {
        registry = { track: vi.fn(), markSeen: vi.fn() };
        await TestBed.configureTestingModule({
            imports: [HyperionBriefDialogComponent],
            providers: [
                provideRouter([]),
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => true } },
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: HyperionJobRegistryService, useValue: registry },
                { provide: EntityDeletionService, useClass: MockEntityDeletionService },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(HyperionBriefDialogComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', COURSE_ID);
        programmingExerciseService = TestBed.inject(ProgrammingExerciseService);
        generationService = TestBed.inject(HyperionExerciseGenerationService);
        navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        suggestMetadataSpy = vi.spyOn(generationService, 'suggestMetadata').mockReturnValue(of(SUGGESTION));
        vi.spyOn(generationService, 'getSupportedGenerationLanguages').mockReturnValue(of([ProgrammingLanguage.JAVA]));
        component.visible.set(true);
        fixture.detectChanges();
    });

    function reopenWith(languages: ProgrammingLanguage[]) {
        component.visible.set(false);
        fixture.detectChanges();
        vi.mocked(generationService.getSupportedGenerationLanguages).mockReturnValue(of(languages));
        component.visible.set(true);
        fixture.detectChanges();
    }

    it.each([
        [ProgrammingLanguage.PYTHON, undefined],
        [ProgrammingLanguage.C, ProjectType.GCC],
        [ProgrammingLanguage.OCAML, undefined],
    ])('offers %s only with a qualified worker and preserves the selection during metadata derivation', async (language, projectType) => {
        expect(document.getElementById(`hyperion-language-${language}`)).toBeNull();
        reopenWith([ProgrammingLanguage.JAVA, language]);
        expect(component.language()).toBe(ProgrammingLanguage.JAVA);
        const choice = document.getElementById(`hyperion-language-${language}`) as HTMLInputElement;
        expect(choice).not.toBeNull();
        choice.click();
        await fixture.whenStable();
        expect(component.language()).toBe(language);
        const metadata = new Subject<HyperionMetadataSuggestion>();
        suggestMetadataSpy.mockReturnValue(metadata);
        setupSucceeds();
        const start = vi.spyOn(generationService, 'generate').mockReturnValue(of({ jobId: 'choice-run' }));
        component.brief.set(BRIEF);
        component.generate();
        fixture.detectChanges();
        await fixture.whenStable();
        expect(choice.disabled).toBe(true);
        component.language.set(ProgrammingLanguage.JAVA);
        metadata.next(SUGGESTION);
        expect(suggestMetadataSpy).toHaveBeenCalledExactlyOnceWith(COURSE_ID, BRIEF, undefined);
        const [draft, empty] = vi.mocked(programmingExerciseService.automaticSetup).mock.calls[0];
        expect(empty).toBe(false);
        expect(draft.programmingLanguage).toBe(language);
        expect(draft.packageName).toBeUndefined();
        expect(draft.projectType).toBe(projectType);
        expect(draft.buildConfig?.checkoutSolutionRepository).toBe(language === ProgrammingLanguage.OCAML);
        expect(draft.staticCodeAnalysisEnabled).toBe(false);
        expect(draft.releaseDate?.isAfter(dayjs())).toBe(true);
        expect(start).toHaveBeenCalledExactlyOnceWith(42, { mode: 'GENERATE', prompt: BRIEF });
    });

    it('keeps an unavailable language until the instructor clears the brief or explicitly picks another language', () => {
        reopenWith([ProgrammingLanguage.PYTHON]);
        component.brief.set(BRIEF);
        reopenWith([ProgrammingLanguage.JAVA]);
        expect(component.language()).toBe(ProgrammingLanguage.PYTHON);
        component.brief.set('');
        expect(component.language()).toBe(ProgrammingLanguage.JAVA);
    });

    it('clears course-specific brief text and blocks setup after a failed language lookup', () => {
        component.brief.set(BRIEF);
        fixture.componentRef.setInput('courseId', COURSE_ID + 1);
        fixture.detectChanges();
        expect(component.brief()).toBe('');
        component.visible.set(false);
        fixture.detectChanges();
        vi.mocked(generationService.getSupportedGenerationLanguages).mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
        component.visible.set(true);
        fixture.detectChanges();
        expect(query('hyperion-brief-unavailable')).not.toBeNull();
        component.brief.set(BRIEF);
        component.generate();
        expect(suggestMetadataSpy).not.toHaveBeenCalled();
    });

    it('never sends a Python brief to a Java worker when capacity changes', () => {
        reopenWith([ProgrammingLanguage.PYTHON]);
        expect(component.language()).toBe(ProgrammingLanguage.PYTHON);
        component.brief.set(BRIEF);
        reopenWith([ProgrammingLanguage.JAVA]);
        component.generate();
        expect(component.canGenerate()).toBe(false);
        expect(suggestMetadataSpy).not.toHaveBeenCalled();
        reopenWith([]);
        expect(query('hyperion-brief-unavailable')).not.toBeNull();
        expect(component.canGenerate()).toBe(false);
    });

    function setupSucceeds(): void {
        vi.spyOn(programmingExerciseService, 'automaticSetup').mockReturnValue(of(new HttpResponse({ body: CREATED_EXERCISE })));
    }

    function query(testId: string): Element | null {
        return document.body.querySelector(`[data-testid="${testId}"]`);
    }

    function startFails(): void {
        setupSucceeds();
        vi.spyOn(generationService, 'generate').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503, error: { errorKey: 'generationCapacityUnavailable' } })));
        component.brief.set(BRIEF);
        component.generate();
    }

    it.each([
        ['a'.repeat(39), false],
        ['a'.repeat(40), true],
        ['a'.repeat(8000), true],
        ['a'.repeat(8001), false],
        [' '.repeat(60), false],
    ])('validates brief length without metadata inputs (case %#)', (brief, valid) => {
        component.brief.set(brief as string);
        expect(component.canGenerate()).toBe(valid);
    });

    it('renders one brief field and a timing/review note without optional panels or background model calls', () => {
        expect(query('hyperion-brief-input')).not.toBeNull();
        expect(document.body.querySelectorAll('textarea')).toHaveLength(1);
        expect(document.body.querySelector('tumaet-ui-panel')).toBeNull();
        expect(query('hyperion-brief-derived-metadata')).toBeNull();
        expect(query('hyperion-brief-commitment')?.tagName).toBe('P');
        expect(document.body.querySelector('#hyperion-brief-label')?.getAttribute('for')).toBe('hyperion-brief');
        expect(query('hyperion-brief-input')?.getAttribute('aria-describedby')).toBe('hyperion-brief-hint');
        expect(query('hyperion-title-input')).toBeNull();
        expect(query('hyperion-short-name-input')).toBeNull();
        expect(query('hyperion-brief-suggest')).toBeNull();
        expect(document.body.querySelector('tumaet-ui-select-button')).toBeNull();
        expect(suggestMetadataSpy).not.toHaveBeenCalled();
    });

    describe('optional brief questions', () => {
        const url = '/api/hyperion/courses/7/programming-exercises/generation/brief-questions';
        const questions = [
            { question: 'What should students practise?', recommendation: 'Practise protecting invariants.' },
            { question: 'Which code should be provided?', recommendation: 'Supply the method signatures.' },
            { question: 'Which cases should the tests check?', recommendation: 'Check stack underflow.' },
        ];

        function ask(brief = BRIEF) {
            component.brief.set(brief);
            fixture.detectChanges();
            query('hyperion-clarify-brief')!.querySelector('button')!.click();
            fixture.detectChanges();
            return TestBed.inject(HttpTestingController).expectOne(url);
        }

        function click(id: string) {
            (query(id) as HTMLButtonElement).click();
            fixture.detectChanges();
        }

        function edit(field: HTMLTextAreaElement | HTMLInputElement, value: string) {
            field.value = value;
            field.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        }

        function addCase(call: string, expected: string, index = 0) {
            click('hyperion-add-example');
            edit(query('hyperion-example-input-' + index) as HTMLInputElement, call);
            edit(query('hyperion-example-expected-' + index) as HTMLInputElement, expected);
        }

        it.each([
            [ProgrammingLanguage.JAVA, 'Fare.calculate(5, -2)', '1.50'],
            [ProgrammingLanguage.PYTHON, 'fare.calculate(5)', 'true'],
            [ProgrammingLanguage.C, '5 3', 'total 8'],
            [ProgrammingLanguage.OCAML, 'calculate 5 (-2)', '3'],
        ])('includes only confirmed %s examples in the generated and frozen brief', (language, call, expected) => {
            reopenWith([language as ProgrammingLanguage]);
            setupSucceeds();
            const start = vi.spyOn(generationService, 'generate').mockReturnValue(of({ jobId: 'example-run' }));
            component.brief.set(BRIEF);
            addCase(call, expected);
            expect(component.canGenerate()).toBe(true);
            component.generate();
            const prompt = BRIEF + '\n@example ' + call + ' => ' + expected;
            expect(start).toHaveBeenCalledExactlyOnceWith(42, { mode: 'GENERATE', prompt });
            expect(suggestMetadataSpy).toHaveBeenCalledWith(COURSE_ID, prompt, language === ProgrammingLanguage.JAVA ? ProjectType.GRADLE_GRADLE : undefined);
            expect(component['examples']()).toEqual([]);
        });

        it('rejects duplicate inputs, unsupported expressions, embedded directives and briefs over the limit before provisioning', () => {
            component.brief.set(BRIEF);
            addCase('Fare.calculate(5)', '2');
            addCase('Fare.calculate( 5 )', '3', 1);
            expect(component.canGenerate()).toBe(false);
            expect(query('hyperion-example-error')).not.toBeNull();
            click('hyperion-example-remove-1');
            expect(component.canGenerate()).toBe(true);
            component.brief.set('a'.repeat(8000));
            fixture.detectChanges();
            expect(component.canGenerate()).toBe(false);
            expect(query('hyperion-brief-error')).not.toBeNull();
            component.brief.set(BRIEF + '\n@example');
            expect(component.canGenerate()).toBe(false);
            component.brief.set(BRIEF + '\n@example Other.call(2) => 3');
            expect(component.canGenerate()).toBe(false);
            component.brief.set(BRIEF);
            edit(query('hyperion-example-input-0') as HTMLInputElement, 'Fare.calculate(5); other()');
            expect(component.canGenerate()).toBe(false);
            component.generate();
            expect(suggestMetadataSpy).not.toHaveBeenCalled();
            fixture.componentRef.setInput('courseId', 8);
            fixture.detectChanges();
            expect(query('hyperion-examples')).toBeNull();
        });

        it('keeps suggested examples editable and separate from the brief until generation', async () => {
            const recommendation = '@example Fare.calculate(0) => 1\n@example Fare.calculate(5) => 2';
            ask().flush([{ question: 'How much do zero or five stops cost?', recommendation }]);
            fixture.detectChanges();
            await fixture.whenStable();
            expect(component['examples']()).toEqual([]);
            expect((query('hyperion-answer-0') as HTMLTextAreaElement).value).toBe('Fare.calculate(0) => 1\nFare.calculate(5) => 2');
            click('hyperion-apply-answers');
            await fixture.whenStable();
            expect(component.brief()).toBe(BRIEF);
            expect((query('hyperion-example-input-1') as HTMLInputElement).value).toBe('Fare.calculate(5)');
            click('hyperion-example-remove-1');
            edit(query('hyperion-example-expected-0') as HTMLInputElement, '0');
            setupSucceeds();
            const start = vi.spyOn(generationService, 'generate').mockReturnValue(of({ jobId: 'example-run' }));
            component.generate();
            expect(start).toHaveBeenCalledExactlyOnceWith(42, { mode: 'GENERATE', prompt: BRIEF + '\n@example Fare.calculate(0) => 0' });
        });

        it('keeps entered examples when clarifying again and ignores skipped suggestions', async () => {
            component.brief.set(BRIEF);
            addCase('Fare.calculate(5)', '2');
            const request = ask();
            expect(request.request.body.prompt).toContain('@example Fare.calculate(5) => 2');
            request.flush([{ question: 'What about zero?', recommendation: '@example Fare.calculate(0) => 0' }, questions[0]]);
            fixture.detectChanges();
            click('hyperion-skip-0');
            click('hyperion-apply-answers');
            await fixture.whenStable();
            expect(component.brief()).toContain(questions[0].recommendation);
            expect((query('hyperion-example-input-0') as HTMLInputElement).value).toBe('Fare.calculate(5)');
            expect(query('hyperion-example-input-1')).toBeNull();
        });

        it('offers questions only for a non-blank idea and makes no extra call on direct generation', () => {
            component.brief.set('   ');
            fixture.detectChanges();
            expect(query('hyperion-clarify-brief')!.querySelector('button')!.disabled).toBe(true);
            setupSucceeds();
            vi.spyOn(generationService, 'generate').mockReturnValue(of({ jobId: 'direct' }));
            component.brief.set(BRIEF);
            fixture.detectChanges();
            component.generate();
            TestBed.inject(HttpTestingController).expectNone(url);
        });

        it('lets an instructor keep, edit or skip suggestions, then review and edit the full brief before starting', async () => {
            setupSucceeds();
            const start = vi.spyOn(generationService, 'generate').mockReturnValue(of({ jobId: 'clarified' }));
            const request = ask('Build a stack.');
            expect(request.request.method).toBe('POST');
            expect(request.request.body).toEqual({ prompt: 'Programming language: JAVA\nBuild a stack.' });
            expect(request.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
            expect(query('hyperion-questions-loading')).not.toBeNull();
            expect(query('hyperion-brief-generate')).toBeNull();
            request.flush(questions);
            fixture.detectChanges();
            await fixture.whenStable();
            const first = query('hyperion-answer-0') as HTMLTextAreaElement;
            const second = query('hyperion-answer-1') as HTMLTextAreaElement;
            expect(first.value).toBe(questions[0].recommendation);
            expect(first.labels![0].textContent).toContain(questions[0].question);
            expect(document.activeElement).toBe(first);
            edit(second, 'Supply only the class declaration.');
            click('hyperion-skip-1');
            await fixture.whenStable();
            expect(second.disabled).toBe(true);
            click('hyperion-skip-1');
            await fixture.whenStable();
            expect(second.value).toBe('Supply only the class declaration.');
            click('hyperion-skip-2');
            click('hyperion-apply-answers');
            await fixture.whenStable();
            const field = query('hyperion-brief-input') as HTMLTextAreaElement;
            expect(document.activeElement).toBe(field);
            expect(field.value).toBe(
                'Build a stack.\n\nWhat should students practise?\nPractise protecting invariants.\n\nWhich code should be provided?\nSupply only the class declaration.',
            );
            expect(field.readOnly).toBe(false);
            expect(suggestMetadataSpy).not.toHaveBeenCalled();
            expect(programmingExerciseService.automaticSetup).not.toHaveBeenCalled();
            expect(start).not.toHaveBeenCalled();

            const final = field.value + ' Verify that a rejected push preserves the stack.';
            edit(field, final);
            component.generate();
            expect(suggestMetadataSpy).toHaveBeenCalledExactlyOnceWith(COURSE_ID, final, ProjectType.GRADLE_GRADLE);
            expect(start).toHaveBeenCalledExactlyOnceWith(42, { mode: 'GENERATE', prompt: final });
        });

        it('keeps the original and prevents an accidental start while deciding what to include', () => {
            const request = ask();
            component.generate();
            request.flush(questions);
            fixture.detectChanges();
            component.generate();
            expect(suggestMetadataSpy).not.toHaveBeenCalled();
            click('hyperion-keep-brief');
            expect(component.brief()).toBe(BRIEF);
            expect(component.canGenerate()).toBe(true);
        });

        it('keeps the question with a short answer and counts both against the length limit without clipping', () => {
            const question = 'Should students design their own public API?';
            const addition = '\n\n' + question + '\nYes';
            const original = 'a'.repeat(8000 - addition.length);
            ask(original).flush([{ question, recommendation: 'Supply the method signatures.' }]);
            fixture.detectChanges();
            expect(query('hyperion-answers-too-long')).not.toBeNull();
            expect((query('hyperion-apply-answers') as HTMLButtonElement).disabled).toBe(true);
            const first = query('hyperion-answer-0') as HTMLTextAreaElement;
            edit(first, '   ');
            expect((query('hyperion-apply-answers') as HTMLButtonElement).disabled).toBe(true);
            edit(first, 'Yes!');
            expect(query('hyperion-answers-too-long')).not.toBeNull();
            edit(first, 'Yes');
            click('hyperion-apply-answers');
            expect(component.brief()).toBe(original + addition);
        });

        it.each(['cancel', 'close', 'course', 'brief'])('cancels the request and ignores late answers on %s', (action) => {
            const request = ask();
            if (action === 'cancel') {
                click('hyperion-keep-brief');
            } else if (action === 'close') {
                component.close();
                fixture.detectChanges();
                component.visible.set(true);
            } else if (action === 'course') {
                fixture.componentRef.setInput('courseId', COURSE_ID + 1);
            } else {
                component.brief.set('An unrelated exercise');
            }
            fixture.detectChanges();
            expect(request.cancelled).toBe(true);
            expect(query('hyperion-questions-loading')).toBeNull();
            expect(suggestMetadataSpy).not.toHaveBeenCalled();
        });

        it.each(['failed', 'empty'])('preserves the original and allows direct generation after a %s response', (outcome) => {
            const request = ask();
            if (outcome === 'failed') {
                request.flush({}, { status: 503, statusText: 'Unavailable' });
            } else {
                request.flush([]);
            }
            fixture.detectChanges();
            expect(query('hyperion-questions-' + outcome)).not.toBeNull();
            expect(component.brief()).toBe(BRIEF);
            expect(component.canGenerate()).toBe(true);
            expect(suggestMetadataSpy).not.toHaveBeenCalled();
            component.brief.set(BRIEF + '!');
            fixture.detectChanges();
            expect(query('hyperion-questions-' + outcome)).toBeNull();
        });
    });

    it('lets a keyboard user insert an example and sends the edited text on both start attempts', async () => {
        setupSucceeds();
        const start = vi
            .spyOn(generationService, 'generate')
            .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
            .mockReturnValueOnce(of({ jobId: 'retry-job' }));
        await fixture.whenStable();
        const trigger = query('hyperion-brief-source')!.querySelector('button')!;
        trigger.focus();
        for (const key of ['End', 'Enter']) {
            trigger.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
            fixture.detectChanges();
        }
        const insert = query('hyperion-brief-insert')!.querySelector('button')!;
        insert.focus();
        insert.click();
        fixture.detectChanges();
        await fixture.whenStable();
        const textarea = query('hyperion-brief-input') as HTMLTextAreaElement;
        expect(document.activeElement).toBe(textarea);
        expect(textarea.value).toContain('routes.text');
        const edited = textarea.value + ' Include a disconnected station.';
        textarea.value = edited;
        textarea.dispatchEvent(new Event('input'));
        component.generate();
        component.retryStart();
        expect(suggestMetadataSpy).toHaveBeenCalledExactlyOnceWith(COURSE_ID, edited, ProjectType.GRADLE_GRADLE);
        expect(start).toHaveBeenCalledTimes(2);
        for (const [, request] of start.mock.calls) {
            expect(request.prompt).toBe(edited);
        }
    });

    it('clears the brief when navigating to a different course', () => {
        component.brief.set(BRIEF);
        fixture.componentRef.setInput('courseId', COURSE_ID + 1);
        fixture.detectChanges();
        expect(component.brief()).toBe('');
        expect(component.canGenerate()).toBe(false);
    });

    it('shows validation only after leaving the brief and never starts invalid input', () => {
        component.brief.set('short');
        fixture.detectChanges();
        expect(query('hyperion-brief-error')).toBeNull();
        component.briefTouched.set(true);
        fixture.detectChanges();
        expect(query('hyperion-brief-error')).not.toBeNull();
        expect(query('hyperion-brief-input')?.getAttribute('aria-describedby')).toBe('hyperion-brief-hint hyperion-brief-error');
        expect(query('hyperion-brief-input')?.getAttribute('aria-invalid')).toBe('true');
        component.generate();
        expect(suggestMetadataSpy).not.toHaveBeenCalled();
    });

    it('derives metadata, creates a Gradle draft and starts the same brief', () => {
        setupSucceeds();
        const start = vi.spyOn(generationService, 'generate').mockReturnValue(of({ jobId: 'job-1' }));
        const created = vi.spyOn(component.exerciseCreated, 'emit');
        component.brief.set(`  ${BRIEF}  `);
        component.generate();
        expect(suggestMetadataSpy).toHaveBeenCalledExactlyOnceWith(COURSE_ID, BRIEF, ProjectType.GRADLE_GRADLE);
        const [draft, flag] = vi.mocked(programmingExerciseService.automaticSetup).mock.calls[0];
        expect(flag).toBe(true);
        expect(draft).toMatchObject({
            title: SUGGESTION.title,
            shortName: SUGGESTION.shortName,
            packageName: SUGGESTION.packageName,
            maxPoints: 10,
            difficulty: DifficultyLevel.EASY,
            projectType: ProjectType.GRADLE_GRADLE,
            programmingLanguage: 'JAVA',
            problemStatement: '',
            course: { id: COURSE_ID },
            allowOnlineEditor: true,
            allowOfflineIde: true,
        });
        expect(draft.releaseDate?.isAfter(dayjs().add(6, 'month'))).toBe(true);
        expect(start).toHaveBeenCalledExactlyOnceWith(42, { mode: 'GENERATE', prompt: BRIEF });
        expect(created).toHaveBeenCalledExactlyOnceWith(CREATED_EXERCISE);
        expect(registry.track).toHaveBeenCalledWith({ jobId: 'job-1', exerciseId: 42, courseId: COURSE_ID, exerciseTitle: CREATED_EXERCISE.title, mode: 'GENERATE' });
        expect(navigateSpy).toHaveBeenCalledWith([], { queryParams: { aiRun: 'authoring:42:job-1' }, queryParamsHandling: 'merge' });
        expect(component.visible()).toBe(false);
    });

    it('freezes the brief and course and blocks duplicate submits and closing during preparation', async () => {
        const pending = new Subject<HyperionMetadataSuggestion>();
        suggestMetadataSpy.mockReturnValue(pending);
        setupSucceeds();
        const start = vi.spyOn(generationService, 'generate').mockReturnValue(of({ jobId: 'job-1' }));
        const back = vi.spyOn(component.backRequested, 'emit');
        component.brief.set(BRIEF);
        component.generate();
        component.generate();
        component.close();
        component.back();
        expect(component.visible()).toBe(true);
        expect(back).not.toHaveBeenCalled();
        expect(component.canGenerate()).toBe(false);
        fixture.detectChanges();
        await fixture.whenStable();
        expect((query('hyperion-brief-input') as HTMLTextAreaElement).disabled).toBe(true);
        component.brief.set('a different brief');
        fixture.componentRef.setInput('courseId', 99);
        pending.next(SUGGESTION);
        expect(suggestMetadataSpy).toHaveBeenCalledTimes(1);
        expect(start).toHaveBeenCalledWith(42, { mode: 'GENERATE', prompt: BRIEF });
        expect(vi.mocked(programmingExerciseService.automaticSetup).mock.calls[0][0].course?.id).toBe(COURSE_ID);
        expect(navigateSpy).toHaveBeenCalledWith([], { queryParams: { aiRun: 'authoring:42:job-1' }, queryParamsHandling: 'merge' });
    });

    it('does not create anything when metadata cannot be obtained, and preserves the brief for retry', () => {
        suggestMetadataSpy.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        const setup = vi.spyOn(programmingExerciseService, 'automaticSetup');
        component.brief.set(BRIEF);
        component.generate();
        expect(setup).not.toHaveBeenCalled();
        expect(component.setupFailed()).toBe(true);
        expect(component.provisioning()).toBe(false);
        expect(component.canGenerate()).toBe(true);
        expect(component.brief()).toBe(BRIEF);
    });

    it.each(['titleAlreadyExists', 'shortnameAlreadyExists'])('re-derives once after a concurrent %s conflict', (errorKey) => {
        const replacement = { ...SUGGESTION, title: 'Bounded Stack 2', shortName: 'boundedstack2' };
        suggestMetadataSpy.mockReturnValueOnce(of(SUGGESTION)).mockReturnValueOnce(of(replacement));
        const setup = vi
            .spyOn(programmingExerciseService, 'automaticSetup')
            .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey } })))
            .mockReturnValueOnce(of(new HttpResponse({ body: CREATED_EXERCISE })));
        vi.spyOn(generationService, 'generate').mockReturnValue(of({ jobId: 'job-1' }));
        component.brief.set(BRIEF);
        component.generate();
        expect(setup).toHaveBeenCalledTimes(2);
        expect(setup.mock.calls[1][0].shortName).toBe(replacement.shortName);
        expect(suggestMetadataSpy).toHaveBeenCalledTimes(2);
    });

    it('bounds name conflict recovery and exposes a retryable failure', () => {
        const setup = vi
            .spyOn(programmingExerciseService, 'automaticSetup')
            .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'titleAlreadyExists' } })));
        component.brief.set(BRIEF);
        component.generate();
        expect(setup).toHaveBeenCalledTimes(2);
        expect(suggestMetadataSpy).toHaveBeenCalledTimes(2);
        expect(component.setupFailed()).toBe(true);
        expect(component.canGenerate()).toBe(true);
    });

    it('does not retry unrelated setup failures', () => {
        const setup = vi.spyOn(programmingExerciseService, 'automaticSetup').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
        component.brief.set(BRIEF);
        component.generate();
        expect(setup).toHaveBeenCalledTimes(1);
        expect(component.setupFailed()).toBe(true);
        expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('rejects a setup response without an exercise ID', () => {
        vi.spyOn(programmingExerciseService, 'automaticSetup').mockReturnValue(of(new HttpResponse<ProgrammingExercise>({})));
        const start = vi.spyOn(generationService, 'generate');
        component.brief.set(BRIEF);
        component.generate();
        expect(start).not.toHaveBeenCalled();
        expect(component.setupFailed()).toBe(true);
    });

    it('keeps a created draft and retries its run without deriving or creating again', () => {
        startFails();
        expect(component.createdExercise()?.id).toBe(42);
        expect(component.canGenerate()).toBe(false);
        fixture.detectChanges();
        expect(query('hyperion-brief-start-failed')).not.toBeNull();
        component.generate();
        component.brief.set('changed after the failed start');
        vi.mocked(generationService.generate).mockReturnValue(of({ jobId: 'retry-job' }));
        component.retryStart();
        expect(suggestMetadataSpy).toHaveBeenCalledTimes(1);
        expect(programmingExerciseService.automaticSetup).toHaveBeenCalledTimes(1);
        expect(generationService.generate).toHaveBeenLastCalledWith(42, { mode: 'GENERATE', prompt: BRIEF });
        expect(navigateSpy).toHaveBeenCalledOnce();
    });

    it.each([0, 409])('reattaches to an owned run after an ambiguous start response (%s)', (status) => {
        setupSucceeds();
        vi.spyOn(generationService, 'generate').mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
        vi.spyOn(generationService, 'getStatus').mockReturnValue(
            of({
                jobId: 'accepted-job',
                running: true,
                events: [],
                fileChanges: [],
                ownedByCaller: true,
                cancellable: true,
                revertAvailable: false,
                accountingState: 'PENDING',
                artifactsRetained: false,
            }),
        );
        component.brief.set(BRIEF);
        component.generate();
        expect(generationService.getStatus).toHaveBeenCalledExactlyOnceWith(42);
        expect(registry.track).toHaveBeenCalledWith(expect.objectContaining({ jobId: 'accepted-job', exerciseId: 42 }));
        expect(programmingExerciseService.automaticSetup).toHaveBeenCalledTimes(1);
        expect(component.visible()).toBe(false);
    });

    it("does not attach to another instructor's run", () => {
        setupSucceeds();
        vi.spyOn(generationService, 'generate').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
        vi.spyOn(generationService, 'getStatus').mockReturnValue(
            of({
                jobId: 'other-job',
                running: true,
                events: [],
                fileChanges: [],
                ownedByCaller: false,
                cancellable: false,
                revertAvailable: false,
                accountingState: 'INCOMPLETE',
                artifactsRetained: false,
            }),
        );
        component.brief.set(BRIEF);
        component.generate();
        expect(registry.track).not.toHaveBeenCalled();
        expect(component.startError()?.status).toBe(409);
        expect(component.createdExercise()?.id).toBe(42);
    });

    it('allows back and close while idle without starting generation', () => {
        const back = vi.spyOn(component.backRequested, 'emit');
        component.back();
        expect(back).toHaveBeenCalledOnce();
        component.close();
        expect(component.visible()).toBe(false);
        expect(suggestMetadataSpy).not.toHaveBeenCalled();
    });

    it('preserves the draft when an ambiguous start cannot be reconciled', () => {
        setupSucceeds();
        vi.spyOn(generationService, 'generate').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
        vi.spyOn(generationService, 'getStatus').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
        component.brief.set(BRIEF);
        component.generate();
        expect(component.createdExercise()?.id).toBe(42);
        expect(component.startError()?.status).toBe(0);
        expect(component.busy()).toBe(false);
        expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('prevents deletion or duplicate retry while a start is pending', () => {
        startFails();
        const pending = new Subject<{ jobId: string }>();
        vi.mocked(generationService.generate).mockReturnValue(pending);
        const remove = vi.spyOn(programmingExerciseService, 'delete');
        component.retryStart();
        component.retryStart();
        component.deleteCreatedExercise();
        expect(generationService.generate).toHaveBeenCalledTimes(2);
        expect(remove).not.toHaveBeenCalled();
    });

    it('deletes only the unused draft and preserves the brief', () => {
        const deleted = vi.spyOn(component.exerciseDeleted, 'emit');
        startFails();
        const pending = new Subject<HttpResponse<void>>();
        const remove = vi.spyOn(programmingExerciseService, 'delete').mockReturnValue(pending);
        component.deleteCreatedExercise();
        component.deleteCreatedExercise();
        component.retryStart();
        expect(remove).toHaveBeenCalledExactlyOnceWith(42, false, false);
        expect(generationService.generate).toHaveBeenCalledTimes(1);
        expect(deleted).not.toHaveBeenCalled();
        pending.next(new HttpResponse<void>({}));
        expect(deleted).toHaveBeenCalledExactlyOnceWith(42);
        expect(component.createdExercise()).toBeUndefined();
        expect(component.startError()).toBeUndefined();
        expect(component.brief()).toBe(BRIEF);
        expect(component.canGenerate()).toBe(true);
    });

    it('hands the draft to the background deletion and treats the accepted request as not finished', () => {
        const deleted = vi.spyOn(component.exerciseDeleted, 'emit');
        startFails();
        const deletionService = TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService;
        const ended$ = new Subject<EntityDeletionProgress>();
        deletionService.delete.mockReturnValueOnce(ended$);
        vi.spyOn(programmingExerciseService, 'delete').mockReturnValue(of(new HttpResponse<void>({ status: 202 })));

        component.deleteCreatedExercise();

        expect(deletionService.delete).toHaveBeenCalledWith(
            expect.objectContaining({ entityType: EntityDeletionType.EXERCISE, entityId: 42, title: 'AI draft exercise' }),
            expect.anything(),
            { silent: true },
        );
        // the request was accepted, but the deletion still runs: the draft stays, nothing is retried, nothing is announced as deleted
        expect(component.deleting()).toBe(true);
        expect(component.createdExercise()?.id).toBe(42);
        expect(deleted).not.toHaveBeenCalled();
        component.retryStart();
        expect(generationService.generate).toHaveBeenCalledTimes(1);

        ended$.next({
            entityType: EntityDeletionType.EXERCISE,
            entityId: 42,
            status: EntityDeletionStatus.COMPLETED,
            stepsCompleted: 1,
            totalSteps: 1,
            itemsProcessed: 0,
            totalItems: 0,
            weightedProgressPercent: 100,
        });
        expect(deleted).toHaveBeenCalledExactlyOnceWith(42);
        expect(component.createdExercise()).toBeUndefined();
    });

    it('keeps the draft visible and offers another attempt when the background deletion failed', () => {
        const deleted = vi.spyOn(component.exerciseDeleted, 'emit');
        startFails();
        const deletionService = TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService;
        deletionService.status = EntityDeletionStatus.FAILED;
        vi.spyOn(programmingExerciseService, 'delete').mockReturnValue(of(new HttpResponse<void>({ status: 202 })));

        component.deleteCreatedExercise();

        expect(component.deleting()).toBe(false);
        expect(component.deleteFailed()).toBe(true);
        expect(deleted).not.toHaveBeenCalled();
        expect(component.createdExercise()?.id).toBe(42);
        expect(component.busy()).toBe(false);
    });

    it('keeps recovery available when deletion fails', () => {
        const deleted = vi.spyOn(component.exerciseDeleted, 'emit');
        startFails();
        vi.spyOn(programmingExerciseService, 'delete').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        component.deleteCreatedExercise();
        expect(component.deleteFailed()).toBe(true);
        expect(deleted).not.toHaveBeenCalled();
        expect(component.createdExercise()?.id).toBe(42);
        expect(component.busy()).toBe(false);
    });

    it('does not create or delete without the corresponding user action', () => {
        const remove = vi.spyOn(programmingExerciseService, 'delete');
        const start = vi.spyOn(generationService, 'generate');
        component.retryStart();
        component.deleteCreatedExercise();
        expect(start).not.toHaveBeenCalled();
        expect(remove).not.toHaveBeenCalled();
    });
});
