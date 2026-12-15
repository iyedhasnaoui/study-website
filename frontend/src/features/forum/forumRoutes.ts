export type ForumRoute = 'create' | 'post' | 'attachment' | 'edit'

export const FORUM_CREATE_HASH = '#zitouna/forum/new'
export const FORUM_POST_HASH_PREFIX = '#zitouna/forum/'

const EDIT_HASH = /^#zitouna\/forum\/(\d+)\/edit$/
const ATTACHMENT_HASH = /^#zitouna\/forum\/(\d+)\/attachments\/(\d+)$/

export const getForumAttachmentHash = (postId: number, attachmentId: number): string =>
  `${FORUM_POST_HASH_PREFIX}${postId}/attachments/${attachmentId}`

export const getAttachmentIdFromHash = (hash: string): number | null => {
  const match = ATTACHMENT_HASH.exec(hash)
  return match ? Number(match[2]) : null
}

export interface ForumPostRoute {
  type: 'post'
  postId: number
}

export const getForumRouteFromHash = (hash: string): ForumRoute | null => {
  if (hash === FORUM_CREATE_HASH) return 'create'
  if (ATTACHMENT_HASH.test(hash)) return 'attachment'
  if (EDIT_HASH.test(hash)) return 'edit'
  if (hash.startsWith(FORUM_POST_HASH_PREFIX)) {
    const idPart = hash.slice(FORUM_POST_HASH_PREFIX.length)
    const id = Number(idPart)
    if (!Number.isNaN(id) && id > 0) return 'post'
  }
  return null
}

export const getPostIdFromHash = (hash: string): number | null => {
  const attachment = ATTACHMENT_HASH.exec(hash)
  if (attachment) return Number(attachment[1])
  const edit = EDIT_HASH.exec(hash)
  if (edit) return Number(edit[1])
  if (hash.startsWith(FORUM_POST_HASH_PREFIX)) {
    const idPart = hash.slice(FORUM_POST_HASH_PREFIX.length)
    const id = Number(idPart)
    if (!Number.isNaN(id) && id > 0) return id
  }
  return null
}

export const getForumHash = (route: 'create' | 'post' | 'edit', postId?: number): string =>
  route === 'create'
    ? FORUM_CREATE_HASH
    : route === 'edit'
      ? `${FORUM_POST_HASH_PREFIX}${postId}/edit`
      : `${FORUM_POST_HASH_PREFIX}${postId}`

