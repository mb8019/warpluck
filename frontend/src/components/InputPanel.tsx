import { useEffect, useState, type FormEvent } from 'react'
import { takePendingUid, useAuth } from '../account'
import { HOYO_GAMES, hoyoLinksIn } from '../batch'
import { josa } from '../format'
import { GUIDES, scriptCommand } from '../games'
import type { GameInfo } from '../types'

type Mode = 'url' | 'uid' | 'file' | 'demo'

interface Props {
  game: GameInfo
  busy: boolean
  onUrl: (url: string, fullHistory: boolean) => void
  onUid: (uid: string) => void
  onFile: (file: File, fullHistory: boolean) => void
  onDemo: () => void
  /** URL·파일 탭의 실행 버튼 이름 (운 분석: 분석하기, 가챠 기록: 기록 불러오기) */
  submitLabel: string
}

const ALL_HOYO_KEY = 'warpluck.hoyoAll'

function storedAllHoyo(): boolean {
  try {
    return localStorage.getItem(ALL_HOYO_KEY) === '1'
  } catch {
    return false
  }
}

/** [방법, 이름, 휴대폰에서 보이는 줄임 이름] */
const TABS: [Mode, string, string][] = [
  ['url', 'URL로 불러오기', 'URL'],
  ['uid', 'UID로 보기', 'UID'],
  ['file', '파일 가져오기', '파일'],
  ['demo', '샘플 체험', '샘플'],
]

export function InputPanel({ game, busy, onUrl, onUid, onFile, onDemo, submitLabel }: Props) {
  const guide = GUIDES[game.slug]
  const [selected, setMode] = useState<Mode>('url')
  // 파일을 가져올 수 없는 게임(명조)으로 바꾸면 파일 탭 대신 URL 탭을 보여준다
  const mode: Mode = selected === 'file' && !guide.fileImport ? 'url' : selected
  const tabs = TABS.filter(([value]) => value !== 'file' || guide.fileImport)
  const [url, setUrl] = useState('')
  const [uid, setUid] = useState('')
  const [file, setFile] = useState<File | null>(null)
  // 내 계정에 넣어 둔 이 게임의 UID (로그인해 있을 때)
  const mine = useAuth().players.filter((player) => player.game === game.slug)
  // 내 계정 화면에서 "보기"를 눌러 왔으면 그 UID를 바로 불러온다
  useEffect(() => {
    const wanted = takePendingUid(game.slug)
    if (!wanted) return
    setMode('uid')
    setUid(wanted)
    onUid(wanted)
    // 화면이 놓일 때 한 번만 본다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])
  const [fullHistory, setFullHistory] = useState(false)
  const [copied, setCopied] = useState(false)
  const hoyo = HOYO_GAMES.includes(game.slug)
  /** 호요버스 세 게임 URL을 한 번에 찾는 명령을 보여 줄지 (다른 게임으로 바꿔도 유지) */
  const [allHoyo, setAllHoyo] = useState(storedAllHoyo)
  const together = hoyo && allHoyo
  const command = scriptCommand(together ? 'hoyo' : game.slug)
  // 두 게임 이상의 URL을 붙여넣으면 게임마다 따로 불러온다 (App의 analyzeUrl과 같은 판단)
  const linkCount = hoyo && mode === 'url' ? hoyoLinksIn(url).length : 0

  const toggleAllHoyo = (checked: boolean) => {
    setAllHoyo(checked)
    try {
      localStorage.setItem(ALL_HOYO_KEY, checked ? '1' : '0')
    } catch {
      // 저장소를 못 쓰면 이번에만
    }
  }

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (mode === 'url' && url.trim()) onUrl(url, fullHistory)
    if (mode === 'uid' && uid.trim()) onUid(uid.trim())
    if (mode === 'file' && file) onFile(file, fullHistory)
  }

  const copyCommand = async () => {
    try {
      await navigator.clipboard.writeText(command)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      setCopied(false)
    }
  }

  const fullHistoryBox = (
    <label className="checkbox" htmlFor="full-history">
      <input id="full-history" type="checkbox" checked={fullHistory} onChange={(event) => setFullHistory(event.target.checked)} />
      <span>
        첫 {game.pullTerm}부터 기록이 다 있어요
        <span className="muted"> · 계정을 만든 지 {guide.retention} 이내라면 체크</span>
        <span className="checkbox-note">
          UID로 저장한 계정은 한 번 체크해 저장하면 다음부터 체크하지 않아도 유지돼요.
          {linkCount > 1 && ` 여러 게임을 한 번에 불러오면 이 체크는 ${game.label}에만 적용돼요.`}
        </span>
      </span>
    </label>
  )

  return (
    <section className="card input-panel">
      <div className="tabs" role="tablist" aria-label="불러오는 방법">
        {tabs.map(([value, label, short]) => (
          <button
            key={value}
            id={`tab-${value}`}
            type="button"
            role="tab"
            aria-selected={mode === value}
            className={mode === value ? 'tab active' : 'tab'}
            onClick={() => {
              setMode(value)
              // 파일 칸은 탭을 바꾸면 비워진 채로 다시 그려지므로, 보이지 않는 파일이 올라가지 않게 같이 비운다
              if (value !== 'file') setFile(null)
            }}
          >
            {/* 휴대폰에서는 줄임 이름만 보인다. 전체 이름은 화면 밖에 두어 탭 이름(화면 낭독기)으로 남긴다 */}
            <span className="tab-full">{label}</span>
            <span className="tab-short" aria-hidden="true">
              {short}
            </span>
          </button>
        ))}
      </div>

      {mode === 'demo' ? (
        <div className="tab-body">
          <p>
            확률 모델로 만든 가상의 {game.label} 기록으로 분석 결과를 미리 볼 수 있어요.
            누를 때마다 다른 운이 나와요.
          </p>
          <button type="button" className="primary" disabled={busy} onClick={onDemo}>
            {busy ? '분석하는 중…' : '샘플 기록으로 분석하기'}
          </button>
        </div>
      ) : (
        <form className="tab-body" onSubmit={submit}>
          {mode === 'url' && (
            <>
              {hoyo && (
                <label className="checkbox" htmlFor="all-hoyo">
                  <input id="all-hoyo" type="checkbox" checked={allHoyo} onChange={(event) => toggleAllHoyo(event.target.checked)} />
                  <span>
                    원신·스타레일·젠레스를 한 번에 불러오기
                    <span className="muted"> · 세 게임의 URL을 한꺼번에 찾아서 게임마다 따로 불러와요</span>
                  </span>
                </label>
              )}
              <ol className="steps">
                <li>
                  {together ? (
                    <>
                      PC에서 불러올 게임을 켜고 기록 화면을 한 번씩 열어 주세요 (원신 <b>기원 기록</b>, 스타레일 <b>워프 기록</b>,
                      젠레스 <b>변조 기록</b>). 설치하지 않은 게임은 건너뛰어요.
                    </>
                  ) : (
                    <>
                      PC에서 {josa(game.label, '을', '를')} 켜고 <b>{guide.historyPlace}</b>을 한 번 열어 주세요.
                    </>
                  )}
                </li>
                <li>
                  PowerShell을 열고 아래 명령을 붙여넣어 실행하면 {together ? '찾은 게임의 기록 URL이 한꺼번에' : '기록 URL이'}{' '}
                  클립보드에 복사돼요. 명령은 이 사이트의 최신{' '}
                  <a href="/get-gacha-url.ps1" download>
                    URL 추출 스크립트
                  </a>
                  를 받아 바로 실행해요 (파일로 저장하지 않아요).
                  <div className="command">
                    <code>{command}</code>
                    <button type="button" className="ghost" onClick={copyCommand}>
                      {copied ? '복사됨' : '명령 복사'}
                    </button>
                  </div>
                </li>
                <li>
                  아래 칸에 붙여넣고 {submitLabel}를 눌러 주세요.{together && ' URL이 여러 개면 게임마다 따로 불러와요.'}
                </li>
              </ol>
              <label className="field-label" htmlFor="gacha-url">
                기록 URL
              </label>
              <textarea
                id="gacha-url"
                value={url}
                onChange={(event) => setUrl(event.target.value)}
                placeholder={guide.urlExample}
                rows={3}
                spellCheck={false}
              />
              <p className="hint">
                URL은 {guide.linkLifetime} 동안 {game.pullTerm} 기록을 조회만 할 수 있는 링크예요. 서버에 저장하지 않아요.
                {guide.linkTip && ` ${guide.linkTip}`}
              </p>
              {fullHistoryBox}
            </>
          )}
          {mode === 'uid' && (
            <>
              <p>
                기록 URL로 한 번 불러온 뒤 <b>UID로 저장</b>한 계정은 UID만 입력해도 결과를 볼 수 있어요.
                {hoyo && ' 세 게임을 한 번에 불러와 UID를 연결해 두었다면, 한 게임 UID만 넣어도 연결된 게임 결과를 같이 불러와요.'}
              </p>
              <label className="field-label" htmlFor="uid-input">
                {game.label} UID
              </label>
              <input
                id="uid-input"
                className="text-input"
                inputMode="numeric"
                autoComplete="off"
                placeholder="예: 812345678"
                value={uid}
                onChange={(event) => setUid(event.target.value.replace(/\D/g, ''))}
                maxLength={12}
              />
              {mine.length > 0 && (
                <div className="my-uids">
                  <span className="field-label" id="my-uids-label">
                    내 계정의 UID
                  </span>
                  <div className="chip-row" role="group" aria-labelledby="my-uids-label">
                    {mine.map((player) => (
                      <button
                        key={player.uid}
                        type="button"
                        className="chip"
                        disabled={busy}
                        onClick={() => {
                          setUid(player.uid)
                          onUid(player.uid)
                        }}
                      >
                        {player.uid}
                        {player.memo ? ` · ${player.memo}` : ''}
                      </button>
                    ))}
                  </div>
                </div>
              )}
              <p className="hint">
                {guide.company}는 UID만으로는 {game.pullTerm} 기록을 주지 않아서, 저장한 적이 없는 UID는 볼 수 없어요.
              </p>
            </>
          )}
          {mode === 'file' && (
            <>
              <p>다른 기록 사이트에서 내보낸 UIGF v4 파일을 올려 주세요. (원신 UIGF v3, 스타레일 SRGF도 돼요)</p>
              <label className="field-label" htmlFor="file-input">
                기록 파일 (.json)
              </label>
              <input
                id="file-input"
                type="file"
                accept="application/json,.json"
                onChange={(event) => setFile(event.target.files?.[0] ?? null)}
              />
              <p className="hint">파일은 UID를 확인할 수 없어서 분석만 하고 저장하지 않아요.</p>
              {fullHistoryBox}
            </>
          )}
          <button
            type="submit"
            className="primary"
            disabled={busy || (mode === 'url' ? !url.trim() : mode === 'uid' ? uid.length < 6 : !file)}
          >
            {busy ? '불러오는 중…' : mode === 'uid' ? 'UID로 보기' : linkCount > 1 ? `${linkCount}개 게임 한 번에 ${submitLabel}` : submitLabel}
          </button>
        </form>
      )}
    </section>
  )
}
