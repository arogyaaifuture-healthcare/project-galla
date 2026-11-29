import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Badge, Banner, Button, ConfirmDialog, Drawer, EmptyState, ErrorState, Input, ManagerPinDialog, Modal, Select, Skeleton, Table, Textarea, ToastProvider, useToast } from '.'

afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks() })

describe('Button', () => {
  it('does not fire while loading or disabled and announces busy', async () => {
    const fn = vi.fn()
    const { rerender } = render(<Button loading onClick={fn}>Save</Button>)
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    expect(fn).not.toHaveBeenCalled(); expect(screen.getByRole('button')).toHaveAttribute('aria-busy', 'true')
    rerender(<Button disabled onClick={fn}>Save</Button>)
    await userEvent.click(screen.getByRole('button')); expect(fn).not.toHaveBeenCalled()
    expect(screen.getByRole('button')).toHaveAttribute('aria-disabled', 'true')
    rerender(<Button onClick={fn}>Save</Button>); await userEvent.click(screen.getByRole('button')); expect(fn).toHaveBeenCalledTimes(1)
  })
  it('applies variant and size classes', () => {
    render(<Button variant="danger" size="lg">Void</Button>)
    expect(screen.getByRole('button')).toHaveClass('danger', 'lg')
  })
})

describe('fields', () => {
  it('labels inputs, shows errors with role alert and links them', () => {
    render(<Input label="Name" error="Name is required" />)
    const input = screen.getByLabelText('Name')
    expect(input).toHaveAttribute('aria-invalid', 'true'); expect(screen.getByRole('alert')).toHaveTextContent('Name is required')
    expect(input.getAttribute('aria-describedby')).toBe(screen.getByRole('alert').id)
  })
  it('validates required on blur and shows helper text otherwise', async () => {
    render(<Input label="Phone" required help="10 digits" />)
    expect(screen.getByText('10 digits')).toBeInTheDocument()
    await userEvent.click(screen.getByLabelText('Phone')); await userEvent.tab()
    expect(screen.getByRole('alert')).toHaveTextContent('Phone is required')
  })
  it('numeric inputs use decimal keyboard and reject letters', async () => {
    render(<Input label="Amount" numeric />)
    const i = screen.getByLabelText('Amount') as HTMLInputElement
    expect(i).toHaveAttribute('inputmode', 'decimal')
    await userEvent.type(i, '12a.5b'); expect(i.value).toBe('12.5')
  })
  it('renders select and textarea with labels', () => {
    render(<><Select label="Role"><option>Owner</option></Select><Textarea label="Notes" error="Too short" /></>)
    expect(screen.getByLabelText('Role')).toBeInTheDocument(); expect(screen.getByLabelText('Notes')).toHaveAttribute('aria-invalid', 'true')
  })
})

function ModalHost({ dirty = false, isForm = false }: { dirty?: boolean; isForm?: boolean }) {
  const [open, setOpen] = useState(false)
  return <><button onClick={() => setOpen(true)}>Open</button>{open && <Modal title="Edit" dirty={dirty} isForm={isForm} onClose={() => setOpen(false)}><Input label="First" /><button>Second</button></Modal>}</>
}
describe('Modal', () => {
  it('focuses the first field, traps Tab, closes on Esc and returns focus to the trigger', async () => {
    render(<ModalHost />)
    const trigger = screen.getByText('Open'); await userEvent.click(trigger)
    expect(screen.getByRole('dialog', { name: 'Edit' })).toHaveAttribute('aria-modal', 'true')
    expect(screen.getByLabelText('First')).toHaveFocus()
    await userEvent.tab(); expect(screen.getByText('Second')).toHaveFocus()
    await userEvent.tab(); expect(screen.getByLabelText('First')).toHaveFocus() // wrapped, not escaped
    await userEvent.tab({ shift: true }); expect(screen.getByText('Second')).toHaveFocus()
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).toBeNull(); expect(trigger).toHaveFocus()
  })
  it('asks before discarding a dirty form and only closes on confirm', async () => {
    render(<ModalHost dirty isForm />)
    await userEvent.click(screen.getByText('Open')); await userEvent.keyboard('{Escape}')
    expect(screen.getByText('Discard changes?')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Keep editing' })); expect(screen.getByRole('dialog', { name: 'Edit' })).toBeInTheDocument()
    await userEvent.keyboard('{Escape}'); await userEvent.click(screen.getByRole('button', { name: 'Discard' }))
    expect(screen.queryByRole('dialog')).toBeNull()
  })
  it('overlay click closes plain dialogs but not forms', async () => {
    const { container, unmount } = render(<ModalHost />)
    await userEvent.click(screen.getByText('Open')); fireEvent.mouseDown(container.querySelector('.ui-overlay')!)
    expect(screen.queryByRole('dialog')).toBeNull(); unmount()
    const form = render(<ModalHost isForm />)
    await userEvent.click(screen.getByText('Open')); fireEvent.mouseDown(form.container.querySelector('.ui-overlay')!)
    expect(screen.getByRole('dialog')).toBeInTheDocument()
  })
})

describe('Drawer', () => {
  it('closes with the button and Esc', async () => {
    const close = vi.fn(); render(<Drawer title="Bill" onClose={close}><p>Details</p></Drawer>)
    await userEvent.click(screen.getByRole('button', { name: 'Close' })); await userEvent.keyboard('{Escape}')
    expect(close).toHaveBeenCalledTimes(2)
  })
})

describe('ConfirmDialog', () => {
  it('uses a specific verb and requires a reason of at least 5 characters', async () => {
    const ok = vi.fn(); render(<ConfirmDialog title="Void bill" message="This cannot be undone" verb="Void bill" requireReason onConfirm={ok} onCancel={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Void bill' }))
    expect(ok).not.toHaveBeenCalled(); expect(screen.getByRole('alert')).toHaveTextContent('at least 5')
    await userEvent.type(screen.getByLabelText('Reason'), 'abc'); await userEvent.click(screen.getByRole('button', { name: 'Void bill' })); expect(ok).not.toHaveBeenCalled()
    await userEvent.type(screen.getByLabelText('Reason'), 'def'); await userEvent.click(screen.getByRole('button', { name: 'Void bill' }))
    expect(ok).toHaveBeenCalledWith('abcdef')
  })
  it('confirms without a reason when none is required', async () => {
    const ok = vi.fn(); render(<ConfirmDialog title="Delete" message="Sure?" verb="Delete item" onConfirm={ok} onCancel={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Delete item' })); expect(ok).toHaveBeenCalledWith(undefined)
  })
})

describe('ManagerPinDialog', () => {
  it('masks input, approves with the token', async () => {
    const approved = vi.fn(); const verify = vi.fn().mockResolvedValue('tok-1')
    render(<ManagerPinDialog verify={verify} onApproved={approved} onCancel={() => {}} />)
    const pin = screen.getByLabelText('Manager PIN'); expect(pin).toHaveAttribute('type', 'password')
    for (const d of ['1', '2', '3', '4']) await userEvent.click(screen.getByRole('button', { name: d }))
    await userEvent.click(screen.getByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(approved).toHaveBeenCalledWith('tok-1')); expect(verify).toHaveBeenCalledWith('1234')
  })
  it('says Incorrect PIN, clears the field, and locks for 30 s after five wrong tries', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const verify = vi.fn().mockRejectedValue(new Error('bad'))
    render(<ManagerPinDialog verify={verify} onApproved={() => {}} onCancel={() => {}} />)
    const pin = screen.getByLabelText('Manager PIN') as HTMLInputElement
    for (let n = 1; n <= 5; n++) {
      fireEvent.change(pin, { target: { value: '1111' } })
      await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Approve' })) })
      await waitFor(() => expect(pin.value).toBe(''))
      if (n < 5) expect(screen.getByRole('alert')).toHaveTextContent('Incorrect PIN')
    }
    expect(screen.getByRole('alert')).toHaveTextContent(/Try again in 30/); expect(pin).toBeDisabled()
    for (let i = 0; i < 31; i++) await act(async () => { await vi.advanceTimersByTimeAsync(1000) })
    expect(pin).not.toBeDisabled(); expect(verify).toHaveBeenCalledTimes(5)
  })
})

function Fire() { const t = useToast(); return <><button onClick={() => t.show('success', 'Saved')}>ok</button><button onClick={() => t.show('error', 'Failed', { label: 'Retry', run: () => (window as unknown as { retried: boolean }).retried = true })}>err</button></> }
describe('Toast', () => {
  it('auto-dismisses success after 4 s and keeps at most 3', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true }); render(<ToastProvider><Fire /></ToastProvider>)
    fireEvent.click(screen.getByText('ok')); expect(screen.getByRole('status')).toHaveTextContent('Saved')
    await act(async () => { await vi.advanceTimersByTimeAsync(4100) }); expect(screen.queryByText(/Saved/)).toBeNull()
    for (let i = 0; i < 5; i++) fireEvent.click(screen.getByText('ok'))
    expect(screen.getAllByRole('status')).toHaveLength(3)
  })
  it('errors are assertive alerts, last 8 s, pause on hover and offer an action', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true }); render(<ToastProvider><Fire /></ToastProvider>)
    fireEvent.click(screen.getByText('err')); const alert = screen.getByRole('alert')
    fireEvent.mouseEnter(alert); await act(async () => { await vi.advanceTimersByTimeAsync(20000) }); expect(screen.getByRole('alert')).toBeInTheDocument()
    fireEvent.mouseLeave(alert); await act(async () => { await vi.advanceTimersByTimeAsync(7000) }); expect(screen.getByRole('alert')).toBeInTheDocument()
    await act(async () => { await vi.advanceTimersByTimeAsync(1500) }); expect(screen.queryByRole('alert')).toBeNull()
    fireEvent.click(screen.getByText('err')); fireEvent.click(screen.getByRole('button', { name: 'Retry' }))
    expect((window as unknown as { retried: boolean }).retried).toBe(true)
  })
})

describe('Display', () => {
  it('badge shows an icon and the label (never colour alone)', () => { render(<Badge tone="danger">Overdue</Badge>); expect(screen.getByText('Overdue')).toHaveClass('danger'); expect(screen.getByText('✕')).toBeInTheDocument() })
  it('empty and error states offer actions; error copies the trace id', async () => {
    const act1 = vi.fn(); const retry = vi.fn()
    const w = vi.fn().mockResolvedValue(undefined); Object.defineProperty(navigator, 'clipboard', { value: { writeText: w }, configurable: true })
    render(<><EmptyState message="No items yet" actionLabel="Add item" onAction={act1} /><ErrorState message="Could not load" traceId="trace-1234" onRetry={retry} /><Skeleton /><Banner tone="warning">Offline</Banner></>)
    await userEvent.click(screen.getByRole('button', { name: 'Add item' })); expect(act1).toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Retry' })); expect(retry).toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Copy error ID' })); expect(w).toHaveBeenCalledWith('trace-1234')
    expect(screen.getByText('Offline')).toBeInTheDocument()
  })
})

type Row = { id: string; name: string; qty: number }
const rows: Row[] = [{ id: 'a', name: 'Tea', qty: 3 }, { id: 'b', name: 'Biryani', qty: 1 }, { id: 'c', name: 'Naan', qty: 2 }]
const cols = [{ key: 'name', header: 'Name', render: (r: Row) => r.name, sortValue: (r: Row) => r.name }, { key: 'qty', header: 'Qty', render: (r: Row) => r.qty, sortValue: (r: Row) => r.qty, numeric: true }]
const names = () => screen.getAllByRole('row').slice(1).map((r) => r.querySelector('td')!.textContent)
describe('Table', () => {
  it('sorts ascending then descending with aria-sort', async () => {
    render(<Table columns={cols} rows={rows} rowKey={(r) => r.id} />)
    await userEvent.click(screen.getByRole('button', { name: 'Name' })); expect(names()).toEqual(['Biryani', 'Naan', 'Tea'])
    expect(screen.getByRole('columnheader', { name: 'Name' })).toHaveAttribute('aria-sort', 'ascending')
    await userEvent.click(screen.getByRole('button', { name: 'Name' })); expect(names()).toEqual(['Tea', 'Naan', 'Biryani'])
  })
  it('paginates', async () => {
    render(<Table columns={cols} rows={rows} rowKey={(r) => r.id} pageSize={2} />)
    expect(names()).toHaveLength(2); expect(screen.getByText(/Page 1 of 2/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Next' })); expect(names()).toHaveLength(1)
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled()
  })
  it('opens a row with Enter, and shows loading, empty and error states', async () => {
    const open = vi.fn(); const { rerender } = render(<Table columns={cols} rows={rows} rowKey={(r) => r.id} onRowOpen={open} />)
    screen.getAllByRole('row')[1].focus(); await userEvent.keyboard('{Enter}'); expect(open).toHaveBeenCalledWith(rows[0])
    rerender(<Table columns={cols} rows={[]} rowKey={(r) => r.id} loading />); expect(screen.getByLabelText('Loading')).toHaveAttribute('aria-busy', 'true')
    rerender(<Table columns={cols} rows={[]} rowKey={(r) => r.id} emptyMessage="No bills" />); expect(screen.getByText('No bills')).toBeInTheDocument()
    const retry = vi.fn(); rerender(<Table columns={cols} rows={[]} rowKey={(r) => r.id} error="Down" onRetry={retry} />)
    await userEvent.click(screen.getByRole('button', { name: 'Retry' })); expect(retry).toHaveBeenCalled()
  })
})
