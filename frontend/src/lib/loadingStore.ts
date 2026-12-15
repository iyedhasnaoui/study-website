import { useSyncExternalStore } from 'react'

let pending = 0
const listeners = new Set<() => void>()

function emit() {
  listeners.forEach((listener) => listener())
}

/** Called by the apiClient interceptors: one begin per request, exactly one end when it settles. */
export function beginRequest() {
  pending += 1
  emit()
}

export function endRequest() {
  pending = Math.max(0, pending - 1)
  emit()
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

/** True while at least one counted API request is in flight. */
export function useIsLoading(): boolean {
  return useSyncExternalStore(subscribe, () => pending > 0, () => false)
}
