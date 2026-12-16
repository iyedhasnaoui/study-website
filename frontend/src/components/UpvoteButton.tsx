import { useEffect, useState, type MouseEvent } from 'react'

import { useAuth } from '../auth/AuthContext'
import { getApiErrorMessage } from '../lib/apiClient'
import { removeUpvote, upvote, type VoteTargetType } from '../lib/votesApi'
import './upvote.css'

const NOUNS: Record<VoteTargetType, string> = {
  'forum-post': 'post',
  'forum-reply': 'reply',
  material: 'learning material',
  roadmap: 'roadmap',
}

interface UpvoteButtonProps {
  type: VoteTargetType
  id: number
  /** From the API: null/undefined when the item isn't published, so there is nothing to upvote. */
  upvotes?: number | null
  upvoted?: boolean
  authorId?: number | null
  className?: string
}

function Arrow() {
  return (
    <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" strokeWidth="2.2"
         strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
      <path d="M12 19V5M5 12l7-7 7 7" />
    </svg>
  )
}

const countLabel = (count: number) => `${count} ${count === 1 ? 'upvote' : 'upvotes'}`

/**
 * Upvote count and toggle (Step 17). Members of any role upvote published content once and can take it back;
 * authors see their count without the button; signed-out readers are asked to sign in.
 */
export function UpvoteButton({ type, id, upvotes, upvoted = false, authorId, className = '' }: UpvoteButtonProps) {
  const { session, login } = useAuth()
  const [state, setState] = useState({ upvotes: upvotes ?? 0, upvoted })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // A reloaded item brings the server's numbers.
  useEffect(() => {
    setState({ upvotes: upvotes ?? 0, upvoted })
  }, [id, upvotes, upvoted])

  if (upvotes == null) return null

  // Cards open on click: the pill must not open them too.
  const stop = (event: MouseEvent) => event.stopPropagation()

  if (session && authorId != null && session.user.id === authorId) {
    return (
      <span className={`upvote upvote--static ${className}`} title={`Upvotes on your ${NOUNS[type]}`} onClick={stop}>
        <Arrow />
        <span aria-hidden="true">{state.upvotes}</span>
        <span className="sr-only">{countLabel(state.upvotes)}</span>
      </span>
    )
  }

  if (!session) {
    return (
      <button type="button" className={`upvote ${className}`} title="Sign in to upvote"
              aria-label={`${countLabel(state.upvotes)}. Sign in to upvote`}
              onClick={(event) => { stop(event); login() }}>
        <Arrow />
        <span aria-hidden="true">{state.upvotes}</span>
      </button>
    )
  }

  const toggle = async (event: MouseEvent) => {
    stop(event)
    if (busy) return
    const before = state
    // Shown at once; the server's answer then sets the real count.
    setState({ upvotes: Math.max(0, before.upvotes + (before.upvoted ? -1 : 1)), upvoted: !before.upvoted })
    setBusy(true)
    setError(null)
    try {
      setState(before.upvoted ? await removeUpvote(type, id) : await upvote(type, id))
    } catch (err) {
      setState(before)
      setError(getApiErrorMessage(err, 'Your vote could not be saved.'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <span className={`upvote-wrap ${className}`} onClick={stop}>
      <button type="button" className="upvote" aria-pressed={state.upvoted} aria-busy={busy}
              aria-label={`Upvote this ${NOUNS[type]} (${countLabel(state.upvotes)})`}
              title={state.upvoted ? 'Remove your upvote' : 'Upvote'}
              onClick={(event) => void toggle(event)}>
        <Arrow />
        <span aria-hidden="true">{state.upvotes}</span>
      </button>
      {error ? <span role="alert" className="upvote-error">{error}</span> : null}
    </span>
  )
}
