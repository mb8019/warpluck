import { useEffect, useId, useMemo, useRef, useState, type FormEvent } from 'react'
import { fetchStarforceHistory } from '../api'
import { addDays, analyze, chunks, FIRST_DAY, topLabel, verdict, type Attempt, type Luck } from '../starforceLuck'

const KST = 'Asia/Seoul'
/** 한 번에 받는 날 수 (서버의 한도와 같다) */
const CHUNK_DAYS = 16
/** 이보다 적으면 "참고만"이라고 적는다 */
const FEW = 30
/** 장비 표에 보여 주는 수 */
const ITEMS = 8
const KEY_SHAPE = /^[A-Za-z0-9_-]{10,300}$/

const PERIODS = [
  { key: '30', label: '최근 30일', days: 30 },
  { key: '90', label: '최근 90일', days: 90 },
  { key: '180', label: '최근 180일', days: 180 },
  { key: '365', label: '최근 1년', days: 365 },
  { key: 'all', label: '2025년 3월 개편 뒤 전부', days: 0 },
] as const
type Period = (typeof PERIODS)[number]['key']

/** 받은 기록. 화면을 옮겨 다녀도 남게 이 탭의 메모리에만 둔다 (새로 고치면 사라진다. 브라우저에 저장하지 않는다) */
interface Kept {
  attempts: Attempt[]
  from: string
  to: string
  /** 받으려던 첫날 (중간에 멈췄으면 from보다 앞이다) */
  wanted: string
  truncated: boolean
  unread: number
}
let kept: Kept | null = null

/** 한국 시간 오늘 (YYYY-MM-DD) */
const todayKey = () => new Date().toLocaleDateString('sv-SE', { timeZone: KST })

const daysBetween = (from: string, to: string) => Math.round((Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / 86_400_000) + 1

/** "2026년 11월 30일" */
const dayLabel = (day: string) => new Date(`${day}T12:00:00+09:00`).toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric', timeZone: KST })

/** 소수 한 자리로 반올림 (더하다 생긴 아주 작은 오차로 15.75가 15.7이 되지 않게 살짝 올려서) */
const tenth = (value: number) => Math.round(value * 10 + 1e-6) / 10
const pct = (ratio: number) => `${tenth(ratio * 100).toFixed(1)}%`
const count = (value: number) => value.toLocaleString('ko-KR')
/** 기댓값: 소수 한 자리 */
const about = (value: number) => tenth(value).toLocaleString('ko-KR', { minimumFractionDigits: 1, maximumFractionDigits: 1 })
/** "+3.2번" / "-1.5번" */
const gap = (actual: number, expected: number) => {
  const diff = actual - expected
  return `${diff >= 0 ? '+' : '−'}${about(Math.abs(diff))}번`
}

function Summary({ luck }: { luck: Luck }) {
  return (
    <dl className="stats sfl-summary">
      <div>
        <dt>성공 운</dt>
        {luck.successTop === null ? (
          <dd className="text">견줄 시도가 없어요</dd>
        ) : (
          <dd data-testid="success-luck">
            {verdict(luck.successTop)}
            <span className="sub">{topLabel(luck.successTop)}</span>
          </dd>
        )}
        {luck.successTop !== null && (
          <dd className="sfl-detail" data-testid="success-detail">
            성공 {count(luck.successes)}번 · 기대 {about(luck.expectedSuccess)}번 ({gap(luck.successes, luck.expectedSuccess)})
          </dd>
        )}
      </div>
      <div>
        <dt>파괴 운</dt>
        {luck.destroyTop === null ? (
          <dd className="text">터질 수 있는 시도가 없었어요</dd>
        ) : (
          <dd data-testid="destroy-luck">
            {verdict(luck.destroyTop)}
            <span className="sub">{topLabel(luck.destroyTop)}</span>
          </dd>
        )}
        {luck.destroyTop !== null && (
          <dd className="sfl-detail" data-testid="destroy-detail">
            파괴 {count(luck.destroys)}번 · 기대 {about(luck.expectedDestroy)}번 ({gap(luck.destroys, luck.expectedDestroy)}) · 터질 수 있던 시도 {count(luck.risky)}번
          </dd>
        )}
      </div>
      <div>
        <dt>견준 시도</dt>
        <dd>
          {count(luck.compared)}번<span className="sub">받은 기록 {count(luck.total)}번</span>
        </dd>
        {luck.streak > 1 && <dd className="sfl-detail">가장 길게 이어진 실패 {count(luck.streak)}번</dd>}
      </div>
    </dl>
  )
}

function Stars({ luck }: { luck: Luck }) {
  const id = useId()
  return (
    <section className="card" aria-labelledby={`${id}-stars`}>
      <div className="card-head">
        <h2 id={`${id}-stars`}>별마다의 성공률</h2>
      </div>
      <p className="hint">막대는 실제 성공률, 세로선은 기대 성공률이에요. 시도가 적은 별은 차이가 크게 보여요.</p>
      <ul className="sfl-chart">
        {luck.rows.map((row) => {
          const actual = row.successes / row.tries
          const expected = row.expectedSuccess / row.tries
          return (
            <li key={row.star} className="sfl-row">
              <span className="sfl-star">
                {row.star} → {row.star + 1}성
              </span>
              <span className="sfl-track" aria-hidden="true">
                <span className="sfl-fill" style={{ width: `${Math.min(100, actual * 100)}%` }} />
                <span className="sfl-mark" style={{ left: `${Math.min(100, expected * 100)}%` }} />
              </span>
              <span className="sfl-nums">
                실제 {pct(actual)}
                <span className="sub">
                  기대 {pct(expected)} · {count(row.tries)}번
                </span>
              </span>
            </li>
          )
        })}
      </ul>
      <details className="stats-table">
        <summary>표로 보기</summary>
        <div className="starforce-scroll" tabIndex={0} role="region" aria-label="별마다의 시도와 기댓값 표">
          <table className="cost-table sfl-table">
            <thead>
              <tr>
                <th scope="col">강화</th>
                <th scope="col">시도</th>
                <th scope="col">성공</th>
                <th scope="col">기대 성공</th>
                <th scope="col">파괴</th>
                <th scope="col">기대 파괴</th>
              </tr>
            </thead>
            <tbody>
              {luck.rows.map((row) => (
                <tr key={row.star}>
                  <th scope="row">
                    {row.star} → {row.star + 1}성
                  </th>
                  <td className="cost-value">{count(row.tries)}</td>
                  <td className="cost-value">{count(row.successes)}</td>
                  <td className="cost-value">{about(row.expectedSuccess)}</td>
                  <td className="cost-value">{count(row.destroys)}</td>
                  <td className="cost-value">{row.expectedDestroy > 0 ? about(row.expectedDestroy) : '–'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </section>
  )
}

function Items({ luck }: { luck: Luck }) {
  const id = useId()
  if (luck.items.length === 0) return null
  const shown = luck.items.slice(0, ITEMS)
  return (
    <section className="card" aria-labelledby={`${id}-items`}>
      <div className="card-head">
        <h2 id={`${id}-items`}>많이 강화한 장비</h2>
        {luck.items.length > shown.length && <span className="badge subtle">{count(luck.items.length)}개 가운데 {shown.length}개</span>}
      </div>
      <div className="starforce-scroll" tabIndex={0} role="region" aria-label="장비마다의 시도 표">
        <table className="cost-table sfl-table sfl-items">
          <thead>
            <tr>
              <th scope="col">장비</th>
              <th scope="col">시도</th>
              <th scope="col">성공</th>
              <th scope="col">파괴</th>
              <th scope="col">가장 높은 별</th>
            </tr>
          </thead>
          <tbody>
            {shown.map((item) => (
              <tr key={item.item}>
                <th scope="row">{item.item}</th>
                <td className="cost-value">{count(item.tries)}</td>
                <td className="cost-value">{count(item.successes)}</td>
                <td className="cost-value">{count(item.destroys)}</td>
                <td className="cost-value">{item.top}성</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  )
}

/**
 * 메이플스토리 스타포스 운 분석(#maplestory/starluck): 방문자가 자기 넥슨 Open API 키를 넣으면 서버가 그 키로 강화 기록을 받아 오고,
 * 시도마다의 확률과 견줘 성공·파괴가 기대보다 많았는지 보여 준다. 키는 받는 동안만 쓰고 어디에도 저장하지 않는다
 * (이 화면을 떠나면 사라진다). 받은 기록은 이 탭의 메모리에만 있다
 */
export function StarforceLuckPanel() {
  const id = useId()
  const [key, setKey] = useState('')
  const [period, setPeriod] = useState<Period>('90')
  const [result, setResult] = useState<Kept | null>(kept)
  const [progress, setProgress] = useState<{ done: number; total: number } | null>(null)
  const [error, setError] = useState<string | null>(null)
  const running = useRef<AbortController | null>(null)
  const resultHead = useRef<HTMLHeadingElement>(null)

  // 화면을 떠나면 받던 것을 멈춘다
  useEffect(() => () => running.current?.abort(), [])

  const luck = useMemo(() => (result ? analyze(result.attempts) : null), [result])

  const keep = (next: Kept | null) => {
    kept = next
    setResult(next)
  }

  const start = async (event: FormEvent) => {
    event.preventDefault()
    if (running.current) return
    const trimmed = key.trim()
    if (!KEY_SHAPE.test(trimmed)) {
      setError('넥슨 API 키의 모양이 아니에요. 키를 그대로 붙여 넣어 주세요.')
      return
    }
    const to = todayKey()
    const days = PERIODS.find((option) => option.key === period)?.days ?? 90
    const wanted = days === 0 ? FIRST_DAY : addDays(to, -(days - 1))
    const from = wanted < FIRST_DAY ? FIRST_DAY : wanted
    const parts = chunks(from, to, CHUNK_DAYS)
    if (parts.length === 0) {
      // 기기의 날짜가 받을 수 있는 첫날보다 앞이다
      setError('이 기기의 날짜가 맞지 않아서 받을 기간을 정하지 못했어요. 날짜와 시간을 확인해 주세요.')
      return
    }
    const total = daysBetween(from, to)
    const controller = new AbortController()
    running.current = controller
    setError(null)
    setProgress({ done: 0, total })
    let attempts: Attempt[] = []
    let reached: string | null = null
    let truncated = false
    let unread = 0
    try {
      for (const part of parts) {
        const history = await fetchStarforceHistory(trimmed, part.from, part.to, controller.signal)
        attempts = attempts.concat(history.attempts)
        truncated = truncated || history.truncated === true
        unread += typeof history.unread === 'number' && history.unread > 0 ? history.unread : 0
        reached = part.from
        setProgress({ done: daysBetween(part.from, to), total })
      }
    } catch (e) {
      if (!controller.signal.aborted) setError((e as Error).message)
    } finally {
      running.current = null
      setProgress(null)
      // 중간에 멈췄어도 받은 데까지는 보여 준다
      if (reached) {
        keep({ attempts, from: reached, to, wanted: from, truncated, unread })
        requestAnimationFrame(() => resultHead.current?.focus())
      }
    }
  }

  const stop = () => running.current?.abort()

  const partial = result && result.from > result.wanted
  return (
    <div className="plan starforce-luck">
      <form className="card plan-form" onSubmit={start} aria-labelledby={`${id}-form`}>
        <div className="card-head">
          <h2 id={`${id}-form`}>기록 받기</h2>
        </div>
        <p className="hint">
          <a href="https://openapi.nexon.com/ko/my-application/" target="_blank" rel="noreferrer">
            넥슨 Open API
          </a>
          에 넥슨 계정으로 로그인해 메이플스토리 애플리케이션을 등록하면 API 키가 나와요. 그 키로 내 계정의 스타포스 강화 기록을 받아요.
        </p>
        <div className="plan-fields">
          <div className="plan-field sfl-key">
            <label className="field-label" htmlFor={`${id}-key`}>
              넥슨 API 키
            </label>
            <input
              id={`${id}-key`}
              className="text-input"
              type="password"
              autoComplete="off"
              spellCheck={false}
              data-1p-ignore
              data-lpignore="true"
              maxLength={400}
              value={key}
              disabled={!!progress}
              aria-describedby={`${id}-key-note`}
              onChange={(event) => setKey(event.target.value)}
            />
            <span className="plan-note" id={`${id}-key-note`}>
              키는 기록을 받는 동안만 쓰고, 서버에도 이 브라우저에도 저장하지 않아요. 새로 고치면 다시 넣어야 해요.
            </span>
          </div>
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-period`}>
              기간
            </label>
            <select id={`${id}-period`} className="plan-select" value={period} disabled={!!progress} onChange={(event) => setPeriod(event.target.value as Period)}>
              {PERIODS.map((option) => (
                <option key={option.key} value={option.key}>
                  {option.label}
                </option>
              ))}
            </select>
            <span className="plan-note">넥슨은 하루 치씩 줘서 하루마다 요청 하나를 써요 (개발 단계 키는 하루 1,000번까지). 90일이면 30초쯤 걸려요.</span>
          </div>
        </div>
        <div className="sfl-actions">
          {progress ? (
            // key를 따로 둔다: 같은 요소를 다시 쓰면 "그만 받기"를 누른 클릭이, 그사이 "기록 받기"로 바뀐 단추의 제출이 돼서 곧바로 다시 받는다
            <button key="stop" type="button" className="ghost" onClick={stop}>
              그만 받기
            </button>
          ) : (
            <button key="start" type="submit" className="primary" disabled={key.trim() === ''}>
              기록 받기
            </button>
          )}
          {result && !progress && (
            <button type="button" className="ghost" onClick={() => keep(null)}>
              결과 지우기
            </button>
          )}
        </div>
        {progress && (
          <div className="sfl-progress" role="status">
            <progress max={progress.total} value={progress.done} aria-label="기록을 받은 날 수" />
            <span>
              {count(progress.total)}일 가운데 {count(progress.done)}일을 받았어요…
            </span>
          </div>
        )}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
      </form>

      {result && luck && (
        <>
          <section className="card plan-result" aria-labelledby={`${id}-result`}>
            <div className="card-head">
              <h2 id={`${id}-result`} tabIndex={-1} ref={resultHead}>
                결과
              </h2>
              <span className="badge subtle">
                {dayLabel(result.from)} ~ {dayLabel(result.to)}
              </span>
            </div>
            {partial && <p className="hint">받다가 멈춰서 {dayLabel(result.from)}부터의 기록만 견줬어요.</p>}
            {luck.total === 0 ? (
              <p className="muted">이 기간에는 스타포스 강화 기록이 없어요. 방금 한 강화는 5분쯤 뒤부터 보여요.</p>
            ) : (
              <>
                <Summary luck={luck} />
                {luck.compared > 0 && luck.compared < FEW && <p className="hint">견준 시도가 적어서 참고만 해 주세요. 시도가 많을수록 운이 또렷하게 보여요.</p>}
                <p className="hint">
                  “상위 12%”는 같은 시도를 100명이 했을 때 12번째쯤으로 잘 풀렸다는 뜻이에요. 성공 운은 성공한 횟수를, 파괴 운은 터진 횟수를 그때의 확률과 견준 것이에요.
                </p>
                {(luck.left.sure > 0 || luck.left.special > 0 || luck.left.unknown > 0 || luck.left.old > 0 || result.unread > 0 || result.truncated) && (
                  <ul className="sfl-left" aria-label="견주지 않은 시도">
                    {luck.left.sure > 0 && <li>성공이 확정이던 시도(5·10·15성 100% 이벤트 등) {count(luck.left.sure)}번은 운과 상관없어서 뺐어요.</li>}
                    {luck.left.special > 0 && <li>슈페리얼 장비, 강화권, 프로텍트 실드를 쓴 시도 {count(luck.left.special)}번은 확률이 달라서 뺐어요.</li>}
                    {luck.left.old > 0 && <li>2025년 3월 개편 전의 시도 {count(luck.left.old)}번은 규칙이 달라서 뺐어요.</li>}
                    {luck.left.unknown + result.unread > 0 && <li>넥슨이 준 값을 읽지 못한 시도 {count(luck.left.unknown + result.unread)}번은 뺐어요.</li>}
                    {result.truncated && <li>하루에 강화가 아주 많았던 날은 앞의 10,000번만 받았어요.</li>}
                  </ul>
                )}
              </>
            )}
          </section>
          {luck.compared > 0 && <Stars luck={luck} />}
          {luck.compared > 0 && <Items luck={luck} />}
        </>
      )}
      <p className="hint sfl-credit">Data based on NEXON Open API · 확률은 스타포스 계산과 같은 표를 써요. 2025년 3월 20일 개편 뒤의 기록만 견줘요.</p>
    </div>
  )
}
