import { useState, type FormEvent } from 'react'

type Mode = 'url' | 'file' | 'demo'

interface Props {
  loading: boolean
  onUrl: (url: string, fullHistory: boolean) => void
  onFile: (file: File, fullHistory: boolean) => void
  onDemo: () => void
}

const SCRIPT_COMMAND = 'powershell -ExecutionPolicy Bypass -File "$HOME\\Downloads\\get-warp-url.ps1"'

export function InputPanel({ loading, onUrl, onFile, onDemo }: Props) {
  const [mode, setMode] = useState<Mode>('url')
  const [url, setUrl] = useState('')
  const [file, setFile] = useState<File | null>(null)
  const [fullHistory, setFullHistory] = useState(false)
  const [copied, setCopied] = useState(false)

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (mode === 'url' && url.trim()) onUrl(url, fullHistory)
    if (mode === 'file' && file) onFile(file, fullHistory)
  }

  const copyCommand = async () => {
    try {
      await navigator.clipboard.writeText(SCRIPT_COMMAND)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      setCopied(false)
    }
  }

  return (
    <section className="card input-panel">
      <div className="tabs" role="tablist">
        {(
          [
            ['url', 'URL로 불러오기'],
            ['file', '파일 가져오기'],
            ['demo', '샘플로 체험'],
          ] as const
        ).map(([value, label]) => (
          <button
            key={value}
            type="button"
            role="tab"
            aria-selected={mode === value}
            className={mode === value ? 'tab active' : 'tab'}
            onClick={() => setMode(value)}
          >
            {label}
          </button>
        ))}
      </div>

      {mode === 'demo' ? (
        <div className="tab-body">
          <p className="muted">
            게임이 없어도 괜찮아요. 확률 모델대로 만든 가상의 워프 기록으로 분석 결과를 미리 볼 수 있어요. 누를 때마다
            다른 운이 나와요.
          </p>
          <button type="button" className="primary" disabled={loading} onClick={onDemo}>
            {loading ? '분석 중…' : '랜덤 샘플 기록 분석하기'}
          </button>
        </div>
      ) : (
        <form className="tab-body" onSubmit={submit}>
          {mode === 'url' ? (
            <>
              <ol className="steps">
                <li>PC에서 게임을 켜고 워프 화면의 <b>기록</b>을 한 번 열어 주세요.</li>
                <li>
                  <a href="/get-warp-url.ps1" download>
                    URL 추출 스크립트
                  </a>
                  를 받아서 PowerShell에서 실행하면 URL이 클립보드에 복사돼요.
                  <div className="command">
                    <code>{SCRIPT_COMMAND}</code>
                    <button type="button" className="ghost" onClick={copyCommand}>
                      {copied ? '복사됨' : '복사'}
                    </button>
                  </div>
                </li>
                <li>아래에 붙여넣고 분석하기를 눌러 주세요.</li>
              </ol>
              <textarea
                value={url}
                onChange={(event) => setUrl(event.target.value)}
                placeholder="https://public-operation-hkrpg-sg.hoyoverse.com/common/gacha_record/api/getGachaLog?authkey=…"
                rows={3}
                spellCheck={false}
                aria-label="워프 기록 URL"
              />
              <p className="hint">
                URL은 약 24시간 동안 워프 기록을 조회만 할 수 있는 링크예요. 서버에 저장하지 않고 분석에만 써요.
              </p>
            </>
          ) : (
            <>
              <p className="muted">다른 기록 사이트에서 내보낸 UIGF v4 또는 SRGF 형식의 JSON 파일을 올려 주세요.</p>
              <input
                type="file"
                accept="application/json,.json"
                onChange={(event) => setFile(event.target.files?.[0] ?? null)}
                aria-label="기록 파일"
              />
            </>
          )}
          <label className="checkbox">
            <input type="checkbox" checked={fullHistory} onChange={(event) => setFullHistory(event.target.checked)} />
            <span>
              첫 워프부터 기록이 다 있어요 <span className="muted">(계정을 만든 지 6개월 이내라면 체크)</span>
            </span>
          </label>
          <button type="submit" className="primary" disabled={loading || (mode === 'url' ? !url.trim() : !file)}>
            {loading ? '기록 불러오는 중…' : '분석하기'}
          </button>
        </form>
      )}
    </section>
  )
}
