import type { TagItem } from '../../components/TagAutocomplete'
import type { RoadmapNodeLink } from '../roadmap/types'

/** What a post sends for each link: site content by type + id, or a web address with an optional label. */
export type ForumPostLinkInput = Pick<RoadmapNodeLink, 'targetType' | 'targetId' | 'url' | 'label'>

export const FORUM_POST_TITLE_MIN_LENGTH = 5
export const FORUM_POST_TITLE_MAX_LENGTH = 150
export const FORUM_POST_CONTENT_MAX_LENGTH = 10000

export type ForumAttachmentType = 'PDF' | 'AUDIO' | 'VIDEO'

export interface ForumAttachmentResponseDto {
  id: number
  filename: string
  mimeType: string
  type: ForumAttachmentType
  sizeBytes: number
  createdAt: string | null
  /** Only for the author while an edit under review adds or removes this file. */
  revisionState?: 'PENDING_ADD' | 'PENDING_REMOVE' | null
}

export interface TagProposalDto {
  name: string
  field: 'INSTITUTION' | 'PROGRAM' | 'TOPIC' | 'SUBTOPIC'
  typeId?: number
  parentId?: number | null
}

export interface TagSelectionDto {
  homeInstitutionId?: number | null
  partnerInstitutionId?: number | null
  institutionIds?: number[]
  programIds?: number[]
  topicIds?: number[]
  subtopicIds?: number[]
  proposals?: TagProposalDto[]
}

export interface ForumPostCreateDto {
  title: string
  content: string
  tags?: string[] | null
  tagSelection?: TagSelectionDto | null
  links?: ForumPostLinkInput[]
}

export interface ForumPostUpdateDto {
  title?: string | null
  content?: string | null
  tags?: string[] | null
  tagSelection?: TagSelectionDto
  /** Replaces the post's links; left unchanged when absent. */
  links?: ForumPostLinkInput[]
}

export type ModerationStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_FIXING' | 'WITHDRAWN'

export interface ForumPostResponseDto {
  id: number
  title: string
  content: string
  authorId: number | null
  authorUsername: string | null
  tags: string[]
  /** The same tags with what the tag input needs to edit them. */
  tagItems?: TagItem[]
  /** Ids of the institution tags in their chosen order (1st = home, 2nd = partner). */
  institutionOrder?: number[]
  moderationStatus: ModerationStatus
  moderationNote: string | null
  attachments: ForumAttachmentResponseDto[]
  /** Links with their targets' current titles (the author gets those of their edit under review). */
  links?: RoadmapNodeLink[]
  createdAt: string | null
  updatedAt: string | null
  editedAt: string | null
  /** Author only: when their last edit was rejected (and discarded), with the administrator's note. */
  editRejectedAt?: string | null
  editRejectionNote?: string | null
  /** Author only: the administrator's note from accepting this. */
  approvalNote?: string | null
  /** True when this is the viewer's own pending edit; readers still see the approved version. */
  pendingRevision?: boolean
  replyCount: number
  /** Upvotes of the published item; null when it isn't published (nothing to upvote). */
  upvotes?: number | null
  /** True when the viewer upvoted it. */
  upvoted?: boolean
}

export interface ForumPostFormErrors {
  title?: string
  content?: string
  attachments?: string
}

export interface ForumReplyCreateDto {
  content: string
}

export interface ForumReplyUpdateDto {
  content?: string | null
}

export interface ForumReplyResponseDto {
  id: number
  postId: number | null
  content: string
  authorId: number | null
  authorUsername: string | null
  attachments: ForumAttachmentResponseDto[]
  createdAt: string | null
  updatedAt: string | null
  editedAt: string | null
  /** Upvotes of the published item; null when it isn't published (nothing to upvote). */
  upvotes?: number | null
  /** True when the viewer upvoted it. */
  upvoted?: boolean
}

