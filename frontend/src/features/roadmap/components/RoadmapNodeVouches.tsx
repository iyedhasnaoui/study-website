import { useEffect, useId, useState, type KeyboardEvent } from 'react'

import { useAuth } from '../../../auth/AuthContext'
import { getApiErrorMessage } from '../../../lib/apiClient'
import { addRoadmapVouch, getVouchSubmissions, removeRoadmapVouch } from '../api/roadmapApi'
import { LINK_TARGET_LABELS, linkHref } from '../nodeLinks'
import type { RoadmapNodeVouch, RoadmapVouchSubmission, RoadmapVouchTarget } from '../types'
import { CharacterCount } from './CharacterCount'

export const MAX_VOUCH_NOTE = 200

/**
 * Changes made here since the graph was loaded, keyed by the loaded list. The panel and inspector remount
 * when another step is picked; this keeps a vouch just sent visible without reloading or touching the
 * (unsaved) graph. A newly loaded graph brings new lists, so stale entries are never used.
 */
const changed = new WeakMap<RoadmapNodeVouch[], RoadmapNodeVouch[]>()

/** The picker's groups, in this order. */
const TARGET_GROUPS: { type: RoadmapVouchTarget; label: string }[] = [
  { type: 'FORUM', label: 'Forum posts' },
  { type: 'MATERIAL', label: 'Learning materials' },
  { type: 'ROADMAP', label: 'Roadmaps' },
]

const optionValue = (option: Pick<RoadmapVouchSubmission, 'targetType' | 'targetId'>) => `${option.targetType}:${option.targetId}`

/** Where the vouch's linked submission opens, or null when none is linked (or it is gone). */
function targetHref(vouch: RoadmapNodeVouch): string | null {
  if (!vouch.targetType || vouch.targetId == null || !vouch.targetTitle) return null
  return linkHref({ targetType: vouch.targetType, targetId: vouch.targetId, url: null, label: null, available: true })
}

const STATUS_TEXT: Record<RoadmapNodeVouch['status'], string | null> = {
  APPROVED: null,
  PENDING: 'Awaiting approval',
  REJECTED: 'Not accepted',
}

interface RoadmapNodeVouchesProps {
  roadmapId?: number
  /** The saved step's id; null for a step not saved yet, negative for one new in an edit under review. */
  nodeId: number | null
  vouches?: RoadmapNodeVouch[]
  /** The roadmap's author in edit mode: may add other members and remove vouches. */
  canAddOthers?: boolean
  /**
   * Read view: the roadmap's author. The author edits "Vouched by" only in edit mode, so the read view
   * gives them (and admins, who review vouches in the queue) no controls.
   */
  roadmapAuthorId?: number | null
}

/**
 * "Vouched by" (feature doc, page 5): members who did the step, each optionally with one of their own
 * submissions (forum post, learning material or roadmap).
 * Readers see accepted ones as "Confirmed by"; other signed-in contributors can add (and remove) their
 * own vouch there. The author edits the list only in edit mode. Admins don't edit it at all: they accept
 * or reject vouches in the admin queue. Every new vouch waits for an admin.
 */
export function RoadmapNodeVouches({ roadmapId, nodeId, vouches, canAddOthers = false, roadmapAuthorId }: RoadmapNodeVouchesProps) {
  const { session, canContribute, isAdmin } = useAuth()
  const loaded = vouches ?? EMPTY
  const [list, setList] = useState<RoadmapNodeVouch[]>(() => changed.get(loaded) ?? loaded)
  const [adding, setAdding] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const headingId = useId()

  // A saved or reloaded graph brings the step's current list.
  useEffect(() => {
    setList(changed.get(loaded) ?? loaded)
  }, [loaded])

  const update = (next: RoadmapNodeVouch[]) => {
    changed.set(loaded, next)
    setList(next)
  }

  const viewerId = session?.user.id
  const saved = nodeId != null && nodeId > 0
  // Read view: the author's controls live in edit mode; admins only review in the queue.
  const readOnly = !canAddOthers && (isAdmin || (viewerId != null && viewerId === roadmapAuthorId))
  const canVouch = Boolean(roadmapId && session && canContribute && saved && !readOnly)
  const alreadyVouched = list.some((vouch) => vouch.voucherId === viewerId && vouch.status !== 'REJECTED')
  const showAdd = canVouch && (canAddOthers || !alreadyVouched)

  if (list.length === 0 && !showAdd && !canAddOthers) return null

  const remove = async (vouch: RoadmapNodeVouch) => {
    if (!roadmapId) return
    if (vouch.status === 'APPROVED' && !window.confirm(`Remove ${vouch.voucherUsername} from this step? Adding them back needs a new approval.`)) return
    setError(null)
    setNotice(null)
    try {
      await removeRoadmapVouch(roadmapId, vouch.id)
      update(list.filter((other) => other.id !== vouch.id))
    } catch (problem) {
      setError(getApiErrorMessage(problem, 'Could not remove this vouch.'))
    }
  }

  const added = (vouch: RoadmapNodeVouch) => {
    // A resent vouch replaces the member's rejected one.
    update([...list.filter((other) => other.voucherId !== vouch.voucherId), vouch])
    setAdding(false)
    setError(null)
    setNotice('Sent for approval. It shows to readers once an admin accepts it.')
  }

  return (
    <section className={canAddOthers ? 'roadmap-link-editor' : 'roadmap-links'} aria-labelledby={headingId}>
      <h4 id={headingId} className="roadmap-links__heading">
        {canAddOthers ? 'Vouched by' : 'Confirmed by'}
      </h4>
      {canAddOthers ? (
        <p className="roadmap-link-editor__status">A person who did this step. Shown once an admin accepts it.</p>
      ) : null}

      {list.length > 0 ? (
        <ul className="roadmap-vouches">
          {list.map((vouch) => (
            <li key={vouch.id} className={`roadmap-vouch${vouch.status === 'APPROVED' ? '' : ' roadmap-vouch--waiting'}`}>
              <span className="roadmap-vouch__check" aria-hidden="true">{vouch.status === 'REJECTED' ? '–' : '✓'}</span>
              <span className="roadmap-vouch__body">
                <span className="roadmap-vouch__who">
                  <strong>{vouch.voucherUsername}</strong>
                  {vouch.note ? <span className="roadmap-vouch__note"> — {vouch.note}</span> : null}
                </span>
                {targetHref(vouch) && vouch.targetType ? (
                  <a className="roadmap-vouch__post" href={targetHref(vouch) ?? undefined}>
                    {LINK_TARGET_LABELS[vouch.targetType]}: {vouch.targetTitle}
                  </a>
                ) : null}
                {STATUS_TEXT[vouch.status] ? (
                  <span className="roadmap-vouch__status">
                    {STATUS_TEXT[vouch.status]}
                    {vouch.decisionNote ? `: ${vouch.decisionNote}` : null}
                  </span>
                ) : null}
              </span>
              {vouch.canRemove && !readOnly ? (
                <button
                  type="button"
                  className="roadmap-link-pill__remove roadmap-vouch__remove"
                  aria-label={`Remove vouch by ${vouch.voucherUsername}`}
                  title="Remove"
                  onClick={() => void remove(vouch)}
                >
                  ×
                </button>
              ) : null}
            </li>
          ))}
        </ul>
      ) : null}

      {canAddOthers && !saved ? (
        <p className="roadmap-link-editor__status">
          {nodeId == null
            ? 'Save the graph to add people to this step.'
            : 'This step is new in your edit under review. People can be added once it is approved.'}
        </p>
      ) : null}

      {showAdd ? (
        <div>
          <button
            type="button"
            className="roadmap-link-pill roadmap-link-pill--add"
            aria-expanded={adding}
            onClick={() => {
              setAdding(!adding)
              setNotice(null)
            }}
          >
            {canAddOthers ? '+ add a person' : '+ I did this step'}
          </button>
        </div>
      ) : null}

      {adding && roadmapId && nodeId ? (
        <VouchForm roadmapId={roadmapId} nodeId={nodeId} forOthers={canAddOthers} onAdded={added} />
      ) : null}

      {notice ? <p className="roadmap-link-editor__status" role="status">{notice}</p> : null}
      {error ? <p className="roadmap-link-editor__error" role="alert">{error}</p> : null}
    </section>
  )
}

const EMPTY: RoadmapNodeVouch[] = []

function VouchForm({
  roadmapId,
  nodeId,
  forOthers,
  onAdded,
}: {
  roadmapId: number
  nodeId: number
  forOthers: boolean
  onAdded: (vouch: RoadmapNodeVouch) => void
}) {
  const [username, setUsername] = useState('')
  // The member whose submissions are listed: '' is the signed-in member.
  const [lookedUp, setLookedUp] = useState<string | null>(forOthers ? null : '')
  const [options, setOptions] = useState<RoadmapVouchSubmission[]>([])
  const [target, setTarget] = useState('')
  const [note, setNote] = useState('')
  const [status, setStatus] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const ids = { user: useId(), post: useId(), note: useId(), count: useId(), error: useId() }

  useEffect(() => {
    if (lookedUp == null) return
    let active = true
    setStatus('Looking up submissions…')
    getVouchSubmissions(roadmapId, lookedUp || undefined)
      .then((found) => {
        if (!active) return
        setOptions(found)
        setStatus(found.length === 0 ? 'No published forum posts, learning materials or roadmaps to link.' : null)
        setError(null)
      })
      .catch((problem) => {
        if (!active) return
        setOptions([])
        setStatus(null)
        setError(getApiErrorMessage(problem, 'Could not look up this member.'))
      })
    return () => {
      active = false
    }
  }, [lookedUp, roadmapId])

  const lookUp = () => {
    const next = username.trim()
    if (next === lookedUp) return
    setTarget('')
    setLookedUp(next)
  }

  const submit = async () => {
    if (note.length > MAX_VOUCH_NOTE) return
    setBusy(true)
    setError(null)
    const picked = options.find((option) => optionValue(option) === target)
    try {
      const vouch = await addRoadmapVouch(roadmapId, nodeId, {
        username: forOthers ? username.trim() || undefined : undefined,
        note: note.trim() || undefined,
        targetType: picked?.targetType ?? null,
        targetId: picked?.targetId ?? null,
      })
      onAdded(vouch)
    } catch (problem) {
      setError(getApiErrorMessage(problem, 'Could not send this vouch.'))
    } finally {
      setBusy(false)
    }
  }

  // Not a <form>: Enter must not reach anything around the inspector.
  const submitOnEnter = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key !== 'Enter') return
    event.preventDefault()
    if (event.currentTarget.id === ids.user) lookUp()
    else void submit()
  }

  return (
    <div className="roadmap-link-editor__panel">
      {forOthers ? (
        <label htmlFor={ids.user} className="roadmap-vouch-form__label">
          <span className="roadmap-vouch-form__text">Member's username</span>
          <input
            id={ids.user}
            value={username}
            onChange={(event) => setUsername(event.target.value)}
            onBlur={lookUp}
            onKeyDown={submitOnEnter}
            maxLength={100}
            placeholder="Leave empty to add yourself"
            autoComplete="off"
            className="roadmap-field"
            autoFocus
          />
        </label>
      ) : null}

      <label htmlFor={ids.post} className="roadmap-vouch-form__label">
        <span className="roadmap-vouch-form__text">
          Their submission <span className="roadmap-vouch-form__optional">(optional)</span>
        </span>
        <select
          id={ids.post}
          value={target}
          onChange={(event) => setTarget(event.target.value)}
          disabled={options.length === 0}
          className="roadmap-field"
        >
          <option value="">None</option>
          {TARGET_GROUPS.map((group) => {
            const inGroup = options.filter((option) => option.targetType === group.type)
            return inGroup.length > 0 ? (
              <optgroup key={group.type} label={group.label}>
                {inGroup.map((option) => (
                  <option key={optionValue(option)} value={optionValue(option)}>{option.title}</option>
                ))}
              </optgroup>
            ) : null
          })}
        </select>
      </label>

      <label htmlFor={ids.note} className="roadmap-vouch-form__label">
        <span className="roadmap-vouch-form__text">
          Note <span className="roadmap-vouch-form__optional">(optional)</span>
        </span>
        <input
          id={ids.note}
          value={note}
          onChange={(event) => setNote(event.target.value)}
          onKeyDown={submitOnEnter}
          placeholder="e.g. wrote the forum thread (2025)"
          aria-invalid={note.length > MAX_VOUCH_NOTE ? true : undefined}
          aria-describedby={ids.count}
          className="roadmap-field"
          autoFocus={!forOthers}
        />
        <CharacterCount id={ids.count} length={note.length} max={MAX_VOUCH_NOTE} />
      </label>

      {status ? <p className="roadmap-link-editor__status" aria-live="polite">{status}</p> : null}
      {error ? <p id={ids.error} className="roadmap-link-editor__error" role="alert">{error}</p> : null}
      <button
        type="button"
        className="roadmap-link-editor__toggle roadmap-link-editor__add"
        disabled={busy || note.length > MAX_VOUCH_NOTE}
        onClick={() => void submit()}
      >
        {busy ? 'Sending…' : 'Send for approval'}
      </button>
    </div>
  )
}
