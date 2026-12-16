import { apiClient } from './apiClient'

/** What can be upvoted, as the API names it (`/api/votes/forum-post/12`). */
export type VoteTargetType = 'forum-post' | 'forum-reply' | 'material' | 'roadmap'

export interface VoteTally {
  upvotes: number
  upvoted: boolean
}

// A vote is a small background action: no top loading line.
export async function upvote(type: VoteTargetType, id: number): Promise<VoteTally> {
  const { data } = await apiClient.put<VoteTally>(`/api/votes/${type}/${id}`, null, { skipLoadingLine: true })
  return data
}

export async function removeUpvote(type: VoteTargetType, id: number): Promise<VoteTally> {
  const { data } = await apiClient.delete<VoteTally>(`/api/votes/${type}/${id}`, { skipLoadingLine: true })
  return data
}
