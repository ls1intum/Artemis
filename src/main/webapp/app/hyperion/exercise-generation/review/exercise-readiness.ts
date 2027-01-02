import { getExerciseCompetencies } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { CommentThread } from 'app/openapi/model/comment-thread';
import { ProgrammingExerciseTestCase, Visibility } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { taskRegex } from 'app/programming/shared/instructions-render/extensions/programming-exercise-task.extension';
import { TeachingMaterial, evaluateGoals, starterHints, statementProse } from '../model/hyperion-teaching-review';

export interface SavedExercise {
    exercise: ProgrammingExercise;
    tests: ProgrammingExerciseTestCase[];
    template?: Map<string, string>;
    solution?: Map<string, string>;
    templateResult?: Result;
    solutionResult?: Result;
    threads: CommentThread[];
}

const SOURCE_FILE = /\.(?:java|c|h|py|ml|mli|ts|js|kt|cpp|hpp|rs|go|cs)$/i;

function sources(files?: Map<string, string>) {
    return Array.from(files ?? []).filter(([path]) => SOURCE_FILE.test(path));
}

/** The model sees only the student-facing task and source excerpts. Do not send bindings, instructor comments, the reference code or the brief. */
export function studentView(statement: string, template?: Map<string, string>): string {
    const problem = statement
        .replace(/<!--[\s\S]*?-->/g, '')
        .replace(taskRegex, '$1')
        .replace(/<testid>\d+<\/testid>/g, '');
    const code = sources(template)
        .map(([path, content]) => path + '\n' + content)
        .join('\n');
    return [problem, code].join('\n\n').trim().slice(0, 8000);
}

function build(result: Result | undefined, solution: boolean) {
    const total = result?.testCaseCount;
    const passed = result?.passedTestCaseCount;
    const known = !!total && passed !== undefined;
    const expected = known && (solution ? passed === total : passed === 0);
    return { known, expected, total, passed };
}

/** Saved grading configuration is independent of the last build and of a run's retained verification evidence. */
export function readiness(data: SavedExercise) {
    const { exercise, template, solution } = data;
    const active = data.tests.filter((test) => test.active && test.testName);
    // TestCasePointsService excludes NEVER tests from both the weight sum and bonus points.
    const graded = active.filter((test) => test.visibility !== Visibility.Never);
    const weighted = graded.filter((test) => (test.weight ?? 0) > 0);
    const visible = weighted.filter((test) => test.visibility === Visibility.Always);
    const byId = new Map(active.map((test) => [test.id, test.testName!]));
    const statement = (exercise.problemStatement ?? '').replace(/<testid>(\d+)<\/testid>/g, (tag, id) => byId.get(Number(id)) ?? tag);
    const material: TeachingMaterial = {
        files: [
            ...sources(template).map(([path, content]) => ({ repo: 'template' as const, path, content })),
            ...sources(solution).map(([path, content]) => ({ repo: 'solution' as const, path, content })),
        ],
        problemStatement: statement,
        assessedTests: Object.fromEntries(visible.map((test) => [test.testName!, ''])),
    };
    const tasks = [...statementProse(statement).matchAll(taskRegex)].map((match) => {
        const names = new Set(
            match[2]
                .split(/,(?![^(]*?\))/)
                .map((name) => name.trim())
                .filter(Boolean),
        );
        const bound = weighted.filter((test) => names.has(test.testName!));
        const unknown = [...names].filter((name) => !active.some((test) => test.testName === name));
        return { title: match[1], tests: bound.length, weight: weight(bound), unknown };
    });
    const threads = data.threads.filter((thread) => !thread.resolved);
    const competencies = getExerciseCompetencies(exercise);
    const starter = sources(template);
    const metrics = {
        language: exercise.programmingLanguage,
        difficulty: exercise.difficulty,
        points: exercise.maxPoints,
        bonus: exercise.bonusPoints ?? 0,
        tasks: tasks.length,
        weighted: weighted.length,
        visible: visible.length,
        weight: weight(weighted),
        distribution: tasks.map((task) => task.weight).join(' · ') || undefined,
        testBonuses: graded.filter((test) => test.bonusPoints || (test.bonusMultiplier ?? 1) !== 1).length,
        starterFiles: template ? starter.length : undefined,
        todos: template ? starter.reduce((sum, [, text]) => sum + (text.match(/\bTODO\b/gi)?.length ?? 0), 0) : undefined,
        competencies:
            competencies
                .map((item) => item.title)
                .sort()
                .join(' · ') || undefined,
        levels: [...new Set(competencies.map((item) => item.taxonomy))].sort().join(' · ') || undefined,
    };
    const reference = build(data.solutionResult, true);
    const initial = build(data.templateResult, false);
    const hints = starterHints(material);
    const checks = {
        statement: !!statement.trim(),
        solution: reference.expected,
        starter: initial.expected,
        tests: weighted.length > 0,
        bindings: tasks.length > 0 && tasks.every((task) => task.tests && !task.unknown.length),
        files: !!template && !!solution?.size,
        hints: !hints.length,
        comments: !threads.length,
    };
    return {
        exercise,
        hints,
        material,
        metrics,
        tasks,
        reference,
        initial,
        threads,
        checks,
        competencies,
        attention: Object.values(checks).filter((ok) => !ok).length,
    };
}

function weight(tests: ProgrammingExerciseTestCase[]) {
    return Number(tests.reduce((sum, test) => sum + (test.weight ?? 0), 0).toFixed(3));
}

export function reviewGoals(goals: string, material: TeachingMaterial, competencies: ReturnType<typeof getExerciseCompetencies> = []) {
    const targets = [
        ...new Set(
            goals
                .split('\n')
                .map((goal) => goal.trim())
                .filter(Boolean),
        ),
    ];
    return evaluateGoals(
        targets.map((text) => ({ text, source: 'brief', level: competencies.find((item) => item.title === text)?.taxonomy })),
        material,
    );
}

type Metrics = ReturnType<typeof readiness>['metrics'];

export function compareExercises(current: Metrics, other: Metrics) {
    return (Object.keys(current) as (keyof Metrics)[]).map((name) => ({
        name,
        current: current[name],
        other: other[name],
        different: current[name] !== other[name],
    }));
}
