import dayjs from 'dayjs/esm';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizQuestionType } from 'app/quiz/shared/entities/quiz-question.model';
import { adaptationChips, supportsAiVariantGeneration, variantGenerationBlocker } from './exercise-variant-ai-modal.utils';

describe('supportsAiVariantGeneration', () => {
    const exerciseOfType = (type: ExerciseType) => ({ id: 1, type }) as Exercise;

    const quizWith = (overrides: Partial<QuizExercise>) => ({ id: 1, type: ExerciseType.QUIZ, ...overrides }) as QuizExercise;

    it('supports only programming configurations verified by the isolated authoring worker', () => {
        const exercise = { id: 1, type: ExerciseType.PROGRAMMING, programmingLanguage: ProgrammingLanguage.JAVA, projectType: ProjectType.PLAIN_GRADLE } as ProgrammingExercise;
        expect(supportsAiVariantGeneration(exercise)).toBe(true);
        expect(supportsAiVariantGeneration({ ...exercise, projectType: ProjectType.PLAIN_MAVEN } as ProgrammingExercise)).toBe(true);
        expect(supportsAiVariantGeneration({ ...exercise, projectType: ProjectType.MAVEN_BLACKBOX } as ProgrammingExercise)).toBe(false);
        expect(supportsAiVariantGeneration({ ...exercise, programmingLanguage: ProgrammingLanguage.PYTHON, projectType: undefined } as ProgrammingExercise)).toBe(true);
        expect(supportsAiVariantGeneration({ ...exercise, staticCodeAnalysisEnabled: true } as ProgrammingExercise)).toBe(false);
        expect(supportsAiVariantGeneration(exerciseOfType(ExerciseType.PROGRAMMING))).toBe(false);
    });

    it.each([ExerciseType.TEXT, ExerciseType.MODELING, ExerciseType.FILE_UPLOAD])('should not support %s exercises', (type) => {
        expect(supportsAiVariantGeneration(exerciseOfType(type))).toBe(false);
    });

    it('should not support an undefined exercise', () => {
        expect(supportsAiVariantGeneration(undefined)).toBe(false);
    });

    it('should support a quiz without drag-and-drop questions', () => {
        expect(supportsAiVariantGeneration(quizWith({ hasDragAndDropQuestions: false }))).toBe(true);
    });

    it('should not support a quiz flagged as having drag-and-drop questions', () => {
        expect(supportsAiVariantGeneration(quizWith({ hasDragAndDropQuestions: true }))).toBe(false);
    });

    it('should fall back to the loaded questions when the flag is absent', () => {
        const withDragAndDrop = quizWith({ quizQuestions: [{ type: QuizQuestionType.DRAG_AND_DROP }] as QuizExercise['quizQuestions'] });
        const withoutDragAndDrop = quizWith({ quizQuestions: [{ type: QuizQuestionType.MULTIPLE_CHOICE }] as QuizExercise['quizQuestions'] });

        expect(supportsAiVariantGeneration(withDragAndDrop)).toBe(false);
        expect(supportsAiVariantGeneration(withoutDragAndDrop)).toBe(true);
    });

    it('should prefer the explicit flag over the loaded questions', () => {
        // A list view merges the flag in while a stale partial question graph may still be attached.
        const quiz = quizWith({ hasDragAndDropQuestions: true, quizQuestions: [{ type: QuizQuestionType.MULTIPLE_CHOICE }] as QuizExercise['quizQuestions'] });

        expect(supportsAiVariantGeneration(quiz)).toBe(false);
    });

    it('should support a quiz with neither the flag nor loaded questions', () => {
        // Nothing indicates drag-and-drop; the server still rejects it if it turns out to have some.
        expect(supportsAiVariantGeneration(quizWith({}))).toBe(true);
    });
});

describe('adaptationChips', () => {
    // Echoes key(value) so the specs assert the KEY that is looked up, not an English string.
    const translate = (key: string, params?: Record<string, unknown>) => (params?.value === undefined ? key : `${key}(${params.value})`);

    it('should include a storytelling chip when a narrative style is requested', () => {
        expect(adaptationChips({ narrativeStyle: 'CREATIVE' }, translate)).toEqual([
            'artemisApp.exerciseVariantGeneration.chip.story(artemisApp.exerciseVariantGeneration.wizard.narrative.CREATIVE)',
        ]);
    });

    it('should omit the storytelling chip when no narrative style is requested', () => {
        expect(adaptationChips({ domainText: 'banking' }, translate)).toEqual(['artemisApp.exerciseVariantGeneration.chip.domain(banking)']);
    });
});

describe('variantGenerationBlocker', () => {
    const source = (): ProgrammingExercise =>
        Object.assign(new ProgrammingExercise(undefined, undefined), {
            id: 12,
            isAtLeastEditor: true,
            programmingLanguage: ProgrammingLanguage.JAVA,
            projectType: ProjectType.PLAIN_GRADLE,
        });
    const key = (reason: string) => 'artemisApp.hyperion.generation.blocker.' + reason;

    it.each([
        ['generationHarnessUnsupported', 'harnessUnsupported'],
        ['generationHarnessUnavailable', 'harnessUnavailable'],
    ])('explains the server harness restriction %s without proposing lifecycle changes', (restriction, reason) => {
        expect(variantGenerationBlocker(source(), { supported: false, canCreateVariant: false, canAdapt: false, restriction })).toBe(key(reason));
    });

    it('allows a released source with a supported harness when only adaptation is restricted', () => {
        const released = Object.assign(source(), { releaseDate: dayjs('2020-01-01T00:00:00Z'), numberOfParticipations: 3 });
        expect(variantGenerationBlocker(released, { supported: true, canCreateVariant: true, canAdapt: false, restriction: 'exerciseAlreadyReleased' })).toBeUndefined();
    });

    it('fails closed for missing capability evidence and reports loading separately', () => {
        expect(variantGenerationBlocker(source(), undefined)).toBe(key('capabilitiesUnavailable'));
        expect(variantGenerationBlocker(source(), undefined, true)).toBe(key('capabilitiesLoading'));
        expect(variantGenerationBlocker(source(), { canCreateVariant: false })).toBe(key('variantUnavailable'));
        expect(variantGenerationBlocker(source(), { canCreateVariant: true })).toBeUndefined();
    });

    it.each([
        [ProgrammingLanguage.PYTHON, undefined],
        [ProgrammingLanguage.C, ProjectType.GCC],
        [ProgrammingLanguage.OCAML, undefined],
    ] as const)('creates a separate %s variant without allowing in-place adaptation', (language, projectType) => {
        const original = source();
        original.programmingLanguage = language;
        original.projectType = projectType;
        expect(supportsAiVariantGeneration(original)).toBe(true);
        expect(variantGenerationBlocker(original, { canAdapt: false, canCreateVariant: true })).toBeUndefined();
        expect(variantGenerationBlocker(original, { supported: true, canAdapt: false, canCreateVariant: false })).toBe(key('variantTestsUnsupported'));
    });

    it.each([
        [{ programmingLanguage: ProgrammingLanguage.RUST }, 'unsupportedLanguage'],
        [{ programmingLanguage: ProgrammingLanguage.C, projectType: ProjectType.FACT }, 'unsupportedProjectType'],
        [{ projectType: ProjectType.MAVEN_BLACKBOX }, 'unsupportedProjectType'],
        [{ staticCodeAnalysisEnabled: true }, 'staticCodeAnalysis'],
        [{ buildConfig: { sequentialTestRuns: true } }, 'sequentialTestRuns'],
        [{ auxiliaryRepositories: [{}] }, 'auxiliaryRepositories'],
        [{ exerciseGroup: {} }, 'examExercise'],
        [{ isAtLeastEditor: false }, 'requiresEditor'],
        [{ id: undefined }, 'saveBeforeVariant'],
    ])('blocks unsupported or unauthorized sources: %s', (changes, reason) => {
        expect(variantGenerationBlocker(Object.assign(source(), changes), { canCreateVariant: true })).toBe(key(reason as string));
    });

    it('does not reuse in-place adaptation restrictions for participated sources', () => {
        expect(
            variantGenerationBlocker(Object.assign(source(), { numberOfParticipations: 3 }), { canCreateVariant: true, canAdapt: false, restriction: 'exerciseHasParticipations' }),
        ).toBeUndefined();
    });
});
