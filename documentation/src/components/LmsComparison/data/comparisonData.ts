import {
    faBrain,
    faCode,
    faFileCircleCheck,
    faComments,
    faGears,
    faGauge,
    faShieldHalved,
    faRobot,
    faLock,
    faClipboardCheck,
    faGlobe,
    faPuzzlePiece,
} from '@fortawesome/free-solid-svg-icons';

import { type Feature, type FeatureCategory, type HighlightCardData, type PlatformInfo, PlatformId, SupportLevel } from './types';

const S = SupportLevel.Supported;
const P = SupportLevel.Partial;
const N = SupportLevel.None;

export const platforms: Record<PlatformId, PlatformInfo> = {
    [PlatformId.Artemis]: { id: PlatformId.Artemis, name: 'Artemis' },
    [PlatformId.Canvas]: { id: PlatformId.Canvas, name: 'Canvas LMS' },
    [PlatformId.Moodle]: { id: PlatformId.Moodle, name: 'Moodle' },
    [PlatformId.Blackboard]: { id: PlatformId.Blackboard, name: 'Blackboard' },
    [PlatformId.ILIAS]: { id: PlatformId.ILIAS, name: 'ILIAS' },
    [PlatformId.OpenOlat]: { id: PlatformId.OpenOlat, name: 'OpenOlat' },
};

export const selectablePlatforms: PlatformId[] = [PlatformId.Canvas, PlatformId.Moodle, PlatformId.Blackboard, PlatformId.ILIAS, PlatformId.OpenOlat];

export const defaultSelections: [PlatformId, PlatformId] = [PlatformId.Canvas, PlatformId.Moodle];

export const highlightCards: HighlightCardData[] = [
    {
        icon: faRobot,
        title: 'AI-Supported Learning',
        description:
            'Iris, an AI tutor, guides students with hints instead of answers. A global search answers questions with cited sources. Atlas builds competencies, Hyperion drafts verified exercises, and Athena suggests feedback for tutors to review. All of it is optional.',
        borderColor: '#0065BD',
    },
    {
        icon: faCode,
        title: 'Built for CS Education',
        description: 'Native programming exercises with automatic grading. 20 languages ship with templates, and any language that runs in a build container can be added.',
        borderColor: '#A2AD00',
    },
    {
        icon: faBrain,
        title: 'Comprehension Checks with Metis',
        description:
            'After the deadline, students explain their own submitted code in timed questions. Metis gives feedback and can ask follow-up questions. Instructors can review the questions and see where students need help. Grades stay unchanged.',
        link: '/instructor/exercises/programming-exercise/comprehension-checks',
        borderColor: '#0065BD',
    },
    {
        icon: faGauge,
        title: 'Measured, Not Asserted',
        description:
            'The performance claims on this site come from a published reference run: 4,000 students sitting one exam at 0.09s average with zero failed requests. The load generator that produced it ships with Artemis, so you can re-run it on your own hardware.',
        borderColor: '#E37222',
    },
    {
        icon: faLock,
        title: 'Institutional Data Sovereignty',
        description:
            'Open source and self-hosted on infrastructure you control. Self-hosted AI models keep AI processing inside it. Designed to support GDPR-compliant deployments.',
        borderColor: '#E37222',
    },
    {
        icon: faClipboardCheck,
        title: 'Online Exams at Scale',
        description: 'Integrated exam mode with exercise variants and plagiarism detection. Used for exams with more than 2,000 students.',
        borderColor: '#98C6EA',
    },
];

/** @param support Support levels in order: [Artemis, Canvas, Moodle, Blackboard, ILIAS, OpenOlat] */
function feature(
    id: string,
    name: string,
    support: [SupportLevel, SupportLevel, SupportLevel, SupportLevel, SupportLevel, SupportLevel],
    options?: { tooltip?: string; notes?: Partial<Record<PlatformId, string>> },
): Feature {
    return {
        id,
        name,
        tooltip: options?.tooltip,
        support: {
            [PlatformId.Artemis]: support[0],
            [PlatformId.Canvas]: support[1],
            [PlatformId.Moodle]: support[2],
            [PlatformId.Blackboard]: support[3],
            [PlatformId.ILIAS]: support[4],
            [PlatformId.OpenOlat]: support[5],
        },
        notes: options?.notes,
    };
}

export const featureCategories: FeatureCategory[] = [
    {
        id: 'ai',
        name: 'AI & Intelligent Learning',
        icon: faBrain,
        features: [
            feature('ai-tutor', 'AI Virtual Tutor', [S, N, N, N, N, N], {
                tooltip: 'AI assistant that guides students through exercises and answers questions based on course content',
                notes: {
                    [PlatformId.Artemis]: 'Iris cites slides and video timestamps, offers hints before a student asks, and notifies students of answers they missed',
                },
            }),
            feature('ai-search', 'Global Search That Answers Questions', [S, N, N, N, N, N], {
                tooltip: 'One search across course content that returns a streamed answer with sources, not only a list of hits',
                notes: {
                    [PlatformId.Artemis]:
                        'Searches courses, lectures, slides, video transcripts, exercises, exams, FAQs and posts, and names the sources of each statement. Needs Weaviate and an embedding model, off by default',
                },
            }),
            feature('ai-grading', 'AI-Assisted Grading & Feedback', [S, N, P, P, N, N], {
                notes: {
                    [PlatformId.Artemis]: 'Athena suggests feedback for tutors to review. Students can request AI feedback from their local IDE too',
                    [PlatformId.Moodle]: 'Via third-party plugins',
                    [PlatformId.Blackboard]: 'Limited AI features in Ultra',
                },
            }),
            feature('ai-exercise-gen', 'AI Exercise Generation', [S, N, N, N, N, N], {
                tooltip: 'AI-assisted creation of exercises including problem statements and test cases',
                notes: {
                    [PlatformId.Artemis]:
                        'Hyperion drafts programming exercises (problem statement, template, solution, tests) and builds them like a student submission before saving. It can also draft variants of an exercise or quiz and assessment criteria',
                },
            }),
            feature('adaptive-learning', 'Adaptive Learning Paths', [S, P, N, P, N, N], {
                notes: {
                    [PlatformId.Canvas]: 'Mastery Paths with limited adaptivity',
                    [PlatformId.Blackboard]: 'Adaptive release rules',
                },
            }),
            feature('competency-tracking', 'Competency-based Learning', [S, P, P, P, P, S], {
                notes: {
                    [PlatformId.Canvas]: 'Learning Outcomes',
                    [PlatformId.Moodle]: 'Competency framework',
                    [PlatformId.Blackboard]: 'Goals and standards alignment',
                    [PlatformId.ILIAS]: 'Competence management',
                    [PlatformId.OpenOlat]: 'Competency frameworks with curriculum mapping',
                },
            }),
            feature('ai-competencies', 'Automatic Competency Generation', [S, N, N, N, N, N], {
                tooltip: 'AI proposes competencies and their relations and links exercises and lecture units to them',
                notes: {
                    [PlatformId.Artemis]:
                        'The Atlas agent proposes competencies and relations for approval, and can update links automatically when exercises and lecture units change, with a report afterwards. Opt-in per course',
                },
            }),
            feature('constructive-alignment', 'Constructive Alignment', [S, P, P, P, P, P], {
                tooltip: 'Learning objectives, learning activities, and assessments are deliberately linked',
                notes: {
                    [PlatformId.Artemis]: 'Exercises and integrated online exams aligned with learning objectives',
                    [PlatformId.Canvas]: 'Outcomes can be linked to assignments',
                    [PlatformId.Moodle]: 'Competencies linkable to activities',
                    [PlatformId.Blackboard]: 'Goals and standards mapping',
                    [PlatformId.ILIAS]: 'Competencies linked to learning modules',
                    [PlatformId.OpenOlat]: 'Taxonomy-based tagging of resources',
                },
            }),
        ],
    },
    {
        id: 'exercises',
        name: 'Exercises & Assessment',
        icon: faCode,
        features: [
            feature('programming', 'Programming Exercises (auto-graded)', [S, N, P, N, N, N], {
                tooltip: 'Students write code that is automatically compiled, tested, and graded',
                notes: {
                    [PlatformId.Artemis]: 'Automated tests check each submission and give students feedback.',
                    [PlatformId.Moodle]: 'CodeRunner plugin',
                },
            }),
            feature('code-comprehension', 'Comprehension Checks on Submitted Code', [S, N, N, N, N, N], {
                tooltip: 'After the deadline, students answer timed questions about their own code changes. A reply can prompt a follow-up question.',
                notes: {
                    [PlatformId.Artemis]: 'Students explain their code and get ungraded feedback from Metis. Instructors can compare first answers by file or tutorial group.',
                },
            }),
            feature('online-ide', 'Online IDE with Run & Debug', [S, N, N, N, N, N], {
                tooltip: 'Students write, run and debug code in the browser without setting up a local environment',
                notes: {
                    [PlatformId.Artemis]:
                        'Run and Debug launch configurations are preconfigured for C, Java, JavaScript and Rust exercises. Debug also needs a matching debug extension in the online IDE image, and C exercises must be built before debugging. Students can also work in their local IDE',
                },
            }),
            feature('modeling', 'Modeling Exercises (UML)', [S, N, N, N, N, N], {
                tooltip: 'Drag-and-drop UML diagram exercises with semi-automatic assessment',
            }),
            feature('text', 'Text Exercises', [S, S, S, S, S, S]),
            feature('quiz', 'Quiz Exercises', [S, S, S, S, S, S], {
                notes: {
                    [PlatformId.Moodle]: '30+ question types including calculated variants',
                    [PlatformId.ILIAS]: 'IMS QTI compliant question engine',
                },
            }),
            feature('file-upload', 'File Upload Exercises', [S, S, S, S, S, S]),
            feature('team', 'Team Exercises', [S, N, P, N, P, P], {
                notes: {
                    [PlatformId.Moodle]: 'Group assignments',
                    [PlatformId.ILIAS]: 'Group submissions',
                    [PlatformId.OpenOlat]: 'Group tasks',
                },
            }),
            feature('code-review', 'Automatic Code Review', [S, N, N, N, N, N], {
                tooltip: 'Automated static analysis feedback on code quality, style, and common errors',
            }),
            feature('plagiarism', 'Plagiarism Detection', [S, P, P, S, P, P], {
                notes: {
                    [PlatformId.Canvas]: 'Turnitin integration',
                    [PlatformId.Moodle]: 'Turnitin / Urkund plugins',
                    [PlatformId.ILIAS]: 'Via plugin',
                    [PlatformId.OpenOlat]: 'Via plugin',
                },
            }),
            feature('inline-grading', 'Inline Document Grading', [N, S, P, S, P, P], {
                tooltip: 'Annotate and grade PDFs, documents, and media submissions inline',
                notes: {
                    [PlatformId.Canvas]: 'SpeedGrader with annotation',
                    [PlatformId.Moodle]: 'PDF annotation in assignment grading',
                    [PlatformId.Blackboard]: 'Inline document annotation',
                    [PlatformId.ILIAS]: 'Basic annotation support',
                    [PlatformId.OpenOlat]: 'Basic annotation support',
                },
            }),
            feature('double-blind-grading', 'Double-Blind Grading', [S, P, P, P, N, P], {
                tooltip: 'Anonymized assessment where neither grader nor student identity is revealed',
                notes: {
                    [PlatformId.Canvas]: 'Anonymous grading (single-blind)',
                    [PlatformId.Moodle]: 'Blind marking for assignments',
                    [PlatformId.Blackboard]: 'Anonymous grading option',
                    [PlatformId.OpenOlat]: 'Anonymous grading option',
                },
            }),
            feature('presentations', 'Presentation Assessment', [S, P, P, P, P, P], {
                tooltip: 'Course staff grade student presentations and count them towards a bonus or grade',
                notes: {
                    [PlatformId.Artemis]:
                        'Grading of presentations in the assessment UI, with presentation mode in the grading scheme. Enabled by an administrator through a feature toggle',
                    [PlatformId.Canvas]: 'Generic assignment with rubric, no presentation workflow',
                    [PlatformId.Moodle]: 'Offline assignment with rubric or marking guide',
                    [PlatformId.Blackboard]: 'Generic assignment with rubric',
                    [PlatformId.ILIAS]: 'Manual grading in exercise or course assessment',
                    [PlatformId.OpenOlat]: 'Assessment tool for manual course element grading',
                },
            }),
            feature('assessment-training', 'Assessment Training', [S, N, N, N, N, N], {
                tooltip: 'Tutors practice grading on example submissions to calibrate before assessing real student work',
            }),
            feature('quiz-training', 'Quiz Practice Mode with Leaderboard', [S, N, N, N, N, N], {
                tooltip: 'Students practice quizzes repeatedly with a competitive leaderboard for motivation',
            }),
        ],
    },
    {
        id: 'exams',
        name: 'Exams',
        icon: faFileCircleCheck,
        features: [
            feature('exam-mode', 'Integrated Online Exam Mode', [S, N, P, P, P, S], {
                notes: {
                    [PlatformId.Moodle]: 'Quiz-based exams with restrictions',
                    [PlatformId.Blackboard]: 'Test tool with lockdown browser',
                    [PlatformId.ILIAS]: 'Test & Assessment module',
                },
            }),
            feature('exam-variants', 'Exercise Variants per Student', [S, N, P, P, N, P], {
                tooltip: 'Each student receives a different combination of exercises to prevent cheating',
                notes: {
                    [PlatformId.Moodle]: 'Random questions from question bank',
                    [PlatformId.Blackboard]: 'Random blocks and pools',
                    [PlatformId.OpenOlat]: 'Random selection from pool',
                },
            }),
            feature('exam-review', 'Exam Review Workflow', [S, N, N, N, P, P], {
                tooltip: 'Structured workflow where students review their exam results and can file complaints',
            }),
            feature('test-runs', 'Test Runs for Instructors', [S, N, N, N, N, N], {
                tooltip: 'Instructors can simulate the exam experience before going live',
            }),
        ],
    },
    {
        id: 'communication',
        name: 'Communication & Collaboration',
        icon: faComments,
        features: [
            feature('channels', 'Course Channels & Messaging', [S, S, P, S, P, P], {
                notes: {
                    [PlatformId.Moodle]: 'Basic messaging, no real-time channels',
                    [PlatformId.ILIAS]: 'Mail and forum-based',
                    [PlatformId.OpenOlat]: 'Course chat and messaging',
                },
            }),
            feature('notifications', 'Real-Time Notifications', [S, S, P, S, P, P], {
                notes: {
                    [PlatformId.Moodle]: 'Delayed notification processing',
                    [PlatformId.ILIAS]: 'Email-based notifications',
                    [PlatformId.OpenOlat]: 'Limited push notifications',
                },
            }),
            feature('qa-forums', 'Q&A / Discussion Forums', [S, S, S, S, S, S]),
            feature('faqs', 'FAQs', [S, N, P, N, P, P], {
                tooltip: 'Course-specific FAQ management for frequently asked questions',
                notes: {
                    [PlatformId.Moodle]: 'Via wiki or custom pages',
                    [PlatformId.ILIAS]: 'FAQ page object',
                    [PlatformId.OpenOlat]: 'Via wiki or info pages',
                },
            }),
            feature('mobile', 'Mobile Apps (iOS/Android)', [S, S, S, S, P, P], {
                notes: {
                    [PlatformId.Canvas]: 'Native apps with offline support',
                    [PlatformId.ILIAS]: 'Community-maintained app',
                    [PlatformId.OpenOlat]: 'Mobile-responsive web only',
                },
            }),
        ],
    },
    {
        id: 'course-mgmt',
        name: 'Course Management',
        icon: faGears,
        features: [
            feature('lectures', 'Lecture Management & Slides', [S, P, P, P, S, S], {
                notes: {
                    [PlatformId.Canvas]: 'File-based, no structured lecture units',
                    [PlatformId.Moodle]: 'Resources and labels',
                    [PlatformId.Blackboard]: 'Content areas',
                },
            }),
            feature('tutorial-groups', 'Tutorial Group Management', [S, N, P, N, P, S], {
                notes: {
                    [PlatformId.Moodle]: 'Groups without scheduling',
                    [PlatformId.ILIAS]: 'Groups with session management',
                },
            }),
            feature('grading', 'Grading & Grade Export', [S, S, S, S, S, S]),
            feature('analytics', 'Learning Analytics Dashboard', [S, P, P, S, P, P], {
                notes: {
                    [PlatformId.Artemis]: 'Course statistics with peer comparison and competency and learning material progress',
                    [PlatformId.Canvas]: 'Basic analytics, advanced via paid add-on',
                    [PlatformId.Moodle]: 'Analytics via plugins',
                    [PlatformId.Blackboard]: 'Anthology Illuminate for institutional analytics',
                    [PlatformId.ILIAS]: 'Limited built-in statistics',
                    [PlatformId.OpenOlat]: 'Basic course statistics',
                },
            }),
            feature('curriculum', 'Curriculum Management', [N, N, P, N, P, S], {
                tooltip: 'Multi-level curriculum structures with program, semester, and module hierarchy',
                notes: {
                    [PlatformId.Moodle]: 'Limited via course categories',
                    [PlatformId.ILIAS]: 'Category and repository structure',
                    [PlatformId.OpenOlat]: 'Full curriculum management with automatic enrollment',
                },
            }),
            feature('eportfolio', 'ePortfolio', [N, N, P, N, S, S], {
                tooltip: 'Students collect, reflect on, and present learning artifacts',
                notes: {
                    [PlatformId.Moodle]: 'Mahara integration or basic competency portfolios',
                    [PlatformId.ILIAS]: 'Built-in competency-based portfolio',
                    [PlatformId.OpenOlat]: 'Integrated portfolio with competency mapping',
                },
            }),
        ],
    },
    {
        id: 'content',
        name: 'Content & Standards',
        icon: faGlobe,
        features: [
            feature('content-authoring', 'Built-in Content Authoring', [S, P, S, P, S, S], {
                tooltip: 'Create rich learning content directly within the platform',
                notes: {
                    [PlatformId.Artemis]: 'Markdown-based — lightweight, version-control friendly',
                    [PlatformId.Canvas]: 'Rich text editor for pages',
                    [PlatformId.Moodle]: 'Lesson builder, book, wiki modules',
                    [PlatformId.Blackboard]: 'Content editor',
                    [PlatformId.ILIAS]: 'Learning module editor with page layout',
                    [PlatformId.OpenOlat]: 'Course editor with content elements',
                },
            }),
            feature('video-transcription', 'Automatic Video Transcription', [S, P, P, S, N, P], {
                tooltip: 'Automatically generate captions and transcripts for lecture videos',
                notes: {
                    [PlatformId.Artemis]: 'Lecture videos are transcribed in the background. Recordings of TUM.Live courses, also connected ones, play and transcribe in Artemis',
                    [PlatformId.Canvas]: 'Via third-party integrations (e.g., 3Play Media)',
                    [PlatformId.Moodle]: 'Via plugins or external tools',
                    [PlatformId.Blackboard]: 'Ally auto-generates alternative formats including captions',
                    [PlatformId.OpenOlat]: 'Via external transcription services',
                },
            }),
            feature('multilingual', 'Multilingual Interface', [P, S, S, S, S, S], {
                tooltip: 'Platform interface available in multiple languages',
                notes: {
                    [PlatformId.Artemis]: 'English and German',
                    [PlatformId.Moodle]: '100+ language packs',
                },
            }),
            feature('scorm', 'SCORM / xAPI / cmi5', [N, S, S, S, S, S], {
                tooltip: 'Support for standardized learning content packages',
                notes: {
                    [PlatformId.ILIAS]: 'Strongest open-source SCORM 2004 implementation',
                },
            }),
            feature('h5p', 'Interactive Content (H5P)', [N, P, S, P, P, P], {
                tooltip: 'Create interactive content like quizzes, presentations, and simulations',
                notes: {
                    [PlatformId.Canvas]: 'Via LTI integration',
                    [PlatformId.Moodle]: 'Native H5P integration',
                    [PlatformId.Blackboard]: 'Via LTI integration',
                    [PlatformId.ILIAS]: 'H5P plugin',
                    [PlatformId.OpenOlat]: 'H5P plugin',
                },
            }),
        ],
    },
    {
        id: 'extensibility',
        name: 'Extensibility & Ecosystem',
        icon: faPuzzlePiece,
        features: [
            feature('plugin-ecosystem', 'Plugin / Extension Ecosystem', [N, S, S, P, P, P], {
                tooltip: 'Marketplace or repository of third-party extensions',
                notes: {
                    [PlatformId.Canvas]: '500+ LTI-certified integrations',
                    [PlatformId.Moodle]: '2,000+ community plugins',
                    [PlatformId.Blackboard]: 'Building Blocks and LTI partners',
                    [PlatformId.ILIAS]: 'Community plugin repository',
                    [PlatformId.OpenOlat]: 'Limited extension ecosystem',
                },
            }),
            feature('agent-interface', 'MCP Interface for AI Agents', [S, P, P, N, N, N], {
                tooltip: 'Instructors let an AI agent do routine course work through the Model Context Protocol, with limited, revocable credentials',
                notes: {
                    [PlatformId.Artemis]:
                        'Built-in MCP server and agent skills. Instructors create scoped personal access tokens. The agent can do no more than its owner and drafts stay unpublished. Off by default',
                    [PlatformId.Canvas]: 'Community MCP servers over the REST API; no confirmed official server',
                    [PlatformId.Moodle]: 'Community MCP servers over the web service API',
                },
            }),
            feature('video-conferencing', 'Built-in Video Conferencing', [N, P, P, S, P, P], {
                tooltip: 'Integrated virtual classroom or video meeting capability',
                notes: {
                    [PlatformId.Canvas]: 'BigBlueButton / Zoom LTI',
                    [PlatformId.Moodle]: 'BigBlueButton integration',
                    [PlatformId.Blackboard]: 'Collaborate Ultra built-in',
                    [PlatformId.ILIAS]: 'BigBlueButton plugin',
                    [PlatformId.OpenOlat]: 'BigBlueButton / Teams integration',
                },
            }),
        ],
    },
    {
        id: 'quality',
        name: 'Quality Attributes',
        icon: faGauge,
        features: [
            feature('scalability', 'Scalability (concurrent users)', [S, S, S, S, P, P], {
                tooltip: 'Ability to handle large numbers of simultaneous users',
                notes: {
                    [PlatformId.Artemis]: 'Measured at 4,000 students sitting one exam: 390,988 requests, zero failures, 0.09s average. Scales horizontally',
                    [PlatformId.ILIAS]: 'Requires careful tuning for large deployments',
                    [PlatformId.OpenOlat]: 'Suitable for mid-size deployments',
                },
            }),
            feature('realtime', 'Performance / Real-Time Updates', [S, P, P, P, N, N], {
                tooltip: 'Live updates without page refresh (e.g., submission results, messages)',
                notes: {
                    [PlatformId.Canvas]: 'Some real-time features',
                    [PlatformId.Moodle]: 'Polling-based updates',
                    [PlatformId.Blackboard]: 'Limited real-time in Ultra',
                },
            }),
            feature('ux', 'User Experience / Modern UI', [S, S, P, P, P, P], {
                notes: {
                    [PlatformId.Moodle]: 'Dated UI, improving with Moodle 4.x',
                    [PlatformId.Blackboard]: 'Ultra interface is modern, Original is dated',
                    [PlatformId.ILIAS]: 'Functional but dated interface',
                    [PlatformId.OpenOlat]: 'Functional, utilitarian design',
                },
            }),
            feature('accessibility', 'Accessibility (WCAG)', [P, S, P, S, P, P], {
                tooltip: 'Conformance with WCAG accessibility standards and built-in accessibility tools',
                notes: {
                    [PlatformId.Artemis]: 'Targets WCAG 2.2 AA; actively improving, no certification or conformance statement',
                    [PlatformId.Canvas]: 'VPAT-certified, WCAG 2.1 AA',
                    [PlatformId.Blackboard]: 'Ally tool for automated accessibility scoring, VPAT available',
                },
            }),
        ],
    },
    {
        id: 'security',
        name: 'Security, Privacy & Deployment',
        icon: faShieldHalved,
        features: [
            feature('self-hosted', 'Self-Hosted Deployment', [S, N, S, N, S, S], {
                notes: {
                    [PlatformId.Artemis]: 'Self-hosted only; there is no vendor-operated Artemis service. Build jobs can run in Docker or on Kubernetes',
                    [PlatformId.Canvas]: 'SaaS only (Instructure-hosted)',
                    [PlatformId.Blackboard]: 'SaaS only (Anthology-hosted)',
                },
            }),
            feature('gdpr', 'Supports GDPR-Compliant Deployments', [S, P, S, P, S, S], {
                tooltip:
                    'Whether the platform can be deployed and configured so that the operating institution can meet its GDPR obligations. Compliance always depends on the concrete deployment and remains the responsibility of the operator.',
                notes: {
                    [PlatformId.Artemis]: 'Self-hosted; data flows depend on the configured integrations',
                    [PlatformId.Canvas]: 'US-based provider, EU data centers available',
                    [PlatformId.Blackboard]: 'US-based provider, DPA available',
                },
            }),
            feature('open-source', 'Open-Source License', [S, N, S, N, S, S]),
            feature('sso', 'SSO / SAML / OIDC / LDAP', [S, S, S, S, S, S], {
                notes: {
                    [PlatformId.Artemis]: 'SAML2, OpenID Connect and LDAP. OIDC provisions accounts on first login and can sync the matriculation number',
                },
            }),
            feature('lti', 'LTI Integration', [S, S, S, S, S, S]),
            feature('passkey', 'Passkey / WebAuthn Support', [S, N, N, N, N, N], {
                tooltip: 'Phishing-resistant authentication using FIDO2/WebAuthn passkeys',
                notes: {
                    [PlatformId.Artemis]: 'Administrators can be required to use an approved passkey',
                },
            }),
        ],
    },
];
