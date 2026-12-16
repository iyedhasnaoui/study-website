import type {
  ForumPostCreateDto,
  ForumPostResponseDto,
  ForumPostUpdateDto,
  ForumReplyCreateDto,
  ForumReplyResponseDto,
  ForumReplyUpdateDto,
} from '../types'
import { apiClient, requireAuthenticatedUser, resolveApiUrl } from '../../../lib/apiClient'
import type { RoadmapLinkCandidate } from '../../roadmap/types'
import type { LinkCandidateSearch } from '../../roadmap/components/RoadmapNodeLinkEditor'

export const forumApiClient = apiClient

const withUserHeader = (userId?: number) => {
  const authenticatedUser = requireAuthenticatedUser()
  return { 'X-User-Id': String(userId ?? authenticatedUser.id) }
}

export interface PaginatedResponse<T> {
  content: T[]
  page: number
  size: number
  total: number
  totalPages: number
}

export interface GetForumPostsParams {
  query?: string
  tagIds?: number[]
  tag?: string
  page?: number
  size?: number
}

export async function getForumPosts(params?: GetForumPostsParams): Promise<ForumPostResponseDto[] | PaginatedResponse<ForumPostResponseDto>> {
  const buildParams: Record<string, string> = {}
  if (params?.query && params.query.trim().length > 0) buildParams.q = params.query.trim()
  if (params?.tagIds && params.tagIds.length > 0) buildParams.tagIds = params.tagIds.join(',')
  if (params?.tag && params.tag.trim().length > 0) buildParams.tag = params.tag.trim()
  if (params?.page !== undefined) buildParams.page = String(params.page)
  if (params?.size !== undefined) buildParams.size = String(params.size)

  const response = await forumApiClient.get<ForumPostResponseDto[] | PaginatedResponse<ForumPostResponseDto>>('/api/forum/posts', {
    params: Object.keys(buildParams).length > 0 ? buildParams : undefined,
  })

  return response.data
}

export async function getForumPostById(id: number): Promise<ForumPostResponseDto> {
  const response = await forumApiClient.get<ForumPostResponseDto>(`/api/forum/posts/${id}`)
  return response.data
}

/**
 * Published content a post can link to: content sharing one of `tagIds` (the tags picked in the form),
 * or anything with `allTags`. `postId` keeps an existing post out of its own results.
 */
export async function getPostLinkCandidates(
  params: LinkCandidateSearch & { tagIds: number[]; postId?: number },
  signal?: AbortSignal,
): Promise<RoadmapLinkCandidate[]> {
  requireAuthenticatedUser()
  const response = await forumApiClient.get<RoadmapLinkCandidate[]>('/api/forum/posts/link-candidates', {
    params: {
      q: params.query?.trim() || undefined,
      allTags: params.allTags ? true : undefined,
      tagIds: params.tagIds.length > 0 ? params.tagIds.join(',') : undefined,
      postId: params.postId,
    },
    signal,
    // The picker shows its own "Searching…" line.
    skipLoadingLine: true,
  })
  return response.data
}

export async function createForumPost(
  payload: ForumPostCreateDto,
  userId?: number,
  files: File[] = [],
): Promise<ForumPostResponseDto> {
  if (files.length > 0) {
    const formData = new FormData()
    formData.append('payload', new Blob([JSON.stringify(payload)], { type: 'application/json' }))
    files.forEach((file) => formData.append('files', file, file.name))

    const response = await forumApiClient.post<ForumPostResponseDto>('/api/forum/posts', formData, {
      headers: withUserHeader(userId),
    })
    return response.data
  }

  const response = await forumApiClient.post<ForumPostResponseDto>(
    '/api/forum/posts',
    payload,
    {
      headers: withUserHeader(userId),
    },
  )

  return response.data
}

export async function updateForumPost(
  id: number,
  payload: ForumPostUpdateDto,
  userId?: number,
): Promise<ForumPostResponseDto> {
  const response = await forumApiClient.put<ForumPostResponseDto>(
    `/api/forum/posts/${id}`,
    payload,
    {
      headers: withUserHeader(userId),
    },
  )

  return response.data
}

export async function updatePost(
  id: number,
  payload: ForumPostUpdateDto,
  userId?: number,
): Promise<ForumPostResponseDto> {
  return updateForumPost(id, payload, userId)
}

/** Uploads files to a post; on an approved post they wait for review with the edit. */
export async function addPostAttachments(postId: number, files: File[]): Promise<ForumPostResponseDto> {
  const formData = new FormData()
  files.forEach((file) => formData.append('files', file, file.name))
  const response = await forumApiClient.post<ForumPostResponseDto>(`/api/forum/posts/${postId}/attachments`, formData)
  return response.data
}

/** Removes a file; from an approved post only once the edit is approved. */
export async function removePostAttachment(postId: number, attachmentId: number): Promise<ForumPostResponseDto> {
  const response = await forumApiClient.delete<ForumPostResponseDto>(`/api/forum/posts/${postId}/attachments/${attachmentId}`)
  return response.data
}

/** Takes back a removal that is waiting for review. */
export async function keepPostAttachment(postId: number, attachmentId: number): Promise<ForumPostResponseDto> {
  const response = await forumApiClient.post<ForumPostResponseDto>(`/api/forum/posts/${postId}/attachments/${attachmentId}/keep`)
  return response.data
}

export async function deleteForumPost(id: number, userId?: number): Promise<void> {
  await forumApiClient.delete(`/api/forum/posts/${id}`, {
    headers: withUserHeader(userId),
  })
}

export async function getRepliesByPostId(postId: number): Promise<ForumReplyResponseDto[]> {
  const response = await forumApiClient.get<ForumReplyResponseDto[]>(
    `/api/forum/posts/${postId}/replies`,
  )

  return response.data
}

export async function createReply(
  postId: number,
  payload: ForumReplyCreateDto,
  userId?: number,
  files: File[] = [],
): Promise<ForumReplyResponseDto> {
  if (files.length > 0) {
    const formData = new FormData()
    formData.append('payload', new Blob([JSON.stringify(payload)], { type: 'application/json' }))
    files.forEach((file) => formData.append('files', file, file.name))

    const response = await forumApiClient.post<ForumReplyResponseDto>(
      `/api/forum/posts/${postId}/replies`,
      formData,
      { headers: withUserHeader(userId) },
    )
    return response.data
  }

  const response = await forumApiClient.post<ForumReplyResponseDto>(
    `/api/forum/posts/${postId}/replies`,
    payload,
    {
      headers: withUserHeader(userId),
    },
  )

  return response.data
}

export async function updateReply(
  postId: number,
  id: number,
  payload: ForumReplyUpdateDto,
  userId?: number,
): Promise<ForumReplyResponseDto> {
  const response = await forumApiClient.put<ForumReplyResponseDto>(
    `/api/forum/posts/${postId}/replies/${id}`,
    payload,
    {
      headers: withUserHeader(userId),
    },
  )

  return response.data
}

export async function deleteReply(
  postId: number,
  id: number,
  userId?: number,
): Promise<void> {
  await forumApiClient.delete(`/api/forum/posts/${postId}/replies/${id}`, {
    headers: withUserHeader(userId),
  })
}

export async function getTags(): Promise<string[]> {
  const response = await fetch(resolveApiUrl('/api/tags'), {
    headers: {
      Accept: 'application/json',
    },
  })

  if (!response.ok) {
    throw new Error('Failed to fetch tags')
  }

  const data: Array<{ name: string }> = await response.json()
  return data.map((tag) => tag.name)
}

