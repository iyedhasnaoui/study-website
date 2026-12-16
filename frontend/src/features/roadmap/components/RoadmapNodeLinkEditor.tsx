import { useEffect, useId, useState, type KeyboardEvent } from 'react'

import type { RoadmapLinkCandidate, RoadmapNodeLink } from '../types'
import {
  LINK_TARGET_LABELS,
  MAX_LINK_LABEL,
  MAX_LINKS,
  isInternalLink,
  linkKey,
  normalizeWebAddress,
} from '../nodeLinks'
import { RoadmapLinkGroup, RoadmapLinkPill } from './RoadmapNodeLinks'

export interface LinkCandidateSearch {
  query?: string
  allTags?: boolean
}

/** Searches the content offered by the picker (a roadmap's or a post's candidates). */
export type SearchLinkCandidates = (params: LinkCandidateSearch, signal: AbortSignal) => Promise<RoadmapLinkCandidate[]>

/** Wording that differs between a roadmap step and a forum post. */
export interface LinkEditorWording {
  /** "step" or "post", for "A step can have at most 10 links." */
  owner: string
  /** Hint after "Inside the tag". */
  insideHint: string
  /** Label of the tag filter checkbox. */
  tagFilterLabel: string
  /** Shown when the tag filter finds nothing. */
  noTagResults: string
}

export const ROADMAP_LINK_WORDING: LinkEditorWording = {
  owner: 'step',
  insideHint: "published content with the roadmap's tags",
  tagFilterLabel: "Only content sharing this roadmap's tags",
  noTagResults: 'Nothing found with these tags. Untick the box to search everything.',
}

interface RoadmapNodeLinkEditorProps {
  links: RoadmapNodeLink[]
  onChange: (links: RoadmapNodeLink[]) => void
  /** Memoised by the caller: a new function searches again. */
  search: SearchLinkCandidates
  wording?: LinkEditorWording
}

type Adding = 'site' | 'web' | null

const SEARCH_DELAY_MS = 250

/**
 * The "Links" part of the step inspector: links to published site content, picked from content that
 * shares a tag with the roadmap (or anything, with the filter off), and links to web pages.
 */
export function RoadmapNodeLinkEditor({
  links,
  onChange,
  search,
  wording = ROADMAP_LINK_WORDING,
}: RoadmapNodeLinkEditorProps) {
  const [adding, setAdding] = useState<Adding>(null)
  const full = links.length >= MAX_LINKS
  const headingId = useId()

  const add = (link: RoadmapNodeLink) => {
    if (full || links.some((existing) => linkKey(existing) === linkKey(link))) return
    onChange([...links, link])
  }

  const toggle = (next: Exclude<Adding, null>) => setAdding((current) => (current === next ? null : next))

  const remove = (link: RoadmapNodeLink) => onChange(links.filter((other) => linkKey(other) !== linkKey(link)))
  const inside = links.filter(isInternalLink)
  const outside = links.filter((link) => !isInternalLink(link))
  const hasRemoved = inside.some((link) => link.available === false)

  const addPill = (kind: Exclude<Adding, null>, text: string) =>
    full ? null : (
      <li>
        <button
          type="button"
          className="roadmap-link-pill roadmap-link-pill--add"
          aria-expanded={adding === kind}
          onClick={() => toggle(kind)}
        >
          {text}
        </button>
      </li>
    )

  return (
    <section className="roadmap-link-editor" aria-labelledby={headingId}>
      <h4 id={headingId} className="roadmap-links__heading">
        Links <span className="roadmap-link-editor__count">{links.length}/{MAX_LINKS}</span>
      </h4>

      <RoadmapLinkGroup kind="inside" hint={wording.insideHint}>
        {inside.map((link) => (
          <li key={linkKey(link)}><RoadmapLinkPill link={link} onRemove={() => remove(link)} /></li>
        ))}
        {addPill('site', '+ add content')}
      </RoadmapLinkGroup>
      {hasRemoved ? (
        <p className="roadmap-link-editor__status">Removed content can no longer be opened. Take it out or link something else.</p>
      ) : null}
      {!full && adding === 'site' ? (
        <SiteContentPicker search={search} wording={wording} links={links} onPick={add} />
      ) : null}

      <RoadmapLinkGroup kind="outside" hint="web pages, added by hand">
        {outside.map((link) => (
          <li key={linkKey(link)}><RoadmapLinkPill link={link} onRemove={() => remove(link)} /></li>
        ))}
        {addPill('web', '+ add a link')}
      </RoadmapLinkGroup>
      {!full && adding === 'web' ? <WebLinkForm onAdd={add} /> : null}

      {full ? <p className="roadmap-link-editor__status">A {wording.owner} can have at most {MAX_LINKS} links.</p> : null}
    </section>
  )
}

function SiteContentPicker({
  search,
  wording,
  links,
  onPick,
}: {
  search: SearchLinkCandidates
  wording: LinkEditorWording
  links: RoadmapNodeLink[]
  onPick: (link: RoadmapNodeLink) => void
}) {
  const [query, setQuery] = useState('')
  const [allTags, setAllTags] = useState(false)
  const [results, setResults] = useState<RoadmapLinkCandidate[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const searchId = useId()

  useEffect(() => {
    const controller = new AbortController()
    const timer = window.setTimeout(() => {
      setError(null)
      search({ query, allTags }, controller.signal)
        .then(setResults)
        .catch(() => {
          if (controller.signal.aborted) return
          setResults([])
          setError('Could not search right now. Try again in a moment.')
        })
    }, query ? SEARCH_DELAY_MS : 0)
    return () => {
      window.clearTimeout(timer)
      controller.abort()
    }
  }, [allTags, query, search])

  const linked = new Set(links.map(linkKey))

  return (
    <div className="roadmap-link-editor__panel">
      <label htmlFor={searchId} className="sr-only">Search site content</label>
      <input
        id={searchId}
        type="search"
        value={query}
        onChange={(event) => {
          setQuery(event.target.value)
          setResults(null)
        }}
        // Results update as you type; Enter must not submit a form around the editor (the post form).
        onKeyDown={(event) => {
          if (event.key === 'Enter') event.preventDefault()
        }}
        placeholder="Search site content"
        className="roadmap-field"
        autoFocus
      />
      <label className="roadmap-link-editor__check">
        <input type="checkbox" checked={!allTags} onChange={(event) => {
          setAllTags(!event.target.checked)
          setResults(null)
        }} />
        {wording.tagFilterLabel}
      </label>

      <p className="roadmap-link-editor__status" aria-live="polite">
        {error ?? (results === null
          ? 'Searching…'
          : results.length === 0
            ? allTags ? 'Nothing found.' : wording.noTagResults
            : '')}
      </p>

      {results && results.length > 0 ? (
        <ul className="roadmap-link-editor__results" aria-label="Search results">
          {results.map((candidate) => {
            const key = `${candidate.targetType}:${candidate.targetId}`
            const already = linked.has(key)
            return (
              <li key={key}>
                <button
                  type="button"
                  className="roadmap-link-editor__result"
                  disabled={already}
                  onClick={() => onPick({
                    targetType: candidate.targetType,
                    targetId: candidate.targetId,
                    url: null,
                    label: null,
                    title: candidate.title,
                    available: true,
                  })}
                >
                  <span className="roadmap-link-editor__title">{candidate.title}</span>
                  <span className="roadmap-links__kind">
                    {LINK_TARGET_LABELS[candidate.targetType]}
                    {already ? ' · added' : ''}
                  </span>
                </button>
              </li>
            )
          })}
        </ul>
      ) : null}
    </div>
  )
}

function WebLinkForm({ onAdd }: { onAdd: (link: RoadmapNodeLink) => void }) {
  const [address, setAddress] = useState('')
  const [label, setLabel] = useState('')
  const [error, setError] = useState<string | null>(null)
  const errorId = useId()

  // Not a <form>: Enter adds the link here and must not reach anything around the inspector.
  const submit = () => {
    const url = normalizeWebAddress(address)
    if (!url) {
      setError('Enter a web address starting with http:// or https://')
      return
    }
    onAdd({ targetType: null, targetId: null, url, label: label.trim() || null })
    setAddress('')
    setLabel('')
    setError(null)
  }

  const submitOnEnter = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key !== 'Enter') return
    event.preventDefault()
    submit()
  }

  return (
    <div className="roadmap-link-editor__panel">
      <input
        type="url"
        inputMode="url"
        value={address}
        onChange={(event) => setAddress(event.target.value)}
        onKeyDown={submitOnEnter}
        placeholder="https://…"
        aria-label="Web address"
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? errorId : undefined}
        className="roadmap-field"
        autoFocus
      />
      <input
        value={label}
        onChange={(event) => setLabel(event.target.value)}
        onKeyDown={submitOnEnter}
        maxLength={MAX_LINK_LABEL}
        placeholder="Label (optional)"
        aria-label="Label (optional)"
        className="roadmap-field"
      />
      {error ? <p id={errorId} className="roadmap-link-editor__error">{error}</p> : null}
      <button type="button" className="roadmap-link-editor__toggle roadmap-link-editor__add" onClick={() => submit()}>
        Add link
      </button>
    </div>
  )
}
