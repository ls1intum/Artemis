import { GeneratedQuestion, GeneratedQuestionType, GenerationLanguage } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.types';

export type PoolFailureMode = 'FACTUAL_ERROR' | 'AMBIGUOUS_CORRECT_ANSWER' | 'OFF_TOPIC' | 'NEAR_DUPLICATE' | 'ILL_FORMED_DISTRACTORS';

export type PoolItemState = 'PENDING' | 'GENERATING' | 'GENERATED' | 'FILTERING' | 'FILTERED' | 'FAILED_GENERATION' | 'FAILED_FILTER';

export type PoolReviewState = 'PENDING' | 'APPROVED' | 'EXCLUDED';

export type PoolDifficulty = 'EASY' | 'MEDIUM' | 'HARD';

export type PoolBuildTrigger = 'MANUAL' | 'SCHEDULED';

/** The filter's judgement on one failure mode; severity runs from 0 (absent) to 1 (severe). */
export interface PoolFilterVerdict {
    mode: PoolFailureMode;
    severity: number;
    triggered: boolean;
    justification?: string;
    /** Whether this verdict asks a reviewer to look at the question; decided by the server. */
    flagged: boolean;
}

/** The filter's decision on one pool question; aggregateScore is 1 minus the worst gating severity. */
export interface PoolFilterDecision {
    accepted: boolean;
    aggregateScore: number;
    verdicts: PoolFilterVerdict[];
    rationale?: string;
}

export interface PoolQuestion {
    id: number;
    competencyId: number;
    competencyTitle: string;
    lectureUnitId: number;
    lectureUnitName: string;
    language: GenerationLanguage;
    questionType: GeneratedQuestionType;
    difficulty: PoolDifficulty;
    state: PoolItemState;
    reviewState: PoolReviewState;
    /** Whether the filter's verdicts ask for a review; decided by the server once the question is judged. */
    flagged?: boolean;
    /** The lecture unit's material changed after the question was generated; such a question is kept but no longer counted. */
    materialChanged: boolean;
    question?: GeneratedQuestion;
    decision?: PoolFilterDecision;
    failure?: string;
    generatorModel?: string;
    judgeModel?: string;
    updatedAt: string;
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
    /** The settings the running build planned its questions with; absent while no build is running. */
    buildSettings?: PoolSettings;
    /** Whether the administrator assigned the pool's generator and judge LLM presets; builds are refused without them. */
    modelConfigured: boolean;
    /** The most recent build; absent before the first. */
    lastBuild?: PoolBuild;
}

/** One build of the pool; finishedAt is absent while it runs and failure is set when it stopped early. */
export interface PoolBuild {
    id: number;
    trigger: PoolBuildTrigger;
    startedAt: string;
    finishedAt?: string;
    enqueued: number;
    generated: number;
    judged: number;
    accepted: number;
    rejected: number;
    failed: number;
    failure?: string;
}

/** One lecture unit the pool can generate from, for one competency it is linked to. */
export interface PoolLectureUnit {
    competencyId: number;
    competencyTitle: string;
    lectureUnitId: number;
    lectureUnitName: string;
    lectureTitle?: string;
    excluded: boolean;
    materialChanged: boolean;
    questionCount: number;
    approvedCount: number;
    lastBuiltAt?: string;
    /** Slide pages of the unit that hold something to test; absent for a text and before a build numbered the unit's slides. */
    testableSlides?: number;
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
    poolGenerationEnabled: boolean;
    singleChoiceQuestionsPerLectureUnit: number;
    multipleChoiceEnabled: boolean;
    multipleChoiceQuestionsPerLectureUnit: number;
    /** The fewest answer options a multiple-choice question marks correct. */
    multipleChoiceMinCorrectOptions: number;
    /** The most answer options a multiple-choice question marks correct; not below the fewest. */
    multipleChoiceMaxCorrectOptions: number;
    easyPercent: number;
    mediumPercent: number;
    hardPercent: number;
    /** Whether the material of a lecture unit with slides and a completed transcription also holds what the lecturer said, attached to the slides it explains. */
    transcriptsEnabled: boolean;
    /** Whether the material of a lecture unit with slides also holds what the figure on each slide shows beyond its text, as a language model describes it. */
    visualAnalysisEnabled: boolean;
}

/** One fact of the settings summary: its label key, the label's values and whether the running build was planned with another value. */
export interface PoolSettingsFact {
    key: string;
    values: Record<string, number>;
    changed: boolean;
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

/** A reviewer's decision on one pool question. */
export interface PoolReviewRequest {
    questionId: number;
    reviewState: PoolReviewState;
}

/** One verdict as the list shows it: its label key and its severity as an integer percentage. */
export interface PoolVerdictView {
    verdict: PoolFilterVerdict;
    labelKey: string;
    percent: number;
}

/** One listed question with everything the list shows, computed once per change. */
export interface PoolQuestionView {
    question: PoolQuestion;
    /** Position across all three sections, starting at 0. */
    index: number;
    /** The verdicts worth a badge, worst first. */
    flaggedVerdicts: PoolVerdictView[];
    verdicts: PoolVerdictView[];
    scorePercent: number;
    expanded: boolean;
    /** Whether the question or one of its options carries an explanation. */
    hasExplanations: boolean;
    explanationsShown: boolean;
    busy: boolean;
    reviewSeverity: 'success' | 'secondary' | 'contrast';
    reviewLabelKey: string;
}

/** One competency that has questions in the pool. */
export interface PoolCompetency {
    id: number;
    title: string;
}

/** One page of the pool's question list. */
export interface PoolQuestionPage {
    items: PoolQuestion[];
    totalCount: number;
    competencies: PoolCompetency[];
    /** For a request of the flagged questions, how many of them across all pages await a decision. */
    pendingCount?: number;
}

/** The request for one page of the question list. */
export interface PoolQuestionQuery {
    competencyId?: number;
    /** Only questions flagged for review, those awaiting a decision first. */
    flagged?: boolean;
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

/** How many questions a draw may take from one cell of the pool: approved, judged, with current material. */
export interface PoolSelectionCandidate {
    competencyId: number;
    lectureUnitId: number;
    questionType: GeneratedQuestionType;
    difficulty: PoolDifficulty;
    count: number;
}
