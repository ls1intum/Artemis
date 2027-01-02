import MarkdownIt from 'markdown-it';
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

export type TeachingMaterial = Pick<ExerciseGenerationRetainedArtifacts, 'files' | 'problemStatement' | 'assessedTests' | 'specDocument'>;

interface Goal {
    text: string;
    source: 'brief' | 'suggested' | 'task';
    level?: CompetencyTaxonomy;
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
}

const GOAL_HEADING =
    /^(?:learning (?:goals?|objectives?|outcomes?)|goals?|objectives?|lernziele?|kompetenzen|students should practi[cs]e the following skills|die studierenden sollen folgende fähigkeiten üben)\s*[:.]?$/i;
const GOAL_PREFIX = /^(?:learning (?:goals?|objectives?|outcomes?)|goals?|objectives?|lernziele?|kompetenzen)\s*:\s*/i;
const STUDENT_INTENT =
    /(?<![\p{L}\p{N}_])(?:students?|learners?|beginners?|they|studierende[nr]?|lernende[nr]?|sie)(?![\p{L}\p{N}_]).*?(?<![\p{L}\p{N}_])(?:should|will|must|can|learn|practi[cs]e|implement|design|choose|write|build|soll(?:en)?|lernen|üben|wählen|implementieren)(?![\p{L}\p{N}_])/iu;
const PRIOR_KNOWLEDGE = /\b(?:can already|already (?:can|know|understand)|(?:können|wissen|kennen|beherrschen)\b.*?\b(?:schon|bereits))\b/i;
// Filtering and validation are also concrete programming topics. Keep them when matching tasks, unlike generic verbs such as "implement".
const OPERATIONS = /\b(?:filtern?|validate|validieren?)\b/i;
const VERBS: [CompetencyTaxonomy, RegExp][] = [
    [CompetencyTaxonomy.CREATE, /\b(?:create|design|derive|entwerfen|entwickeln|erstellen|herleiten)\b/i],
    [CompetencyTaxonomy.EVALUATE, /\b(?:evaluate|justify|defend|bewerten?|evaluieren?|begründen?)\b/i],
    [CompetencyTaxonomy.ANALYZE, /\b(?:analy[sz]e|compare|distinguish|debug|analysieren?|vergleichen?|unterscheiden?)\b/i],
    [CompetencyTaxonomy.APPLY, /\b(?:apply|implement|use|calculate|compute|write|build|anwend(?:en)?|umsetzen|implementieren|berechnen|schreiben)\b/i],
    [CompetencyTaxonomy.UNDERSTAND, /\b(?:understand|explain|describe|verstehen?|erklären?|beschreiben?)\b/i],
    [CompetencyTaxonomy.REMEMBER, /\b(?:remember|recall|name|list|erinnern|nennen|auflisten)\b/i],
    [CompetencyTaxonomy.APPLY, OPERATIONS],
];

function cognitiveLevel(text: string): CompetencyTaxonomy | undefined {
    // A course competency has a single-word level after its title. Method parameters such as (List<Reading> readings) are not levels.
    const explicit = text.match(/(?:^|\s)\((\p{L}+)\)/u)?.[1];
    // In "use examples to explain how to compute", the assessed action is "explain".
    const action = text
        .trim()
        .replace(/^(?:students?|learners?|beginners?|they)\s+(?:should|will|must|can)\s+(?:be able to\s+)?/i, '')
        .replace(/^use\b.*?\bto\s+/i, '')
        .split(/\s+/, 1)[0];
    return (
        VERBS.find(([, pattern]) => pattern.test(explicit ?? ''))?.[0] ??
        VERBS.find(([, pattern]) => pattern.test(action))?.[0] ??
        VERBS.find(([, pattern]) => pattern.test(text))?.[0]
    );
}

/** Quote the author's own wording. A standalone imperative might be directed to Hyperion, so it remains a suggestion. */
export function briefGoals(brief: string): Goal[] {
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

function studentWork(snapshot: TeachingMaterial, type: string, status?: string): StudentWork | undefined {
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
    // Match common English plurals in a learning goal to the singular concept in the task (e.g. intervals and interval).
    const topics = words.filter((word) => word.length >= 3 && !COMMON.has(word) && !VERBS.some(([, pattern]) => pattern !== OPERATIONS && pattern.test(word)));
    return new Set(topics.map((word) => (word.length < 5 ? word : word.replace(/ies$/, 'y').replace(/(?<![isu])s$/, ''))));
}

// Use the same Markdown block boundaries as the instructions renderer, including lists and quotes.
const statementMarkdown = new MarkdownIt().disable('inline');

export function statementProse(statement: string): string {
    const lines = statement.split(/\r\n?|\n/);
    for (const { type, map } of statementMarkdown.parse(statement, {})) {
        if (map && (type === 'fence' || type === 'code_block')) {
            lines.fill('', map[0], map[1]);
        }
    }
    // PlantUML diagrams are handled separately by the programming exercise renderer.
    return lines.join('\n').replace(/@startuml\b[^@]*@enduml\b/gi, '');
}

/** Keep sub-steps with this task. Only a sibling list item or section can introduce the next task. */
function taskInstructions(context: { remaining: string; sectionDepth: number }, after: string, index: number, taskCount: number) {
    const boundary = /^([ \t]*)(?:(\d+[.)][ \t]+)|(#{1,6})[ \t]+)/gm;
    const preceding = [...context.remaining.matchAll(boundary)];
    const previous = preceding.at(-1);
    const item = previous?.[2] ? previous : undefined;
    const sectionDepth = Math.max(2, preceding.findLast((match) => match[3])?.[3].length ?? context.sectionDepth);
    const following = [...after.matchAll(boundary)];
    const lastHeading = following.findLast((match) => match[3]);
    const sibling = following.find((match) => {
        if (match[3]) {
            // A heading immediately before the next task introduces that task, even at a deeper level.
            const introducesNext = index + 1 < taskCount && match === lastHeading && !after.slice(match.index).trimEnd().includes('\n');
            return match[3].length <= sectionDepth || introducesNext;
        }
        return taskCount > 1 && !!item && match[1].length <= item[1].length;
    });
    const prefix = item ? context.remaining.slice(item.index) : '';
    // A heading can apply to the next task even when its text belongs to this task.
    const next = { remaining: sibling ? after.slice(sibling.index) : '', sectionDepth: lastHeading?.[3].length ?? sectionDepth };
    return { instruction: prefix + ' ' + after.slice(0, sibling?.index), next };
}

// Structured exercises have no Java design table. Attribute work only when there is one task
// and one matching source file with an unfinished starter and a different reference implementation.
function singleStarter(snapshot: TeachingMaterial): StudentWork | undefined {
    const paths = snapshot.files.filter((file) => file.repo === 'template' && /(?:\.java$|\.py$|^main\.c$|^src\/assignment\.ml$)/.test(file.path));
    if (paths.length !== 1) return undefined;
    const starter = paths[0];
    const solution = snapshot.files.find((file) => file.repo === 'solution' && file.path === starter.path);
    if (!solution || solution.content === starter.content || !/\bTODO\b/.test(starter.content)) return undefined;
    return { action: 'complete', path: starter.path };
}

function verifiedTasks(snapshot: TeachingMaterial, statement: string) {
    const design = table(snapshot.specDocument ?? '', '## Design');
    const strategy = table(snapshot.specDocument ?? '', '## Testing Strategy');
    const testsByName = new Map(Object.entries(snapshot.assessedTests ?? {}));
    const bindings = [...statement.matchAll(taskRegex)];
    // Only the unconsumed text can introduce the next task.
    let context = { remaining: statement.slice(0, bindings[0]?.index), sectionDepth: 2 };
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
        const work = studentWork(snapshot, type, status) ?? (bindings.length === 1 && !type ? singleStarter(snapshot) : undefined);
        const after = statement.slice(binding.index + binding[0].length, bindings[index + 1]?.index);
        const { instruction, next } = taskInstructions(context, after, index, bindings.length);
        context = next;
        const responsibility = row?.[2];
        return { task: { title, responsibility, tests, work }, instruction, vocabulary: terms([title, instruction, type, responsibility].join(' ')) };
    });
}

type TeachingCheck = 'solutionHint' | 'noTask' | 'missingEvidence' | 'reasoning' | 'designChoice' | 'unclear' | 'oneTest' | 'multipleFiles' | 'noTasks';

interface TeachingFinding {
    check: TeachingCheck;
    evidence: string;
}

interface TeachingEvidence {
    taskCount: number;
    assessedCount: number;
    testCount: number;
    findings: TeachingFinding[];
}

export interface TeachingReview {
    available: boolean;
    goals: GoalReview[];
    evidence?: TeachingEvidence;
}

const ACTIONS_REQUIRING_REASONING = new Set([CompetencyTaxonomy.ANALYZE, CompetencyTaxonomy.EVALUATE, CompetencyTaxonomy.UNDERSTAND]);

// Look for a non-trivial solution expression copied into a TODO comment. Matching whole files or
// ordinary code would also flag intentionally supplied declarations and helpers.
function expression(line: string): string | undefined {
    const statement = line.trim().replace(/;$/, '');
    if (statement.length < 12 || !/[()+*/%<>=-]/.test(statement)) return undefined;
    if (!/^(?:return\s|(?:(?:final\s+|const\s+)?\w+\s+)?[a-zA-Z_]\w*\s*=(?!=)|let\s+(?:rec\s+)?\w+\s+.+?=)/.test(statement)) return undefined;
    return statement.replace(/\s+/g, ' ');
}

// A prose TODO can give away a formula by naming its parts, even without copying a whole assignment.
// One call alone could simply illustrate the required API.
function calls(text: string): Set<string> {
    return new Set(text.match(/\b[a-zA-Z_]\w*\([^()\n]+\)/g)?.map((call) => call.replace(/\s+/g, '')));
}

export function starterHints(snapshot: TeachingMaterial): TeachingFinding[] {
    const solutions = new Map(snapshot.files.filter((file) => file.repo === 'solution').map((file) => [file.path, file.content]));
    const findings: TeachingFinding[] = [];
    for (const file of snapshot.files) {
        if (file.repo !== 'template' || !/\.(?:java|c|py|ml)$/.test(file.path)) continue;
        const solution = solutions.get(file.path);
        if (!solution) continue;
        const expressions = new Set(solution.split(/\r?\n/).map(expression).filter(Boolean));
        const solutionCalls = calls([...expressions].join('\n'));
        const lines = file.content.split(/\r?\n/);
        let inTodo = false;
        const index = lines.findIndex((line) => {
            const comment = line.trim().match(/^(?:\/\/|#|\/\*+|\(\*|\*)\s*(.*)$/)?.[1];
            if (comment === undefined) {
                inTodo = false;
                return false;
            }
            inTodo ||= /^TODO\b/i.test(comment);
            if (!inTodo) return false;
            const candidate = expression(
                comment
                    .replace(/^TODO\b\s*[:-]?\s*/i, '')
                    .replace(/(?:\*\/|\*\))$/, '')
                    .trim(),
            );
            return (!!candidate && expressions.has(candidate)) || [...calls(comment)].filter((call) => solutionCalls.has(call)).length >= 2;
        });
        // Give the instructor a precise location without repeating solution code in the advice.
        if (index >= 0) findings.push({ check: 'solutionHint', evidence: file.path + ':' + (index + 1) });
    }
    return findings;
}

function goalChecks(goals: GoalReview[], instructions: Map<Task, string>): TeachingFinding[] {
    const findings: TeachingFinding[] = [];
    for (const goal of goals) {
        if (goal.source !== 'brief') continue;
        if (!goal.tasks.length) {
            findings.push({ check: 'noTask', evidence: goal.text });
            continue;
        }
        // A solver can return the right value without doing the reasoning the instructor asked for.
        const missingReasoning = VERBS.some(
            ([level, pattern]) =>
                ACTIONS_REQUIRING_REASONING.has(level) &&
                (goal.level === level || pattern.test(goal.text)) &&
                goal.tasks.every((task) => !pattern.test(instructions.get(task) ?? '')),
        );
        if (missingReasoning) {
            findings.push({ check: 'reasoning', evidence: goal.text + ' → ' + goal.tasks.map((task) => task.title).join(', ') });
        }
        if (goal.level === CompetencyTaxonomy.CREATE && goal.tasks.every((task) => task.work?.action === 'complete')) {
            findings.push({ check: 'designChoice', evidence: goal.text + ' → ' + goal.tasks.map((task) => task.work?.path).join(', ') });
        }
    }
    return findings;
}

function assessmentChecks(tasks: Task[], instructions: Map<Task, string>): TeachingFinding[] {
    const findings: TeachingFinding[] = [];
    for (const task of tasks) {
        const instruction = instructions.get(task) ?? '';
        if (/^\s*TODO[.:!]?\s*$/im.test(instruction) || /\b(?:TBD|FIXME|lorem ipsum|hier einfügen)\b/i.test(instruction) || !terms(instruction).size) {
            findings.push({ check: 'unclear', evidence: task.title });
        }
        if (!task.tests.length) findings.push({ check: 'missingEvidence', evidence: task.title });
    }
    const single = tasks.filter((task) => task.tests.length === 1);
    if (single.length) {
        findings.push({ check: 'oneTest', evidence: single.map((task) => task.title + ' → ' + task.tests[0]).join(' · ') });
    }
    return findings;
}

/** Observable workload and review questions for this version only. Never infer achievement or assign a grade. */
function teachingEvidence(snapshot: TeachingMaterial, goals: GoalReview[], bindings: { task: Task; instruction: string }[]): TeachingEvidence {
    const instructions = new Map(bindings.map(({ task, instruction }) => [task, task.title + '\n' + instruction]));
    const tasks = bindings.map(({ task }) => task);
    const findings = starterHints(snapshot);
    if (!tasks.length) {
        findings.push({ check: 'noTasks', evidence: '' });
    } else {
        findings.push(...goalChecks(goals, instructions), ...assessmentChecks(tasks, instructions));
        const created = new Set(tasks.flatMap(({ work }) => (work?.action === 'create' ? [work.path] : [])));
        if (created.size > 1) findings.push({ check: 'multipleFiles', evidence: [...created].join(', ') });
    }
    return {
        taskCount: tasks.length,
        assessedCount: tasks.filter((task) => task.tests.length).length,
        testCount: new Set(tasks.flatMap((task) => task.tests)).size,
        findings,
    };
}

/** Only an exact job and saved version can support an inference. Never combine an earlier preview with a later verdict. */
export function teachingReview(context: TeachingReviewContext, snapshot?: ExerciseGenerationRetainedArtifacts): TeachingReview {
    const available =
        !!snapshot &&
        !!context.versionId &&
        snapshot.jobId === context.jobId &&
        snapshot.savedExerciseVersionId === context.versionId &&
        snapshot.completeness === 'COMPLETE' &&
        !!snapshot.problemStatement?.trim();
    return evaluateGoals(briefGoals(context.brief), available ? snapshot : undefined);
}

/** Use the current task bindings and grading settings without inferring which tests have passed. */
export function evaluateGoals(targets: Goal[], snapshot?: TeachingMaterial): TeachingReview {
    const available = !!snapshot;
    const statement = available ? statementProse(snapshot.problemStatement ?? '') : '';
    const tasks = available ? verifiedTasks(snapshot, statement) : [];
    // For a single task the introduction often names the concept while the task itself names the operation.
    // Require a shared term in both the goal and the actual task before considering the wider context.
    const contextTerms = tasks.length === 1 ? terms(statement.split(taskRegex, 1)[0]) : new Set<string>();
    const goals: GoalReview[] = targets.map(({ text, source, level }) => {
        const words = terms(text);
        const matches = tasks.filter(({ vocabulary }) => {
            const shared = [...words].filter((word) => vocabulary.has(word));
            return shared.length >= 2 || (shared.length === 1 && (words.size === 1 || [...words].some((word) => word !== shared[0] && contextTerms.has(word))));
        });
        return { text, source, level: level ?? cognitiveLevel(text), tasks: matches.map(({ task }) => task) };
    });
    // Keep unmatched tasks inspectable without attributing them to the instructor's brief.
    const matched = new Set(goals.flatMap((goal) => goal.tasks));
    for (const { task } of tasks) {
        if (!matched.has(task)) {
            goals.push({ text: task.title, source: 'task', level: cognitiveLevel(task.title), tasks: [task] });
        }
    }
    return { available, goals, evidence: available ? teachingEvidence(snapshot, goals, tasks) : undefined };
}
