import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import { ErrorBoundary } from './components/ErrorBoundary'
import './assets/fonts/warpluck-sans/warpluck-sans.css'
import './styles.css'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    {/* 메뉴까지 그리지 못한 경우의 마지막 안전망. 본문에서 난 오류는 App 안의 경계가 먼저 받는다 */}
    <ErrorBoundary scope="app">
      <App />
    </ErrorBoundary>
  </StrictMode>,
)
