import type {RoadmapNodeType} from '../roadmap/types'

/**
 * One changed property of a step; values are raw (null = empty). `position` carries no values;
 * `links` values hold one line per link ("Forum post: Title", "Label (https://…)").
 */
export type GraphFieldChange = {
    field: 'title' | 'subtitle' | 'notes' | 'type' | 'gate' | 'position' | 'linkedRoadmap' | 'links'
    before: string | null
    after: string | null
}

/** Ids are the pending revision's: negative for steps the edit adds. */
export type GraphNodeChange = {id: number; title: string; nodeType: RoadmapNodeType; changes: GraphFieldChange[]}
export type GraphEdgeChange = {sourceId: number; sourceTitle: string; targetId: number; targetTitle: string}

/** What a roadmap edit changes in the graph, as the review details send it (`details.graphDiff`). */
export type GraphDiff = {
    addedNodes: GraphNodeChange[]
    removedNodes: GraphNodeChange[]
    changedNodes: GraphNodeChange[]
    addedEdges: GraphEdgeChange[]
    removedEdges: GraphEdgeChange[]
}

const FIELDS = new Set(['title', 'subtitle', 'notes', 'type', 'gate', 'position', 'linkedRoadmap', 'links'])
const NODE_TYPES = new Set(['ROOT', 'PRIMARY', 'SECONDARY', 'OPTIONAL', 'NOTE'])

const list = (value: unknown): Record<string, unknown>[] =>
    Array.isArray(value) ? value.filter((item): item is Record<string, unknown> => item != null && typeof item === 'object') : []
const text = (value: unknown): string | null => (value == null ? null : String(value))

function readNode(raw: Record<string, unknown>): GraphNodeChange | null {
    if (typeof raw.id !== 'number') return null
    return {
        id: raw.id,
        title: text(raw.title) ?? '',
        nodeType: (NODE_TYPES.has(String(raw.nodeType)) ? raw.nodeType : 'PRIMARY') as RoadmapNodeType,
        changes: list(raw.changes)
            .filter((change) => FIELDS.has(String(change.field)))
            .map((change) => ({
                field: change.field as GraphFieldChange['field'],
                before: text(change.before),
                after: text(change.after),
            })),
    }
}

function readEdge(raw: Record<string, unknown>): GraphEdgeChange | null {
    if (typeof raw.sourceId !== 'number' || typeof raw.targetId !== 'number') return null
    return {sourceId: raw.sourceId, sourceTitle: text(raw.sourceTitle) ?? '', targetId: raw.targetId, targetTitle: text(raw.targetTitle) ?? ''}
}

/** Parses `details.graphDiff`; null when it is missing (new roadmaps, older responses). */
export function readGraphDiff(value: unknown): GraphDiff | null {
    if (value == null || typeof value !== 'object') return null
    const raw = value as Record<string, unknown>
    const nodes = (key: string) => list(raw[key]).map(readNode).filter((node): node is GraphNodeChange => node !== null)
    const edges = (key: string) => list(raw[key]).map(readEdge).filter((edge): edge is GraphEdgeChange => edge !== null)
    return {
        addedNodes: nodes('addedNodes'),
        removedNodes: nodes('removedNodes'),
        changedNodes: nodes('changedNodes'),
        addedEdges: edges('addedEdges'),
        removedEdges: edges('removedEdges'),
    }
}

export function isGraphUnchanged(diff: GraphDiff): boolean {
    return diff.addedNodes.length + diff.removedNodes.length + diff.changedNodes.length
        + diff.addedEdges.length + diff.removedEdges.length === 0
}

/** Steps to mark on the pending graph preview. Removed steps are not in that graph. */
export type GraphHighlight = {added: number[]; changed: number[]}

export function graphHighlight(diff: GraphDiff): GraphHighlight {
    return {added: diff.addedNodes.map((node) => node.id), changed: diff.changedNodes.map((node) => node.id)}
}
