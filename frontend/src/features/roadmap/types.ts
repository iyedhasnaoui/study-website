import type {TagItem, TagProposalItem} from "../../components/TagAutocomplete"

export type RoadmapNodeType = 'ROOT' | 'PRIMARY' | 'SECONDARY' | 'OPTIONAL' | 'NOTE'

/** Site content a step can link to ("inside the tag"). */
export type RoadmapLinkTarget = 'FORUM' | 'MATERIAL' | 'FAQ' | 'ROADMAP'

/**
 * A link on a step: inside links have `targetType` + `targetId`, outside links an http(s) `url` and an
 * optional `label`. The server adds `title` (the target's current title) and `available` (false when
 * the target was deleted or is no longer public).
 */
export interface RoadmapNodeLink {
    targetType: RoadmapLinkTarget | null
    targetId: number | null
    url: string | null
    label: string | null
    title?: string | null
    available?: boolean
}

/** Published content offered by the link picker. */
export interface RoadmapLinkCandidate {
    targetType: RoadmapLinkTarget
    targetId: number
    title: string
    tags: string[]
}

/** What a vouch can point at: one of the member's own submissions. */
export type RoadmapVouchTarget = Exclude<RoadmapLinkTarget, 'FAQ'>

/**
 * A member confirming they did a step ("Confirmed by …"). Readers get accepted ones only; the member,
 * whoever added it, the roadmap's author and admins also get pending (and the first two rejected) ones.
 * The target fields are null when nothing is linked, or the submission is gone or no longer public.
 */
export interface RoadmapNodeVouch {
    id: number
    voucherId: number
    voucherUsername: string
    note: string | null
    targetType: RoadmapVouchTarget | null
    targetId: number | null
    targetTitle: string | null
    status: 'PENDING' | 'APPROVED' | 'REJECTED'
    decisionNote: string | null
    canRemove: boolean
}

export interface RoadmapVouchInput {
    /** Empty: the signed-in member vouches for themselves. */
    username?: string
    note?: string
    targetType?: RoadmapVouchTarget | null
    targetId?: number | null
}

/** A forum post, learning material or roadmap of the member that can be linked to a vouch. */
export interface RoadmapVouchSubmission {
    targetType: RoadmapVouchTarget
    targetId: number
    title: string
}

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
    links?: RoadmapNodeLink[]
    vouches?: RoadmapNodeVouch[]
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
  /** Upvotes of the published item; null when it isn't published (nothing to upvote). */
  upvotes?: number | null
  /** True when the viewer upvoted it. */
  upvoted?: boolean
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
  /** Upvotes of the published item; null when it isn't published (nothing to upvote). */
  upvotes?: number | null
  /** True when the viewer upvoted it. */
  upvoted?: boolean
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
        links?: Pick<RoadmapNodeLink, 'targetType' | 'targetId' | 'url' | 'label'>[]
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