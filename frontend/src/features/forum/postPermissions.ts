import type { ForumPostResponseDto } from './types'

type Role = 'VIEWER' | 'CONTRIBUTOR' | 'ADMIN' | null | undefined

export const canDeletePost = (post: ForumPostResponseDto, userId: number | undefined, role: Role): boolean =>
  role === 'ADMIN' || (role === 'CONTRIBUTOR' && userId !== undefined && userId === post.authorId)

/** Admins and authors may edit; a rejected post is closed. Viewers may edit their own posts too. */
export const canEditPost = (post: ForumPostResponseDto, userId: number | undefined, role: Role): boolean =>
  post.moderationStatus !== 'REJECTED'
  && (canDeletePost(post, userId, role) || (role === 'VIEWER' && userId !== undefined && userId === post.authorId))
