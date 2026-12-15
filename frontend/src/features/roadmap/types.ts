import type {TagItem, TagProposalItem} from "../../components/TagAutocomplete"

export type RoadmapNodeType = 'ROOT' | 'PRIMARY' | 'SECONDARY' | 'OPTIONAL' | 'NOTE'

export interface RoadmapNodeResponseDto {
    id: number
    roadmapId: number | null
    title: string
    description: string | null
    content: string | null
    nodeType: RoadmapNodeType
    positionX: number
    positionY: number
    gate: boolean
    linkedRoadmapId: number | null
}

export interface RoadmapEdgeResponseDto {
    id: number
    roadmapId: number | null
    sourceNodeId: number
    targetNodeId: number
}

export interface RoadmapResponseDto {
    id: number
    authorId: number | null
    authorUsername: string | null
    title: string
    description: string
    createdAt: string | null
    updatedAt: string | null
    moderationStatus?: 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_FIXING' | 'WITHDRAWN' | null
    moderationNote?: string | null
    /** True when this is the viewer's own pending edit; readers still see the approved version. */
    pendingRevision?: boolean
    /** Author only: when their last edit was rejected (and discarded), with the administrator's note. */
    editRejectedAt?: string | null
    editRejectionNote?: string | null
    /** Author only: the administrator's note from accepting this. */
    approvalNote?: string | null
    nodes: RoadmapNodeResponseDto[]
    edges: RoadmapEdgeResponseDto[]
    tags: string[]
    tagItems?: TagItem[]
    /** Ids of the institution tags in their chosen order (1st = home, 2nd = partner). */
    institutionOrder?: number[]
}

export interface RoadmapGraphResponseDto {
    roadmapId: number
    title: string
    description: string | null
    authorId: number | null
    authorUsername: string | null
    createdAt: string | null
    updatedAt: string | null
    nodes: RoadmapNodeResponseDto[]
    edges: RoadmapEdgeResponseDto[]
    moderationStatus?: 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_FIXING' | 'WITHDRAWN' | null
    moderationNote?: string | null
    /** True when this is the viewer's own pending edit; readers still see the approved version. */
    pendingRevision?: boolean
    /** Author only: when their last edit was rejected (and discarded), with the administrator's note. */
    editRejectedAt?: string | null
    editRejectionNote?: string | null
    /** Author only: the administrator's note from accepting this. */
    approvalNote?: string | null
    advisories: string[]
    tags: string[]
    tagItems?: TagItem[]
    /** Ids of the institution tags in their chosen order (1st = home, 2nd = partner). */
    institutionOrder?: number[]
}

export interface RoadmapGraphSaveDto {
    nodes: {
        id?: number | null
        ref: string
        title: string
        description?: string | null
        content?: string | null
        nodeType: RoadmapNodeType
        positionX: number
        positionY: number
        gate: boolean
    }[]
    edges: {
        id?: number | null
        sourceRef: string
        targetRef: string
    }[]
}

export interface TagSelectionDto {
    homeInstitutionId?: number | null
    partnerInstitutionId?: number | null
    institutionIds?: number[]
    programIds?: number[]
    topicIds?: number[]
    subtopicIds?: number[]
    proposals?: TagProposalItem[]
}

export interface RoadmapCreateDto {
    title: string
    description?: string | null
    tagSelection?: TagSelectionDto
}

export interface RoadmapUpdateDto {
    title?: string | null
    description?: string | null
    tagSelection?: TagSelectionDto
}

export interface RoadmapNodeCreateDto {
    title: string
    description?: string | null
    content?: string | null
    nodeType?: RoadmapNodeType
    positionX?: number
    positionY?: number
    gate?: boolean
}

export interface RoadmapNodeUpdateDto {
    title?: string | null
    description?: string | null
    content?: string | null
    nodeType?: RoadmapNodeType
    positionX?: number
    positionY?: number
    gate?: boolean
}

export interface GetRoadmapsParams { // DTO for Query
    query?: string
    tags?: TagItem[] | number[]
    page?: number
    size?: number
}