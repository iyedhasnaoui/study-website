import { render, screen } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'

import AttachmentViewerPage from '../features/forum/AttachmentViewerPage'
import MaterialViewer from '../features/zitouna/components/MaterialViewer'

const auth = vi.hoisted(() => ({ isReady: false, isAuthenticated: false }))
vi.mock('../auth/AuthContext', () => ({ useAuth: () => auth }))
const api = vi.hoisted(() => ({ getLearningMaterial: vi.fn(), getForumPostById: vi.fn(), getRepliesByPostId: vi.fn() }))
vi.mock('../features/zitouna/api', () => ({ getLearningMaterial: api.getLearningMaterial }))
vi.mock('../features/forum/api/forumApi', () => api)
vi.mock('react-pdf', () => ({ pdfjs: { GlobalWorkerOptions: {} }, Document: () => null, Page: () => null }))

beforeEach(() => {
  auth.isReady = false
  auth.isAuthenticated = false
  vi.clearAllMocks()
  api.getLearningMaterial.mockRejectedValue(new Error('material requested'))
  api.getForumPostById.mockRejectedValue(new Error('post requested'))
})

it.each([
  ['material', () => <MaterialViewer id={5} backLabel="Learning materials" onBack={vi.fn()} />, api.getLearningMaterial, 'material requested'],
  ['forum attachment', () => <AttachmentViewerPage postId={12} attachmentId={5} onBack={vi.fn()} />, api.getForumPostById, 'post requested'],
] as const)('the %s viewer waits for sign-in before loading', async (_name, viewer, request, message) => {
  const { rerender } = render(viewer())
  expect(request).not.toHaveBeenCalled()

  auth.isReady = true
  auth.isAuthenticated = true
  rerender(viewer())

  expect(await screen.findByText(message)).toBeInTheDocument()
  expect(request).toHaveBeenCalledTimes(1)
})
