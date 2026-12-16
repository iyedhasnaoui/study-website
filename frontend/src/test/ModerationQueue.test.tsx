import { render, screen, within, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { expect, it, vi } from 'vitest'
import { ZitounaPage } from '../features/zitouna/ZitounaPage'
import { apiClient } from '../lib/apiClient'

vi.mock('../auth/AuthContext', () => ({ useAuth: () => ({ session: { user: { id: 1, role: 'ADMIN', roles: ['ADMIN'] } }, role: 'ADMIN', isAdmin: true, canContribute: true }) }))
vi.mock('../features/roadmap/components/RoadmapPreview', () => ({ RoadmapPreview: () => <div data-testid="roadmap-preview" /> }))
vi.mock('../auth/keycloak', () => ({ keycloak: {}, currentToken: vi.fn().mockResolvedValue(null) }))

it('lists compact rows and submits the version of the forum revision reviewed from its review page', async () => {
  const queue = [
    { area: 'LEARNING_MATERIAL', id: 1, title: 'Local notes', authorUsername: 'Local author', status: 'PENDING', submittedAt: '2026-12-01T10:00:00',
      details: { description: 'Material description for review', type: 'PDF', tags: ['Geometry'], tagProblem: 'Pick an institution' } },
    { area: 'FORUM', id: 2, title: 'Proposed title', authorUsername: 'Contributor', status: 'NEEDS_FIXING', submittedAt: null,
      details: { reviewKind: 'Edited post awaiting approval', content: 'Proposed text', publishedContent: 'Public text', version: 5 } },
  ]
  vi.spyOn(apiClient, 'get').mockImplementation((url) => Promise.resolve({ data: url === '/api/admin/moderation' ? queue : [] }))
  const post = vi.spyOn(apiClient, 'post').mockResolvedValue({ data: undefined })
  window.history.replaceState(null, '', '/#zitouna')
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()}
    onRequireLogin={vi.fn()} /></QueryClientProvider>)
  await userEvent.click(screen.getByRole('button', { name: 'Admin queue' }))
  const material = await screen.findByRole('link', { name: /Local notes/ })
  expect(material).toHaveAttribute('href', '#zitouna/admin/LEARNING_MATERIAL/1')
  expect(within(material).getByText('Learning material')).toBeVisible()
  expect(within(material).getByText(/Local author · Submitted/)).toBeVisible()
  expect(within(material).getByText('#Geometry')).toBeVisible()
  expect(within(material).getByText(/Tag problem/)).toBeVisible()
  expect(screen.queryByText(/Material description for review/)).toBeNull()
  const forum = screen.getByRole('link', { name: /Proposed title/ })
  expect(within(forum).getByText('Edit')).toBeVisible()
  expect(within(forum).getByText('Needs fixing')).toBeVisible()
  expect(screen.queryByText(/Proposed text/)).toBeNull()
  expect(screen.queryByRole('button', { name: 'Accept' })).toBeNull()

  await userEvent.click(forum)
  expect(await screen.findByRole('heading', { name: 'Proposed title', level: 2 })).toBeVisible()
  // The edit is shown as a diff against the published content.
  expect(await screen.findByText('Proposed', { selector: 'ins' })).toBeVisible()
  expect(screen.getByText('Public', { selector: 'del' })).toBeVisible()
  expect(screen.getByRole('region', { name: 'Content, changed' })).toHaveTextContent(/text$/)
  await userEvent.click(screen.getByRole('button', { name: 'Accept' }))
  await waitFor(() => expect(post).toHaveBeenCalledWith('/api/admin/moderation/FORUM/2/approve', { note: '', version: 5 }))
})

it('requires a note to send content back for fixing and sends the note with a rejection', async () => {
  const item = { area: 'ROADMAP', id: 7, title: 'Rough map', authorId: 2, authorUsername: 'b', status: 'PENDING', details: { version: 1 } }
  vi.spyOn(apiClient, 'get').mockImplementation(url => Promise.resolve({
    data: url === '/api/admin/moderation' ? [item]
      : url === '/api/roadmaps/7/graph' ? { roadmapId: 7, title: 'Rough map', nodes: [], edges: [], advisories: [] } : [],
  }))
  const post = vi.spyOn(apiClient, 'post').mockResolvedValue({ data: undefined })
  window.history.replaceState(null, '', '/#zitouna/admin/ROADMAP/7')
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} /></QueryClientProvider>)
  const note = await screen.findByRole('textbox', { name: 'Note to the author' })
  await userEvent.click(screen.getByRole('button', { name: 'Needs fixing' }))
  expect(post).not.toHaveBeenCalled()
  expect(note).toHaveFocus()
  expect(note).toHaveAttribute('aria-invalid', 'true')
  expect(screen.getByText(/Write what the author needs to fix/)).toBeVisible()
  await userEvent.type(note, '  Add a root node.  ')
  await userEvent.click(screen.getByRole('button', { name: 'Needs fixing' }))
  await waitFor(() => expect(post).toHaveBeenCalledWith('/api/admin/moderation/ROADMAP/7/needs-fixing', { note: 'Add a root node.', version: 1 }))
})

it('rejects without a note', async () => {
  const item = { area: 'FORUM', id: 8, title: 'Spam', authorId: 2, authorUsername: 'b', status: 'PENDING', details: { version: 2 } }
  vi.spyOn(apiClient, 'get').mockImplementation(url => Promise.resolve({ data: url === '/api/admin/moderation' ? [item] : [] }))
  const post = vi.spyOn(apiClient, 'post').mockResolvedValue({ data: undefined })
  window.history.replaceState(null, '', '/#zitouna/admin/FORUM/8')
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} /></QueryClientProvider>)
  await userEvent.click(await screen.findByRole('button', { name: 'Reject' }))
  await waitFor(() => expect(post).toHaveBeenCalledWith('/api/admin/moderation/FORUM/8/reject', { note: '', version: 2 }))
})

it('filters the queue by text, tag and post type, independently of the other tabs', async () => {
  const item = { area: 'ROADMAP', id: 1, title: 'Queued roadmap', authorUsername: 'a', submittedAt: null, details: {} }
  const topic = { id: 3, name: 'Calculus', field: 'TOPIC', parentId: null, status: 'APPROVED', aliases: [] }
  const get = vi.spyOn(apiClient, 'get').mockImplementation((url) => Promise.resolve({
    data: url === '/api/admin/moderation' ? [item] : url === '/api/tags' ? [topic] : [],
  }))
  const queueParams = () => get.mock.calls.filter(([url]) => url === '/api/admin/moderation').map(([, config]) => config?.params)
  window.history.replaceState(null, '', '/#zitouna')
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} /></QueryClientProvider>)

  await userEvent.type(screen.getByRole('textbox', { name: 'Search titles and descriptions' }), 'browsing{Enter}')
  await userEvent.click(screen.getByRole('button', { name: 'Admin queue' }))
  expect(await screen.findByText('Queued roadmap')).toBeVisible()
  const search = screen.getByRole('textbox', { name: 'Search titles and descriptions' })
  expect(search).toHaveValue('')
  expect(queueParams().at(-1)).toEqual({ areas: 'FORUM,ROADMAP,LEARNING_MATERIAL,VOUCH', page: 0, size: 10 })

  await userEvent.type(search, 'limits{Enter}')
  await userEvent.click(screen.getByRole('button', { name: 'Filter' }))
  await userEvent.click(screen.getByRole('combobox', { name: 'Topic search' }))
  await userEvent.click(await screen.findByRole('option', { name: '#Calculus' }))
  await userEvent.click(screen.getByRole('checkbox', { name: 'Forum post' }))
  await waitFor(() => expect(queueParams().at(-1)).toEqual(
    { q: 'limits', tagIds: '3', areas: 'ROADMAP,LEARNING_MATERIAL,VOUCH', page: 0, size: 10 }))

  await userEvent.click(screen.getByRole('checkbox', { name: 'Roadmap' }))
  await userEvent.click(screen.getByRole('checkbox', { name: 'Vouch' }))
  const requests = queueParams().length
  await userEvent.click(screen.getByRole('checkbox', { name: 'Learning material' }))
  expect(await screen.findByText('No content matches these filters.')).toBeVisible()
  expect(screen.queryByText('Queued roadmap')).toBeNull()
  expect(queueParams()).toHaveLength(requests)

  await userEvent.click(screen.getByRole('button', { name: 'Clear filters' }))
  expect(await screen.findByText('Queued roadmap')).toBeVisible()
  expect(screen.getByRole('checkbox', { name: 'Forum post' })).toBeChecked()
  expect(queueParams().at(-1)).toEqual({ areas: 'FORUM,ROADMAP,LEARNING_MATERIAL,VOUCH', page: 0, size: 10 })
})

it('paginates the queue and steps back a page when the last item on the last page is moderated', async () => {
  const item = (id: number) => ({ area: 'ROADMAP', id, title: `Item ${id}`, authorUsername: 'a', submittedAt: null, details: {} })
  let removed = false
  const get = vi.spyOn(apiClient, 'get').mockImplementation((url, config) => {
    if (url.endsWith('/graph')) return Promise.resolve({ data: { title: 'Item', nodes: [], edges: [], advisories: [] } })
    if (url !== '/api/admin/moderation') return Promise.resolve({ data: [] })
    const page = (config?.params as { page: number }).page
    if (!removed) {
      return Promise.resolve({ data: page === 0
        ? { content: [item(1)], page: 0, size: 10, total: 11, totalPages: 2 }
        : { content: [item(11)], page: 1, size: 10, total: 11, totalPages: 2 } })
    }
    return Promise.resolve({ data: page === 0
      ? { content: [item(1)], page: 0, size: 10, total: 10, totalPages: 1 }
      : { content: [], page: 1, size: 10, total: 10, totalPages: 1 } })
  })
  vi.spyOn(apiClient, 'post').mockImplementation(() => { removed = true; return Promise.resolve({ data: undefined }) })
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} /></QueryClientProvider>)
  await userEvent.click(screen.getByRole('button', { name: 'Admin queue' }))
  expect(await screen.findByText('Item 1')).toBeVisible()
  expect(screen.getAllByRole('navigation', { name: 'Pagination' })).toHaveLength(1)
  await userEvent.click(screen.getByRole('button', { name: 'Next ›' }))
  await userEvent.click(await screen.findByRole('link', { name: /Item 11/ }))
  await userEvent.click(await screen.findByRole('button', { name: 'Accept' }))
  expect(await screen.findByText('Item 1')).toBeVisible()
  expect(screen.queryByRole('navigation', { name: 'Pagination' })).toBeNull()
  expect(get).toHaveBeenCalledWith('/api/admin/moderation', { params: { areas: 'FORUM,ROADMAP,LEARNING_MATERIAL,VOUCH', page: 1, size: 10 } })
})

it('opens a full review by area and id and returns to the filtered queue', async () => {
  const content = 'Detailed submission. '.repeat(22) + 'Final paragraph.'
  const item = { area: 'FORUM', id: 42, title: 'Review me', authorUsername: 'writer', details: { content, version: 3 } }
  const get = vi.spyOn(apiClient, 'get').mockImplementation(url => Promise.resolve({
    data: url === '/api/admin/moderation' ? [item] : [],
  }))
  window.history.replaceState(null, '', '/#zitouna/admin')
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} /></QueryClientProvider>)
  const link = await screen.findByRole('link', { name: /Review me/ })
  expect(link).toHaveAttribute('href', '#zitouna/admin/FORUM/42')
  expect(screen.queryByText(/Final paragraph/)).toBeNull()
  await userEvent.click(link)
  expect(await screen.findByText(/Final paragraph/)).toBeVisible()
  expect(screen.getByRole('button', { name: 'Accept' })).toBeVisible()
  expect(get).toHaveBeenCalledWith('/api/admin/moderation', expect.objectContaining({
    params: expect.objectContaining({ itemId: 42, areas: 'FORUM' }),
  }))
  await userEvent.click(screen.getByRole('button', { name: '← Admin queue' }))
  expect(await screen.findByRole('link', { name: /Review me/ })).toBeVisible()
})

it('keeps own submissions visible and editable but reserves decisions for another admin', async () => {
  const own = {area: 'FORUM', id: 43, title: 'My post', authorId: 1, status: 'PENDING', details: {version: 2}}
  const revision = {area: 'ROADMAP', id: 44, title: 'My edit', authorId: 8, status: 'PENDING',
    details: {version: 4, reviewKind: 'Edited roadmap awaiting approval', revisionSubmittedById: 1}}
  const other = {area: 'LEARNING_MATERIAL', id: 45, title: 'Other notes', authorId: 2, status: 'PENDING', details: {}}
  vi.spyOn(apiClient, 'get').mockImplementation(url => Promise.resolve({
    data: url === '/api/admin/moderation' ? [own, revision, other]
      : url === '/api/roadmaps/44/graph' ? { roadmapId: 44, title: 'My edit', nodes: [], edges: [], advisories: [] } : [],
  }))
  const post = vi.spyOn(apiClient, 'post').mockResolvedValue({ data: undefined })
  const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
  window.history.replaceState(null, '', '/#zitouna/admin')
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} /></QueryClientProvider>)

  await userEvent.click(await screen.findByRole('link', {name: /My post/}))
  await screen.findByRole('heading', {name: 'My post', level: 2})
  expect(screen.getByText(/Another administrator must review/)).toBeVisible()
  expect(screen.getByRole('button', {name: 'Edit'})).toBeVisible()
  expect(screen.queryByRole('button', {name: /Accept|Reject|Needs fixing/})).toBeNull()
  expect(screen.queryByRole('textbox', {name: 'Note to the author'})).toBeNull()
  await userEvent.click(screen.getByRole('button', {name: 'Withdraw submission'}))
  expect(post).not.toHaveBeenCalled()

  await userEvent.click(screen.getByRole('button', {name: '← Admin queue'}))
  await userEvent.click(await screen.findByRole('link', {name: /Other notes/}))
  expect(await screen.findByRole('button', {name: 'Accept'})).toBeVisible()
  expect(screen.queryByRole('button', {name: /Withdraw/})).toBeNull()

  await userEvent.click(screen.getByRole('button', {name: '← Admin queue'}))
  await userEvent.click(await screen.findByRole('link', {name: /My edit/}))
  await screen.findByRole('heading', {name: 'My edit', level: 2})
  expect(screen.queryByRole('button', {name: /Accept|Reject|Needs fixing/})).toBeNull()
  await userEvent.click(screen.getByRole('button', {name: 'Withdraw changes'}))
  expect(confirm).toHaveBeenLastCalledWith(expect.stringContaining('published version'))
  expect(post).toHaveBeenCalledWith('/api/admin/moderation/ROADMAP/44/withdraw', {note: '', version: 4})
  await screen.findByRole('link', {name: /My post/})
  confirm.mockRestore()
})

it('opens the edit form on the review page and returns to the details after saving', async () => {
  const item = {area: 'ROADMAP', id: 46, title: 'Draft map', authorId: 2, status: 'PENDING',
    details: {version: 1, description: 'Old text', tagItems: [{id: 3, name: 'Calculus', field: 'TOPIC', status: 'APPROVED'}]}}
  vi.spyOn(apiClient, 'get').mockImplementation(url => Promise.resolve({
    data: url === '/api/admin/moderation' ? [item]
      : url === '/api/roadmaps/46/graph' ? { roadmapId: 46, title: 'Draft map', nodes: [], edges: [], advisories: [] } : [],
  }))
  const put = vi.spyOn(apiClient, 'put').mockResolvedValue({ data: undefined })
  window.history.replaceState(null, '', '/#zitouna/admin/ROADMAP/46')
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} /></QueryClientProvider>)
  await userEvent.click(await screen.findByRole('button', {name: 'Edit'}))
  const title = screen.getByRole('textbox', {name: 'Title'})
  await userEvent.clear(title)
  await userEvent.type(title, 'Better map')
  await userEvent.click(screen.getByRole('button', {name: 'Save changes'}))
  await waitFor(() => expect(put).toHaveBeenCalledWith('/api/admin/moderation/ROADMAP/46', expect.objectContaining({title: 'Better map'})))
  expect(await screen.findByText(/Old text/)).toBeVisible()
  expect(screen.queryByRole('button', {name: 'Save changes'})).toBeNull()
})

it('links a queued roadmap to its page and shows its graph on the full review', async () => {
  const item = { area: 'ROADMAP', id: 9, title: 'Pending map', authorUsername: 'a', details: { description: 'Plan.' } }
  vi.spyOn(apiClient, 'get').mockImplementation(url => Promise.resolve({
    data: url === '/api/admin/moderation' ? [item]
      : url === '/api/roadmaps/9/graph' ? { roadmapId: 9, title: 'Pending map', nodes: [], edges: [], advisories: [] } : [],
  }))
  window.sessionStorage.clear()
  window.history.replaceState(null, '', '/#zitouna/admin/ROADMAP/9')
  render(<QueryClientProvider client={new QueryClient()}><ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} /></QueryClientProvider>)
  const open = await screen.findByRole('link', { name: /Open roadmap/ })
  expect(open).toHaveAttribute('href', '#zitouna/roadmaps/9')
  expect(await screen.findByTestId('roadmap-preview')).toBeVisible()
  open.addEventListener('click', e => e.preventDefault())
  await userEvent.click(open)
  expect(window.sessionStorage.getItem('iac.zitouna.from-discover:#zitouna/roadmaps/9')).toBe('admin')
})
