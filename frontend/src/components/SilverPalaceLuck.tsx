import { useEffect, useMemo, useRef, useState, type CSSProperties, type FormEvent } from 'react'
import { calculateSilverPalaceLuck } from '../api'
import { grade, percent, plainLuck, toneOfPity } from '../format'
import {
  SP_BANNERS,
  SP_KINDS,
  SP_MAX_NAME,
  SP_MAX_PICKUPS,
  loadSilverPalace,
  newSilverPalaceId,
  saveSilverPalace,
  silverPalaceRequest,
  type SilverPalaceEntry,
  type SilverPalaceKind,
  type SilverPalaceRecord,
  type SilverPalaceStackRecord,
} from '../silverpalace'
import type { LuckScore, SilverPalaceLuck as LuckResult, SilverPalaceStack } from '../types'
import { pageHash } from './Navigation'
import './RecruitmentCalculator.css'

/** 적는 동안 잠깐 기다렸다가 계산한다 (숫자를 칠 때마다 묻지 않게) */
const DEBOUNCE_MS = 350

/** "0.4%", "1.63%" (0~1 → 퍼센트, 끝의 0은 뺀다) */
const ratePct = (rate: number) => `${+(rate * 100).toFixed(2)}%`

/** 캐릭터는 "명", 동기는 "개" */
const unitOf = (target: string) => (target.includes('캐릭터') ? '명' : '개')

const isKind = (value: string): value is SilverPalaceKind => (SP_KINDS as string[]).includes(value)

/** 횟수 막대: 확정 횟수까지를 10회마다 끊어 그린다. 확률이 오르는 자리는 공개되지 않아서 눈금을 두지 않는다 */
function CountBar({ count, hardPity }: { count: number; hardPity: number }) {
  return (
    <span className="pity-bar" aria-hidden="true" style={{ '--seg': `${(10 / hardPity) * 100}%` } as CSSProperties}>
      <span className={`pity-fill ${toneOfPity(count, Math.round(hardPity * 0.78))}`} style={{ width: `${Math.min(100, (count / hardPity) * 100)}%` }} />
    </span>
  )
}

/**
 * 실버 팰리스 개막 운 분석. 뽑기 기록을 받아 올 길이 없어서 5성이 나온 횟수를 직접 적는다 (블루 아카이브의 모집 운과 같은 방식).
 * 기록은 이 브라우저에만 저장하고, 계산할 때는 이름 없이 숫자만 보낸다
 */
export function SilverPalaceLuck() {
  const [record, setRecord] = useState<SilverPalaceRecord>(loadSilverPalace)
  const [kind, setKind] = useState<SilverPalaceKind>(SP_KINDS[0])
  const [result, setResult] = useState<LuckResult | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  /** "다시 계산"을 누른 횟수: 같은 기록으로 한 번 더 묻게 한다 */
  const [attempt, setAttempt] = useState(0)

  useEffect(() => saveSilverPalace(record), [record])

  const hasData = SP_KINDS.some((k) => record[k].pickups.length > 0 || record[k].current > 0)
  // 계산에 쓰는 값만 모은 열쇠: 이름만 고쳤을 때는 다시 계산하지 않는다
  const requestKey = JSON.stringify(silverPalaceRequest(record))

  useEffect(() => {
    if (!hasData) {
      setResult(null)
      setError(null)
      setLoading(false)
      return
    }
    // 고칠 때마다 잠깐 기다렸다가 다시 계산한다 (앞 요청은 취소)
    const controller = new AbortController()
    setLoading(true)
    const timer = setTimeout(() => {
      calculateSilverPalaceLuck(JSON.parse(requestKey), controller.signal)
        .then((luck) => {
          if (controller.signal.aborted) return
          setResult(luck)
          setError(null)
        })
        .catch((e: Error) => {
          if (controller.signal.aborted) return
          // 앞에 받은 결과는 지금 기록의 것이 아니라서 같이 두지 않는다
          setResult(null)
          setError(e.message)
        })
        .finally(() => {
          if (!controller.signal.aborted) setLoading(false)
        })
    }, DEBOUNCE_MS)
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [requestKey, hasData, attempt])

  const updateStack = (target: SilverPalaceKind, change: (stack: SilverPalaceStackRecord) => SilverPalaceStackRecord) =>
    setRecord((all) => ({ ...all, [target]: change(all[target]) }))

  // 화면이 아는 묶음만 그린다 (서버가 모르는 이름을 보내도 깨지지 않게)
  const shown = result?.stacks.filter((stack) => isKind(stack.kind) && (stack.luck || stack.current > 0)) ?? []

  return (
    <>
      <section className="card recruit-input" aria-labelledby="sp-luck-title">
        <div className="card-head">
          <h2 id="sp-luck-title">개막 기록</h2>
          <span className="badge subtle">이 브라우저에만 저장</span>
        </div>
        <div className="tabs" role="tablist" aria-label="개막 종류">
          {SP_KINDS.map((value) => (
            <button
              key={value}
              id={`sp-tab-${value}`}
              type="button"
              role="tab"
              aria-selected={kind === value}
              aria-controls="sp-panel"
              className={kind === value ? 'tab active' : 'tab'}
              onClick={() => setKind(value)}
            >
              {SP_BANNERS[value].label}
              <span className="tab-count">{record[value].pickups.length}</span>
            </button>
          ))}
        </div>
        <StackEditor key={kind} kind={kind} stack={record[kind]} onChange={(change) => updateStack(kind, change)} />
      </section>

      {!hasData && (
        <p className="card muted">
          5성이 나온 횟수를 하나 이상 적거나 지금 횟수를 넣으면, 같은 만큼 개막한 탐정들 사이에서 내 운이 상위 몇 %인지 계산해요.
        </p>
      )}

      {hasData && error && (
        <div className="card error" role="alert">
          <p>{error}</p>
          <button type="button" className="ghost small retry" disabled={loading} onClick={() => setAttempt((count) => count + 1)}>
            다시 계산
          </button>
        </div>
      )}

      {hasData && result && (
        <section className="results" aria-label="결과" aria-busy={loading}>
          <LuckSummary luck={result} />
          <div className="banner-grid">
            {shown.map((stack) => (
              <StackCard key={stack.kind} stack={stack} />
            ))}
          </div>
        </section>
      )}
      {hasData && !result && !error && <p className="card muted">계산하는 중이에요…</p>}

      <section className="card" aria-labelledby="sp-method-title">
        <div className="card-head">
          <h2 id="sp-method-title">어떻게 계산하나요</h2>
        </div>
        <ul className="hint how-to">
          <li>
            기본 확률, 확정 횟수, 종합 확률은 공식 「개막 규칙 설명」 공지의 숫자예요: 기간 한정 공연 0.4% · 100회 · 1.4%, 기간 한정 독백 0.4% · 80회 ·
            1.5%, 상설 공연·독백 0.8% · 80회 · 1.8%.
          </li>
          <li>
            확률이 오르는 구간도 공식 공지(12월 19일 「스튜디오 편지」)의 숫자예요: 66번째 개막부터 매회 올라서 확정 바로 앞에 한정 공연은 30%(99번째),
            한정 독백은 14.4%(79번째), 상설은 35.8%(79번째)가 돼요. 그 사이는 고르게 오른다고 봤어요. 이렇게 계산하면 종합 확률이 한정 독백 1.53%, 상설
            1.81%로 공지와 맞고, 한정 공연은 1.49%로 공지(1.4%)보다 조금 높게 나와요. 그래서 한정 공연의 상위 몇 %는 조금 어긋날 수 있어요.
          </li>
          <li>
            처음에만 여는 「새로운 막의 시작」은 50회 안에 한 번 받고 끝나는 개막이라 넣지 않아요. 뽑기 기록을 한 번에 불러오는 방법은 아직 없어서 직접
            적어요. 얻을 확률은 <a href={pageHash('silverpalace', 'plan')}>뽑기 계획</a>에서 볼 수 있어요.
          </li>
        </ul>
      </section>
    </>
  )
}

interface EditorProps {
  kind: SilverPalaceKind
  stack: SilverPalaceStackRecord
  onChange: (change: (stack: SilverPalaceStackRecord) => SilverPalaceStackRecord) => void
}

/** 배너 묶음 하나의 지금 횟수와 5성 기록 */
function StackEditor({ kind, stack, onChange }: EditorProps) {
  const banner = SP_BANNERS[kind]
  const hard = banner.hardPity
  const [name, setName] = useState('')
  const [count, setCount] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const countRef = useRef<HTMLInputElement>(null)
  const full = stack.pickups.length >= SP_MAX_PICKUPS
  // 최근 기록이 위로
  const entries = useMemo(() => [...stack.pickups].reverse(), [stack.pickups])

  const add = (event: FormEvent) => {
    event.preventDefault()
    const value = Number(count)
    if (count.trim() === '' || !Number.isInteger(value) || value < 1 || value > hard) {
      setFormError(`나온 횟수는 1~${hard} 사이 숫자로 적어 주세요.`)
      countRef.current?.focus()
      return
    }
    const entry: SilverPalaceEntry = { id: newSilverPalaceId(), name: name.trim().slice(0, SP_MAX_NAME), count: value }
    onChange((current) => ({ ...current, pickups: [...current.pickups, entry].slice(-SP_MAX_PICKUPS) }))
    setName('')
    setCount('')
    setFormError(null)
    countRef.current?.focus()
  }

  const setCurrent = (raw: string) => {
    const value = Math.round(Number(raw))
    onChange((current) => ({ ...current, current: Number.isFinite(value) ? Math.min(hard - 1, Math.max(0, value)) : 0 }))
  }

  const clear = () => {
    if (window.confirm(`${banner.label} 기록을 모두 지울까요?`)) onChange(() => ({ pickups: [], current: 0 }))
  }

  return (
    <div className="tab-body" id="sp-panel" role="tabpanel" aria-labelledby={`sp-tab-${kind}`}>
      <p className="hint">{banner.note}</p>

      <label className="field-label" htmlFor="sp-current">
        지금 횟수
      </label>
      <div className="inline-field">
        <input
          id="sp-current"
          className="text-input number-input"
          type="number"
          inputMode="numeric"
          min={0}
          max={hard - 1}
          value={stack.current}
          onChange={(event) => setCurrent(event.target.value)}
        />
        <span className="muted">
          마지막 {banner.target} 이후 개막한 횟수 (0~{hard - 1})
        </span>
      </div>

      <form className="pickup-form" onSubmit={add} noValidate>
        <div className="pickup-fields">
          <label className="pickup-field">
            <span className="field-label">이름 (선택)</span>
            <input
              className="text-input name-input"
              type="text"
              maxLength={SP_MAX_NAME}
              autoComplete="off"
              value={name}
              onChange={(event) => setName(event.target.value)}
            />
          </label>
          <label className="pickup-field">
            <span className="field-label">나온 횟수</span>
            <input
              ref={countRef}
              className="text-input number-input"
              type="number"
              inputMode="numeric"
              min={1}
              max={hard}
              placeholder={`1~${hard}`}
              value={count}
              aria-invalid={formError !== null}
              aria-describedby={formError ? 'sp-count-error' : undefined}
              onChange={(event) => setCount(event.target.value)}
            />
          </label>
          <button type="submit" className="primary" disabled={full}>
            기록 추가
          </button>
        </div>
        {formError && (
          <p id="sp-count-error" className="error" role="alert">
            {formError}
          </p>
        )}
        {full && <p className="hint">한 종류에 {SP_MAX_PICKUPS}개까지 적을 수 있어요.</p>}
      </form>

      {entries.length > 0 && (
        <ul className="pulls stack-list" aria-label={`${banner.label} 5성 기록`}>
          {entries.map((entry) => {
            const label = entry.name || '이름 없음'
            return (
              <li key={entry.id} className="pull stack-row">
                <span className="pull-name">
                  <span className={entry.name ? 'pull-label' : 'pull-label muted'}>{label}</span>
                  {entry.count >= hard && <span className="tag guaranteed">{hard}회 확정</span>}
                </span>
                <CountBar count={entry.count} hardPity={hard} />
                <span className="pull-pity">
                  {entry.count}
                  <span className="unit">회</span>
                </span>
                <button
                  type="button"
                  className="ghost small"
                  aria-label={`${label} ${entry.count}회 기록 지우기`}
                  onClick={() => onChange((current) => ({ ...current, pickups: current.pickups.filter((p) => p.id !== entry.id) }))}
                >
                  지우기
                </button>
              </li>
            )
          })}
        </ul>
      )}

      <ul className="hint how-to">
        <li>
          나온 횟수는 마지막 {banner.target} 다음부터 세어 몇 번째 개막이었는지예요. 10회 개막이면 그 전까지 쌓인 횟수에 그 안에서 몇 번째였는지 더해요.
          예: 37회 쌓인 뒤 10회 개막의 4번째 → <b>41</b>
        </li>
        <li>
          {hard}번째는 {banner.target} 확정이에요. 그때 나왔으면 <b>{hard}</b>이라고 적어요.
        </li>
      </ul>

      {(stack.pickups.length > 0 || stack.current > 0) && (
        <button type="button" className="danger clear-stack" onClick={clear}>
          {banner.label} 모두 지우기
        </button>
      )}
    </div>
  )
}

/** 결과 첫 칸: 묶음들을 합친 운 */
function LuckSummary({ luck }: { luck: LuckResult }) {
  const score = luck.overall
  if (!score) return null
  const { label, tone } = grade(score.topPercent)
  const diff = score.averagePity == null ? null : score.expectedAveragePity - score.averagePity
  return (
    <section className="card summary" aria-labelledby="summary-title">
      <div className="summary-head">
        <p className="eyebrow">실버 팰리스 개막 운</p>
        <span className={`badge ${tone}`}>{label}</span>
      </div>
      <p id="summary-title" className={`summary-percent ${tone}`}>
        {percent(score.topPercent)}
      </p>
      <p className="summary-sentence">{plainLuck(score.topPercent)}</p>
      <div className="scale" aria-hidden="true">
        <div className="scale-track">
          <span className={`scale-marker ${tone}`} style={{ left: `${Math.min(98, Math.max(2, score.topPercent))}%` }} />
        </div>
        <div className="scale-labels">
          <span>운 좋음</span>
          <span>평균</span>
          <span>운 나쁨</span>
        </div>
      </div>
      <dl className="summary-stats">
        <div>
          <dt>계산한 개막</dt>
          <dd>{score.pulls.toLocaleString()}회</dd>
        </div>
        <div>
          <dt>적은 5성</dt>
          <dd>{score.fiveStarCount}개</dd>
        </div>
        <div>
          <dt>평균 횟수</dt>
          <dd>
            {score.averagePity == null ? '–' : `${score.averagePity}`}
            <span className="sub">기대 {score.expectedAveragePity}</span>
          </dd>
        </div>
        {diff !== null && (
          <div>
            <dt>기대보다</dt>
            <dd className={diff >= 0 ? 'good' : 'bad'}>
              {Math.abs(diff).toFixed(1)}회 {diff >= 0 ? '빨리' : '늦게'}
            </dd>
          </div>
        )}
      </dl>
    </section>
  )
}

function verdictOf(luck: LuckScore | null, target: string, current: number): string | null {
  if (!luck) return null
  if (luck.averagePity == null) return `아직 ${target} 없이 ${current}회째예요.`
  const diff = luck.expectedAveragePity - luck.averagePity
  return `${target} 평균 ${luck.averagePity}회 · 기대 ${luck.expectedAveragePity}회보다 ${Math.abs(diff).toFixed(1)}회 ${diff >= 0 ? '빨랐어요' : '늦었어요'}`
}

/** 배너 묶음 하나의 결과 */
function StackCard({ stack }: { stack: SilverPalaceStack }) {
  const { luck, current, hardPity } = stack
  const tone = luck ? grade(luck.topPercent).tone : null
  const verdict = verdictOf(luck, stack.target, current)
  return (
    <section className="card banner" aria-labelledby={`sp-stack-${stack.kind}`}>
      <header className="banner-head">
        <div>
          <h3 id={`sp-stack-${stack.kind}`}>{stack.label}</h3>
          {verdict && <p className="banner-verdict">{verdict}</p>}
        </div>
        {luck && tone && <span className={`badge large ${tone}`}>{percent(luck.topPercent)}</span>}
      </header>
      <dl className="stats">
        <div>
          <dt>계산한 개막</dt>
          <dd>{(luck?.pulls ?? current).toLocaleString()}회</dd>
        </div>
        <div>
          <dt>{stack.target}</dt>
          <dd>
            {stack.pickups}
            {unitOf(stack.target)}
          </dd>
        </div>
        <div>
          <dt>공지 확률</dt>
          <dd>
            {ratePct(stack.baseRate)}
            <span className="sub">종합 {ratePct(stack.officialRate)}</span>
          </dd>
        </div>
      </dl>
      <div className="current-pity">
        <div className="current-pity-text">
          <span className="current-pity-now">
            지금 <b>{current}회</b>
          </span>
          <span className="current-pity-limits">
            {stack.target} 확정까지 {Math.max(0, hardPity - current)}회
          </span>
        </div>
        <CountBar count={current} hardPity={hardPity} />
      </div>
    </section>
  )
}
