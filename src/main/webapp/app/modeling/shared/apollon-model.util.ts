import type { ApollonEdge, ApollonNode } from '@tumaet/apollon';
import { UMLModel, importDiagram } from '@tumaet/apollon/model';
import { deepClone } from 'app/foundation/util/deep-clone.util';

interface V3Element {
    id: string;
    name?: string;
    type: string;
    [key: string]: unknown;
}

export interface ApollonModelData {
    version?: string;
    nodes?: ApollonNode[] | Record<string, V3Element>;
    edges?: ApollonEdge[] | Record<string, V3Element>;
    elements?: Record<string, V3Element>;
    relationships?: Record<string, V3Element>;
    interactive?: {
        elements?: Record<string, boolean>;
        relationships?: Record<string, boolean>;
    };
}

export function normalizeApollonModel(model: UMLModel | ApollonModelData): UMLModel {
    const hadExplicitInteractiveSelection = model.interactive !== undefined;
    const normalized = importDiagram(deepClone(model));

    if (hadExplicitInteractiveSelection && normalized.interactive === undefined) {
        normalized.interactive = { elements: {}, relationships: {} };
    }
    return normalized;
}

export function getModelNodes(model: UMLModel | ApollonModelData | undefined): Array<{ id: string; [key: string]: unknown }> {
    if (!model) {
        return [];
    }

    const data = model as ApollonModelData;

    const collection = data.nodes ?? data.elements;

    if (!collection) {
        return [];
    }

    return Array.isArray(collection) ? collection : Object.values(collection);
}

export function getModelEdges(model: UMLModel | ApollonModelData | undefined): Array<{ id: string; [key: string]: unknown }> {
    if (!model) {
        return [];
    }

    const data = model as ApollonModelData;

    const collection = data.edges ?? data.relationships;

    if (!collection) {
        return [];
    }

    return Array.isArray(collection) ? collection : Object.values(collection);
}

function getNodeMembers(node: { [key: string]: unknown }): Array<{ id: string; [key: string]: unknown }> {
    const data = node.data as Record<string, unknown> | undefined;
    return [data?.attributes, data?.methods, data?.actionRows].flatMap((collection) => {
        if (!Array.isArray(collection)) {
            return [];
        }
        return collection.filter((item): item is { id: string; [key: string]: unknown } => !!item && typeof item === 'object' && typeof (item as { id?: unknown }).id === 'string');
    });
}

/** Keep each class together with its members in diagram order, followed by relationships. */
export function getModelElementDisplayOrder(model: UMLModel | ApollonModelData | undefined): string[] {
    const ids = getModelNodes(model).flatMap((node) => [node.id, ...getNodeMembers(node).map((member) => member.id)]);
    return ids.concat(getModelEdges(model).map((edge) => edge.id));
}

export function countModelElements(model: UMLModel | ApollonModelData | undefined): number {
    const nodes = getModelNodes(model);
    return nodes.length + nodes.flatMap(getNodeMembers).length + getModelEdges(model).length;
}

export function isModelEmpty(model: UMLModel | ApollonModelData | undefined): boolean {
    return getModelNodes(model).length === 0;
}

/** Returns the stable UML type used in feedback references across stored v3 and imported v4 models. */
export function getModelElementType(model: UMLModel | ApollonModelData | undefined, elementId: string): string | undefined {
    if (!model) {
        return undefined;
    }

    const nodes = getModelNodes(model);
    const candidates = [...nodes, ...getModelEdges(model), ...nodes.flatMap(getNodeMembers)];
    const match = candidates.find((element) => element.id === elementId);
    const type = match?.type;
    return typeof type === 'string' ? type : undefined;
}

export function getModelElementIds(model: UMLModel | ApollonModelData | undefined): Set<string> {
    const nodes = getModelNodes(model);
    const nodeIds = nodes.map((node) => node.id);
    const nestedNodeElementIds = nodes.flatMap(getNodeMembers).map((element) => element.id);
    const edgeIds = getModelEdges(model).map((edge) => edge.id);
    return new Set([...nodeIds, ...nestedNodeElementIds, ...edgeIds]);
}

export function hasExplicitInteractiveConfig(model: UMLModel | ApollonModelData | undefined): boolean {
    return !!model?.interactive;
}

export function getExplicitInteractiveElementIds(model: UMLModel | ApollonModelData | undefined): string[] | undefined {
    if (!model) {
        return undefined;
    }

    const interactive = (model as ApollonModelData).interactive;
    if (!interactive) {
        return undefined;
    }

    const validIds = getModelElementIds(model);
    const elementIds = Object.entries(interactive.elements ?? {})
        .filter(([id, included]) => included && validIds.has(id))
        .map(([id]) => id);
    const relationshipIds = Object.entries(interactive.relationships ?? {})
        .filter(([id, included]) => included && validIds.has(id))
        .map(([id]) => id);

    return [...elementIds, ...relationshipIds];
}

export function getQuizRelevantElementIds(model: UMLModel | ApollonModelData | undefined): string[] {
    if (!model) {
        return [];
    }

    if (hasExplicitInteractiveConfig(model)) {
        return getExplicitInteractiveElementIds(model) ?? [];
    }

    return [...getModelElementIds(model)];
}

export function hasModelElements(model: UMLModel | ApollonModelData | undefined): boolean {
    return getModelNodes(model).length > 0;
}

export function hasQuizRelevantElements(model: UMLModel | ApollonModelData | undefined): boolean {
    return getQuizRelevantElementIds(model).length > 0;
}
