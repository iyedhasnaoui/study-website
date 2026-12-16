import axios from 'axios'

import type {
  RoadmapCreateDto,
  RoadmapGraphResponseDto,
  RoadmapGraphSaveDto,
  RoadmapLinkCandidate,
  RoadmapLinkTarget,
  RoadmapNodeCreateDto,
  RoadmapNodeResponseDto,
  RoadmapNodeUpdateDto,
  RoadmapNodeVouch,
  RoadmapVouchInput,
  RoadmapVouchSubmission,
  RoadmapResponseDto,
  RoadmapUpdateDto,
  GetRoadmapsParams
} from '../types'
import { apiClient, requireAuthenticatedUser } from '../../../lib/apiClient'

export const roadmapApiClient = apiClient

const extractErrorMessage = (error: unknown, fallback: string): string => {
  if (axios.isAxiosError(error)) {
    const maybeMessage = error.response?.data?.message || error.response?.data?.error
    if (typeof maybeMessage === 'string' && maybeMessage.trim().length > 0) {
      return maybeMessage
    }
  }

  return error instanceof Error ? error.message : fallback
}

export interface PaginatedResponse<T> {
  content: T[]
  page: number
  size: number
  total: number
  totalPages: number
}

export async function getRoadmaps(
    params?: string | GetRoadmapsParams,
): Promise<RoadmapResponseDto[] | PaginatedResponse<RoadmapResponseDto>> {
  // Support both legacy string query and new params object
  const query = typeof params === 'string' ? params : params?.query
  const tags = typeof params === 'object' ? params?.tags : undefined
  const page = typeof params === 'object' ? params?.page : undefined
  const size = typeof params === 'object' ? params?.size : undefined

  // Extract tag IDs depending on whether TagItem objects or raw IDs were passed
  const tagIds = tags
      ?.map((tag) => (typeof tag === 'number' ? tag : tag.id))
      .filter((id): id is number => typeof id === 'number')

  const response = await roadmapApiClient.get<RoadmapResponseDto[] | PaginatedResponse<RoadmapResponseDto>>('/api/roadmaps', {
    params: {
      q: query && query.trim().length > 0 ? query.trim() : undefined,
      tagIds: tagIds && tagIds.length > 0 ? tagIds.join(',') : undefined,
      page: page ?? undefined,
      size: size ?? undefined,
    },
  })

  return response.data
}

export async function getRoadmapById(id: number): Promise<RoadmapResponseDto> {
  const response = await roadmapApiClient.get<RoadmapResponseDto>(`/api/roadmaps/${id}`)
  return response.data
}

export async function createRoadmap(payload: RoadmapCreateDto): Promise<RoadmapResponseDto> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.post<RoadmapResponseDto>('/api/roadmaps', payload)
  return response.data
}

export async function updateRoadmap(
  id: number,
  payload: RoadmapUpdateDto,
): Promise<RoadmapResponseDto> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.put<RoadmapResponseDto>(`/api/roadmaps/${id}`, payload)
  return response.data
}

export async function deleteRoadmap(id: number): Promise<void> {
  requireAuthenticatedUser()
  await roadmapApiClient.delete(`/api/roadmaps/${id}`)
}

export async function getRoadmapGraph(roadmapId: number): Promise<RoadmapGraphResponseDto> {
  const response = await roadmapApiClient.get<RoadmapGraphResponseDto>(
    `/api/roadmaps/${roadmapId}/graph`,
  )
  return response.data
}

export async function saveRoadmapGraph(
  roadmapId: number,
  payload: RoadmapGraphSaveDto,
): Promise<RoadmapGraphResponseDto> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.put<RoadmapGraphResponseDto>(
    `/api/roadmaps/${roadmapId}/graph`,
    payload,
  )
  return response.data
}

export async function extractRoadmapNode(
  roadmapId: number,
  nodeId: number,
): Promise<RoadmapGraphResponseDto> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.post<RoadmapGraphResponseDto>(
    `/api/roadmaps/${roadmapId}/nodes/${nodeId}/extract`,
  )
  return response.data
}

/** Vouch for a step: for yourself, or (roadmap author / admin) for another member. Waits for an admin. */
export async function addRoadmapVouch(
  roadmapId: number,
  nodeId: number,
  input: RoadmapVouchInput,
): Promise<RoadmapNodeVouch> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.post<RoadmapNodeVouch>(
    `/api/roadmaps/${roadmapId}/nodes/${nodeId}/vouches`,
    input,
  )
  return response.data
}

export async function removeRoadmapVouch(roadmapId: number, vouchId: number): Promise<void> {
  requireAuthenticatedUser()
  await roadmapApiClient.delete(`/api/roadmaps/${roadmapId}/vouches/${vouchId}`)
}

/**
 * Published forum posts, learning materials and roadmaps of a member (empty username: your own), to link
 * one to a vouch.
 */
export async function getVouchSubmissions(roadmapId: number, username?: string): Promise<RoadmapVouchSubmission[]> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.get<RoadmapVouchSubmission[]>(`/api/roadmaps/${roadmapId}/vouch-submissions`, {
    params: username ? { username } : undefined,
    // The vouch form shows its own "Looking up…" line.
    skipLoadingLine: true,
  })
  return response.data
}

export async function getRoadmapNodes(roadmapId: number): Promise<RoadmapNodeResponseDto[]> {
  const response = await roadmapApiClient.get<RoadmapNodeResponseDto[]>(
    `/api/roadmaps/${roadmapId}/nodes`,
  )
  return response.data
}

export async function getRoadmapNode(
  roadmapId: number,
  nodeId: number,
): Promise<RoadmapNodeResponseDto> {
  const response = await roadmapApiClient.get<RoadmapNodeResponseDto>(
    `/api/roadmaps/${roadmapId}/nodes/${nodeId}`,
  )
  return response.data
}

export async function createRoadmapNode(
  roadmapId: number,
  payload: RoadmapNodeCreateDto,
): Promise<RoadmapNodeResponseDto> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.post<RoadmapNodeResponseDto>(
    `/api/roadmaps/${roadmapId}/nodes`,
    payload,
  )
  return response.data
}

export async function updateRoadmapNode(
  roadmapId: number,
  nodeId: number,
  payload: RoadmapNodeUpdateDto,
): Promise<RoadmapNodeResponseDto> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.put<RoadmapNodeResponseDto>(
    `/api/roadmaps/${roadmapId}/nodes/${nodeId}`,
    payload,
  )
  return response.data
}

export async function deleteRoadmapNode(roadmapId: number, nodeId: number): Promise<void> {
  requireAuthenticatedUser()
  await roadmapApiClient.delete(`/api/roadmaps/${roadmapId}/nodes/${nodeId}`)
}

export { extractErrorMessage }

/** Published content an editor can link a step to; by default only items sharing a tag with the roadmap. */
export async function getLinkCandidates(
  roadmapId: number,
  params: { query?: string; type?: RoadmapLinkTarget | null; allTags?: boolean },
  signal?: AbortSignal,
): Promise<RoadmapLinkCandidate[]> {
  requireAuthenticatedUser()
  const response = await roadmapApiClient.get<RoadmapLinkCandidate[]>(`/api/roadmaps/${roadmapId}/link-candidates`, {
    params: {
      q: params.query?.trim() || undefined,
      type: params.type ?? undefined,
      allTags: params.allTags ? true : undefined,
    },
    signal,
    // The picker shows its own "Searching…" line.
    skipLoadingLine: true,
  })
  return response.data
}
