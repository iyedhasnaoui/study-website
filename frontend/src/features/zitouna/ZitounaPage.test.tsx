import {act, fireEvent, render, screen, waitFor, within} from '@testing-library/react'
import {beforeEach, expect, it, vi} from 'vitest'
import {ZitounaPage} from './ZitounaPage'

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
const authState = vi.hoisted(() => ({session: null as unknown, isAdmin: false}))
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

const tags = [
    {id: 1, name: 'North University', field: 'INSTITUTION', type: 'University', parentId: null, parentName: null, status: 'APPROVED', aliases: [], decisionReason: null},
    {id: 2, name: 'Computer Science', field: 'PROGRAM', type: 'Program', parentId: null, parentName: null, status: 'APPROVED', aliases: [], decisionReason: null},
    {id: 3, name: 'Calculus', field: 'TOPIC', type: 'Topic', parentId: null, parentName: null, status: 'APPROVED', aliases: [], decisionReason: null},
    {id: 4, name: 'Limits', field: 'SUBTOPIC', type: 'Subtopic', parentId: 3, parentName: 'Calculus', status: 'APPROVED', aliases: [], decisionReason: null},
]

beforeEach(() => {
    vi.clearAllMocks()
    authState.session = null
    window.history.replaceState(null, '', '/#zitouna')
    apiMocks.getTags.mockResolvedValue(tags)
    apiMocks.getApprovedRoadmapTitles.mockResolvedValue([{id: 1, title: 'Math basics'}])
    apiMocks.getZitounaFeed.mockResolvedValue([])
    apiMocks.getLearningMaterials.mockResolvedValue([])
    apiMocks.getFaq.mockResolvedValue([])
})

it('shares search and field-specific tag filters across Zitouna content tabs', async () => {
    const {container} = render(
        <ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>,
    )

    expect(container.querySelector('.zitouna-global-filters')?.compareDocumentPosition(container.querySelector('.zitouna-tabs')!))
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
            contentUrl: null,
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
            contentUrl: null,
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
    expect(window.location.hash).toBe('#roadmaps/9')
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
        contentUrl: null,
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
    authorUsername: 'sam', moderationStatus: 'APPROVED', moderationNote: null, tags: [], contentUrl: '/api/learning-materials/1/content',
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

it('shows at most three tags with a +N overflow and keeps the card link keyboard reachable', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials')
    const tags = [1, 2, 3, 4, 5].map((id) => ({id, name: `t${id}`}))
    apiMocks.getLearningMaterials.mockResolvedValue([material({tags})])
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    const link = await screen.findByRole('link', {name: 'Calculus notes'})
    expect(link).toHaveAttribute('href', expect.stringContaining('/api/learning-materials/1/content'))
    expect(screen.getByText('#t3')).toBeInTheDocument()
    expect(screen.queryByText('#t4')).not.toBeInTheDocument()
    expect(screen.getByText('+2')).toBeInTheDocument()
})

it('does not link pending materials', async () => {
    window.history.replaceState(null, '', '/#zitouna/materials')
    apiMocks.getLearningMaterials.mockResolvedValue([material({moderationStatus: 'PENDING'})])
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)

    await screen.findByText('Awaiting admin approval')
    expect(screen.queryByRole('link', {name: 'Calculus notes'})).not.toBeInTheDocument()
})

it.each([
    ['0.9', false], ['1.0', true], ['1', true], ['2.5', true], ['4.0', true], ['4.1', false], ['abc', false], ['', true], ['2.55', false],
])('validates grade %j (valid: %s)', async (grade, valid) => {
    authState.session = {user: {}}
    window.history.replaceState(null, '', '/#zitouna/materials')
    apiMocks.submitLearningMaterial.mockResolvedValue(material())
    const {container} = render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    await waitFor(() => expect(apiMocks.getLearningMaterials).toHaveBeenCalled())

    fireEvent.click(screen.getByRole('button', {name: 'Upload material'}))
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

const goToHash = (hash: string) => act(() => {
    window.history.replaceState(null, '', `/${hash}`)
    window.dispatchEvent(new HashChangeEvent('hashchange'))
})

it('reloads the forum feed when returning to it from the create post page', () => {
    window.history.replaceState(null, '', '/#zitouna/forum')
    render(<ZitounaPage onCreatePost={vi.fn()} onRequireLogin={vi.fn()}/>)
    const before = Number(screen.getByTestId('forum-reload-key').textContent)

    goToHash('#forum/new')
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

    goToHash('#forum/42')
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
