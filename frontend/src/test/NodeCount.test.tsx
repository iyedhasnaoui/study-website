import { render, screen } from '@testing-library/react'
import { expect, it } from 'vitest'

import { NodeCount } from '../components/NodeCount'

it.each([[1, '1 node'], [4, '4 nodes']])('labels %s as "%s"', (count, label) => {
  render(<NodeCount count={count} />)
  expect(screen.getByRole('img', { name: label })).toHaveAttribute('title', label)
})
