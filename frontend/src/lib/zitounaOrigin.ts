import type { ZitounaTab } from '../features/zitouna/ZitounaTabs'

/** Remembers which detail pages were opened from Discover or the admin queue, so that their back button returns there. */
const PREFIX = 'iac.zitouna.from-discover:'

// A forum attachment and a roadmap's edit and node pages share their parent's record.
const keyFor = (detailHash: string) => PREFIX + detailHash.replace(/^(#zitouna\/[a-z]+\/\d+).*$/, '$1')

export const rememberDiscoverOrigin = (detailHash: string) => window.sessionStorage.setItem(keyFor(detailHash), 'discover')

export const rememberAdminOrigin = (detailHash: string) => window.sessionStorage.setItem(keyFor(detailHash), 'admin')

/** Called on the other feeds, so an item reopened from there no longer leads back to Discover. */
export const forgetDiscoverOrigins = () => {
  Object.keys(window.sessionStorage)
    .filter((key) => key.startsWith(PREFIX))
    .forEach((key) => window.sessionStorage.removeItem(key))
}

export const getZitounaOrigin = (detailHash: string, ownTab: ZitounaTab): ZitounaTab => {
  const origin = window.sessionStorage.getItem(keyFor(detailHash))
  if (origin === 'admin') return 'admin'
  // Older entries stored '1' for Discover.
  return origin ? 'discover' : ownTab
}
