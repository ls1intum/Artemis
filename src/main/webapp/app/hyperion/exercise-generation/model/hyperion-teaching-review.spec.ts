import { describe, expect, it } from 'vitest';
import { ExerciseGenerationRetainedArtifacts } from 'app/openapi/model/exercise-generation-retained-artifacts';
import { TeachingReviewContext, teachingReview } from './hyperion-teaching-review';

const context: TeachingReviewContext = { exerciseId: 7, jobId: 'generate', versionId: 42, brief: 'Students should implement a bounded stack.' };
const snapshot: ExerciseGenerationRetainedArtifacts = {
    jobId: 'generate',
    savedExerciseVersionId: 42,
    completeness: 'COMPLETE',
    problemStatement: '[task][Implement a bounded stack](pushFull,reuse,structure)\nReject overflow.\n[task][Compare station averages](mean)\nCompare fractional averages.',
    assessedTests: { pushFull: 'S1', reuse: 'S1', mean: 'S2', other: 'S3' },
    specDocument: `## Design
| Type | Role | Template status |
|---|---|---|
| Stack | store | stubbed |
| Station | statistics | student-creates |
## Testing Strategy
| Seam | Owner type | Observable responsibility | Weight | Hidden variant |
|---|---|---|---|---|
| S1 | Stack | reject overflow | 3 | no |
| S2 | Station | compare averages | 3 | no |
`,
    files: [
        { repo: 'template', path: 'src/Stack.java', content: 'class Stack { /* TODO */ }' },
        { repo: 'solution', path: 'src/Stack.java', content: 'class Stack { int size; }' },
        { repo: 'solution', path: 'src/Station.java', content: 'class Station {}' },
    ],
};

describe('teachingReview', () => {
    it('matches quoted learner work to its specific task, starter and visible grading evidence', () => {
        expect(teachingReview(context, snapshot)).toEqual({
            available: true,
            evidence: { taskCount: 2, assessedCount: 2, testCount: 3, findings: [{ check: 'oneTest', evidence: 'Compare station averages → mean' }] },
            goals: [
                {
                    text: context.brief,
                    source: 'brief',
                    level: 'APPLY',
                    tasks: [
                        {
                            title: 'Implement a bounded stack',
                            responsibility: 'reject overflow',
                            tests: ['pushFull', 'reuse'],
                            work: { action: 'complete', path: 'src/Stack.java' },
                        },
                    ],
                },
                {
                    text: 'Compare station averages',
                    source: 'task',
                    level: 'ANALYZE',
                    tasks: [
                        {
                            title: 'Compare station averages',
                            responsibility: 'compare averages',
                            tests: ['mean'],
                            work: { action: 'create', path: 'src/Station.java' },
                        },
                    ],
                },
            ],
        });
    });

    it('preserves multiplication in the responsibility from the verified test strategy', () => {
        const responsibility = 'compute quantity * unitPrice';
        const specDocument = snapshot.specDocument?.replace('reject overflow', responsibility);
        const { goals } = teachingReview(context, { ...snapshot, specDocument });
        expect(goals[0].tasks[0].responsibility).toBe(responsibility);
    });

    it.each([
        'Students can already use arrays.',
        'Students already know how to implement arrays.',
        'Studierende können bereits Arrays implementieren.',
        'Studierende wissen schon, wie sie Arrays implementieren.',
    ])('keeps the objective separate from prior knowledge in "%s"', (prerequisite) => {
        const brief = prerequisite + ' Implement a bounded stack.';
        expect(teachingReview({ ...context, brief }, snapshot).goals).toMatchObject([
            { source: 'suggested', text: 'Implement a bounded stack.' },
            { source: 'task', text: 'Compare station averages' },
        ]);
    });

    it.each([
        `## Your tasks
1. Create a price enum with a private constructor.
   Expose each constant's base price through an accessor.

[task][Price enum](prices)

2. Compute the total with a conditional chain.
   Include the size surcharge.

[task][Conditional pricing](conditionalPrices)

## Examples`,
        `## Your tasks
1. [task][Price enum](prices)
   Create a price enum with a private constructor.
2. [task][Conditional pricing](conditionalPrices)
   Include the size surcharge.
## Examples`,
    ])('associates numbered instructions only with their own checkbox (layout %#)', (problemStatement) => {
        const brief = 'Learning goals: size surcharge; private constructor';
        const assessedTests = { prices: '', conditionalPrices: '' };
        const { goals } = teachingReview({ ...context, brief }, { ...snapshot, problemStatement, assessedTests });
        expect(goals).toMatchObject([
            { text: 'size surcharge', tasks: [{ title: 'Conditional pricing', tests: ['conditionalPrices'] }] },
            { text: 'private constructor', tasks: [{ title: 'Price enum', tests: ['prices'] }] },
        ]);
    });

    it.each(['Learning goals:', 'Students should practise the following skills.', 'Die Studierenden sollen folgende Fähigkeiten üben.', 'Lernziele:'])(
        'retains the list under %s, including absent goals',
        (heading) => {
            const brief = heading + '\n- Compare station averages (Analyze) — compare values\n- Graph traversal (Erstellen)';
            const result = teachingReview({ ...context, brief }, snapshot);
            expect(result.goals).toHaveLength(3);
            expect(result.goals[0]).toMatchObject({ level: 'ANALYZE', source: 'brief', tasks: [{ tests: ['mean'], work: { action: 'create', path: 'src/Station.java' } }] });
            expect(result.goals[1]).toEqual({ level: 'CREATE', text: 'Graph traversal (Erstellen)', source: 'brief', tasks: [] });
        },
    );

    it('distinguishes plain instructions from explicitly assigned learner work, prerequisites and exclusions', () => {
        const brief = 'Students know variables. Implement a bounded stack. Students must not use arrays.';
        expect(teachingReview({ ...context, brief }, snapshot).goals).toMatchObject([
            { source: 'suggested', text: 'Implement a bounded stack.' },
            { source: 'task', text: 'Compare station averages' },
        ]);
        const german = 'Studierende kennen Listen. Sie sollen Mittelwerte vergleichen.';
        expect(teachingReview({ ...context, brief: german }, snapshot).goals[0]).toEqual({
            source: 'brief',
            text: 'Sie sollen Mittelwerte vergleichen.',
            level: 'ANALYZE',
            tasks: [],
        });
    });

    it('does not present a task title as the instructor’s own goal', () => {
        expect(teachingReview({ ...context, brief: 'An exercise for beginners.' }, snapshot).goals).toMatchObject([
            { source: 'task', text: 'Implement a bounded stack' },
            { source: 'task', text: 'Compare station averages' },
        ]);
    });

    it('does not attach tests on the strength of shared instructions alone, but keeps them available for manual review', () => {
        const brief = 'Students should implement the sorting method and compare times.';
        const problemStatement = '[task][Implement the stack method and compare averages](pushFull)';
        const goals = teachingReview({ ...context, brief }, { ...snapshot, problemStatement }).goals;
        expect(goals).toMatchObject([
            { source: 'brief', text: brief, tasks: [] },
            { source: 'task', tasks: [{ tests: ['pushFull'] }] },
        ]);
    });

    it.each([{ jobId: 'newer' }, { savedExerciseVersionId: 41 }, { savedExerciseVersionId: undefined }, { completeness: 'PARTIAL' as const }, { problemStatement: '' }])(
        'withholds every task, file and test when the retained material cannot attest the save (%o)',
        (changes) => {
            expect(teachingReview(context, { ...snapshot, ...changes })).toEqual({
                available: false,
                goals: [{ text: context.brief, source: 'brief', level: 'APPLY', tasks: [] }],
            });
        },
    );

    it('reports absent input, unavailable snapshots and missing version information without inventing evidence', () => {
        expect(teachingReview({ ...context, brief: '' })).toEqual({ available: false, goals: [] });
        expect(teachingReview({ ...context, versionId: undefined }, snapshot).available).toBe(false);
    });

    it('keeps task and grading gaps separate and never attributes work from an unrelated class', () => {
        const noTests = teachingReview(context, { ...snapshot, assessedTests: undefined });
        expect(noTests.goals[0].tasks).toEqual([{ title: 'Implement a bounded stack', tests: [], work: undefined }]);
        const noWork = teachingReview(context, { ...snapshot, files: [] });
        expect(noWork.goals[0].tasks).toEqual([{ title: 'Implement a bounded stack', responsibility: 'reject overflow', tests: ['pushFull', 'reuse'], work: undefined }]);
        const given = teachingReview(context, { ...snapshot, specDocument: snapshot.specDocument?.replace('stubbed', 'given') });
        expect(given.goals[0].tasks[0].work).toBeUndefined();
    });

    it('does not claim that a stub leaves work when the saved starter already contains the solution', () => {
        const solution = snapshot.files[1];
        const files: ExerciseGenerationRetainedArtifacts['files'] = [solution, { ...solution, repo: 'template' }];
        const task = teachingReview(context, { ...snapshot, files }).goals[0].tasks[0];
        expect(task.work).toBeUndefined();
        expect(task.tests).toEqual(['pushFull', 'reuse']);
    });

    it('does not interpret a List in Java method parameters as a request to recall facts', () => {
        const brief = 'Students implement public static List<String> warmest(List<Reading> readings).';
        expect(teachingReview({ ...context, brief }).goals[0].level).toBe('APPLY');
    });

    it('honors an explicit competency level even if the description uses a different verb', () => {
        const brief = 'Learning goals: Pricing (Apply) — Design pricing rules.';
        expect(teachingReview({ ...context, brief }).goals[0].level).toBe('APPLY');
    });

    it.each([
        ['Students should explain how to compute overlap.', 'UNDERSTAND'],
        ['Learners will be able to explain how to compute the fare.', 'UNDERSTAND'],
        ['Students should use examples to justify their choice of data structure.', 'EVALUATE'],
        ['Students should use a diagram to explain how to compute the fare.', 'UNDERSTAND'],
        ['Students should use a list to store readings.', 'APPLY'],
        ['Students can filter the list of readings.', 'APPLY'],
        ['Students should explain how to compute overlap (Analyze).', 'ANALYZE'],
    ])('preserves the quoted learner goal and prioritizes its requested action in %s', (brief, level) => {
        expect(teachingReview({ ...context, brief }).goals[0]).toMatchObject({ text: brief, level });
    });

    it('recognizes a learner action beginning with an umlaut', () => {
        const brief = 'Studierende üben Rekursion.';
        expect(teachingReview({ ...context, brief }).goals).toMatchObject([{ source: 'brief', text: brief }]);
    });

    it('does not turn a German request to create an exercise into a learner goal', () => {
        const brief = 'Erstellen Sie eine Übung über Rekursion.';
        expect(teachingReview({ ...context, brief }).goals).toEqual([]);
    });

    it.each(['Compute overlap', 'Filter missing sensor data', 'Validate data input', 'Überlappung berechnen', 'Messwerte filtern', 'Zeitintervalle validieren'])(
        'suggests applying a rule for the programming action %s',
        (goal) => {
            expect(teachingReview({ ...context, brief: 'Learning goals: ' + goal }).goals[0].level).toBe('APPLY');
        },
    );

    it.each([
        ['Explain the filter', 'UNDERSTAND'],
        ['Explain how to compute overlap', 'UNDERSTAND'],
        ['Filter the list of readings', 'APPLY'],
        ['Validate readings (Analyze)', 'ANALYZE'],
    ])('prefers the requested action or explicit level for %s', (goal, level) => {
        expect(teachingReview({ ...context, brief: 'Learning goals: ' + goal }).goals[0].level).toBe(level);
    });

    it('recognizes a calculation by its subject and keeps the reason for the calculation as a separate question', () => {
        const brief = 'Learning goals: Compute overlap; Explain interval boundaries';
        const problemStatement = '[task][Calculate booking overlap](pushFull,reuse)\nEvaluate the interval boundary for adjacent bookings.';
        const result = teachingReview({ ...context, brief }, { ...snapshot, problemStatement });
        expect(result.goals.map((goal) => goal.tasks.length)).toEqual([1, 1]);
        expect(result.evidence?.findings).toEqual([{ check: 'reasoning', evidence: 'Explain interval boundaries → Calculate booking overlap' }]);
    });

    it('keeps task-specific subjects distinct even when the same action is used', () => {
        const brief = 'Learning goals: Validate dates; Validate readings';
        const problemStatement = '[task][Validate each date](pushFull,reuse)\n[task][Validate each reading](mean)';
        const result = teachingReview({ ...context, brief }, { ...snapshot, problemStatement });
        expect(result.goals.map((goal) => goal.tasks.map((task) => task.title))).toEqual([['Validate each date'], ['Validate each reading']]);
    });

    it('keeps explanations with the preceding task when enumerated instructions end in a task bullet', () => {
        const brief = 'Learning goals: Explain sensor calibration; Compute sensor averages';
        const problemStatement = '1. Explain sensor calibration.\n   - [task][Calibrate sensor](pushFull,reuse)\n2. Compute sensor averages.\n   - [task][Aggregate samples](mean)';
        const result = teachingReview({ ...context, brief }, { ...snapshot, problemStatement });
        expect(result.goals.map((goal) => goal.tasks.map((task) => task.title))).toEqual([['Calibrate sensor'], ['Aggregate samples']]);
        expect(result.evidence?.findings.map((item) => item.check)).toEqual(['oneTest']);
    });

    it('handles inline goals, checking the exact topic even if it is only one word', () => {
        const goals = teachingReview({ ...context, brief: 'Learning objectives: overflow; recursion' }, snapshot).goals;
        expect(goals[0].tasks[0].title).toBe('Implement a bounded stack');
        expect(goals[1].tasks).toEqual([]);
    });
});

describe('instructor checks on the saved exercise', () => {
    it('distinguishes tasks lacking evidence from tasks with one or more visible cases', () => {
        const problemStatement = '[task][Implement a bounded stack](pushFull,other)\n[task][Reuse a full stack](reuse)\n[task][Verify overflow](hidden)';
        const result = teachingReview(context, { ...snapshot, problemStatement });
        expect(result.evidence).toMatchObject({ taskCount: 3, assessedCount: 2, testCount: 3 });
        expect(result.evidence?.findings).toEqual([
            { check: 'missingEvidence', evidence: 'Verify overflow' },
            { check: 'oneTest', evidence: 'Reuse a full stack → reuse' },
        ]);
    });

    it.each([
        ['fare.py', '# TODO: return min(12, 2 * stops)', 'return min(12, 2 * stops)'],
        ['task.py', '# TODO: Compute the overlap as max(a, c) to min(b, d).', 'overlap_start = max(a,c)\noverlap_end = min(b,d)'],
        ['Stack.java', '// TODO: int capped = Math.min(12, fare);', 'int capped = Math.min(12, fare);'],
        ['main.c', '// TODO int capped = fare < 12 ? fare : 12;', 'int capped = fare < 12 ? fare : 12;'],
        ['assignment.ml', '(* TODO let capped = min 12 fare *)', 'let capped = min 12 fare'],
        ['main.c', '// TODO return total + extra;', 'return total + extra;'],
        ['Stack.java', '/* TODO: return size == limit; */', 'return size == limit;'],
        ['assignment.ml', '(* TODO let double n = 2 * n *)', 'let double n = 2 * n'],
    ])('points to a matching hint in %s without including the answer', (path, comment, solution) => {
        const files: ExerciseGenerationRetainedArtifacts['files'] = [
            { repo: 'template', path, content: '\n  ' + comment },
            { repo: 'solution', path, content: solution },
        ];
        expect(teachingReview(context, { ...snapshot, files }).evidence?.findings[0]).toEqual({ check: 'solutionHint', evidence: path + ':2' });
        expect(teachingReview(context, { ...snapshot, files, completeness: 'PARTIAL' }).evidence).toBeUndefined();
        expect(teachingReview(context, { ...snapshot, files, savedExerciseVersionId: 43 }).evidence).toBeUndefined();
    });

    it('finds the formula on the continuation line of a starter TODO', () => {
        const files: ExerciseGenerationRetainedArtifacts['files'] = [
            { repo: 'template', path: 'task.py', content: '# TODO: Calculate overlap\n# The overlap starts at max(a, c) and ends at min(b, d)' },
            { repo: 'solution', path: 'task.py', content: 'overlap_start = max(a, c)\noverlap_end = min(b, d)' },
        ];
        expect(teachingReview(context, { ...snapshot, files }).evidence?.findings[0]).toEqual({ check: 'solutionHint', evidence: 'task.py:2' });
    });

    it('ignores shared boilerplate, intentionally provided code, and hints from a different file', () => {
        const content = 'return total + extra;';
        const files: ExerciseGenerationRetainedArtifacts['files'] = [
            { repo: 'template', path: 'a.py', content: '# TODO: ' + content },
            { repo: 'template', path: 'b.py', content: '# TODO: calculate total using max(a,b) and max(a,b)\n' + content },
            { repo: 'solution', path: 'b.py', content: content + '\nsubtotal = max(a,b)' },
        ];
        expect(teachingReview(context, { ...snapshot, files }).evidence?.findings.map((item) => item.check)).toEqual(['oneTest']);
    });

    it('locates one structured starter without guessing across modules or tasks', () => {
        const problemStatement = '[task][Implement a bounded stack](pushFull,reuse)';
        const files: ExerciseGenerationRetainedArtifacts['files'] = [
            { repo: 'template', path: 'stack.py', content: '# TODO: check capacity' },
            { repo: 'solution', path: 'stack.py', content: 'return size < capacity' },
        ];
        const evidence = { ...snapshot, assessedTests: { pushFull: '', reuse: '' }, files, problemStatement };
        const work = teachingReview(context, evidence).goals[0].tasks[0].work;
        expect(work).toEqual({ action: 'complete', path: 'stack.py' });
        expect(teachingReview(context, { ...evidence, problemStatement: snapshot.problemStatement }).goals[0].tasks[0].work).toBeUndefined();
        files.push({ repo: 'template', path: 'other.py', content: '# TODO' });
        expect(teachingReview(context, evidence).goals[0].tasks[0].work).toBeUndefined();
    });

    it('uses the introduction only to support an existing single-task match and distinguishes explanation from implementation', () => {
        const brief = 'Learning goals: Apply conditional logic to bus fares; Explain why the fare is capped; Design a vending machine';
        const problemStatement =
            'Use conditional logic to calculate a capped bus fare in a vending machine.\n1. [task][Implement fare calculation](mean)\nUse this logic:\n1. Reject negatives.\n2. Cap the fare.';
        const { goals, evidence } = teachingReview({ ...context, brief }, { ...snapshot, problemStatement });
        expect(goals.map((goal) => goal.tasks.length)).toEqual([1, 1, 0]);
        expect(evidence?.findings).toContainEqual({ check: 'reasoning', evidence: 'Explain why the fare is capped → Implement fare calculation' });
        expect(evidence?.findings).toContainEqual({ check: 'noTask', evidence: 'Design a vending machine' });
    });

    it.each([
        ['Die Wahl der Datenstruktur begründen', 'Begründe die Wahl der Datenstruktur.'],
        ['Einen begrenzten Stack erklären', 'Erkläre den begrenzten Stack anhand eines Beispiels.'],
        ['Zwei begrenzte Stack-Implementierungen vergleichen', 'Vergleiche die beiden begrenzten Stack-Implementierungen.'],
    ])('accepts a German imperative for %s', (goal, instruction) => {
        const brief = 'Lernziele: ' + goal;
        const problemStatement = '[task][Datenstruktur für einen begrenzten Stack](pushFull,reuse)\n' + instruction;
        const result = teachingReview({ ...context, brief }, { ...snapshot, problemStatement });
        expect(result.goals[0].tasks).toHaveLength(1);
        expect(result.evidence?.findings).toEqual([]);
    });

    it('checks reasoning in combined goals independently of the displayed level', () => {
        const brief = 'Learning goals: Implement capped bus fares and explain why they are capped';
        const problemStatement = '[task][Implement capped bus fares](pushFull,reuse)';
        const result = teachingReview({ ...context, brief }, { ...snapshot, problemStatement });
        expect(result.evidence?.findings.map((finding) => finding.check)).toEqual(['reasoning']);
        expect(teachingReview({ ...context, brief }, { ...snapshot, problemStatement: problemStatement + '\nExplain the cap.' }).evidence?.findings).toEqual([]);
    });

    it('compares the requested cognitive action with the task and the actual starter work', () => {
        const brief = 'Learning goals: Justify the bounded stack; Design a bounded stack; Graph traversal';
        const checks = teachingReview({ ...context, brief }, snapshot).evidence?.findings;
        expect(checks?.map((check) => check.check)).toEqual(['reasoning', 'designChoice', 'noTask', 'oneTest']);
        expect(checks?.[1].evidence).toContain('src/Stack.java');
        const problemStatement = '[task][Implement a bounded stack](pushFull,reuse)\nJustify your choice.';
        expect(teachingReview({ ...context, brief: 'Learning goals: Justify the bounded stack' }, { ...snapshot, problemStatement }).evidence?.findings).toEqual([]);
    });

    it.each([
        ['1. ', '   ', '2. '],
        ['1) ', '   ', '2) '],
        ['', '   ', ''],
        ['', '', ''],
    ])('keeps numbered steps with their own task in a multi-task statement (layout %#)', (first, indent, second) => {
        const problemStatement = [
            first + '[task][Stack overflow](pushFull,reuse)',
            indent + '1. Implement push.',
            indent + '2. Explain why the buffer overflows.',
            second + '[task][Element removal](other)',
            'Implement pop.',
        ].join('\n');
        const brief = 'Learning goals: Explain stack overflow; Explain buffer overflows; Explain element removal';
        const { goals, evidence } = teachingReview({ ...context, brief }, { ...snapshot, problemStatement });
        expect(goals.map((goal) => goal.tasks.map((task) => task.title))).toEqual([['Stack overflow'], ['Stack overflow'], ['Element removal']]);
        expect(evidence?.findings).toEqual([
            { check: 'reasoning', evidence: 'Explain element removal → Element removal' },
            { check: 'oneTest', evidence: 'Element removal → other' },
        ]);
    });

    it.each(['', '### Setup\n', '## Exercise\n'])('keeps the active heading depth across tasks and excludes sibling reading (layout %#)', (intro) => {
        const brief = 'Learning goals: Explain stack overflow';
        const first = intro + '[task][Initialize storage](initialize,reinitialize)\nImplement initialization.';
        const second = '### Stack operations\nUse the initialized storage.\n[task][Stack overflow](pushFull,reuse)\nImplement push.';
        const assessedTests = { initialize: '', reinitialize: '', pushFull: '', reuse: '' };
        const check = (heading: string) => {
            const problemStatement = [first, second, heading, 'Explain stack overflow with an example.'].join('\n');
            return teachingReview({ ...context, brief }, { ...snapshot, assessedTests, problemStatement }).evidence?.findings;
        };
        expect(check('### Extra reading')).toEqual([{ check: 'reasoning', evidence: 'Explain stack overflow → Stack overflow' }]);
        expect(check('#### Explanation')).toEqual([]);
    });

    it('does not count the next task heading as evidence for the preceding task', () => {
        const brief = 'Learning goals: Explain stack overflow';
        const problemStatement =
            '[task][Initialize storage](initialize,reinitialize)\nInitialize storage.\n### Stack overflow\n[task][Stack overflow](pushFull,reuse)\nImplement push.';
        const assessedTests = { initialize: '', reinitialize: '', pushFull: '', reuse: '' };
        const { goals } = teachingReview({ ...context, brief }, { ...snapshot, assessedTests, problemStatement });
        expect(goals[0].tasks.map((task) => task.title)).toEqual(['Stack overflow']);
    });

    it('includes explanation subsections and stops at an independent section', () => {
        const brief = 'Learning goals: Explain stack overflow';
        const question = 'Explain stack overflow with an example.';
        const task = '[task][Stack overflow](pushFull,reuse)\n';
        const checks = (heading: string) => teachingReview({ ...context, brief }, { ...snapshot, problemStatement: task + heading + '\n' + question }).evidence?.findings;
        expect(checks('### Explanation')).toEqual([]);
        expect(teachingReview({ ...context, brief }, { ...snapshot, problemStatement: task + '### Explain stack overflow with an example' }).evidence?.findings).toEqual([]);
        expect(checks('## Extra reading')?.map((check) => check.check)).toEqual(['reasoning']);
    });

    it.each([
        ['~~~python', '~~~'],
        ['```python', '```'],
        ['````', '````'],
        ['@startuml', '@enduml'],
    ])('keeps task instructions after %s and ignores evidence inside it', (start, end) => {
        const brief = 'Learning goals: Explain stack overflow';
        const task = '[task][Stack overflow](pushFull,reuse)\nImplement the push method.';
        const example = [start, '# Heading', '[task][Example](mean)', 'Explain stack overflow.', end].join('\n');
        const check = (following: string) => teachingReview({ ...context, brief }, { ...snapshot, problemStatement: [task, example, following].join('\n') }).evidence;
        expect(check('Explain why the stack overflows.')).toEqual({ taskCount: 1, assessedCount: 1, testCount: 2, findings: [] });
        expect(check('## Extra reading\nExplain stack overflow.')?.findings).toEqual([{ check: 'reasoning', evidence: 'Explain stack overflow → Stack overflow' }]);
    });

    it.each([
        ['unordered list', '- ```java\n  int limit;\n  ```'],
        ['ordered list', '1. ```java\n   int limit;\n   ```'],
        ['quote', '> ~~~java\n> [task][Example](mean)\n> ~~~'],
        ['indented block', '    [task][Example](mean)'],
    ])('keeps the assessed task after a code example formatted as %s', (_, example) => {
        const problemStatement = example + '\n\n[task][Implement a bounded stack](pushFull,reuse)';
        const brief = 'Learning goals: Implement a bounded stack';
        const review = teachingReview({ ...context, brief }, { ...snapshot, problemStatement });
        expect(review.evidence).toEqual({ taskCount: 1, assessedCount: 1, testCount: 2, findings: [] });
        expect(review.goals[0].tasks[0].title).toBe('Implement a bounded stack');
    });

    it('matches a goal using the prose following a fenced example', () => {
        const brief = 'Learning goals: Explain threshold selection';
        const problemStatement = '[task][Check range](pushFull,reuse)\nCheck the range.\n```java\nint limit;\n```\nExplain your threshold selection.';
        expect(teachingReview({ ...context, brief }, { ...snapshot, problemStatement }).goals[0].tasks.map((task) => task.title)).toEqual(['Check range']);
    });

    it('distinguishes a placeholder from instructions about a TODO in the starter', () => {
        const task = '[task][Stack operations](pushFull,reuse)\n';
        const checks = (text: string) => teachingReview(context, { ...snapshot, problemStatement: task + text }).evidence?.findings;
        expect(checks('TODO')).toContainEqual({ check: 'unclear', evidence: 'Stack operations' });
        expect(checks('Complete the TODO in Stack.java.')?.map((check) => check.check)).not.toContain('unclear');
    });

    it('flags placeholders but distinguishes a missing task list from an individual missing test', () => {
        const problemStatement = '[task][Stack operations](pushFull,reuse)\nTBD';
        expect(teachingReview(context, { ...snapshot, problemStatement }).evidence?.findings).toContainEqual({ check: 'unclear', evidence: 'Stack operations' });
        expect(teachingReview(context, { ...snapshot, problemStatement: 'Describe a stack.' }).evidence?.findings).toEqual([{ check: 'noTasks', evidence: '' }]);
    });

    it('identifies types that students create independently of how many tests reference them', () => {
        const specDocument = snapshot.specDocument?.replace('stubbed', 'student-creates');
        const files = snapshot.files.filter((file) => file.repo === 'solution');
        const checks = teachingReview(context, { ...snapshot, specDocument, files }).evidence?.findings;
        expect(checks).toContainEqual({ check: 'multipleFiles', evidence: 'src/Stack.java, src/Station.java' });
    });
});
