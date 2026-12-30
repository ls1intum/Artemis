import { WritableSignal } from '@angular/core';
import { CompetencyRelationDTO, CompetencyTaxonomy, CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import type { CompetencyMappingOption } from 'app/openapi/model/competency-mapping-option';
import type { CompetencyRelationPreview } from 'app/openapi/model/competency-relation-preview';
import type { RelationGraphPreview } from 'app/openapi/model/relation-graph-preview';

export interface ChatMessage {
    id: string;
    content: string;
    isUser: boolean;
    timestamp: Date;
    relationGraphPreview?: RelationGraphPreview; // Graph visualization for relation preview
    competencyPreviews?: CompetencyPreviewViewModel[]; // Unified array for competency previews
    relationPreviews?: CompetencyRelationPreview[]; // Unified array for relation previews
    exerciseMappingPreview?: ExerciseMappingPreviewViewModel; // Preview for exercise-to-competency mapping
    competencyCreated?: boolean;
    relationCreated?: boolean;
    exerciseMappingCreated?: boolean;
    planPending?: boolean;
    planApproved?: boolean;
    // Pre-computed graph data for stable rendering
    graphCompetencies?: CourseCompetency[];
    graphRelations?: CompetencyRelationDTO[];
}

/** A previewed competency with the taxonomy the competency card shows. */
export interface CompetencyPreviewViewModel {
    title: string;
    description?: string;
    taxonomy?: CompetencyTaxonomy;
    competencyId?: number; // Optional: present when updating existing competency
    viewOnly?: boolean; // Optional: when true, no action buttons are shown
}

export interface CompetencyMappingViewModel extends CompetencyMappingOption {
    selected: WritableSignal<boolean>;
}

export interface ExerciseMappingPreviewViewModel {
    exerciseId: number;
    exerciseTitle?: string;
    competencies: CompetencyMappingViewModel[];
    viewOnly?: boolean;
}
