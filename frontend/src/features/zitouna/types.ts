export type TagField = 'INSTITUTION' | 'PROGRAM' | 'TOPIC' | 'SUBTOPIC'
export type TagStatus = 'PROPOSED' | 'APPROVED' | 'REJECTED'
export type ModerationStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_FIXING' | 'WITHDRAWN'
export type FeedArea = 'FORUM' | 'ROADMAP' | 'LEARNING_MATERIAL' | 'FAQ'

export interface ZitounaTag {
  id: number
  name: string
  field: TagField
  type: string
  parentId: number | null
  parentName: string | null
  status: TagStatus
  aliases: string[]
  decisionReason: string | null
}

export interface TagTypeDefinition {
  id: number
  name: string
  field: TagField
  minimumInstitutions: number
  minimumPrograms: number
  active: boolean
  /** Labels for the ordered institutions (e.g. Home, Host); "Institution 1", "Institution 2"… when missing. */
  institutionLabels?: string[]
}

export interface TagTypePayload {
  name: string
  field: TagField
  minimumInstitutions: number
  minimumPrograms: number
  active: boolean
  institutionLabels?: string[]
}

export interface TagCreatePayload {
  name: string
  typeId: number
  parentId?: number | null
  aliases?: string[]
}

export interface FeedItem {
  area: FeedArea
  id: number
  title: string
  excerpt: string
  authorId: number | null
  authorUsername: string | null
  updatedAt: string | null
  moderationStatus: ModerationStatus
  tags: ZitounaTag[]
}

export interface LearningMaterial {
  id: number
  title: string
  description: string | null
  type: 'PDF' | 'AUDIO' | 'VIDEO' | 'ROADMAP'
  originalFilename: string | null
  contentType: string | null
  sizeBytes: number | null
  gradeNote: string | null
  solutionApproach: string | null
  methodUsed: string | null
  roadmapFollowed: string | null
  authorId: number | null
  authorUsername: string | null
  moderationStatus: ModerationStatus
  moderationNote: string | null
  tags: ZitounaTag[]
  /** Ids of the institution tags in their chosen order (1st = home, 2nd = partner). */
  institutionOrder?: number[]
  thumbnailUrl: string | null
  createdAt: string | null
  updatedAt: string | null
  /** True when this is the owner's own pending edit; readers still see the approved version. */
  pendingRevision?: boolean
  /** Author only: when their last edit was rejected (and discarded), with the administrator's note. */
  editRejectedAt?: string | null
  editRejectionNote?: string | null
  /** Author only: the pending edit replaces the file; the file fields describe the new one. */
  pendingFile?: boolean
  /** Author only: they asked an administrator to delete this approved material. */
  deletionRequested?: boolean
  /** Author only: the administrator's note from accepting this. */
  approvalNote?: string | null
  /** Author only: when an administrator rejected their deletion request, with the note. */
  deletionRejectedAt?: string | null
  deletionRejectionNote?: string | null
  /** Upvotes of the published item; null when it isn't published (nothing to upvote). */
  upvotes?: number | null
  /** True when the viewer upvoted it. */
  upvoted?: boolean
}

export interface FaqEntry {
  id: number
  question: string
  answer: string
  published: boolean
  tags: ZitounaTag[]
  createdAt: string | null
  updatedAt: string | null
}

export interface ModerationQueueItem {
  /** VOUCH: a member confirming a roadmap step (Step 15), reviewed on its own. */
  area: Exclude<FeedArea, 'FAQ'> | 'VOUCH'
  id: number
  title: string
  authorId: number | null
  authorUsername: string | null
  status: ModerationStatus
  submittedAt: string | null
  details: Record<string, unknown>
}
