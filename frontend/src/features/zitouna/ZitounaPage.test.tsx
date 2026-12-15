import {useEffect} from 'react'
import {act, fireEvent, render, screen, waitFor, within} from '@testing-library/react'
import {beforeEach, expect, it, vi} from 'vitest'
import {ZitounaPage} from './ZitounaPage'
import {apiClient} from '../../lib/apiClient'

const apiMocks = vi.hoisted(() => ({
    createTagType: vi.fn(),
    createTag: vi.fn(),
    createFaq: vi.fn(),
    updateFaq: vi.fn(),
    deleteFaq: vi.fn(),
    decideTag: vi.fn(),
    deleteLearningMaterial: vi.fn(),
    getFaq: vi.fn(),
    getLearningMaterials: vi.fn(),
    getLearningMaterial: vi.fn(),
    getModerationQueue: vi.fn(),
    getTagProposals: vi.fn(),
    getTags: vi.fn(),
    getApprovedRoadmapTitles: vi.fn().mockResolvedValue([{id: 1, title: 'Math basics'}]),
    getTagTypes: vi.fn(),
    getZitounaFeed: vi.fn(),
    moderate: vi.fn(),
    notifyTagsUpdated: vi.fn(),
    submitLearningMaterial: vi.fn(),
}))

vi.mock('./api', () => ({...apiMocks, TAGS_UPDATED_EVENT: 'zitouna-tags-updated'}))
const authState = vi.hoisted(() => ({session: null as unknown, isAdmin: false, isReady: true, isAuthenticated: true, canContribute: false}))
vi.mock('../../auth/AuthContext', () => ({useAuth: () => authState}))
vi.mock('../forum/components/PostFeed', () => ({
    PostFeed: ({reloadKey, query, tagIds, page, onTotalPages}: {reloadKey?: number; query?: string; tagIds?: number[]; page?: number; onTotalPages?: (totalPages: number) => void}) => (
        <>
            <div data-testid="forum-filters">{JSON.stringify({query, tagIds})}</div>
            <div data-testid="forum-page">{page}</div>
            <div data-testid="forum-reload-key">{reloadKey}</div>
            <button type="button" onClick={() => onTotalPages?.(3)}>Load forum pages</button>
        </>
    ),
}))
vi.mock('../roadmap/RoadmapFeedPage', () => ({
    RoadmapFeedPage: ({sharedFilters, page, onTotalPages}: {sharedFilters?: {query?: string; tagIds: number[]}; page?: number; onTotalPages?: (totalPages: number) => void}) => (
        <>
            <div data-testid="roadmap-filters">{JSON.stringify(sharedFilters)}</div>
            <div data-testid="roadmap-page">{page}</div>
            <button type="button" onClick={() => onTotalPages?.(3)}>Load roadmap pages</button>
        </>
    ),
}))

const viewerProps = vi.hoisted(() => ({document: null as null | Record<string, unknown>, page: null as null | Record<string, unknown>}))
vi.mock('react-pdf', () => ({
    pdfjs: {GlobalWorkerOptions: {}},
    Document: (props: Record<string, unknown> & {children?: React.ReactNode, onLoadSuccess?: (pdf: {numPages: number}) => void}) => {
        viewerProps.document = props
        useEffect(() => { props.onLoadSuccess?.({numPages: 3}) }, [])
        return <div data-testid="pdf-document">{props.children}</div>
    },
    Page: (props: Record<string, unknown>) => { viewerProps.page = props; return <div data-testid="pdf-page" /> },
}))

const tags = [
    {id: 1, name: 'North University', field: 'INSTITUTION', type: 'University', parentId: null, parentName: null, status: 'APPROVED', aliases: [], decisionReason: null},
    {id: 2, name: 'Computer Science', field: 'PROGRAM', type: 'Program', parentId: null, parentName: null, status: 'APPROVED', aliases: [], decisionReason: null},
    {id: 3, name: 'Calculus', field: 'TOPIC', type: 'Topic', parentId: null, parentName: null, status: 'APPROVED', aliases: [], decisionReason: null},
    {id: 4, name: 'Limits', field: 'SUBTOPIC', type: 'Subtopic', parentId: 3, parentName: 'Calculus', status: 'APPROVED', aliases: [], decisionReason: null},
]

beforeEach(() => {
    vi.clearAllMocks()
    authState.session = null
    authState.canContribute = false
    window.history.replaceState(null, '', '/#zitouna')
    apiMocks.getTags.mockResolvedValue(tags)
    apiMocks.getTagTypes.mockResolvedValue([])
    apiMocks.getApprovedRoadmapTitles.mockResolvedValue([{id: 1, title: 'Math basics'}])
    apiMocks.getZitounaFeed.mockResolvedValue([])
    apiMocks.getLearningMaterials.mockResolvedValue([])
    apiMocks.getFaq.mockResolvedValue([])
})

it('shares search and field-specific tag filters across Zitouna content tabs', async () => {
    const {container} = render(
        <ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>,
    )

    expect(container.querySelector('.zitouna-tabs')?.compareDocumentPosition(container.querySelector('.zitouna-global-filters')!))
        .toBe(Node.DOCUMENT_POSITION_FOLLOWING)

    fireEvent.click(screen.getByRole('button', {name: 'Filter'}))
    const topicSearch = screen.getByRole('combobox', {name: 'Topic search'})
    fireEvent.focus(topicSearch)
    fireEvent.click(await screen.findByRole('option', {name: '#Calculus'}))

    const search = screen.getByRole('textbox', {name: 'Search titles and descriptions'})
    fireEvent.change(search, {target: {value: 'limits'}})
    fireEvent.click(screen.getByRole('button', {name: 'Search'}))

    const navigation = within(screen.getByRole('navigation', {name: 'Zitouna sections'}))

    await waitFor(() => expect(apiMocks.getZitounaFeed).toHaveBeenLastCalledWith(
        expect.objectContaining({query: 'limits', tagIds: [3]}),
    ))

    fireEvent.click(navigation.getByRole('button', {name: 'Learning materials'}))
    await waitFor(() => expect(apiMocks.getLearningMaterials).toHaveBeenLastCalledWith(
        expect.objectContaining({query: 'limits', tagIds: [3]}),
    ))

    fireEvent.click(navigation.getByRole('button', {name: 'FAQ'}))
    await waitFor(() => expect(apiMocks.getFaq).toHaveBeenLastCalledWith(
        expect.objectContaining({query: 'limits', tagIds: [3]}),
    ))

    fireEvent.click(navigation.getByRole('button', {name: 'Forum'}))
    expect(screen.getByTestId('forum-filters')).toHaveTextContent('{"query":"limits","tagIds":[3]}')

    fireEvent.click(navigation.getByRole('button', {name: 'Roadmaps'}))
    expect(screen.getByTestId('roadmap-filters')).toHaveTextContent('{"query":"limits","tagIds":[3]}')

    fireEvent.click(screen.getByRole('button', {name: 'Clear filters'}))
    expect(screen.getByRole('textbox', {name: 'Search titles and descriptions'})).toHaveValue('')
    expect(screen.getByTestId('roadmap-filters')).toHaveTextContent('{"tagIds":[]}')
})

it('toggles the tag filter fields while keeping the selection applied', async () => {
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    const toggle = screen.getByRole('button', {name: 'Filter'})
    const names = ['Institution search', 'Program / position search', 'Topic search', 'Subtopic search']

    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    for (const name of names) expect(screen.queryByRole('combobox', {name})).not.toBeInTheDocument()

    fireEvent.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    for (const name of names) expect(screen.getByRole('combobox', {name})).toBeInTheDocument()

    fireEvent.focus(screen.getByRole('combobox', {name: 'Topic search'}))
    fireEvent.click(await screen.findByRole('option', {name: '#Calculus'}))
    fireEvent.click(toggle)

    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(toggle).toHaveTextContent('Filter (1)')
    for (const name of names) expect(screen.queryByRole('combobox', {name})).not.toBeInTheDocument()
    await waitFor(() => expect(apiMocks.getZitounaFeed).toHaveBeenLastCalledWith(
        expect.objectContaining({tagIds: [3]}),
    ))
})

it('records Zitouna tab navigation in the URL and uses the roadmap feed directly', async () => {
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    const navigation = within(screen.getByRole('navigation', {name: 'Zitouna sections'}))

    fireEvent.click(navigation.getByRole('button', {name: 'FAQ'}))
    expect(window.location.hash).toBe('#zitouna/faq')

    fireEvent.click(navigation.getByRole('button', {name: 'Roadmaps'}))
    expect(window.location.hash).toBe('#zitouna/roadmaps')
    expect(screen.getByTestId('roadmap-filters')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', {name: 'Load roadmap pages'}))
    fireEvent.click(within(screen.getByRole('navigation', {name: 'Pagination'})).getByRole('button', {name: '2'}))
    expect(screen.getByTestId('roadmap-page')).toHaveTextContent('1')

    fireEvent.click(navigation.getByRole('button', {name: 'Forum'}))
    expect(window.location.hash).toBe('#zitouna/forum')
    fireEvent.click(screen.getByRole('button', {name: 'Load forum pages'}))
    fireEvent.click(within(screen.getByRole('navigation', {name: 'Pagination'})).getByRole('button', {name: '2'}))
    expect(screen.getByTestId('forum-page')).toHaveTextContent('1')
})

it('opens forum and roadmap resources from Discover through their existing routes', async () => {
    const onOpenPost = vi.fn()
    apiMocks.getZitounaFeed.mockResolvedValue([
        {
            area: 'FORUM',
            id: 7,
            title: 'Forum question',
            excerpt: 'A discussion',
            authorId: null,
            authorUsername: null,
            updatedAt: null,
            moderationStatus: 'APPROVED',
            tags: [],
        },
        {
            area: 'ROADMAP',
            id: 9,
            title: 'Study roadmap',
            excerpt: 'A learning path',
            authorId: null,
            authorUsername: null,
            updatedAt: null,
            moderationStatus: 'APPROVED',
            tags: [{id: 3, name: 'Algebra'}],
        },
    ])

    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()} onOpenPost={onOpenPost}/>)

    fireEvent.click(await screen.findByRole('button', {name: 'Forum question'}))
    expect(onOpenPost).toHaveBeenCalledTimes(1)
    expect(onOpenPost).toHaveBeenCalledWith(7)

    const hashBefore = window.location.hash
    fireEvent.click(screen.getByText('#Algebra'))
    expect(window.location.hash).toBe(hashBefore)

    fireEvent.click(screen.getByText('A learning path'))
    expect(window.location.hash).toBe('#zitouna/roadmaps/9')
})

it('opens an FAQ resource from Discover through its tab history entry', async () => {
    apiMocks.getZitounaFeed.mockResolvedValue([{
        area: 'FAQ',
        id: 8,
        title: 'How do I start?',
        excerpt: 'A quick answer',
        authorId: null,
        authorUsername: null,
        updatedAt: null,
        moderationStatus: 'APPROVED',
        tags: [],
    }])

    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    fireEvent.click(await screen.findByRole('button', {name: 'How do I start?'}))

    expect(window.location.hash).toBe('#zitouna/faq')
    expect(screen.getByRole('heading', {name: 'Frequently asked questions'})).toBeInTheDocument()

    await act(async () => {
        window.history.back()
        await new Promise((resolve) => window.setTimeout(resolve, 0))
    })

    await waitFor(() => expect(window.location.hash).toBe('#zitouna'))
    expect(within(screen.getByRole('navigation', {name: 'Zitouna sections'}))
        .getByRole('button', {name: 'Discover'})).toHaveClass('is-active')
})

const material = (overrides = {}) => ({
    id: 1, title: 'Calculus notes', description: 'Notes', type: 'PDF', originalFilename: 'a.pdf', contentType: 'application/pdf',
    sizeBytes: 1, gradeNote: null, solutionApproach: null, methodUsed: null, roadmapFollowed: null, authorId: 1,
    authorUsername: 'sam', moderationStatus: 'APPROVED', moderationNote: null, tags: [], thumbnailUrl: null,
    createdAt: null, updatedAt: null, ...overrides,
})

it('paginates learning materials from page 1 with a single set of controls', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials')
    apiMocks.getLearningMaterials.mockResolvedValue({content: [material()], page: 0, size: 10, total: 25, totalPages: 3})
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    await screen.findByText('Calculus notes')
    expect(apiMocks.getLearningMaterials).toHaveBeenCalledWith(expect.objectContaining({page: 0, size: 10}))
    expect(screen.getAllByRole('navigation', {name: 'Pagination'})).toHaveLength(1)

    fireEvent.click(screen.getByRole('button', {name: '3'}))
    await waitFor(() => expect(apiMocks.getLearningMaterials).toHaveBeenLastCalledWith(expect.objectContaining({page: 2})))
})

it('shows optional fields as compact chips only when they have a value', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials')
    apiMocks.getLearningMaterials.mockResolvedValue([
        material({id: 1, title: 'Full', gradeNote: '1.7', solutionApproach: 'Induction', methodUsed: 'Flashcards', roadmapFollowed: 'Math basics'}),
        material({id: 2, title: 'Bare'}),
    ])
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    await screen.findByText('Full')
    expect(screen.getByText('★ 1.7')).toBeInTheDocument()
    expect(screen.getByLabelText('Method used: Flashcards')).toBeInTheDocument()
    expect(screen.getByLabelText('Roadmap followed: Math basics')).toBeInTheDocument()
    expect(screen.getAllByLabelText(/^Grade:/)).toHaveLength(1)
})

it('shows the thumbnail when there is one and falls back to the placeholder if it fails to load', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials')
    apiMocks.getLearningMaterials.mockResolvedValue([
        material({id: 1, title: 'With thumbnail', thumbnailUrl: 'http://files.test/files/thumb/1?d=inline&exp=1&sig=a'}),
        material({id: 2, title: 'Without thumbnail'}),
    ])
    const {container} = render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    await screen.findByText('With thumbnail')
    const images = container.querySelectorAll('img.material-card__image')
    expect(images).toHaveLength(1)
    expect(images[0]).toHaveAttribute('src', 'http://files.test/files/thumb/1?d=inline&exp=1&sig=a')
    expect(images[0]).toHaveAttribute('alt', '')

    fireEvent.error(images[0])
    expect(container.querySelectorAll('img.material-card__image')).toHaveLength(0)
})

it('shows at most three tags with a +N overflow and keeps the card link keyboard reachable', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials')
    const tags = [1, 2, 3, 4, 5].map((id) => ({id, name: `t${id}`}))
    apiMocks.getLearningMaterials.mockResolvedValue([material({tags})])
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    const link = await screen.findByRole('link', {name: 'Calculus notes'})
    expect(link).toHaveAttribute('href', '#zitouna/materials/1')
    expect(screen.getByText('#t3')).toBeInTheDocument()
    expect(screen.queryByText('#t4')).not.toBeInTheDocument()
    expect(screen.getByText('+2')).toBeInTheDocument()
})

it('lets the author open a pending material in the viewer', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials')
    apiMocks.getLearningMaterials.mockResolvedValue([material({moderationStatus: 'PENDING'})])
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    await screen.findByText('Awaiting admin approval')
    expect(screen.getByRole('link', {name: 'Calculus notes'})).toHaveAttribute('href', '#zitouna/materials/1')
})

it.each([
    ['0.9', false], ['1.0', true], ['1', true], ['2.5', true], ['4.0', true], ['4.1', false], ['abc', false], ['', true], ['2.55', false],
])('validates grade %j (valid: %s)', async (grade, valid) => {
    authState.session = {user: {}}
    authState.canContribute = true
    window.history.replaceState(null, '', '/#zitouna/materials')
    apiMocks.submitLearningMaterial.mockResolvedValue(material())
    const {container} = render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    await waitFor(() => expect(apiMocks.getLearningMaterials).toHaveBeenCalled())

    fireEvent.click(screen.getByRole('button', {name: 'Upload material'}))
    expect(window.location.hash).toBe('#zitouna/materials/new')
    await screen.findByRole('heading', {name: 'Upload material'})
    fireEvent.change(container.querySelector('.material-form input[required]')!, {target: {value: 'T'}})
    fireEvent.change(screen.getByLabelText(/Your grade/), {target: {value: grade}})
    fireEvent.change(container.querySelector('input[type=file]')!, {target: {files: [new File(['x'], 'a.pdf', {type: 'application/pdf'})]}})
    fireEvent.submit(container.querySelector('form.material-form')!)

    if (valid) await waitFor(() => expect(apiMocks.submitLearningMaterial).toHaveBeenCalled())
    else {
        expect(await screen.findByText(/between 1\.0 and 4\.0/)).toBeInTheDocument()
        expect(apiMocks.submitLearningMaterial).not.toHaveBeenCalled()
    }
})

it('opens the upload form as its own page and returns to the tab after submitting', async () => {
    authState.session = {user: {}}
    authState.canContribute = true
    window.history.replaceState(null, '', '/#zitouna/materials/new')
    apiMocks.submitLearningMaterial.mockResolvedValue(material())
    const {container} = render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    expect(await screen.findByRole('button', {name: '← Learning materials'})).toBeInTheDocument()
    expect(screen.queryByRole('button', {name: 'Upload material'})).not.toBeInTheDocument()
    fireEvent.change(container.querySelector('.material-form input[required]')!, {target: {value: 'T'}})
    fireEvent.change(container.querySelector('input[type=file]')!, {target: {files: [new File(['x'], 'a.pdf', {type: 'application/pdf'})]}})
    fireEvent.submit(container.querySelector('form.material-form')!)

    await waitFor(() => expect(apiMocks.submitLearningMaterial).toHaveBeenCalled())
    expect(window.location.hash).toBe('#zitouna/materials')
    expect(await screen.findByText('Your learning material is in the admin approval queue.')).toBeInTheDocument()
})

it('shows the contributor note instead of the upload form to a signed-out visitor', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials/new')
    const {container} = render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    expect(await screen.findByRole('heading', {name: 'Upload material'})).toBeInTheDocument()
    expect(container.querySelector('form.material-form')).toBeNull()
})

const goToHash = (hash: string) => act(() => {
    window.history.replaceState(null, '', `/${hash}`)
    window.dispatchEvent(new HashChangeEvent('hashchange'))
})

it('reloads the forum feed when returning to it from the create post page', () => {
    window.history.replaceState(null, '', '/#zitouna/forum')
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    const before = Number(screen.getByTestId('forum-reload-key').textContent)

    goToHash('#zitouna/forum/new')
    goToHash('#zitouna/forum')

    expect(Number(screen.getByTestId('forum-reload-key').textContent)).toBeGreaterThan(before)
})

it('refetches the same Discover page when returning to it', async () => {
    window.history.replaceState(null, '', '/#zitouna/discover')
    apiMocks.getZitounaFeed.mockResolvedValue({content: [], totalPages: 3})
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    fireEvent.click(await screen.findByRole('button', {name: '2'}))
    await waitFor(() => expect(apiMocks.getZitounaFeed).toHaveBeenLastCalledWith(expect.objectContaining({page: 1})))
    const calls = apiMocks.getZitounaFeed.mock.calls.length

    goToHash('#zitouna/forum/42')
    goToHash('#zitouna/discover')

    await waitFor(() => expect(apiMocks.getZitounaFeed.mock.calls.length).toBeGreaterThan(calls))
    expect(apiMocks.getZitounaFeed).toHaveBeenLastCalledWith(expect.objectContaining({page: 1}))
})

it('fetches Discover only once when switching to its tab', async () => {
    window.history.replaceState(null, '', '/#zitouna/faq')
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    const hashChanged = new Promise((resolve) => window.addEventListener('hashchange', resolve, {once: true}))

    fireEvent.click(screen.getByRole('button', {name: 'Discover'}))
    await act(async () => { await hashChanged })

    expect(apiMocks.getZitounaFeed).toHaveBeenCalledTimes(1)
})

const access = (overrides = {}) => ({
    data: {url: 'http://files.test/files/material/7?d=inline&exp=1&sig=a', downloadUrl: 'http://files.test/files/material/7?d=attachment&exp=1&sig=b',
        expiresAt: new Date(Date.now() + 600_000).toISOString(), ...overrides},
})

it('opens the viewer route with a hardened pdf.js and the labeled details', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials/7')
    apiMocks.getLearningMaterial.mockResolvedValue(material({
        id: 7, title: 'Viewer notes', gradeNote: '1.3', methodUsed: 'Flashcards', tags: [{id: 1, name: 'calc'}],
    }))
    const get = vi.spyOn(apiClient, 'get').mockResolvedValue(access())
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    expect(await screen.findByText('Viewer notes')).toBeInTheDocument()
    expect(apiMocks.getLearningMaterial).toHaveBeenCalledWith(7)
    await screen.findByTestId('pdf-document')
    expect(get).toHaveBeenCalledWith('/api/learning-materials/7/file-access')
    expect(viewerProps.document).toMatchObject({file: 'http://files.test/files/material/7?d=inline&exp=1&sig=a', options: {enableXfa: false}, suspense: false})
    await waitFor(() => expect(screen.getAllByTestId('pdf-page')).toHaveLength(3))
    expect(viewerProps.page).toMatchObject({suspense: false, renderAnnotationLayer: false, renderTextLayer: true, renderForms: false})
    expect(screen.getByText('Page 1 of 3')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', {name: 'Zoom in'}))
    expect(screen.getByText('125%')).toBeInTheDocument()
    expect(screen.getByRole('button', {name: 'Download'})).toBeInTheDocument()
    expect(screen.getByText('Method used')).toBeInTheDocument()
    expect(screen.getByText('Flashcards')).toBeInTheDocument()
    expect(screen.getByText('#calc')).toBeInTheDocument()
    expect(screen.queryByRole('navigation', {name: 'Pagination'})).not.toBeInTheDocument()
    get.mockRestore()
})

it('offers no download while a material is unapproved', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials/8')
    apiMocks.getLearningMaterial.mockResolvedValue(material({id: 8, title: 'Pending notes', moderationStatus: 'PENDING'}))
    const get = vi.spyOn(apiClient, 'get').mockResolvedValue(access({downloadUrl: null}))
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    await screen.findByTestId('pdf-document')
    expect(screen.queryByRole('button', {name: 'Download'})).not.toBeInTheDocument()
    get.mockRestore()
})

it('asks anonymous visitors to sign in instead of showing the file', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials/9')
    apiMocks.getLearningMaterial.mockResolvedValue(material({id: 9, title: 'Members only'}))
    const get = vi.spyOn(apiClient, 'get').mockRejectedValue(Object.assign(new Error('401'), {isAxiosError: true, response: {status: 401}}))
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    expect(await screen.findByText('Sign in to view this file.')).toBeInTheDocument()
    expect(screen.queryByTestId('pdf-document')).not.toBeInTheDocument()
    get.mockRestore()
})

it('opens a learning material from Discover in the viewer instead of the file', async () => {
    const open = vi.spyOn(window, 'open')
    apiMocks.getZitounaFeed.mockResolvedValue([{
        area: 'LEARNING_MATERIAL', id: 52, title: 'Discover notes', excerpt: 'A document', authorId: null, authorUsername: null,
        updatedAt: null, moderationStatus: 'APPROVED', tags: [], contentUrl: '/api/learning-materials/52/content',
    }])
    apiMocks.getLearningMaterial.mockResolvedValue(material({id: 52, title: 'Discover notes'}))
    const get = vi.spyOn(apiClient, 'get').mockResolvedValue(access())
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    fireEvent.click(await screen.findByRole('button', {name: 'Discover notes'}))

    await waitFor(() => expect(window.location.hash).toBe('#zitouna/materials/52'))
    expect(open).not.toHaveBeenCalled()
    expect(await screen.findByTestId('pdf-document')).toBeInTheDocument()
    open.mockRestore()
    get.mockRestore()
})

it('collapses the hero outside Discover, compacts the search card there, and shows neither over a material', async () => {
    const {container} = render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    const hero = () => container.querySelector('.zitouna-hero-collapse')
    expect(hero()).not.toHaveClass('is-collapsed')
    expect(hero()).not.toHaveAttribute('inert')
    expect(screen.getByRole('heading', {name: 'Find the right resource'})).toBeInTheDocument()
    expect(container.querySelector('.zitouna-tabs')).toHaveClass('zitouna-tabs--sticky')

    act(() => {
        window.history.replaceState(null, '', '/#zitouna/forum')
        window.dispatchEvent(new HashChangeEvent('hashchange'))
    })
    expect(hero()).toHaveClass('is-collapsed')
    expect(hero()).toHaveAttribute('inert')
    expect(container.querySelector('.zitouna-global-filters')).toHaveClass('zitouna-global-filters--compact')
    expect(screen.getByRole('button', {name: 'Search'})).toHaveAttribute('type', 'submit')
    expect(screen.getByRole('button', {name: 'Filter'})).toHaveAttribute('aria-controls', 'zitouna-tag-filters')

    act(() => {
        window.history.replaceState(null, '', '/#zitouna')
        window.dispatchEvent(new HashChangeEvent('hashchange'))
    })
    expect(hero()).not.toHaveClass('is-collapsed')
    expect(container.querySelector('.zitouna-global-filters')).not.toHaveClass('zitouna-global-filters--compact')

    apiMocks.getLearningMaterial.mockReturnValue(new Promise(() => {}))
    act(() => {
        window.history.replaceState(null, '', '/#zitouna/materials/5')
        window.dispatchEvent(new HashChangeEvent('hashchange'))
    })
    expect(container.querySelector('.zitouna-global-filters')).not.toBeInTheDocument()
    expect(container.querySelector('.zitouna-hero')).not.toBeInTheDocument()
    expect(container.querySelector('.zitouna-tabs')).not.toHaveClass('zitouna-tabs--sticky')
})

