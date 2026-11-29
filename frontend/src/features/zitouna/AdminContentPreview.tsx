import { useState } from 'react'
import { apiClient, getApiErrorMessage } from '../../lib/apiClient'
import type { ModerationQueueItem } from './types'

interface Preview {
  title: string
  content: string | null
  steps: { id: number; parentId: number | null; title: string; content: string | null; orderIndex: number | null }[]
  files: { filename: string; contentUrl: string }[]
}

export function AdminContentPreview({ item }: { item: ModerationQueueItem }) {
  const [preview, setPreview] = useState<Preview | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  async function load() {
    setBusy(true); setError(null)
    try { setPreview((await apiClient.get<Preview>(`/api/admin/previews/${item.area}/${item.id}`)).data) }
    catch (failure) { setError(getApiErrorMessage(failure, 'Unable to load preview.')) }
    finally { setBusy(false) }
  }
  async function download(file: Preview['files'][number]) {
    setBusy(true); setError(null)
    try {
      const response = await apiClient.get<Blob>(file.contentUrl, { responseType: 'blob' })
      const url = URL.createObjectURL(new Blob([response.data], { type: 'application/octet-stream' }))
      const link = document.createElement('a'); link.href = url; link.download = file.filename || 'review-file'
      document.body.appendChild(link); link.click(); link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 60000)
    } catch (failure) { setError(getApiErrorMessage(failure, 'Unable to download review file.')) }
    finally { setBusy(false) }
  }
  return <div>
    <button type="button" disabled={busy} onClick={() => void load()}>{busy ? 'Loading...' : preview ? 'Refresh preview' : 'Review full content'}</button>
    {error ? <p role="alert">{error}</p> : null}
    {preview ? <div>
      <p style={{ whiteSpace: 'pre-wrap' }}>{preview.content}</p>
      {preview.steps.map(step => <section key={step.id}>
        <h5>{step.title}</h5>
        <small>Step {step.id}{step.parentId !== null ? ` - parent step ${step.parentId}` : ''}</small>
        <p style={{ whiteSpace: 'pre-wrap' }}>{step.content}</p>
      </section>)}
      {preview.files.map(file => <button key={file.contentUrl} type="button" disabled={busy} onClick={() => void download(file)}>Download for review: {file.filename}</button>)}
    </div> : null}
  </div>
}
