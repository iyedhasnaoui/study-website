import type { ReactNode } from 'react'

import '../roadmap.css'

import type { RoadmapNodeLink } from '../types'
import { isInternalLink, linkHref, linkKey, linkKind, pillText } from '../nodeLinks'

/**
 * One link as a pill (feature doc, page 5): gold-tinted for site content ("inside the tag"), outlined
 * navy with ↗ for web pages ("outside the tag"), dashed and muted when the content was removed.
 * With `onRemove` it is the editor's pill: not a link, with an × to take it out.
 */
export function RoadmapLinkPill({ link, onRemove }: { link: RoadmapNodeLink; onRemove?: () => void }) {
  const external = !isInternalLink(link)
  const removed = link.available === false
  const text = pillText(link)
  const href = onRemove ? null : linkHref(link)
  const className = [
    'roadmap-link-pill',
    external ? 'roadmap-link-pill--outside' : 'roadmap-link-pill--inside',
    removed ? 'roadmap-link-pill--removed' : '',
  ].join(' ')
  // The full title and where it leads, for pills cut short.
  const tooltip = removed ? `${linkKind(link)} that no longer exists or is not public` : external ? link.url ?? text : text

  const label = (
    <>
      {external ? <span aria-hidden="true" className="roadmap-link-pill__arrow">↗</span> : null}
      <span className="roadmap-link-pill__text">{text}</span>
      {external && href ? <span className="sr-only"> (opens in a new tab)</span> : null}
    </>
  )

  if (onRemove) {
    return (
      <span className={className} title={tooltip}>
        {label}
        <button type="button" className="roadmap-link-pill__remove" aria-label={`Remove link: ${text}`} onClick={onRemove}>
          ×
        </button>
      </span>
    )
  }
  if (!href) {
    return <span className={className} title={tooltip}>{label}</span>
  }
  return (
    <a
      href={href}
      className={className}
      title={tooltip}
      {...(external ? { target: '_blank', rel: 'noopener noreferrer' } : {})}
    >
      {label}
    </a>
  )
}

/** A group of pills under a small heading ("Inside the tag", "Outside the tag"). */
export function RoadmapLinkGroup({
  kind,
  hint,
  children,
}: {
  kind: 'inside' | 'outside'
  hint?: string
  children: ReactNode
}) {
  return (
    <div className="roadmap-link-group">
      <p className={`roadmap-link-group__heading roadmap-link-group__heading--${kind}`}>
        {kind === 'inside' ? 'Inside the tag' : 'Outside the tag'}
        {hint ? <span className="roadmap-link-group__hint"> — {hint}</span> : null}
      </p>
      <ul className="roadmap-link-pills">{children}</ul>
    </div>
  )
}

/** A step's (or a post's) links for readers: site content opens in place, web links in a new tab. */
export function RoadmapNodeLinks({
  links,
  heading: Heading = 'h4',
  className,
}: {
  links?: RoadmapNodeLink[]
  /** The heading level that fits the page (a step panel uses h4). */
  heading?: 'h2' | 'h3' | 'h4'
  className?: string
}) {
  if (!links || links.length === 0) return null
  const inside = links.filter(isInternalLink)
  const outside = links.filter((link) => !isInternalLink(link))

  return (
    <section className={className ? `roadmap-links ${className}` : 'roadmap-links'} aria-label="Links">
      <Heading className="roadmap-links__heading">Links</Heading>
      {inside.length > 0 ? (
        <RoadmapLinkGroup kind="inside">
          {inside.map((link) => <li key={linkKey(link)}><RoadmapLinkPill link={link} /></li>)}
        </RoadmapLinkGroup>
      ) : null}
      {outside.length > 0 ? (
        <RoadmapLinkGroup kind="outside">
          {outside.map((link) => <li key={linkKey(link)}><RoadmapLinkPill link={link} /></li>)}
        </RoadmapLinkGroup>
      ) : null}
    </section>
  )
}
