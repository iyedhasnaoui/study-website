import Keycloak from 'keycloak-js'

import { KEYCLOAK_CLIENT_ID, KEYCLOAK_REALM, KEYCLOAK_URL } from '../config'

export const keycloak = new Keycloak({
  url: KEYCLOAK_URL,
  realm: KEYCLOAK_REALM,
  clientId: KEYCLOAK_CLIENT_ID,
})

/**
 * Keycloak must be initialised exactly once per page load; React's development double-render
 * would otherwise start two authentication flows and lose the authorization code.
 */
let initialisation: Promise<boolean> | null = null

export function initKeycloak(): Promise<boolean> {
  if (!initialisation) {
    initialisation = keycloak
      .init({
        onLoad: 'check-sso',
        pkceMethod: 'S256',
        // The default (fragment) appends the OAuth parameters to our hash route and breaks routing.
        responseMode: 'query',
        checkLoginIframe: false,
        silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
      })
      .catch(() => false)
  }
  return initialisation
}

/** Keeps the access token valid; returns null when the viewer is not signed in. */
export async function currentToken(): Promise<string | null> {
  if (!keycloak.authenticated) return null
  try {
    await keycloak.updateToken(30)
  } catch {
    return null
  }
  return keycloak.token ?? null
}

export function realmRoles(): string[] {
  return keycloak.tokenParsed?.realm_access?.roles ?? []
}
