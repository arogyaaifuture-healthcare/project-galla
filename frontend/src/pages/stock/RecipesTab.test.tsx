import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import RecipesTab from './RecipesTab'
import * as lib from '../../lib/api'

afterEach(() => vi.restoreAllMocks())
const units = [{ code: 'g', name: 'gram', family: 'MASS', factorToBase: '1' }, { code: 'kg', name: 'kilogram', family: 'MASS', factorToBase: '1000' }]
const stock = [{ id: 's1', name: 'Paneer', baseUnit: 'g', avgCost: '0.084', avgCostKnown: true }]
const target = { targetType: 'MENU_ITEM', targetId: 'm1', name: 'Paneer Tikka', price: '200.00', hasRecipe: false, inherits: false, ingredients: 0 }

function mock(puts: { path: string; body: unknown }[]) {
  vi.spyOn(lib, 'api').mockImplementation((p: string, init?: RequestInit) => {
    if (init?.method === 'PUT') { puts.push({ path: p, body: JSON.parse(String(init.body)) }); return Promise.resolve({} as never) }
    if (p.startsWith('/inventory/recipes/no-recipe')) return Promise.resolve({ coveragePercent: '71.43', rows: [{ menuItemId: 'm2', name: 'Naan', reason: 'NO_RECIPE', units: '2', salesAmount: '80.00' }] } as never)
    if (p.startsWith('/inventory/recipes/MENU_ITEM')) return Promise.resolve({ version: null, inheritItemRecipe: false, portionFactor: '1', lines: [] } as never)
    if (p.startsWith('/inventory/recipes?')) return Promise.resolve([target] as never)
    return Promise.resolve([] as never)
  })
}

describe('Recipes tab', () => {
  it('lists dishes and the sold-without-recipe report', async () => {
    mock([])
    render(<RecipesTab outlet="o1" stock={stock} units={units} />)
    expect(await screen.findByText('Paneer Tikka')).toBeInTheDocument()
    expect(await screen.findByText('Naan')).toBeInTheDocument()
    expect(screen.getByText('No recipe')).toBeInTheDocument()
    expect(screen.getByText(/71.43% of sales value/)).toBeInTheDocument()
  })
  it('shows live cost with wastage and saves the recipe', async () => {
    const puts: { path: string; body: unknown }[] = []; mock(puts)
    render(<RecipesTab outlet="o1" stock={stock} units={units} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Add recipe' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Add ingredient' }))
    await userEvent.type(screen.getByLabelText('Quantity'), '150')
    await userEvent.clear(screen.getByLabelText('Wastage percent')); await userEvent.type(screen.getByLabelText('Wastage percent'), '10')
    expect(screen.getByText(/7\.0% of the/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Save recipe' }))
    expect(puts[0].path).toBe('/inventory/recipes/MENU_ITEM/m1?outletId=o1')
    expect(puts[0].body).toEqual({ lines: [{ stockItemId: 's1', quantity: '150', unit: 'g', wastagePercent: '10' }], inheritItemRecipe: false, portionFactor: '1' })
  })
})
