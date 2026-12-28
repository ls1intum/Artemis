import { ProgrammingLanguage } from './constants';

type LeanLanguage = ProgrammingLanguage.C | ProgrammingLanguage.JAVA;

const COMPILE_SCRIPTS: Record<LeanLanguage, string> = {
    [ProgrammingLanguage.C]: 'gcc -c assignment/helloWorld.c -o hello.o',
    // Without Gradle or Maven, which take most of the time of the template's build.
    [ProgrammingLanguage.JAVA]: `javac -d classes $(find assignment/src -name '*.java')`,
};

const TEST_SCRIPTS: Record<LeanLanguage, string> = {
    // The names of the tests are the ones of the template, which the problem statement refers to.
    [ProgrammingLanguage.C]: `mkdir -p results
FAILURE='<failure message="wrong output"/>'
if gcc hello.o -o hello && [ "$(./hello)" = 'Hello world!' ]; then FAILURE=''; fi
echo '<testsuite name="lean"><testcase name="TestCompile" classname="Lean"/><testcase name="TestOutput" classname="Lean">'"$FAILURE"'</testcase></testsuite>' > results/lean.xml`,
    [ProgrammingLanguage.JAVA]: `mkdir -p results
echo '<testsuite name="lean"><testcase name="compiles" classname="Lean"/></testsuite>' > results/lean.xml`,
};

/**
 * The build plan of the programming exercises that tests create, unless they ask for the one of the template. It builds the code of a student
 * and gives the submissions in the fixtures for C the same scores as the tests of the template: 100%, 50% or a failed build. It takes about a
 * second instead of ten to fifteen. The build agent of the test server runs only two builds at a time, so the builds of all the exercises that
 * are only needed as data would otherwise delay the ones that a test waits for.
 *
 * In an exam the tests run only after the due date, as in the plan that the server creates for an exam exercise. A student who is still working
 * learns that the code compiles, but not the score.
 */
export function leanBuildPlan(programmingLanguage: LeanLanguage, isExamExercise: boolean): string {
    return JSON.stringify({
        phases: [
            { name: 'compile', script: COMPILE_SCRIPTS[programmingLanguage], condition: 'ALWAYS', forceRun: false },
            {
                name: 'test',
                script: TEST_SCRIPTS[programmingLanguage],
                condition: isExamExercise ? 'AFTER_DUE_DATE' : 'ALWAYS',
                forceRun: false,
                resultPaths: ['results/*.xml'],
            },
        ],
    });
}
