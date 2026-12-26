import type { SidebarsConfig } from '@docusaurus/plugin-content-docs';

const sidebars: SidebarsConfig = {
    default: [
        'intro',
        {
            type: 'category',
            label: 'Getting Started',
            link: { type: 'doc', id: 'getting-started/index' },
            items: [
                'getting-started/general',
                'getting-started/courses',
                'getting-started/account',
                'getting-started/ai-experience',
                'getting-started/user-experience',
                'getting-started/mobile-applications',
            ],
        },
        {
            type: 'category',
            label: 'Exercises',
            link: { type: 'doc', id: 'exercises/intro' },
            items: [
                'exercises/programming-exercise',
                'exercises/comprehension-checks',
                'exercises/quiz-exercise',
                'exercises/modeling-exercise',
                'exercises/text-exercise',
                'exercises/file-upload-exercise',
                'exercises/exercise-variants',
                'exercises/practice-mode',
                'exercises/quiz-training',
                'exercises/ai-feedback',
            ],
        },
        {
            type: 'category',
            label: 'Lectures & AI Tutor',
            link: { type: 'doc', id: 'learning-content/index' },
            items: [
                'learning-content/lectures',
                'learning-content/iris',
            ],
        },
        {
            type: 'category',
            label: 'Exams',
            link: { type: 'doc', id: 'exams' },
            items: ['exams/take-an-exam', 'exams/exercises-in-an-exam', 'exams/after-the-exam'],
        },
        {
            type: 'category',
            label: 'Assessment & Grades',
            link: { type: 'doc', id: 'assessment-grades/index' },
            items: [
                'assessment-grades/assessment',
                'assessment-grades/grading',
                'assessment-grades/plagiarism-check',
                'assessment-grades/deimos',
            ],
        },
        {
            type: 'category',
            label: 'Communication & Support',
            link: { type: 'doc', id: 'communication-support/index' },
            items: [
                'communication-support/communication',
                'communication-support/notifications',
                'communication-support/faq',
                'communication-support/tutorial-groups',
            ],
        },
        {
            type: 'category',
            label: 'Progress & Analytics',
            link: { type: 'doc', id: 'progress-analytics/index' },
            items: [
                'progress-analytics/learning-analytics',
                'progress-analytics/adaptive-learning',
                'progress-analytics/calendar',
                'progress-analytics/science-data-collection',
            ],
        },
        {
            type: 'category',
            label: 'Tools & Reference',
            link: { type: 'doc', id: 'tools-reference/index' },
            items: [
                'tools-reference/markdown-support',
                'tools-reference/integrated-code-lifecycle',
                {
                    type: 'category',
                    label: 'VS Code Extension',
                    link: {
                        type: 'doc',
                        id: 'tools-reference/vscode-extension/index',
                    },
                    items: [
                        'tools-reference/vscode-extension/sign-in',
                        'tools-reference/vscode-extension/courses-and-exercises',
                        'tools-reference/vscode-extension/work-on-an-exercise',
                        'tools-reference/vscode-extension/iris',
                        'tools-reference/vscode-extension/settings-and-commands',
                    ],
                },
                'tools-reference/exports',
            ],
        },
    ],
};

export default sidebars;
