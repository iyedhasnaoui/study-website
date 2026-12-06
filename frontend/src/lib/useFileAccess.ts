import {useEffect, useState} from 'react'
import axios from 'axios'

import {apiClient} from './apiClient'

export interface FileAccess {
    /** Short-lived signed link for viewing. */
    url: string
    /** Signed link that saves the file; null when downloads are not offered. */
    downloadUrl: string | null
    expiresAt: string
}

const REFRESH_BEFORE_EXPIRY_MS = 60_000

/**
 * Asks the API for signed links to a file (needs an account) and renews them shortly before they expire.
 * Pass null, or enabled=false, to do nothing.
 */
export function useFileAccess(path: string | null, enabled = true) {
    const [access, setAccess] = useState<FileAccess | null>(null)
    const [error, setError] = useState<string | null>(null)

    useEffect(() => {
        if (!path || !enabled) return
        let cancelled = false
        let timer: number | undefined
        setAccess(null)
        setError(null)

        const load = () => {
            apiClient.get<FileAccess>(path)
                .then((response) => {
                    if (cancelled) return
                    setAccess(response.data)
                    const wait = Date.parse(response.data.expiresAt) - Date.now() - REFRESH_BEFORE_EXPIRY_MS
                    // No automatic retry on failure; only a successful load schedules the next renewal.
                    timer = window.setTimeout(load, Math.max(wait, 5_000))
                })
                .catch((reason) => {
                    if (cancelled) return
                    const status = axios.isAxiosError(reason) ? reason.response?.status : undefined
                    setError(status === 401 ? 'Sign in to view this file.'
                        : status === 404 ? 'This file is not available.'
                        : 'Unable to load this file.')
                })
        }
        load()
        return () => { cancelled = true; window.clearTimeout(timer) }
    }, [path, enabled])

    return {access, error}
}
