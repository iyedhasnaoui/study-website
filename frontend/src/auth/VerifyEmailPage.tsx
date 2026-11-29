import { useEffect, useState, type FormEvent } from 'react'
import { getAuthError, verifyEmail } from './authApi'
import type { VerifyEmailResponse } from './types'

interface Props { onSignIn: () => void; onRegister: () => void }

export function VerifyEmailPage({ onSignIn, onRegister }: Props) {
  const [token] = useState(() => {
    const params = window.location.hash.split('?')[1] || ''
    return new URLSearchParams(params).get('token') || ''
  })
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<VerifyEmailResponse | null>(null)
  const hasToken = /^[A-Za-z0-9_-]{43}$/.test(token)

  useEffect(() => {
    // The fragment never goes to the HTTP server. Also remove it from the visible
    // URL/history after reading; keep the token only in this component's memory.
    window.history.replaceState(null, '', `${window.location.pathname}${window.location.search}#verify-email`)
  }, [])

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!hasToken || submitting) return
    setSubmitting(true)
    setError(null)
    try {
      setResult(await verifyEmail(token, password))
      setPassword('')
    } catch (failure) {
      setError(getAuthError(failure, 'Email verification failed. Please try again.').message)
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <main className="section-shell" style={{ paddingBlock: '3rem' }}>
      <section className="auth-card" style={{ marginInline: 'auto' }}>
        <p className="eyebrow">Ifriqiya Academic Circle</p>
        <h1>Verify your email</h1>
        {result ? (
          <>
            <p role="status">{result.message}</p>
            <button className="button button--gold" type="button" onClick={result.canSignIn ? onSignIn : onRegister}>
              {result.canSignIn ? 'Sign in' : 'Register again'}
            </button>
          </>
        ) : !hasToken ? (
          <>
            <p role="alert">This link is missing or invalid. Reopen the full link in your email, or register for a new one.</p>
            <button className="button button--gold" type="button" onClick={onRegister}>Register again</button>
          </>
        ) : (
          <>
            <p>Enter the password you chose when registering to confirm your email. Links expire after 24 hours.</p>
            <form className="auth-form" onSubmit={handleSubmit}>
              <label>
                <span>Registration password</span>
                <input type="password" autoComplete="current-password" value={password}
                  onChange={event => setPassword(event.target.value)} maxLength={72} required />
              </label>
              {error ? <p className="auth-error" role="alert">{error}</p> : null}
              <button className="button button--gold" type="submit" disabled={submitting}>
                {submitting ? 'Verifying…' : 'Verify email'}
              </button>
            </form>
            <p>If the link has expired, <button type="button" onClick={onRegister}>register again for a new link</button>.</p>
          </>
        )}
      </section>
    </main>
  )
}
