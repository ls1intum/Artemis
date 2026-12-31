import { ErrorAnalysisSortField } from 'app/openapi/model/error-analysis-sort-field';
import { ErrorAnalysisSpan } from 'app/openapi/model/error-analysis-span';

/** Where the errors happened. `ALL` shows both. */
export const ERROR_LOCATION_FILTERS = ['ALL', 'SERVER', 'CLIENT'] as const;
export type ErrorLocationFilter = (typeof ERROR_LOCATION_FILTERS)[number];

/** The least serious errors that are shown, which also shows the more serious ones. */
export const ERROR_SEVERITY_FILTERS = ['WARN', 'ERROR', 'CRITICAL'] as const;
export type ErrorSeverityFilter = (typeof ERROR_SEVERITY_FILTERS)[number];

/** How many groups a page can have. The server accepts at most the largest of them. */
export const ERROR_PAGE_SIZES = [10, 25, 50, 100];

/** What the analysis shows by default: the errors of the server and the clients in the release that is running, the most frequent first. */
export const DEFAULT_ERROR_ANALYSIS_SPAN: ErrorAnalysisSpan = 'RELEASE';
export const DEFAULT_ERROR_LOCATION_FILTER: ErrorLocationFilter = 'ALL';
export const DEFAULT_ERROR_SEVERITY_FILTER: ErrorSeverityFilter = 'ERROR';
export const DEFAULT_ERROR_SORT_FIELD: ErrorAnalysisSortField = 'COUNT';
export const DEFAULT_ERROR_PAGE_SIZE = 25;
