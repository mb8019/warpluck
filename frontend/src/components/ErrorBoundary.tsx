import { Component, type ReactNode } from 'react'

interface Props {
  /** page: 본문만 감싼 것 (메뉴가 남아 있어서 다른 화면으로 갈 수 있다). app: 화면 전체 */
  scope: 'page' | 'app'
  /** 이 값이 바뀌면(다른 화면으로 가면) 다시 그려 본다 */
  resetKey?: string
  children: ReactNode
}

/**
 * 화면을 그리다 오류가 나면 React는 화면 전체를 비운다 (예: 서버가 약속과 다른 모양을 줬을 때).
 * 빈 화면 대신 안내와 새로 고침 버튼을 보여 준다
 */
export class ErrorBoundary extends Component<Props, { failed: boolean }> {
  state = { failed: false }

  static getDerivedStateFromError() {
    return { failed: true }
  }

  componentDidUpdate(previous: Props) {
    if (this.state.failed && previous.resetKey !== this.props.resetKey) this.setState({ failed: false })
  }

  render() {
    if (!this.state.failed) return this.props.children
    return (
      <div className={this.props.scope === 'app' ? 'crash crash-app' : 'crash'} role="alert">
        <h1>화면을 그리지 못했어요</h1>
        <p className="lead">
          잠시 후 새로 고쳐 주세요.{this.props.scope === 'page' && ' 다른 화면은 메뉴에서 그대로 열 수 있어요.'}
        </p>
        <button type="button" className="primary" onClick={() => window.location.reload()}>
          새로 고침
        </button>
      </div>
    )
  }
}

/** 본문(<main>). 그리다 오류가 나면 본문 자리에 안내를 보여 준다: 메뉴는 그대로라 다른 화면으로 갈 수 있다 */
export function PageMain({ resetKey, children }: { resetKey: string; children: ReactNode }) {
  return (
    <main className="page">
      <ErrorBoundary scope="page" resetKey={resetKey}>
        {children}
      </ErrorBoundary>
    </main>
  )
}
