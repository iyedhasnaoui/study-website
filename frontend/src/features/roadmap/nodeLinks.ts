import { getForumHash } from '../forum/forumRoutes'
import { getRoadmapHash } from './roadmapRoutes'
import type { RoadmapGraphSaveDto, RoadmapLinkTarget, RoadmapNodeLink } from './types'

/** Mirrors RoadmapNodeLink.MAX_PER_NODE / MAX_LABEL / MAX_URL on the server. */
export const MAX_LINKS = 10
export const MAX_LINK_LABEL = 120
export const MAX_LINK_URL = 2000

export const LINK_TARGET_LABELS: Record<RoadmapLinkTarget, string> = {
  FORUM: 'Forum post',
  MATERIAL: 'Learning material',
  FAQ: 'FAQ',
  ROADMAP: 'Roadmap',
}

export const isInternalLink = (link: RoadmapNodeLink): boolean => link.targetType != null

/** Where a link opens: a hash route for site content, the address for web links; null when it cannot open. */
export function linkHref(link: RoadmapNodeLink): string | null {
  if (link.targetType != null) {
    if (link.available === false || link.targetId == null) return null
    switch (link.targetType) {
      case 'FORUM':
        return getForumHash('post', link.targetId)
      case 'MATERIAL':
        return `#zitouna/materials/${link.targetId}`
      case 'ROADMAP':
        return getRoadmapHash({ name: 'detail', roadmapId: link.targetId })
      case 'FAQ':
        // FAQ entries have no page of their own yet; the FAQ tab lists them.
        return '#zitouna/faq'
    }
  }
  return link.url && /^https?:\/\//i.test(link.url) ? link.url : null
}

function hostOf(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\./, '')
  } catch {
    return url
  }
}

/** The text a link shows: the target's title, "Content removed", or the label (else the site's name). */
export function linkText(link: RoadmapNodeLink): string {
  if (link.targetType != null) {
    if (link.available === false) return 'Content removed'
    return link.title?.trim() || `${LINK_TARGET_LABELS[link.targetType]} #${link.targetId}`
  }
  return link.label?.trim() || (link.url ? hostOf(link.url) : 'Link')
}

const SHORT_TARGET_LABELS: Record<RoadmapLinkTarget, string> = {
  FORUM: 'Forum',
  MATERIAL: 'Material',
  FAQ: 'FAQ',
  ROADMAP: 'Roadmap',
}

/** The text on a link pill: "Forum: Title", "Content removed", or a web link's label (else its site). */
export function pillText(link: RoadmapNodeLink): string {
  if (link.targetType != null && link.available !== false) {
    return `${SHORT_TARGET_LABELS[link.targetType]}: ${linkText(link)}`
  }
  return linkText(link)
}

/** Small caption under a link: its kind ("Forum post"), or for a labelled web link the site it opens. */
export function linkKind(link: RoadmapNodeLink): string {
  if (link.targetType != null) return LINK_TARGET_LABELS[link.targetType]
  // An unlabelled web link already shows its site as its text.
  return link.label?.trim() && link.url ? hostOf(link.url) : 'Web link'
}

export function linkKey(link: RoadmapNodeLink): string {
  return link.targetType != null ? `${link.targetType}:${link.targetId}` : `URL:${link.url}`
}

/** A typed web address as the server accepts it (http/https with a host), adding https:// when missing; null if invalid. */
export function normalizeWebAddress(input: string): string | null {
  const trimmed = input.trim()
  if (!trimmed || /\s/.test(trimmed)) return null
  const withScheme = /^[a-z][a-z0-9+.-]*:/i.test(trimmed) ? trimmed : `https://${trimmed}`
  try {
    const url = new URL(withScheme)
    if ((url.protocol !== 'http:' && url.protocol !== 'https:') || !url.hostname) return null
    return withScheme.length > MAX_LINK_URL ? null : withScheme
  } catch {
    return null
  }
}

export function toLinkInput(link: RoadmapNodeLink): NonNullable<RoadmapGraphSaveDto['nodes'][number]['links']>[number] {
  return link.targetType != null
    ? { targetType: link.targetType, targetId: link.targetId, url: null, label: null }
    : { targetType: null, targetId: null, url: link.url, label: link.label?.trim() || null }
}
