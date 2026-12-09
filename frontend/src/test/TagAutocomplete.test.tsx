import { fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'

import { getTags, getTagTypes } from '../features/zitouna/api'
import { buildTagSelection, findTagRuleProblems, TagAutocomplete } from '../components/TagAutocomplete'
import type { TagTypeDefinition } from '../features/zitouna/types'

vi.mock('../features/zitouna/api', () => ({
  getTags: vi.fn(),
  getTagTypes: vi.fn(),
  TAGS_UPDATED_EVENT: 'study-website:tags-updated',
}))

beforeEach(() => {
  vi.mocked(getTagTypes).mockResolvedValue([
    { id: 10, name: 'Course', field: 'TOPIC', minimumInstitutions: 1, minimumPrograms: 1, active: true },
    { id: 11, name: 'Subtopic', field: 'SUBTOPIC', minimumInstitutions: 0, minimumPrograms: 0, active: true },
  ])
  vi.mocked(getTags).mockResolvedValue([
    { id: 1, name: 'Calculus', field: 'TOPIC', type: 'Course', parentId: null },
    { id: 2, name: 'Limits', field: 'SUBTOPIC', type: 'Subtopic', parentId: 1 },
  ] as Awaited<ReturnType<typeof getTags>>)
})

it('allows proposing a subtopic only with an approved topic parent', async () => {
  const onProposalsChange = vi.fn()
  render(<TagAutocomplete selectedTags={[]} onChange={vi.fn()} proposals={[]} onProposalsChange={onProposalsChange} allowProposals />)

  fireEvent.change(await screen.findByPlaceholderText('Type to search existing tags...'), { target: { value: 'Derivatives' } })
  await screen.findByRole('option', { name: 'Subtopic' })
  fireEvent.change(screen.getByLabelText('Proposed tag type'), { target: { value: '11' } })
  const propose = screen.getByRole('button', { name: 'Propose “Derivatives”' })
  expect(propose).toBeDisabled()

  fireEvent.change(screen.getByLabelText('Proposed subtopic parent'), { target: { value: '1' } })
  fireEvent.click(propose)

  expect(onProposalsChange).toHaveBeenCalledWith([
    { name: 'Derivatives', field: 'SUBTOPIC', typeId: 11, parentId: 1 },
  ])
})

it('does not expose proposal controls in ordinary tag-picker contexts', async () => {
  render(<TagAutocomplete selectedTags={[]} onChange={vi.fn()} />)

  fireEvent.change(await screen.findByPlaceholderText('Type to search existing tags...'), { target: { value: 'New topic' } })

  expect(screen.queryByRole('button', { name: 'Propose “New topic”' })).not.toBeInTheDocument()
})

it('limits autocomplete choices to the requested tag field', async () => {
  const onChange = vi.fn()
  const topicTag = { id: 1, name: 'Calculus', field: 'TOPIC' as const }
  const availableTags = [
    topicTag,
    { id: 2, name: 'Berlin University', field: 'INSTITUTION' as const },
  ]
  render(
    <TagAutocomplete
      selectedTags={[]}
      onChange={onChange}
      field="TOPIC"
      availableTags={availableTags}
      placeholder="Search topics..."
      label="Topic"
    />,
  )

  fireEvent.focus(screen.getByPlaceholderText('Search topics...'))

  expect(await screen.findByRole('option', { name: '#Calculus' })).toBeInTheDocument()
  expect(screen.queryByRole('option', { name: '#Berlin University' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('option', { name: '#Calculus' }))
  expect(onChange).toHaveBeenLastCalledWith([topicTag])

  render(
    <TagAutocomplete
      selectedTags={[topicTag]}
      onChange={onChange}
      field="TOPIC"
      availableTags={availableTags}
      placeholder="Search topics..."
      label="Topic"
    />,
  )
  fireEvent.click(screen.getByRole('button', {name: 'Remove tag Calculus'}))
  expect(onChange).toHaveBeenLastCalledWith([])
})
it('hides the proposal panel while the autocomplete has suggestions and shows it once there are none', async () => {
  render(<TagAutocomplete selectedTags={[]} onChange={vi.fn()} proposals={[]} onProposalsChange={vi.fn()} allowProposals />)
  const input = await screen.findByPlaceholderText('Type to search existing tags...')

  fireEvent.change(input, { target: { value: 'Calc' } })
  expect(await screen.findByRole('option', { name: '#Calculus' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Propose/ })).not.toBeInTheDocument()

  fireEvent.change(input, { target: { value: 'Calcx' } })
  expect(screen.queryByRole('option', { name: '#Calculus' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Propose “Calcx”' })).toBeInTheDocument()

  fireEvent.change(input, { target: { value: 'Calc' } })
  expect(screen.queryByRole('button', { name: /Propose/ })).not.toBeInTheDocument()
})

it('does not show the proposal panel before tags have loaded', async () => {
  let resolveTags: (tags: Awaited<ReturnType<typeof getTags>>) => void = () => {}
  vi.mocked(getTags).mockReturnValueOnce(new Promise((resolve) => { resolveTags = resolve }))
  render(<TagAutocomplete selectedTags={[]} onChange={vi.fn()} proposals={[]} onProposalsChange={vi.fn()} allowProposals />)

  fireEvent.change(screen.getByPlaceholderText('Type to search existing tags...'), { target: { value: 'Calc' } })
  expect(screen.queryByRole('button', { name: /Propose/ })).not.toBeInTheDocument()

  resolveTags([{ id: 1, name: 'Calculus', field: 'TOPIC', type: 'Course', parentId: null }] as Awaited<ReturnType<typeof getTags>>)
  expect(await screen.findByRole('option', { name: '#Calculus' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Propose/ })).not.toBeInTheDocument()
})

it('lists proposed tags with a display-only suffix and selects the real tag', async () => {
  const onChange = vi.fn()
  const proposedTag = { id: 3, name: 'Topology', field: 'TOPIC' as const, status: 'PROPOSED' as const }
  render(<TagAutocomplete selectedTags={[]} onChange={onChange} availableTags={[proposedTag]} />)

  fireEvent.focus(screen.getByPlaceholderText('Type to search existing tags...'))
  fireEvent.click(await screen.findByRole('option', { name: '#Topology (proposed)' }))

  expect(onChange).toHaveBeenLastCalledWith([proposedTag])
})

const ruleTypes: TagTypeDefinition[] = [
  { id: 1, name: 'University', field: 'INSTITUTION', minimumInstitutions: 0, minimumPrograms: 0, active: true },
  { id: 5, name: 'Exchange', field: 'PROGRAM', minimumInstitutions: 2, minimumPrograms: 0, active: true },
  { id: 10, name: 'Course', field: 'TOPIC', minimumInstitutions: 1, minimumPrograms: 1, active: true },
  { id: 11, name: 'Subtopic', field: 'SUBTOPIC', minimumInstitutions: 0, minimumPrograms: 0, active: true },
]

it('applies type minimums to proposed tags and to a subtopic\'s topic', () => {
  const calculus = { id: 1, name: 'Calculus', field: 'TOPIC' as const, type: 'Course', parentId: null }
  const limits = { id: 2, name: 'Limits', field: 'SUBTOPIC' as const, type: 'Subtopic', parentId: 1 }

  expect(findTagRuleProblems([limits], [], ruleTypes, [calculus, limits])).toEqual([
    '#Calculus (Course) needs 1 institution tag: add 1 more.',
    '#Calculus (Course) needs 1 program or position tag: add 1 more.',
  ])
  expect(findTagRuleProblems([], [{ name: 'Erasmus', field: 'PROGRAM', typeId: 5 }], ruleTypes, [])).toEqual([
    '#Erasmus (Exchange) needs 2 institution tags: add 2 more.',
  ])
  // Proposed institutions count toward the minimum
  expect(findTagRuleProblems([], [
    { name: 'Erasmus', field: 'PROGRAM', typeId: 5 },
    { name: 'Home', field: 'INSTITUTION', typeId: 1 },
    { name: 'Host', field: 'INSTITUTION', typeId: 1 },
  ], ruleTypes, [])).toEqual([])
})

it('builds the tag selection from picked tags, leaving empty lists out', () => {
  expect(buildTagSelection([
    { id: 1, name: 'TUM', field: 'INSTITUTION' },
    { id: 3, name: 'NUS', field: 'INSTITUTION' },
    { id: 2, name: 'Algebra', field: 'TOPIC' },
  ], [])).toEqual({
    homeInstitutionId: 1, partnerInstitutionId: 3, institutionIds: [1, 3],
    programIds: undefined, topicIds: [2], subtopicIds: undefined, proposals: [],
  })
})

it('lists what the rules still need and reports it to the form', async () => {
  const onRuleProblemsChange = vi.fn()
  render(<TagAutocomplete selectedTags={[{ id: 1, name: 'Calculus', field: 'TOPIC', type: 'Course' }]} onChange={vi.fn()}
                          checkRules onRuleProblemsChange={onRuleProblemsChange} />)

  expect(await screen.findByText('Fix before saving')).toBeInTheDocument()
  expect(screen.getByText('#Calculus (Course) needs 1 institution tag: add 1 more.')).toBeInTheDocument()
  expect(onRuleProblemsChange).toHaveBeenLastCalledWith([
    '#Calculus (Course) needs 1 institution tag: add 1 more.',
    '#Calculus (Course) needs 1 program or position tag: add 1 more.',
  ])
})

it('does not check the rules in filters', async () => {
  render(<TagAutocomplete selectedTags={[{ id: 1, name: 'Calculus', field: 'TOPIC', type: 'Course' }]} onChange={vi.fn()} />)
  await screen.findByPlaceholderText('Type to search existing tags...')
  expect(screen.queryByText('Fix before saving')).not.toBeInTheDocument()
})
