import { ScienceEventType } from 'app/openapi/model/science-event-type';

export interface ScienceResearchExportAudit {
    id: number;
    createdDate?: string;
    createdBy?: string;
    purpose?: string;
    filter?: ScienceResearchExportFilter;
    fileChecksum?: string;
}

interface ScienceResearchExportFilter {
    courseIds?: number[];
    dateFrom?: string;
    dateTo?: string;
    eventTypes?: ScienceEventType[];
}
