import { expect, it, vi } from 'vitest'

import { initKeycloak } from '../auth/keycloak'

const init = vi.hoisted(() => vi.fn().mockResolvedValue(false))
vi.mock('keycloak-js', () => ({ default: class { init = init } }))

// With the default fragment mode the sign-in callback lands in the hash (#zitouna/materials&state=...).
it('asks Keycloak to return the OAuth parameters in the query string, not the hash route', async () => {
  await initKeycloak()

  expect(init).toHaveBeenCalledWith(expect.objectContaining({ responseMode: 'query' }))
})
