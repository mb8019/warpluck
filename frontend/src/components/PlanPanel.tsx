import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent, type PointerEvent } from 'react'
import { fetchIncome, fetchPlan } from '../api'
import { josa } from '../format'
import { PLAN_WORDS, type PlanGame, type PlanSlug } from '../games'
import { SP_KINDS, loadSilverPalace, type SilverPalaceKind } from '../silverpalace'
import { pageHash } from './Navigation'
import { linesOf, loadPrefs, phaseOf, SCENARIOS, totalsOf, type Scenario } from '../income'
import type { AnalysisReport, IncomeReport, PlanOption, PullPlan } from '../types'
import { chancePct, dayLabel } from '../time'
import './PlanPanel.css'

const MAX_PULLS = 2000
/** 입력을 멈추고 이만큼 뒤에 계산한다 (글자를 칠 때마다 묻지 않게) */
const DEBOUNCE_MS = 200

/** 칸에 적은 글을 범위 안의 정수로 (비었거나 숫자가 아니면 0) */
const toInt = (text: string, max: number) => {
  const value = Math.round(Number(text))
  return Number.isFinite(value) ? Math.min(max, Math.max(0, value)) : 0
}

interface Props {
  /** 기록을 불러오는 게임(서버의 게임 정보)이거나 실버 팰리스 */
  game: PlanGame
  /** 운 분석에서 불러온 기록 (있으면 지금 스택과 확정 여부를 채울 수 있다) */
  report: AnalysisReport | null
}

/** 버전 재화의 세 가지 합계를 부르는 말 */
const SCENARIO_LABELS: Record<Scenario, string> = { free: '무과금', monthly: '월정액', pass: '월정액 + 패스' }

const isSilverPalaceKind = (key: string): key is SilverPalaceKind => (SP_KINDS as string[]).includes(key)

/**
 * 뽑기 계획: 지금 스택·확정 여부·뽑을 횟수로 원하는 픽업을 얻을 확률을 본다. 계산은 서버가 운 분석과 같은 확률 모델로 한다
 * (아무것도 저장하지 않는다). 칸을 고치면 잠깐 뒤에 다시 계산하고, 그동안은 앞의 결과를 흐리게 둔다
 */
export function PlanPanel({ game, report }: Props) {
  const wallet = PLAN_WORDS[game.slug]
  const silverPalace = game.slug === 'silverpalace'
  /** 실버 팰리스: 운 분석에 직접 적어 둔 기록 (이 브라우저에 있는 것) */
  const [typed] = useState(() => (silverPalace ? loadSilverPalace() : null))
  const [plan, setPlan] = useState<PullPlan | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  /** 고른 배너 (처음에는 서버가 정한 첫 배너) */
  const [banner, setBanner] = useState<string | null>(null)
  const [pity, setPity] = useState('0')
  const [guaranteed, setGuaranteed] = useState(false)
  const [copies, setCopies] = useState(1)
  /** 뽑을 횟수 (null = 서버 기본값: 천장 한 번) */
  const [pulls, setPulls] = useState<string | null>(null)
  const [currency, setCurrency] = useState('')
  const [tickets, setTickets] = useState('')
  /** 버전 재화의 자료 (못 받으면 그 칸만 없다: 예전 서버, 끊긴 연결) */
  const [income, setIncome] = useState<IncomeReport | null>(null)
  /** 이번 버전이 끝날 때까지 더 모이는 것을 뽑을 횟수에 더했는지 (어느 합계로) */
  const [extra, setExtra] = useState<Scenario | null>(null)
  /** 더하기 전에 적혀 있던 횟수 (더한 것을 풀면 이 값으로 돌아간다) */
  const [base, setBase] = useState(0)
  const [now] = useState(() => Date.now())
  const id = useId()

  useEffect(() => {
    const controller = new AbortController()
    setIncome(null)
    setExtra(null)
    fetchIncome(game.slug, controller.signal)
      .then(setIncome)
      .catch(() => undefined)
    return () => controller.abort()
  }, [game.slug])

  /** 지금 버전에서 오늘부터 더 모이는 양: 버전 재화 화면에서 고른 대로(고난이도 단계, 세지 않기로 한 줄) 센다 */
  const rest = useMemo(() => {
    const version = income?.versions.find((candidate) => !candidate.upcoming && phaseOf(candidate, now) === 'current')
    if (!income || !version) return null
    return { version, totals: totalsOf(linesOf(version, income.reset, loadPrefs(game.slug), now), wallet.perPull) }
  }, [income, now, game.slug, wallet.perPull])
  /** 더할 재화와 뽑기권. 실버 팰리스의 탄환은 배너마다 달라서(판별 탄환·추리 탄환) 더하지 않는다 */
  const gain = (scenario: Scenario | null) => {
    const total = scenario && rest ? rest.totals[scenario] : null
    return { jade: total?.jade ?? 0, tickets: silverPalace ? 0 : (total?.tickets ?? 0) }
  }
  const gainPulls = (scenario: Scenario | null) => Math.floor(gain(scenario).jade / wallet.perPull) + gain(scenario).tickets

  const options: PlanOption[] = plan?.banners ?? []
  const option = options.find((candidate) => candidate.key === (banner ?? plan?.banner)) ?? null
  const pityNumber = toInt(pity, option?.maxPity ?? 0)
  const pullsNumber = pulls === null ? null : toInt(pulls, MAX_PULLS)

  const certain = guaranteed && (option?.guaranteeAfterMiss ?? true)

  useEffect(() => {
    // 받아 둔 결과가 지금 칸과 같으면 다시 묻지 않는다 (처음 받은 값으로 칸을 채운 직후, 칸에서 나갈 때 등)
    if (plan && plan.game === game.slug && plan.banner === banner && plan.pity === pityNumber && plan.guaranteed === certain && plan.copies === copies && plan.pulls === pullsNumber) {
      setLoading(false)
      return
    }
    const controller = new AbortController()
    setLoading(true)
    const timer = window.setTimeout(
      () => {
        fetchPlan(
          game.slug,
          {
            banner: banner ?? undefined,
            pity: pityNumber,
            guaranteed: certain,
            copies,
            pulls: pullsNumber ?? undefined,
          },
          controller.signal,
        )
          .then((next) => {
            setPlan(next)
            setError(null)
            setLoading(false)
            // 처음 받은 값으로 칸을 채운다
            setBanner((current) => current ?? next.banner)
            setPulls((current) => current ?? String(next.pulls))
          })
          .catch((e: Error) => {
            if (controller.signal.aborted) return
            setError(e.message)
            setLoading(false)
          })
      },
      plan ? DEBOUNCE_MS : 0,
    )
    return () => {
      window.clearTimeout(timer)
      controller.abort()
    }
    // plan·option은 결과라서 다시 부르는 조건이 아니다
  }, [game.slug, banner, pityNumber, certain, copies, pullsNumber])

  /** 배너를 바꾸면 그 배너의 범위에 맞춘다 */
  const selectBanner = (next: PlanOption) => {
    setBanner(next.key)
    setCopies((current) => Math.min(current, next.maxCopies))
    setPity((current) => String(toInt(current, next.maxPity)))
    if (!next.guaranteeAfterMiss) setGuaranteed(false)
  }

  /** 재화·뽑기권을 적으면 뽑을 횟수를 맞춘다 */
  const fromWallet = (nextCurrency: string, nextTickets: string, scenario: Scenario | null = extra) => {
    setCurrency(nextCurrency)
    setTickets(nextTickets)
    // 더 모이는 재화는 가진 재화와 합친 뒤에 나눈다 (남는 재화끼리 합쳐 한 번이 더 될 수 있다)
    const more = gain(scenario)
    const total = Math.floor((toInt(nextCurrency, 10_000_000) + more.jade) / wallet.perPull) + toInt(nextTickets, MAX_PULLS) + more.tickets
    setPulls(String(Math.min(MAX_PULLS, total)))
  }

  /** 이번 버전이 끝날 때까지 더 모이는 것을 뽑을 횟수에 더하거나 뺀다 */
  const pickExtra = (scenario: Scenario | null) => {
    if (scenario === extra) return
    if (currency !== '' || tickets !== '') fromWallet(currency, tickets, scenario)
    else {
      // 횟수를 직접 적었으면 더하기 전의 횟수에 새로 더한다
      const from = extra === null ? (pullsNumber ?? 0) : base
      setBase(from)
      setPulls(String(Math.min(MAX_PULLS, from + gainPulls(scenario))))
    }
    setExtra(scenario)
  }

  // 불러온 기록에 이 배너가 있으면 지금 스택·확정 여부를 채울 수 있다
  const pool = option && report?.game === game.slug ? report.pools.find((candidate) => candidate.banner === option.key) : undefined
  // 실버 팰리스는 운 분석에 적어 둔 그 배너의 지금 횟수로 채운다 (적은 것이 있을 때만)
  const typedStack = typed && option && isSilverPalaceKind(option.key) ? typed[option.key] : undefined
  const typedCount = typedStack && (typedStack.current > 0 || typedStack.pickups.length > 0) ? typedStack.current : undefined
  const canFill = pool !== undefined || typedCount !== undefined
  const fill = () => {
    if (!option) return
    if (typedCount !== undefined) {
      setPity(String(Math.min(option.maxPity, typedCount)))
      return
    }
    if (!pool) return
    setPity(String(Math.min(option.maxPity, pool.currentPity)))
    setGuaranteed(option.guaranteeAfterMiss && pool.guaranteed === true)
  }

  if (!plan || !option) {
    return (
      <div className="plan">
        {error ? (
          <p className="card error" role="alert">
            {error}
          </p>
        ) : (
          <p className="card muted">계산하는 중이에요…</p>
        )}
      </div>
    )
  }

  const top = game.topRarityLabel
  const target = plan.copies === 1 ? '픽업' : `픽업 ${plan.copies}개`
  const rows = [...plan.needed, { chance: 1, pulls: plan.worstPulls }]
  const kind = option.weapon ? wallet.weapon : '캐릭터'

  return (
    <div className="plan">
      <section className="card plan-form" aria-labelledby={`${id}-form`}>
        <div className="card-head">
          <h2 id={`${id}-form`}>지금 상황</h2>
          {canFill && (
            <button type="button" className="ghost" onClick={fill}>
              {silverPalace ? '적어 둔 기록으로 채우기' : '불러온 기록으로 채우기'}
            </button>
          )}
        </div>

        <div className="plan-field" role="group" aria-labelledby={`${id}-banner`}>
          <span className="field-label" id={`${id}-banner`}>
            배너
          </span>
          <div className="chip-row">
            {options.map((candidate) => (
              <button key={candidate.key} type="button" className="chip" aria-pressed={candidate.key === option.key} onClick={() => selectBanner(candidate)}>
                {candidate.label}
              </button>
            ))}
          </div>
        </div>

        <div className="plan-fields">
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-pity`}>
              {wallet.pity}
            </label>
            <input
              id={`${id}-pity`}
              className="text-input number-input"
              type="number"
              inputMode="numeric"
              min={0}
              max={option.maxPity}
              value={pity}
              aria-describedby={`${id}-pity-note`}
              onChange={(event) => setPity(event.target.value)}
              onBlur={() => setPity(String(pityNumber))}
            />
            <span className="plan-note" id={`${id}-pity-note`}>
              마지막 {top} 이후 {wallet.pulled} 횟수 (0~{option.maxPity})
            </span>
          </div>
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-copies`}>
              목표
            </label>
            <select id={`${id}-copies`} className="plan-select" value={copies} onChange={(event) => setCopies(Number(event.target.value))}>
              {Array.from({ length: option.maxCopies }, (_, index) => index + 1).map((count) => (
                <option key={count} value={count}>
                  픽업 {kind} {count}개
                </option>
              ))}
            </select>
          </div>
        </div>

        {option.guaranteeAfterMiss && (
          <label className="checkbox">
            <input type="checkbox" checked={guaranteed} onChange={(event) => setGuaranteed(event.target.checked)} />
            <span>
              다음 {josa(top, '은', '는')} 픽업 확정이에요
              <span className="checkbox-note">직전 {josa(top, '이', '가')} 픽업이 아니었으면(픽뚫) 체크해 주세요.</span>
            </span>
          </label>
        )}

        <div className="plan-fields">
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-pulls`}>
              뽑을 횟수
            </label>
            <input
              id={`${id}-pulls`}
              className="text-input number-input"
              type="number"
              inputMode="numeric"
              min={0}
              max={MAX_PULLS}
              value={pulls ?? ''}
              onChange={(event) => {
                setPulls(event.target.value)
                // 횟수를 직접 고치면 재화 칸은 비우고 더한 것도 푼다 (서로 다른 숫자가 남지 않게)
                setCurrency('')
                setTickets('')
                setExtra(null)
              }}
              onBlur={() => setPulls(String(pullsNumber ?? 0))}
            />
          </div>
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-currency`}>
              또는 {wallet.currency}
            </label>
            <input
              id={`${id}-currency`}
              className="text-input number-input"
              type="number"
              inputMode="numeric"
              min={0}
              step={wallet.perPull}
              placeholder="0"
              value={currency}
              onChange={(event) => fromWallet(event.target.value, tickets)}
            />
          </div>
          <div className="plan-field">
            <label className="field-label" htmlFor={`${id}-tickets`}>
              {wallet.ticket}
            </label>
            <input
              id={`${id}-tickets`}
              className="text-input number-input"
              type="number"
              inputMode="numeric"
              min={0}
              placeholder="0"
              value={tickets}
              onChange={(event) => fromWallet(currency, event.target.value)}
            />
          </div>
        </div>
        {rest && (
          <div className="plan-field plan-income" role="group" aria-labelledby={`${id}-income`}>
            <span className="field-label" id={`${id}-income`}>
              {rest.version.version} 버전이 끝날 때까지 더 모으면
            </span>
            <div className="chip-row">
              <button type="button" className="chip" aria-pressed={extra === null} disabled={pulls === null} onClick={() => pickExtra(null)}>
                더하지 않기
              </button>
              {SCENARIOS.map((scenario) => (
                <button key={scenario} type="button" className="chip" aria-pressed={extra === scenario} disabled={pulls === null} onClick={() => pickExtra(scenario)}>
                  {SCENARIO_LABELS[scenario]} +{gainPulls(scenario).toLocaleString()}회
                </button>
              ))}
            </div>
            <span className="plan-note" aria-live="polite">
              <a href={pageHash(game.slug, 'income')}>버전 재화</a>에서 고른 대로, 오늘부터 {dayLabel(rest.version.endsAt)}까지 새로 모이는 양이에요
              {rest.version.estimatedEnd && ' (끝나는 날은 어림이에요)'}.
              {extra &&
                ` ${wallet.currency} ${gain(extra).jade.toLocaleString()}개${gain(extra).tickets > 0 ? `와 ${wallet.ticket} ${gain(extra).tickets.toLocaleString()}장을` : '를'} 더했어요.`}
              {silverPalace && ' 탄환은 배너마다 달라서 더하지 않았고, 공지에 숫자가 적힌 것만이라 실제로는 더 받아요.'}
            </span>
          </div>
        )}
        <p className="hint">
          {wallet.currency} {wallet.perPull}개를 {game.pullTerm} 1회로 계산해요. {josa(wallet.currency, '이나', '나')} {josa(wallet.ticket, '을', '를')} 적으면 뽑을 횟수가 맞춰져요.
          {!canFill && (
            <>
              {' '}
              <a href={pageHash(game.slug, 'luck')}>운 분석</a>
              {silverPalace ? '에 기록을 적어 두면' : '에서 기록을 불러오면'} {josa(wallet.pity, '을', '를')} 한 번에 채울 수 있어요.
            </>
          )}
        </p>
      </section>

      {error && (
        <p className="card error" role="alert">
          {error}
        </p>
      )}

      <section className="card plan-result" aria-labelledby={`${id}-result`} data-loading={loading || undefined}>
        <div className="card-head">
          <h2 id={`${id}-result`}>결과</h2>
          <span className="badge subtle">{plan.label}</span>
        </div>
        <p className="plan-hero" aria-live="polite">
          <span className="plan-hero-label">
            {plan.pulls.toLocaleString()}회 안에 {josa(target, '을', '를')} 얻을 확률
          </span>
          <strong className="plan-hero-value">{chancePct(plan.chance)}</strong>
        </p>
        <dl className="stats">
          <div>
            <dt>평균</dt>
            <dd>{plan.expectedPulls.toFixed(1)}회</dd>
          </div>
          <div>
            <dt>가장 나쁜 경우</dt>
            <dd>{plan.worstPulls.toLocaleString()}회</dd>
          </div>
          {silverPalace ? (
            <div>
              <dt>확정 횟수</dt>
              <dd>{plan.hardPity}회</dd>
            </div>
          ) : (
            <div>
              <dt>확정 전 픽업 확률</dt>
              <dd>{plan.guaranteeAfterMiss ? `${+(plan.wantedRate * 100).toFixed(2)}%` : '늘 픽업'}</dd>
            </div>
          )}
        </dl>

        <PlanChart plan={plan} />

        <table className="cost-table plan-table">
          <caption className="visually-hidden">확률별로 필요한 횟수</caption>
          <thead>
            <tr>
              <th scope="col">얻을 확률</th>
              <th scope="col">필요한 횟수</th>
              <th scope="col">{wallet.currency}</th>
              <th scope="col">내 계획</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.chance}>
                <th scope="row">
                  {row.chance >= 1 ? '100%' : `${Math.round(row.chance * 100)}%`}
                  {row.chance >= 1 && <span className="sub">확정</span>}
                </th>
                <td>{row.pulls.toLocaleString()}회</td>
                <td className="cost-value">{(row.pulls * wallet.perPull).toLocaleString()}</td>
                <td>{plan.pulls >= row.pulls ? '충분해요' : `${(row.pulls - plan.pulls).toLocaleString()}회 더`}</td>
              </tr>
            ))}
          </tbody>
        </table>

        {silverPalace ? (
          <p className="hint">
            운 분석과 같은 확률 모델로 모든 경우를 계산한 값이에요 (흉내 뽑기가 아니라 매번 같은 값이 나와요). 기본 확률(0.4%)과 확정 횟수({plan.hardPity}회),
            확률이 오르는 구간은 공식 공지의 숫자예요: {plan.softPityStart}번째부터 매회 올라요(확정 바로 앞에{' '}
            {option.weapon ? '14.4%' : '30%'}). 그 사이는 고르게 오른다고 봤어요. {note(game.slug, option)}
          </p>
        ) : (
          <p className="hint">
            운 분석과 같은 확률 모델로 모든 경우를 계산한 값이에요 (흉내 뽑기가 아니라 매번 같은 값이 나와요). 기본 확률·천장은 게임 공지,
            소프트 천장 구간은 커뮤니티 추정치예요{game.slug === 'wuwa' ? ' (명조는 소프트 천장 없이 계산해서 실제보다 조금 박하게 나와요)' : ''}.{' '}
            {note(game.slug, option)}
          </p>
        )}
      </section>
    </div>
  )
}

/** 배너마다 다른 가정을 한 줄로 */
function note(game: PlanSlug, option: PlanOption): string {
  if (game === 'silverpalace') {
    return '확정 획득 카운트는 한정 5성만 세요. 한정이 아닌 5성이 나와도 카운트는 그대로 쌓여서, 놓친 뒤 확정이 따로 없어요.'
  }
  if (!option.guaranteeAfterMiss) return '이 배너는 5성이 늘 픽업 무기라 놓치는 일이 없어요.'
  if (game === 'genshin' && option.weapon) {
    return '원신 무기는 픽업 무기가 둘이라 원하는 무기가 나올 확률을 75%의 절반(37.5%)으로 보고, 한 번 놓치면 신의 궤도로 다음은 확정으로 계산해요.'
  }
  if (game === 'genshin') return '원신 캐릭터는 「별빛 포착」을 넣은 평균 픽업 확률 55%로 계산해요.'
  if (game === 'starrail' && !option.weapon) return '스타레일 캐릭터는 픽뚫 목록에 픽업 캐릭터가 들어 있어서 픽업 확률이 56.25%예요.'
  return '픽업이 아니면 다음 최고 등급은 픽업 확정이에요.'
}

const CHART = { left: 44, right: 18, top: 26, bottom: 30 }
/** "내 계획 1,260회 · 99.9% 이상"이 들어갈 너비 (13px 굵은 글자) */
const LABEL_ROOM = 190

/** 가로축 눈금 간격: 눈금이 6개를 넘지 않는 가장 작은 깔끔한 수 */
const tickStep = (max: number) => [10, 20, 25, 50, 100, 200, 250, 500].find((step) => max / step <= 6) ?? 1000

/**
 * 횟수별 누적 확률 그래프 (선 하나 + 옅은 면). 내 계획(뽑을 횟수)에 점을 찍고, 가리키거나 방향키로 움직이면 그 횟수의 확률을 보여 준다.
 * 색은 게임 강조색 하나만 쓰고 글자는 글자색을 쓴다. 같은 숫자는 아래 표에도 있다
 */
function PlanChart({ plan }: { plan: PullPlan }) {
  const frame = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(640)
  /** 가리키는 점 (points의 번호). 없으면 내 계획만 보인다 */
  const [active, setActive] = useState<number | null>(null)

  useEffect(() => {
    const element = frame.current
    if (!element) return
    const update = () => setWidth(Math.max(260, Math.round(element.clientWidth)))
    update()
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(update)
    observer.observe(element)
    return () => observer.disconnect()
  }, [])

  // 계획이 바뀌면 가리키던 점은 잊는다
  useEffect(() => setActive(null), [plan])

  const height = width < 420 ? 190 : 230
  const points = useMemo(() => [{ pulls: 0, chance: 0 }, ...plan.curve], [plan])
  const max = plan.worstPulls
  const x = (pulls: number) => CHART.left + (Math.min(pulls, max) / max) * (width - CHART.left - CHART.right)
  const y = (chance: number) => height - CHART.bottom - chance * (height - CHART.top - CHART.bottom)
  const line = points.map((point, index) => `${index === 0 ? 'M' : 'L'}${x(point.pulls).toFixed(1)} ${y(point.chance).toFixed(1)}`).join(' ')
  const area = `${line} L${x(max).toFixed(1)} ${y(0).toFixed(1)} L${x(0).toFixed(1)} ${y(0).toFixed(1)} Z`
  const step = tickStep(max)
  const ticks = Array.from({ length: Math.floor(max / step) + 1 }, (_, index) => index * step)
  const mine = { pulls: Math.min(plan.pulls, max), chance: plan.chance }
  const shown = active === null ? null : points[active]

  const nearest = (clientX: number) => {
    const box = frame.current?.getBoundingClientRect()
    if (!box) return null
    const pulls = ((clientX - box.left - CHART.left) / (width - CHART.left - CHART.right)) * max
    let best = 0
    for (let index = 1; index < points.length; index++) {
      if (Math.abs(points[index].pulls - pulls) < Math.abs(points[best].pulls - pulls)) best = index
    }
    return best
  }

  const onPointer = (event: PointerEvent<HTMLDivElement>) => setActive(nearest(event.clientX))

  const onKey = (event: KeyboardEvent<HTMLDivElement>) => {
    // 처음 누르면 내 계획에 가장 가까운 점에서 시작한다
    const start = active ?? points.reduce((best, point, index) => (Math.abs(point.pulls - mine.pulls) < Math.abs(points[best].pulls - mine.pulls) ? index : best), 0)
    const move = (next: number) => {
      event.preventDefault()
      setActive(Math.max(0, Math.min(points.length - 1, next)))
    }
    if (event.key === 'ArrowRight' || event.key === 'ArrowUp') move(active === null ? start : start + 1)
    else if (event.key === 'ArrowLeft' || event.key === 'ArrowDown') move(active === null ? start : start - 1)
    else if (event.key === 'Home') move(0)
    else if (event.key === 'End') move(points.length - 1)
    else if (event.key === 'Escape') setActive(null)
  }

  const focus = shown ?? mine
  // 선은 오른쪽 위로 올라가므로 점의 왼쪽 위가 비어 있다: 글은 거기에 쓰고, 왼쪽에 자리가 없을 때만 오른쪽에 쓴다
  const labelLeft = x(mine.pulls) - CHART.left > LABEL_ROOM
  const tipLeft = shown ? x(shown.pulls) > width * 0.6 : false

  return (
    <div
      ref={frame}
      className="plan-chart"
      role="slider"
      tabIndex={0}
      aria-label="횟수별 확률 살펴보기"
      aria-orientation="horizontal"
      aria-valuemin={0}
      aria-valuemax={max}
      aria-valuenow={focus.pulls}
      aria-valuetext={`${focus.pulls}회 안에 ${chancePct(focus.chance)}`}
      onPointerMove={onPointer}
      onPointerDown={onPointer}
      onPointerLeave={() => setActive(null)}
      onKeyDown={onKey}
      onBlur={() => setActive(null)}
    >
      <svg width={width} height={height} viewBox={`0 0 ${width} ${height}`} aria-hidden="true" focusable="false">
        {[0, 0.25, 0.5, 0.75, 1].map((level) => (
          <g key={level}>
            <line className="plan-grid" x1={CHART.left} x2={width - CHART.right} y1={y(level)} y2={y(level)} />
            <text className="plan-axis" x={CHART.left - 8} y={y(level)} textAnchor="end" dominantBaseline="middle">
              {level * 100}%
            </text>
          </g>
        ))}
        {ticks.map((tick) => (
          <text key={tick} className="plan-axis" x={x(tick)} y={height - CHART.bottom + 18} textAnchor="middle">
            {tick === 0 ? '0' : `${tick}회`}
          </text>
        ))}
        <path className="plan-area" d={area} />
        <path className="plan-line" d={line} />
        {/* 내 계획 */}
        <line className="plan-mark" x1={x(mine.pulls)} x2={x(mine.pulls)} y1={y(mine.chance)} y2={y(0)} />
        <circle className="plan-dot" cx={x(mine.pulls)} cy={y(mine.chance)} r={5} />
        {!shown && (
          <text className="plan-label" x={x(mine.pulls) + (labelLeft ? -8 : 10)} y={Math.max(14, y(mine.chance) - 12)} textAnchor={labelLeft ? 'end' : 'start'}>
            내 계획 {mine.pulls}회 · {chancePct(mine.chance)}
          </text>
        )}
        {shown && (
          <>
            <line className="plan-cross" x1={x(shown.pulls)} x2={x(shown.pulls)} y1={CHART.top - 8} y2={y(0)} />
            <circle className="plan-dot" cx={x(shown.pulls)} cy={y(shown.chance)} r={5} />
          </>
        )}
      </svg>
      {shown && (
        <div className="plan-tooltip" style={tipLeft ? { right: width - x(shown.pulls) + 10 } : { left: x(shown.pulls) + 10 }}>
          <strong>{chancePct(shown.chance)}</strong>
          <span>{shown.pulls}회 안에</span>
        </div>
      )}
    </div>
  )
}
