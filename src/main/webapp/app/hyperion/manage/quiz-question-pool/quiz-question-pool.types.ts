import { GeneratedQuestion, GeneratedQuestionType, GenerationLanguage } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.types';

/** Whether a question of the pool was excluded: a question that is not excluded is used. */
export type PoolReviewState = 'PENDING' | 'EXCLUDED';

export type PoolDifficulty = 'EASY' | 'MEDIUM' | 'HARD';

/** One question of the pool: a question the filter accepted, in use or not, such as one an instructor excluded. */
export interface PoolQuestion {
    id: number;
    /** The competencies the question assesses, named by the generator among those linked to its lecture unit; empty until generated. */
    competencies: PoolCompetency[];
    lectureUnitId: number;
    lectureUnitName: string;
    language: GenerationLanguage;
    questionType: GeneratedQuestionType;
    difficulty: PoolDifficulty;
    reviewState: PoolReviewState;
    /**
     * When the question was marked as reviewed; absent while it is not reviewed. Excluding or editing the question removes the mark. A
     * course that gives students only reviewed questions uses a question only while it is reviewed.
     */
    reviewedAt?: string;
    /** The name of the instructor who marked the question as reviewed; absent while it is not reviewed and when the reviewer is unknown. */
    reviewerName?: string;
    /** The question tests a sentence a language model wrote to describe a figure on a slide, which the reviewer should check against the slide. */
    onFigureDescription: boolean;
    question?: GeneratedQuestion;
    generatorModel?: string;
    judgeModel?: string;
    updatedAt: string;
    /** The version of the item, which an edit names, so that the server refuses the edit of a question that changed since it was loaded. */
    version: number;
    /** When the question was last edited; absent while the question is as generated. The question shown is the edited one. */
    editedAt?: string;
    /** The name of the editor or instructor who saved the last edit; absent while the question is not edited and when the editor is unknown. */
    editorName?: string;
    /**
     * Whether the question was written for an earlier version of its lecture unit's material: the material changed after an instructor edited it,
     * and no edit was saved since, also when the edit was reverted.
     */
    materialChanged?: boolean;
    lectureId?: number;
    lectureTitle?: string;
    /** The pages of the lecture unit's PDF that the question tests, from 1, ascending; empty for a text unit or a unit without a stored PDF. */
    testedPages: number[];
    /** The link of the lecture unit's stored PDF, relative to the public file path, present when the question tests pages of it. */
    slidesLink?: string;
    slidesVersion?: number;
}

/** One answer option of an instructor's edit of a pool question. */
export interface PoolOptionEdit {
    text: string;
    correct: boolean;
    explanation?: string;
}

/** An instructor's edit of a pool question the filter accepted; the question keeps its type, tested lines and competencies. */
export interface PoolQuestionEdit {
    title: string;
    questionText: string;
    options: PoolOptionEdit[];
    explanation?: string;
    /** The version of the question the edit was made on; the server refuses the edit when the question changed since. */
    version: number;
}

export interface PoolProgress {
    running: boolean;
    total: number;
    toGenerate: number;
    toJudge: number;
    judged: number;
    accepted: number;
    rejected: number;
    failed: number;
    /** Planned items that are not accepted, which the next build works on; with the accepted items they add up to the total. */
    toRetry: number;
    /** Items given up after their second build without a usable question; they keep their cells until deleted and are not part of the total. */
    givenUp: number;
    /** Whether the administrator assigned the pool's generator and judge LLM presets; builds are refused without them. */
    modelConfigured: boolean;
    /** Whether the pool was built at least once, which tells a pool emptied by deletions from one that was never set up. */
    built: boolean;
    /** How many courses wait before this one in the running overnight run; absent when the course does not wait in one. */
    overnightCoursesAhead?: number;
    /** When the next overnight run starts, as the server's schedule configures it; absent when the schedule is disabled. */
    nextOvernightBuild?: string;
}

/** One lecture unit the pool can generate from, for one competency it is linked to. */
export interface PoolLectureUnit {
    competencyId: number;
    competencyTitle: string;
    lectureUnitId: number;
    lectureUnitName: string;
    lectureTitle?: string;
    excluded: boolean;
    /** The questions the pool holds for the unit, in every state. */
    questionCount: number;
    /** How many of the unit's testable slide pages the questions cover; absent for a text, before a build counted the slides and without testable slides. */
    slideCoverage?: PoolSlideCoverage;
}

/** How many of a slide unit's testable slide pages the questions the pool holds for use test. */
export interface PoolSlideCoverage {
    /** Slide pages on which a question tests a line. */
    covered: number;
    /** Slide pages that hold a line to test, excluding repeats, titles, credits and screened-out ranges. */
    testable: number;
    /** `covered` as a rounded percentage of `testable`. */
    percent: number;
}

/** The lecture units of one competency, as the lecture units panel lists them. */
export interface PoolLectureUnitGroup {
    competencyId: number;
    competencyTitle: string;
    units: PoolLectureUnit[];
}

/** A competency the create-quiz dialog offers. */
export interface CompetencyOption {
    id: number;
    title: string;
}

export interface PoolSettings {
    studentPracticeEnabled: boolean;
    /** Whether student practice opens on its own once the first pool is complete, as setup asks; an instructor's choice of practice clears it. */
    openStudentPracticeWhenComplete: boolean;
    poolGenerationEnabled: boolean;
    /**
     * The single-choice questions per 10 slides of a lecture unit, on average, a whole number from 1 to 50; a text unit counts its paragraphs as
     * slides. A unit's target is its slides times this divided by 10, rounded up to whole generation calls.
     */
    singleChoiceQuestionsPerTenSlides: number;
    multipleChoiceEnabled: boolean;
    /** The multiple-choice questions per 10 slides of a lecture unit, on average, a whole number from 1 to 50, while they are enabled. */
    multipleChoiceQuestionsPerTenSlides: number;
    /** The fewest answer options a multiple-choice question marks correct. */
    multipleChoiceMinCorrectOptions: number;
    /** The most answer options a multiple-choice question marks correct; not below the fewest. */
    multipleChoiceMaxCorrectOptions: number;
    easyPercent: number;
    mediumPercent: number;
    hardPercent: number;
    /** Whether students see the explanations of the question and of every option in quizzes and practice; questions are always generated with them. */
    explanationsEnabled: boolean;
    /** Whether the material of a lecture unit with slides and a completed transcription also holds what the lecturer said, attached to the slides it explains. */
    transcriptsEnabled: boolean;
    /** Whether the material of a lecture unit with slides also holds what the figure on each slide shows beyond its text, as a language model describes it. */
    visualAnalysisEnabled: boolean;
    /** Whether students get only the questions marked as reviewed, in practice and in quizzes created from the pool. */
    onlyReviewedQuestions: boolean;
}

/**
 * The settings a save of the generation parameters sends. Whether students see explanations and whether they get only reviewed questions are left
 * out when the instructor did not change them, so that the save keeps the stored values, which another instructor may have changed since the
 * settings were loaded.
 */
export type PoolSettingsUpdate = Omit<PoolSettings, 'explanationsEnabled' | 'onlyReviewedQuestions'> & { explanationsEnabled?: boolean; onlyReviewedQuestions?: boolean };

/** A lecture unit with material that no competency of its course links, so that the pool cannot generate from it. */
export interface PoolUnlinkedUnit {
    lectureUnitId: number;
    name: string;
    lectureTitle?: string;
    /** Whether the Atlas orchestrator can link the unit: it reads the content of a text unit and the description of a unit with slides, not its PDF. */
    atlasReadable: boolean;
}

/** What the setup finds in the course: its competencies and its lecture units with material, those no competency links among them. */
export interface PoolSetupMaterial {
    competencyCount: number;
    /** The lecture units with a PDF, a transcript or text, linked to a competency or not. */
    unitsWithMaterial: number;
    /** The units with material that no competency links, in the order of the course. */
    unlinkedUnits: PoolUnlinkedUnit[];
}

/** Why the setup finds nothing to generate from: no unit with material, no competency, or units with material that no competency links. */
export type PoolSetupGap = 'noMaterial' | 'noCompetencies' | 'unlinkedUnits';

/** How far linking the unlinked units with Atlas has come: the unit of `total` that Atlas works on now, counted from 1. */
export interface PoolAtlasLinking {
    current: number;
    total: number;
}

/** The outcome of linking with Atlas: of the `total` units it was run on, how many a competency links now and how many runs did not finish. */
export interface PoolAtlasLinkResult {
    total: number;
    linked: number;
    failed: number;
}

/** The pool a build would plan with the stored settings: its size and how many questions that build would add. */
export interface PoolPlan {
    planned: number;
    missing: number;
}

export interface PoolBuildStart {
    started: boolean;
    enqueued: number;
}

/** Excludes one pool question ('EXCLUDED') or uses it again ('PENDING'). */
export interface PoolReviewRequest {
    questionId: number;
    reviewState: PoolReviewState;
}

/** Marks one pool question as reviewed or removes the mark. */
export interface PoolReviewedRequest {
    questionId: number;
    reviewed: boolean;
    /** The version of the question the instructor reviewed; the server refuses the mark when the question changed since. */
    version: number;
}

/** One listed question with everything the list shows, computed once per change. */
export interface PoolQuestionView {
    question: PoolQuestion;
    /** Position in the list, starting at 0. */
    index: number;
    /** Whether the question is folded to a single line with its title. */
    collapsed: boolean;
    busy: boolean;
}

/** One competency that has questions in the pool. */
export interface PoolCompetency {
    id: number;
    title: string;
}

/** One lecture unit that has questions in the pool, as the lecture unit filter offers it. */
export interface PoolLectureUnitOption {
    id: number;
    /** The unit's name with the title of its lecture, so that units of the same name in different lectures stay apart. */
    title: string;
}

/** One page of the pool's question list. */
export interface PoolQuestionPage {
    items: PoolQuestion[];
    totalCount: number;
    competencies: PoolCompetency[];
}

/**
 * The request for one page of the question list: a question matches when it assesses any of the competencies and belongs to any of the lecture
 * units; an empty or absent list restricts nothing.
 */
export interface PoolQuestionQuery {
    competencyIds?: number[];
    lectureUnitIds?: number[];
    page: number;
    size: number;
}

/** What to draw from the pool for a new quiz; absent lecture units, types or difficulties mean all of them. */
export interface PoolSelectionRequest {
    competencyIds: number[];
    lectureUnitIds?: number[];
    count: number;
    questionTypes?: GeneratedQuestionType[];
    difficulties?: PoolDifficulty[];
}

/** The outcome of one draw; questions holds fewer than requested when the pool held fewer eligible ones. */
export interface PoolSelection {
    questions: PoolQuestion[];
    requested: number;
    competencyIdsWithoutQuestions: number[];
}

/**
 * A question a draw may take, one the filter accepted that no instructor excluded and, while the course gives students only reviewed questions,
 * that an instructor marked as reviewed, under one competency it counts for; a question that counts for several competencies comes once per
 * competency, with the same id.
 */
export interface PoolSelectionCandidate {
    questionId: number;
    competencyId: number;
    lectureUnitId: number;
    questionType: GeneratedQuestionType;
    difficulty: PoolDifficulty;
}
