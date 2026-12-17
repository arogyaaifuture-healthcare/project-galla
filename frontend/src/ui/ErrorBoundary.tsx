import { Component, type ReactNode } from 'react'
// Never show a blank screen: any render error becomes a message with a retry button.
// With `resetKey` (the current page) the message stays inside the page area: the menus stay usable and moving to another page clears it.
export class ErrorBoundary extends Component<{ children: ReactNode; resetKey?: string }, { err?: Error; key?: string }> {
  state: { err?: Error; key?: string } = { key: this.props.resetKey }
  static getDerivedStateFromError(err: Error) { return { err } }
  static getDerivedStateFromProps(p: { resetKey?: string }, s: { err?: Error; key?: string }) { return p.resetKey !== s.key ? { err: undefined, key: p.resetKey } : null }
  componentDidCatch(err: Error) { console.error('Screen failed to draw:', err) }
  render() {
    if (!this.state.err) return this.props.children
    return (
      <div role="alert" className="panel center">
        <h2>Something went wrong</h2>
        <p>Your data is safe. {this.props.resetKey ? 'Try again, or open another page from the menu.' : 'Please try again.'}</p>
        <button className="btn" onClick={() => (this.props.resetKey ? this.setState({ err: undefined }) : location.reload())}>{this.props.resetKey ? 'Try again' : 'Reload'}</button>
      </div>)
  }
}
