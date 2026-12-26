/** The namespace an inventory entry belongs to. Mirrors the server-side {@code FeatureKind} enum. */
export enum FeatureKind {
    REST = 'REST',
    GIT = 'GIT',
    BACKGROUND = 'BACKGROUND',
}

/**
 * What a call says about use. Mirrors the server-side {@code FeatureInteraction} enum.
 *
 * Only actions and views are use of a feature. Automatic calls are made by the client on its own, such as a status probe
 * on every page load, and system calls by another system, so neither says that anybody used the feature.
 */
export enum FeatureInteraction {
    ACTION = 'ACTION',
    VIEW = 'VIEW',
    AUTOMATIC = 'AUTOMATIC',
    SYSTEM = 'SYSTEM',
}

/** What the usage of one feature amounts to. Mirrors the server-side {@code FeatureUsageStatus} enum. */
export enum FeatureUsageStatus {
    USED = 'USED',
    ONLY_AUTOMATIC = 'ONLY_AUTOMATIC',
    UNUSED = 'UNUSED',
    NOT_AVAILABLE = 'NOT_AVAILABLE',
}

/** One inventory row, that is one endpoint, git operation or background feature, over the selected window. */
export interface FeatureUsageEndpoint {
    featureId: number;
    featureKind: FeatureKind;
    module: string;
    identifier: string;
    /** The name of the catalogue feature it serves. A row no longer offered can keep a label no feature resolves any more. */
    featureLabel?: string;
    interaction: FeatureInteraction;
    /** The controller serving it, absent for git and background features. */
    resource?: string;
    callCount: number;
    errorCount: number;
    durationSumMs: number;
    durationMaxMs: number;
    activeDays: number;
    /** Absent when it saw no call in the window. */
    lastUsedDay?: string;
    lastRegisteredAt?: string;
    /** True when this Artemis version no longer offers it, so its zero usage needs no decision. */
    retired?: boolean;
}

/** One user-facing feature, summed over every endpoint and module that serves it. */
export interface UserFeatureUsage {
    /** The catalogue constant, for example `PROGRAMMING_ONLINE_EDITOR`; the name and description are translated. */
    feature: string;
    area: string;
    status: FeatureUsageStatus;
    /** Viewed, but never acted on, although the feature has endpoints that act. */
    noActions: boolean;
    actionCount: number;
    viewCount: number;
    automaticCount: number;
    systemCount: number;
    /** Failed actions and views; automatic calls are not use, so neither are their failures. */
    errorCount: number;
    durationSumMs: number;
    durationMaxMs: number;
    activeDays: number;
    actionDays: number;
    lastUsedDay?: string;
    lastActionDay?: string;
    modules?: string[];
    endpointCount: number;
    hasActionEndpoints: boolean;
    /** Actions and views over the equally long window before this one. */
    previousUseCount: number;
    /** Actions and views over the window as a few evenly sized slices, oldest first. Absent for a feature nobody used. */
    trend?: number[];
}

/** Actions and views over the window from callers of one role. */
export interface FeatureUsageRoleShare {
    callerRole: string;
    callCount: number;
}

/** The whole report for one window. Every headline count is per feature, the unit the page leads with. */
export interface FeatureUsageOverview {
    days: number;
    from: string;
    /** The role the report was filtered to, absent when it covers every caller. */
    callerRole?: string;
    availableFeatures: number;
    usedFeatures: number;
    onlyAutomatic: number;
    unusedFeatures: number;
    notAvailable: number;
    noActions: number;
    retiredEndpoints: number;
    actionCount: number;
    viewCount: number;
    automaticCount: number;
    systemCount: number;
    /** Actions and views across all catalogue features in the equally long window before this one. */
    previousUseCount: number;
    /** Of the features offered now, how many saw an action or a view in that earlier window. */
    previousUsedFeatures: number;
    /** Actions and views of the whole catalogue per slice of the window, oldest first, at most 30 slices. */
    useTrend: number[];
    /** The same for the window before, slice for slice, so that both can be drawn on one axis. */
    previousUseTrend: number[];
    inventoryRefreshedAt?: string;
    /** When this deployment started recording, so the report cannot imply more evidence than it has. */
    recordingSince?: string;
    /** One entry per catalogue feature, in catalogue order. */
    features?: UserFeatureUsage[];
    /** One entry per inventory row, busiest first. */
    endpoints?: FeatureUsageEndpoint[];
    /** Always covers every caller, so it stays comparable when a role filter is active. */
    roleDistribution?: FeatureUsageRoleShare[];
}

/** One day of calls of one interaction. Days without calls are absent. */
export interface FeatureUsageTrendPoint {
    usageDay: string;
    interaction: FeatureInteraction;
    callCount: number;
}

/** How many entities have one optional setting switched on, and which feature it switches on. */
export interface FeatureAdoption {
    module: string;
    key: string;
    feature?: string;
    count: number;
    total: number;
}

/** Which features the table lists, by what became of them in the window. */
export enum FeatureStatusFilter {
    ALL = 'ALL',
    USED = 'USED',
    /** Offered, but not a single action or view. Includes the ones that only received automatic or system calls. */
    NOT_USED = 'NOT_USED',
    /** Viewed, but never acted on, although the feature has endpoints that act. */
    ONLY_VIEWED = 'ONLY_VIEWED',
}

/** The columns the feature table can be sorted by. */
export type FeatureSortField = 'name' | 'uses' | 'change';

/** A row of the feature table: an area heading, the heading of the not used features, a feature, or the detail panel opened under a feature. */
export interface FeatureTableRow {
    key: string;
    kind: 'area' | 'section' | 'feature' | 'detail';
    /** The catalogue area the row belongs to. */
    area: string;
    /** Set on feature and detail rows. */
    feature?: UserFeatureUsage;
    /** Set on area rows: its features that were used, offered, and the uses of all of them. */
    usedFeatures?: number;
    availableFeatures?: number;
    useCount?: number;
    /** Set on section rows: how many features the section holds. */
    count?: number;
    /** Set on area rows: whether its features are hidden. */
    collapsed?: boolean;
    /** Set on feature rows: whether the detail panel is open under it. */
    expanded?: boolean;
}

/** The windows the admin page offers, in days. The server rejects anything else. */
export const FEATURE_USAGE_WINDOWS_IN_DAYS = [7, 30, 90, 180];

/** The caller roles the report can be filtered to. Mirrors the server-side {@code Role} enum. */
export const FEATURE_USAGE_CALLER_ROLES = ['SUPER_ADMIN', 'ADMIN', 'INSTRUCTOR', 'EDITOR', 'TEACHING_ASSISTANT', 'STUDENT', 'ANONYMOUS'];

/** The product areas in the order the catalogue lists them. Mirrors the server-side {@code ProductArea} enum. */
export const PRODUCT_AREAS = [
    'COURSES',
    'COURSE_MANAGEMENT',
    'EXERCISES',
    'PROGRAMMING',
    'QUIZ',
    'TEXT_MODELING_UPLOAD',
    'ASSESSMENT',
    'EXAMS',
    'LECTURES',
    'COMMUNICATION',
    'NOTIFICATIONS',
    'TUTORIAL_GROUPS',
    'COMPETENCIES',
    'AI_LEARNERS',
    'AI_AUTHORING',
    'INTEGRITY',
    'ACCOUNT',
    'INTEGRATIONS',
    'BUILD_SYSTEM',
    'ADMINISTRATION',
];

/** Why a feature counts as not used, which decides how it is described. */
export enum NotUsedReason {
    /** Used in the period before, not at all in this one: the finding that most needs a reaction. */
    STOPPED = 'STOPPED',
    /** Received automatic or system calls, but nobody used it. */
    ONLY_AUTOMATIC = 'ONLY_AUTOMATIC',
    /** Neither used nor called in this period. */
    NOT_USED = 'NOT_USED',
}

/** One product area's features, used and offered, and its use against the period before. */
export interface AreaSummary {
    area: string;
    usedFeatures: number;
    availableFeatures: number;
    useCount: number;
    previousUseCount: number;
}
