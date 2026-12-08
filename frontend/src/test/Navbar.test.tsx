import {render, screen} from '@testing-library/react'
import {expect, it, vi} from 'vitest'
import {Navbar} from '../components/Navbar'

const props = {
  activeSection: 'zitouna' as const,
  activeForumRoute: null,
  user: null,
  isAdmin: false,
  onNavigateHome: vi.fn(),
  onNavigateZitouna: vi.fn(),
  onNavigateAbout: vi.fn(),
  onOpenLogin: vi.fn(),
  onOpenRegister: vi.fn(),
  onLogout: vi.fn(),
  onNavigateAdmin: vi.fn(),
}

it('offers Back to Home, Sign in and Join us when compact', () => {
  render(<Navbar {...props} compact />)

  screen.getByRole('button', {name: '← Back to Home'}).click()
  expect(props.onNavigateHome).toHaveBeenCalled()
  expect(screen.getByRole('button', {name: 'Sign in'})).toBeInTheDocument()
  expect(screen.getByRole('button', {name: /Join us/})).toBeInTheDocument()
  expect(screen.getByRole('navigation', {name: 'Main navigation'})).toHaveClass('iac-nav--compact')
})

it('has no Back to Home button outside Zitouna', () => {
  render(<Navbar {...props} activeSection="home" />)

  expect(screen.queryByRole('button', {name: '← Back to Home'})).not.toBeInTheDocument()
})
