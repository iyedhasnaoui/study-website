import {useEffect, useState} from 'react'

import {apiClient, getApiErrorMessage} from './apiClient'

/**
 * Fetches a file with the bearer token (never in a URL) and exposes it as a temporary blob URL, revoked on cleanup.
 * For files that anonymous URLs cannot serve: unapproved materials and admin review files.
 */
export function useBlobUrl(path: string | null | undefined, enabled: boolean, mimeType = 'application/pdf') {
    const [url, setUrl] = useState<string | null>(null)
    const [error, setError] = useState<string | null>(null)

    useEffect(() => {
        if (!path || !enabled) return
        let cancelled = false
        let objectUrl: string | null = null
        setUrl(null)
        setError(null)
        apiClient.get<Blob>(path, {responseType: 'blob'})
            .then((response) => {
                objectUrl = URL.createObjectURL(new Blob([response.data], {type: mimeType}))
                if (cancelled) URL.revokeObjectURL(objectUrl)
                else setUrl(objectUrl)
            })
            .catch((reason) => { if (!cancelled) setError(getApiErrorMessage(reason, 'Unable to load this file.')) })
        return () => { cancelled = true; if (objectUrl) URL.revokeObjectURL(objectUrl) }
    }, [path, enabled, mimeType])

    return {url, error}
}
