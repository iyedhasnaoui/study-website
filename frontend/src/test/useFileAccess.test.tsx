import { render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'

import { AuthProvider } from '../auth/AuthContext'
import { apiClient } from '../lib/apiClient'
import { useFileAccess } from '../lib/useFileAccess'

/** Keycloak whose initialisation finishes only when the test says so, like a slow silent-check-sso. */
const auth = vi.hoisted(() => ({ keycloak: { authenticated: false } as { authenticated: boolean }, finish: () => {} }))
vi.mock('../auth/keycloak', () => ({
  keycloak: auth.keycloak,
  initKeycloak: () => new Promise<void>((resolve) => { auth.finish = () => resolve() }),
  currentToken: async () => null,
}))

const link = { url: 'https://files.example.test/files/material/5?sig=a', downloadUrl: null, expiresAt: new Date(Date.now() + 600_000).toISOString() }
const get = vi.fn()

function Probe() {
  const { access, error } = useFileAccess('/api/learning-materials/5/file-access')
  return <p>{access?.url ?? error ?? 'Loading…'}</p>
}

beforeEach(() => {
  auth.keycloak.authenticated = false
  get.mockImplementation(async (path: string) => path === '/api/me'
    ? { data: { userId: 1, username: 'sam', email: 's@example.test', role: 'VIEWER' } }
    : { data: link })
  vi.spyOn(apiClient, 'get').mockImplementation(get)
})
afterEach(() => { vi.restoreAllMocks(); get.mockReset() })

const fileCalls = () => get.mock.calls.filter(([path]) => String(path).endsWith('/file-access'))

it('requests nothing before sign-in is restored, then loads the link with the session', async () => {
  render(<AuthProvider><Probe /></AuthProvider>)
  await new Promise((resolve) => setTimeout(resolve, 50))
  expect(fileCalls()).toHaveLength(0)
  expect(screen.getByText('Loading…')).toBeInTheDocument()

  auth.keycloak.authenticated = true
  auth.finish()

  expect(await screen.findByText(link.url)).toBeInTheDocument()
  expect(fileCalls()).toHaveLength(1)
})

it('tells an anonymous visitor to sign in without calling the API', async () => {
  render(<AuthProvider><Probe /></AuthProvider>)
  auth.finish()

  expect(await screen.findByText('Sign in to view this file.')).toBeInTheDocument()
  await waitFor(() => expect(get).not.toHaveBeenCalled())
})
