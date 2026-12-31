import { CompetencyTaxonomy } from 'app/atlas/shared/entities/competency.model';
import { ExerciseGenerationRetainedArtifacts } from 'app/openapi/model/exercise-generation-retained-artifacts';
import { taskRegex } from 'app/programming/shared/instructions-render/extensions/programming-exercise-task.extension';

/** Only the run owner can supply the original prompt and retrieve the final version's evidence. */
export interface TeachingReviewContext {
    exerciseId: number;
    jobId: string;
    brief: string;
    versionId?: number;
    editLink?: (string | number)[];
}

interface Goal {
    text: string;
    source: 'brief' | 'suggested' | 'task';
}

interface StudentWork {
    action: 'complete' | 'create';
    path: string;
}

interface Task {
    title: string;
    responsibility?: string;
    work?: StudentWork;
    tests: string[];
}

interface GoalReview extends Goal {
    tasks: Task[];
    level?: CompetencyTaxonomy;
}

const GOAL_HEADING =
    /^(?:learning (?:goals?|objectives?|outcomes?)|goals?|objectives?|lernziele?|kompetenzen|students should practi[cs]e the following skills|die studierenden sollen folgende fähigkeiten üben)\s*[:.]?$/i;
const GOAL_PREFIX = /^(?:learning (?:goals?|objectives?|outcomes?)|goals?|objectives?|lernziele?|kompetenzen)\s*:\s*/i;
const STUDENT_INTENT =
    /(?<![\p{L}\p{N}_])(?:students?|learners?|beginners?|they|studierende[nr]?|lernende[nr]?|sie)(?![\p{L}\p{N}_]).*?(?<![\p{L}\p{N}_])(?:should|will|must|can|learn|practi[cs]e|implement|design|choose|write|build|soll(?:en)?|lernen|üben|wählen|implementieren)(?![\p{L}\p{N}_])/iu;
const PRIOR_KNOWLEDGE = /\b(?:can already|already (?:can|know|understand)|(?:können|wissen|kennen|beherrschen)\b.*?\b(?:schon|bereits))\b/i;
const VERBS: [CompetencyTaxonomy, RegExp][] = [
    [CompetencyTaxonomy.CREATE, /\b(?:create|design|derive|entwerfen|entwickeln|erstellen|herleiten)\b/i],
    [CompetencyTaxonomy.EVALUATE, /\b(?:evaluate|justify|defend|bewerten|evaluieren|begründen)\b/i],
    [CompetencyTaxonomy.ANALYZE, /\b(?:analy[sz]e|compare|distinguish|debug|analysieren|vergleichen|unterscheiden)\b/i],
    [CompetencyTaxonomy.APPLY, /\b(?:apply|implement|use|calculate|write|build|anwend(?:en)?|umsetzen|implementieren|berechnen|schreiben)\b/i],
    [CompetencyTaxonomy.UNDERSTAND, /\b(?:understand|explain|describe|verstehen|erklären|beschreiben)\b/i],
    [CompetencyTaxonomy.REMEMBER, /\b(?:remember|recall|name|list|erinnern|nennen|auflisten)\b/i],
];

function cognitiveLevel(text: string): CompetencyTaxonomy | undefined {
    // A course competency has a single-word level after its title. Method parameters such as (List<Reading> readings) are not levels.
    const explicit = text.match(/(?:^|\s)\((\p{L}+)\)/u)?.[1];
    return VERBS.find(([, pattern]) => pattern.test(explicit ?? ''))?.[0] ?? VERBS.find(([, pattern]) => pattern.test(text))?.[0];
}

/** Quote the author's own wording. A standalone imperative might be directed to Hyperion, so it remains a suggestion. */
function briefGoals(brief: string): Goal[] {
    const stated = new Set<string>();
    const suggestions = new Set<string>();
    let inList = false;
    for (const raw of brief.split(/\r?\n/)) {
        const line = raw.trim().replace(/^#+\s*/, '');
        if (GOAL_HEADING.test(line)) {
            inList = true;
            continue;
        }
        const item = line.replace(/^(?:[-*•]|\d+[.)])\s+/, '');
        if (inList && item !== line) {
            stated.add(item);
            continue;
        }
        if (!line) continue;
        inList = false;
        for (const sentence of item.split(/(?<=[.!?])\s+/)) {
            if (GOAL_PREFIX.test(sentence)) {
                sentence
                    .replace(GOAL_PREFIX, '')
                    .split(/;\s*/)
                    .filter(Boolean)
                    .forEach((goal) => stated.add(goal));
            } else if (STUDENT_INTENT.test(sentence) && !PRIOR_KNOWLEDGE.test(sentence) && !/\b(?:should not|must not|do not|nicht|keine)\b/i.test(sentence)) {
                stated.add(sentence);
            } else if (cognitiveLevel(sentence.split(/\s+/)[0]) && !/(?<![\p{L}\p{N}_])(?:exercise|assignment|task|aufgabe|übung)(?![\p{L}\p{N}_])/iu.test(sentence)) {
                suggestions.add(sentence);
            }
        }
    }
    const source = stated.size ? 'brief' : 'suggested';
    return [...(stated.size ? stated : suggestions)].map((text) => ({ text, source }));
}

/** Read the verified design's two tables by section. A missing or unfamiliar design gives no ownership evidence. */
function table(spec: string, title: string): string[][] {
    const rows: string[][] = [];
    let inside = false;
    for (const raw of spec.split('\n')) {
        const line = raw.trim();
        if (line.startsWith('## ')) inside = line === title;
        if (inside && line.startsWith('|')) {
            rows.push(
                line
                    .replace(/^\||\|$/g, '')
                    .split('|')
                    .map((cell) =>
                        cell
                            .trim()
                            .replace(/^(`|\*{1,2})(.+)\1$/, '$2')
                            .trim(),
                    ),
            );
        }
    }
    return rows.slice(2);
}

function studentWork(snapshot: ExerciseGenerationRetainedArtifacts, type: string, status?: string): StudentWork | undefined {
    if (!type || (status !== 'stubbed' && status !== 'student-creates')) return undefined;
    const sources = snapshot.files.filter((file) => file.path.split('/').at(-1) === type + '.java');
    const template = sources.find((file) => file.repo === 'template');
    const solution = sources.find((file) => file.repo === 'solution');
    if (!solution) return undefined;
    if (status === 'student-creates' && !template) return { action: 'create', path: solution.path };
    if (status === 'stubbed' && template && template.content !== solution.content && /\bTODO\b/.test(template.content)) {
        return { action: 'complete', path: template.path };
    }
    return undefined;
}

// Avoid matching merely because two instructions both say "implement a method".
const COMMON = new Set(
    [
        'the and for are can how its you your from then with that this their into when following',
        'students student learners learner they should will must learn practise practice using method function class type types',
        'der die das den dem des ein und von für mit sie sollen lernen üben diese einen einer eine einem',
        'studierende studierenden klasse methode funktion',
    ]
        .join(' ')
        .split(' '),
);

function terms(text: string): Set<string> {
    const words =
        text
            .replace(/([a-z])([A-Z])/g, '$1 $2')
            .toLowerCase()
            .match(/[\p{L}\p{N}]+/gu) ?? [];
    return new Set(words.filter((word) => word.length >= 3 && !COMMON.has(word) && !VERBS.some(([, pattern]) => pattern.test(word))));
}

/** A numbered instruction can precede its checkbox. A new numbered item or section ends the preceding task's prose. */
function taskInstructions(before: string, after: string): string {
    const boundary = /^[ \t]*(?:(\d+[.)][ \t]+)|#|```|@(?:start|end)uml)/gm;
    const previous = [...before.matchAll(boundary)].at(-1);
    const numbered = previous?.[1] ? before.slice(previous.index) : '';
    return numbered + ' ' + after.split(boundary, 1)[0];
}

function verifiedTasks(snapshot: ExerciseGenerationRetainedArtifacts) {
    const design = table(snapshot.specDocument ?? '', '## Design');
    const strategy = table(snapshot.specDocument ?? '', '## Testing Strategy');
    const testsByName = new Map(Object.entries(snapshot.assessedTests ?? {}));
    const statement = snapshot.problemStatement ?? '';
    const bindings = [...statement.matchAll(taskRegex)];
    return bindings.map((binding, index) => {
        const title = binding[1];
        const tests = binding[2]
            .split(/,(?![^(]*?\))/)
            .map((name) => name.trim())
            .filter((name) => testsByName.has(name));
        const seams = new Set(tests.map((name) => testsByName.get(name)));
        const seam = seams.size === 1 ? testsByName.get(tests[0]) : undefined;
        const row = seam ? strategy.find(([id]) => id === seam) : undefined;
        const type = row?.[1] ?? '';
        const status = design.find(([name]) => name === type)?.at(-1);
        const work = studentWork(snapshot, type, status);
        const previous = bindings[index - 1];
        const before = statement.slice(previous ? previous.index + previous[0].length : 0, binding.index);
        const after = statement.slice(binding.index + binding[0].length, bindings[index + 1]?.index);
        const instruction = taskInstructions(before, after);
        const responsibility = row?.[2];
        return { task: { title, responsibility, tests, work }, vocabulary: terms([title, instruction, type, responsibility].join(' ')) };
    });
}

/** Only an exact job and saved version can support an inference. Never combine an earlier preview with a later verdict. */
export function teachingReview(context: TeachingReviewContext, snapshot?: ExerciseGenerationRetainedArtifacts): { available: boolean; goals: GoalReview[] } {
    const available =
        !!snapshot &&
        !!context.versionId &&
        snapshot.jobId === context.jobId &&
        snapshot.savedExerciseVersionId === context.versionId &&
        snapshot.completeness === 'COMPLETE' &&
        !!snapshot.problemStatement?.trim();
    const tasks = available ? verifiedTasks(snapshot) : [];
    const goals: GoalReview[] = briefGoals(context.brief).map(({ text, source }) => {
        const words = terms(text);
        const matches = tasks.filter(({ vocabulary }) => {
            const shared = [...words].filter((word) => vocabulary.has(word));
            return shared.length >= 2 || (words.size === 1 && shared.length === 1);
        });
        return { text, source, level: cognitiveLevel(text), tasks: matches.map(({ task }) => task) };
    });
    // Keep unmatched tasks inspectable without attributing them to the instructor's brief.
    const matched = new Set(goals.flatMap((goal) => goal.tasks));
    for (const { task } of tasks) {
        if (!matched.has(task)) {
            goals.push({ text: task.title, source: 'task', level: cognitiveLevel(task.title), tasks: [task] });
        }
    }
    return { available, goals };
}
