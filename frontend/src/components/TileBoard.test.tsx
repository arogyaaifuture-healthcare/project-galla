import { afterEach, describe, expect, it } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Tile, TileBoard } from './TileBoard'

afterEach(() => localStorage.clear())
const board = (hide = false) => (
  <TileBoard storageKey="t:order" defaultOrder={['a', 'b', 'c']}>
    <Tile id="a" title="Alpha"><p>alpha body</p></Tile>
    <Tile id="b" title="Beta">{hide ? false : <p>beta body</p>}</Tile>
    <Tile id="c" title="Gamma" wide><p>gamma body</p></Tile>
  </TileBoard>
)
const titles = () => screen.getAllByRole('button', { name: /^Move .*\. Drag/ }).map((b) => b.textContent?.replace('⠿', '').trim())

describe('TileBoard', () => {
  it('shows tiles in the default order and leaves out empty ones', () => {
    render(board(true))
    expect(titles()).toEqual(['Alpha', 'Gamma'])
    expect(screen.queryByText('beta body')).toBeNull()
  })
  it('moves a tile down and up, remembers it, and can reset', async () => {
    const { unmount } = render(board())
    await userEvent.click(screen.getByRole('button', { name: 'Move Alpha down' }))
    expect(titles()).toEqual(['Beta', 'Alpha', 'Gamma'])
    expect(JSON.parse(localStorage.getItem('t:order') ?? '[]')).toEqual(['b', 'a', 'c'])
    unmount(); render(board())
    expect(titles()).toEqual(['Beta', 'Alpha', 'Gamma'])
    await userEvent.click(screen.getByRole('button', { name: 'Move Gamma up' }))
    expect(titles()).toEqual(['Beta', 'Gamma', 'Alpha'])
    await userEvent.click(screen.getByRole('button', { name: 'Reset layout' }))
    expect(titles()).toEqual(['Alpha', 'Beta', 'Gamma'])
    expect(localStorage.getItem('t:order')).toBeNull()
  })
  it('works from the keyboard and disables the arrows at the ends', async () => {
    render(board())
    expect(screen.getByRole('button', { name: 'Move Alpha up' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Move Gamma down' })).toBeDisabled()
    screen.getByRole('button', { name: /^Move Alpha\. Drag/ }).focus()
    await userEvent.keyboard('{ArrowDown}')
    expect(titles()).toEqual(['Beta', 'Alpha', 'Gamma'])
    expect(within(screen.getByRole('status')).getByText(/Alpha moved to position 2 of 3/)).toBeInTheDocument()
  })
  it('survives a damaged saved layout', () => {
    localStorage.setItem('t:order', '{not json'); render(board())
    expect(titles()).toEqual(['Alpha', 'Beta', 'Gamma'])
  })
})
