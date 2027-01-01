import { useEffect, useMemo, useState } from 'react'
import { ApiError, fetchIncome } from '../api'
import {
  daysOf,
  groupsOf,
  isPaid,
  linesOf,
  loadPrefs,
  phaseOf,
  savePrefs,
  SCENARIOS,
  totalsOf,
  withPick,
  type IncomeLine,
  type IncomePrefs,
  type IncomeTotal,
  type Phase,
  type Scenario,
} from '../income'
import { dateLabel, dayLabel, untilLabel } from '../time'
import type { IncomeReport, IncomeVersion, SiteGame } from '../types'
import { CheckedBadge } from './CheckedBadge'
import { pageHash } from './Navigation'
import './IncomePanel.css'

const GROUP_LABELS = new Map<string, string>([
  ['routine', '날마다·주마다'],
  ['endgame', '고난이도'],
  ['event', '버전 이벤트'],
  ['story', '스토리'],
  ['explore', '탐사·업적'],
  ['gift', '보상·선물'],
  ['paid', '돈을 쓰면 (월정액·패스)'],
  ['extra', '고르면 더하는 것'],
])

const SCENARIO_LABELS: Record<Scenario, string> = { free: '무과금', monthly: '월정액', pass: '월정액 + 패스' }
const UNITS = { daily: '일', weekly: '주', monthly: '달', once: '' } as const
const WEEKDAYS = ['월', '화', '수', '목', '금', '토', '일']

/** 게임마다 다른 말 (숫자와 항목은 서버가 주고, 설명 글만 여기서 가른다) */
interface IncomeWords {
  /** 끝나는 날을 어림했을 때의 안내 */
  estimatedEnd: string
  /** 고난이도 단계를 고르는 곳 아래의 설명 */
  levels: string
  /** 월정액을 어떻게 셌는지 */
  monthly: string
  /** 넣지 않은 것 */
  left: string
  /** 조사한 숫자의 출처 */
  wiki: string
  /** 아직 넣지 못한 것이 많은 게임의 안내 (합계 위에 크게 보여 준다) */
  partial?: string
  /** 숫자의 출처를 위키 대신 이 글로 알린다 */
  source?: string
}

const WORDS: Record<string, IncomeWords> = {
  starrail: {
    estimatedEnd: '끝나는 날은 공지에 아직 없어서 6주로 어림했어요.',
    levels: '혼돈의 기억·허구 이야기·종말의 환영 한 기수마다 받는 양이에요. 이 버전에 새로 열리는 기수만 세요.',
    monthly: '월정액은 하루 90에, 살 때 받는 300을 30일로 나눠 하루 100으로 셌어요.',
    left: '화폐 전쟁의 새 시즌 보상, 웹 이벤트와 추첨은 넣지 않았어요.',
    wiki: 'https://honkai-star-rail.fandom.com/wiki/Version',
  },
  wuwa: {
    estimatedEnd: '끝나는 날은 공지에 딱 적혀 있지 않아서, 출석 이벤트가 끝나는 다음 날로 어림했어요.',
    levels: '역경의 탑과 죽음의 노래와 바닷속 폐허에서 받는 양이에요. 4주마다 새로 열려서(한 번에 800까지) 한 주 몫으로 나눠 세요.',
    monthly: '월정액은 하루 90에, 살 때 받는 300을 30일로 나눠 하루 100으로 셌어요.',
    left: '웹 이벤트와 추첨, 캐릭터 체험, 새 지역의 보물상자, 산호로 바꾸는 티켓, 무기 튜닝에만 쓰는 티켓은 넣지 않았어요.',
    wiki: 'https://wutheringwaves.fandom.com/wiki/Version',
  },
  genshin: {
    estimatedEnd: '끝나는 날은 다음 버전의 점검 예고가 올라와야 알 수 있어서 6주로 어림했어요.',
    levels: '달마다 16일에 새로 열리는 나선 비경(800·600·400)과 1일에 열리는 현실 속 환상극(1,000·800·440)에서 받는 양이에요. 이 버전에 새로 열리는 것만 세요.',
    monthly: '월정액은 하루 90에, 살 때 받는 300을 30일로 나눠 하루 100으로 셌어요.',
    left: '새 지역의 보물상자·눈동자·신상 보상, 웹 이벤트와 추첨, 만남의 인연은 넣지 않았어요.',
    wiki: 'https://genshin-impact.fandom.com/wiki/Version',
  },
  zzz: {
    estimatedEnd: '공지에 적힌 끝나는 날이 지났는데 새 버전 공지가 아직 없어서, 끝나는 날을 어림했어요.',
    levels: '2주마다 새로 열리는 시유 방어전 격변 구간(780·520·260)과 위험한 강습전(300·200·150)에서 받는 양이에요. 이 버전에 새로 열리는 것만 세요.',
    monthly: '월정액은 하루 90에, 살 때 받는 300을 30일로 나눠 하루 100으로 셌어요.',
    left: '새 지역 탐사 보상, 에이전트가 있어야 하는 의뢰, 웹 이벤트와 추첨, 신문 가판대 복권, Bangboo 티켓은 넣지 않았어요.',
    wiki: 'https://zenless-zone-zero.fandom.com/wiki/Version',
  },
  silverpalace: {
    estimatedEnd: '끝나는 날은 공지에 아직 없어서 어림했어요.',
    levels: '',
    monthly: '월정액은 공지에 숫자가 없어서 아직 넣지 못했어요. 그래서 무과금과 월정액의 횟수가 같아요.',
    left: '날마다·주마다 받는 리액터 결정, 이벤트·스토리 보상, 상설 개막에만 쓰는 재연의 탄환, 돈으로 사는 상자는 넣지 않았어요.',
    wiki: 'https://silverpalace.elementagames.com/ko-kr/news',
    partial: '지금은 공식 공지와 공식 유튜브 게시글에 숫자가 적힌 것만 넣었어요. 날마다·주마다 받는 리액터 결정과 이벤트·스토리 보상은 공지에 숫자가 없어서 빠져 있어요. 실제로는 이보다 많이 받아요.',
    source: '숫자는 공식 공지와 공식 유튜브 게시글에 적힌 것만 옮겼어요.',
  },
}

const num = (value: number) => value.toLocaleString('ko-KR')

/** 초기화 시각을 한국 시간으로: 서버 시간(UTC+8) 4시 → "오전 5시" */
function resetLabel(reset: IncomeReport['reset']): { hour: string; weekday: string } {
  const shifted = reset.hour - reset.offsetHours + 9
  const hour = ((shifted % 24) + 24) % 24
  // 한국 시간으로 날이 넘어가면 요일도 하루 밀린다
  const weekday = (((reset.weekday - 1 + Math.floor(shifted / 24)) % 7) + 7) % 7
  return { hour: `${hour < 12 ? '오전' : '오후'} ${hour % 12 === 0 ? 12 : hour % 12}시`, weekday: `${WEEKDAYS[weekday]}요일` }
}

/** 메뉴에 적는 버전 이름: "4.8 예상", "4.7 지금", "4.6" */
const tabLabel = (version: IncomeVersion, phase: Phase) => (version.upcoming ? `${version.version} 예상` : phase === 'current' ? `${version.version} 지금` : version.version)

/** "2,520" · "티켓 10장" · "680 + 티켓 4장" */
function amountLabel(jade: number, tickets: number): string {
  if (tickets > 0 && jade > 0) return `${num(jade)} + 티켓 ${num(tickets)}장`
  if (tickets > 0) return `티켓 ${num(tickets)}장`
  return num(jade)
}

/** "60 × 42일", "티켓 5장 × 2달": 여러 번 받는 줄의 셈 */
function timesLabel(line: IncomeLine): string | null {
  if (line.item.kind === 'once') return null
  const each = line.item.tickets > 0 && line.each === 0 ? `티켓 ${num(line.item.tickets)}장` : num(line.each)
  return `${each} × ${num(line.times)}${UNITS[line.item.kind]}`
}

function Total({ label, total, currency, primary }: { label: string; total: IncomeTotal; currency: string; primary?: boolean }) {
  return (
    <div className="income-total" data-primary={primary ? '' : undefined}>
      <dt>{label}</dt>
      <dd>
        <b className="income-pulls">
          {num(total.pulls)}
          <span>회</span>
        </b>
        <span className="income-total-sub">
          {currency} {num(total.jade)}
          {total.tickets > 0 && ` · 티켓 ${num(total.tickets)}장`}
        </span>
      </dd>
    </div>
  )
}

/**
 * 버전 재화(#게임/income): 한 버전 동안 새로 얻을 수 있는 뽑기 재화를 항목마다 더해, 돈을 안 쓸 때·월정액·월정액과 패스로 나눠 보여 준다.
 * 항목은 서버가 준다(게임 규칙, 공식 버전 업데이트 안내의 글, 조사해 넣은 이벤트·스토리 자료). 한 번만 받는 예전 콘텐츠는 없다.
 * 세지 않을 줄과 고난이도를 얼마나 깨는지는 이 브라우저에만 기억한다
 */
export function IncomePanel({ game }: { game: string }) {
  const [data, setData] = useState<IncomeReport | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [chosen, setChosen] = useState<string | null>(null)
  const [prefs, setPrefs] = useState<IncomePrefs>(() => loadPrefs(game))

  useEffect(() => {
    const controller = new AbortController()
    fetchIncome(game, controller.signal)
      .then(setData)
      .catch((e: Error) => {
        // 서버가 이 주소를 아직 모르면(새 화면 + 예전 서버) 준비 중이라고 알린다
        if (!controller.signal.aborted) setError(e instanceof ApiError && e.status === 404 ? '버전 재화는 준비 중이에요. 잠시 후 새로 고쳐 주세요.' : e.message)
      })
    return () => controller.abort()
  }, [game])

  const change = (next: IncomePrefs) => {
    setPrefs(next)
    savePrefs(game, next)
  }

  // 화면을 연 때를 기준으로 센다 (그리는 동안 시각이 바뀌어 숫자가 줄마다 어긋나지 않게)
  const [now] = useState(() => Date.now())
  const versions = useMemo(() => data?.versions ?? [], [data])
  const version = versions.find((candidate) => candidate.version === chosen) ?? versions.find((candidate) => phaseOf(candidate, now) === 'current') ?? versions.find((candidate) => !candidate.upcoming) ?? versions[0]

  if (!data) {
    return (
      <div className="income">
        {!error && <p className="card muted">버전 재화를 불러오는 중이에요…</p>}
        {error && (
          <p className="card error" role="alert">
            {error}
          </p>
        )}
      </div>
    )
  }
  if (!version) {
    return (
      <div className="income">
        <p className="card muted">아직 버전 공지를 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>
      </div>
    )
  }

  const { currency, reset, pullCost } = data
  const words = WORDS[game] ?? WORDS.starrail
  const phase = phaseOf(version, now)
  const fromNow = phase === 'current' && prefs.fromNow
  const lines = linesOf(version, reset, prefs, fromNow ? now : null)
  const totals = totalsOf(lines, pullCost)
  const groups = groupsOf(lines)
  const leveled = version.items.filter((item) => item.levels.length > 0)
  const levels = leveled[0]?.levels ?? []
  // 단계마다 받는 양이 줄마다 다르면(원신의 나선 비경과 환상극) 단추에 숫자를 적지 않는다: 한쪽 숫자만 보이면 틀리게 읽힌다
  const sameAmounts = leveled.every((item) => item.levels.length === levels.length && item.levels.every((option, index) => option.jade === levels[index].jade))
  const level = Math.min(prefs.level, levels.length - 1)
  const days = daysOf(version)
  const left = Math.floor((Date.parse(version.endsAt) - now) / 86_400_000)
  const resetAt = resetLabel(reset)

  return (
    <div className="income">
      {data.stale && <p className="hint">최근 확인에 실패해서 예전에 받아 둔 공지로 계산하고 있어요.</p>}

      <div className="chip-row" role="group" aria-label="버전">
        {versions.map((candidate) => (
          <button key={candidate.version} type="button" className="chip" aria-pressed={candidate === version} onClick={() => setChosen(candidate.version)}>
            {tabLabel(candidate, phaseOf(candidate, now))}
          </button>
        ))}
      </div>

      {words.partial && <p className="card muted income-partial">{words.partial}</p>}

      <section className="card income-head" aria-labelledby="income-version">
        <div className="card-head">
          <h2 id="income-version">
            {version.version} 버전{version.name ? ` 「${version.name}」` : ''}
          </h2>
          <CheckedBadge at={data.checkedAt} now={now} />
        </div>
        <p className="income-period">
          {dayLabel(version.startsAt)} ~ {dayLabel(version.endsAt)} · {num(days)}일
          {phase === 'current' && <b className="income-left"> · {left > 0 ? `${num(left)}일 남았어요` : '오늘 끝나요'}</b>}
          {phase === 'past' && <span className="income-left"> · 지난 버전이에요</span>}
        </p>
        {version.upcoming && <p className="hint">아직 공지가 없는 버전이라 날짜와 숫자가 모두 어림이에요. 공지가 올라오면 바뀌어요.</p>}
        {!version.upcoming && version.estimatedEnd && <p className="hint">{words.estimatedEnd}</p>}
        {!version.upcoming && !version.detailed && (
          <p className="hint">이 버전의 이벤트·스토리·탐사는 아직 조사하지 못해서 지난 버전들의 평균을 넣었어요.</p>
        )}

        {phase === 'current' && (
          <div className="chip-row" role="group" aria-label="세는 범위">
            <button type="button" className="chip" aria-pressed={!fromNow} onClick={() => change({ ...prefs, fromNow: false })}>
              버전 전체
            </button>
            <button type="button" className="chip" aria-pressed={fromNow} onClick={() => change({ ...prefs, fromNow: true })}>
              오늘부터 남은 것
            </button>
          </div>
        )}

        <dl className="income-totals">
          {SCENARIOS.map((scenario) => (
            <Total key={scenario} label={SCENARIO_LABELS[scenario]} total={totals[scenario]} currency={currency} primary={scenario === 'free'} />
          ))}
        </dl>
        <p className="hint">
          뽑기 한 번은 {currency} {num(pullCost)}개예요. 티켓은 {data.ticket} 한 장을 한 번으로 셌어요.
          {fromNow && ' 오늘 할 일은 아직 안 한 것으로 셌어요.'}
          {phase === 'current' && (
            <>
              {' '}
              <a href={pageHash(game as SiteGame, 'plan')}>뽑기 계획</a>에서 오늘부터 남은 것을 뽑을 횟수에 더해 픽업을 얻을 확률을 볼 수 있어요.
            </>
          )}
        </p>
      </section>

      {levels.length > 0 && (
        <section className="card" aria-labelledby="income-level">
          <h2 id="income-level">고난이도는 얼마나 깨나요?</h2>
          <div className="chip-row" role="group" aria-label="고난이도 보상">
            {levels.map((option, index) => (
              <button key={option.label} type="button" className="chip" aria-pressed={index === level} onClick={() => change({ ...prefs, level: index })}>
                {option.label}
                {sameAmounts && <span className="chip-count">{num(option.jade)}</span>}
              </button>
            ))}
          </div>
          <p className="hint">{words.levels}</p>
        </section>
      )}

      <section className="card" aria-labelledby="income-items">
        <h2 id="income-items">항목마다</h2>
        <p className="hint">체크를 풀면 합계에서 빠져요. 「어림」은 정확한 숫자를 몰라 어림한 줄, 「위키」는 위키에 적힌 합계예요. 표시가 없는 줄은 게임 규칙이나 공식 공지의 숫자예요.</p>
        {groups.map((group) => (
          <div key={group.group} className="income-group">
            <h3>
              {GROUP_LABELS.get(group.group) ?? '그 밖'}
              {group.group !== 'paid' && <span className="income-group-sum">{amountLabel(group.jade, group.tickets)}</span>}
            </h3>
            <ul>
              {group.lines.map((line) => {
                const { item } = line
                const paid = isPaid(item)
                const times = timesLabel(line)
                const off = !line.counted || line.ended
                return (
                  <li key={item.id} className="income-row" data-off={off ? '' : undefined}>
                    <div className="income-what">
                      {paid ? (
                        <span className="income-name">{item.label}</span>
                      ) : (
                        <label className="income-name">
                          <input
                            type="checkbox"
                            checked={line.counted && !line.ended}
                            disabled={line.ended}
                            onChange={(event) => change(withPick(prefs, item, version.version, event.target.checked))}
                          />
                          <span>{item.label}</span>
                        </label>
                      )}
                      <span className="income-tags">
                        {item.basis === 'estimate' && <span className="badge subtle">어림</span>}
                        {item.basis === 'wiki' && <span className="badge subtle">위키</span>}
                        {line.ended && <span className="badge subtle">끝났어요</span>}
                        {!line.ended && item.kind === 'once' && item.startsAt && Date.parse(item.startsAt) > now && <span className="income-when">{dayLabel(item.startsAt)}부터</span>}
                        {!line.ended && phase !== 'past' && item.kind === 'once' && item.endsAt && <span className="income-when">{untilLabel(item.endsAt)}</span>}
                      </span>
                      {item.note && <span className="income-note">{item.note}</span>}
                    </div>
                    <div className="income-amount">
                      {line.ended ? (
                        <span className="income-zero">0</span>
                      ) : (
                        <>
                          <b>{amountLabel(line.jade, line.tickets)}</b>
                          {times && <span className="income-times">{times}</span>}
                          {!line.counted && <span className="income-times">안 세요</span>}
                        </>
                      )}
                    </div>
                  </li>
                )
              })}
            </ul>
          </div>
        ))}
      </section>

      <section className="card" aria-labelledby="income-compare">
        <h2 id="income-compare">버전끼리 견주기</h2>
        <table className="cost-table income-compare">
            <thead>
              <tr>
                <th scope="col">버전</th>
                <th scope="col">기간</th>
                {SCENARIOS.map((scenario) => (
                  <th key={scenario} scope="col">
                    {SCENARIO_LABELS[scenario]}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {versions.map((candidate) => {
                const whole = totalsOf(linesOf(candidate, reset, prefs, null), pullCost)
                return (
                  <tr key={candidate.version} data-current={candidate === version ? '' : undefined}>
                    <th scope="row">
                      {tabLabel(candidate, phaseOf(candidate, now))}
                      {!candidate.upcoming && !candidate.detailed && <span className="sub">평균으로 어림</span>}
                    </th>
                    <td>{num(daysOf(candidate))}일</td>
                    {SCENARIOS.map((scenario) => (
                      <td key={scenario}>{num(whole[scenario].pulls)}회</td>
                    ))}
                  </tr>
                )
              })}
            </tbody>
        </table>
        <p className="hint">버전 전체를 지금 고른 대로(고난이도, 고르면 더하는 것) 셌을 때의 뽑기 횟수예요.</p>
      </section>

      <section className="card income-notes" aria-labelledby="income-how">
        <h2 id="income-how">이렇게 셌어요</h2>
        <ul>
          <li>그 버전에 새로 생기는 것만 세요. 한 번만 받는 예전 스토리·예전 지역·상시 콘텐츠의 첫 보상은 뺐어요.</li>
          <li>
            날마다 받는 것은 한국 시간 {resetAt.hour}, 주마다 받는 것은 {resetAt.weekday} {resetAt.hour}에 새로 열려요. 버전 기간 안에 열리는 횟수만큼 셌어요.
          </li>
          <li>{words.monthly}</li>
          <li>{words.left}</li>
          {words.source ? (
            <li>
              {words.source}
              {version.asOf && /^\d{4}-\d{2}-\d{2}$/.test(version.asOf) && ` 이 버전은 ${dateLabel(version.asOf)}에 조사했어요.`}
            </li>
          ) : (
            <li>
              이벤트·스토리·탐사·업적의 숫자는{' '}
              <a href={words.wiki} target="_blank" rel="noreferrer">
                위키
              </a>
              의 보상 합계를 옮긴 것이라 실제와 조금 다를 수 있어요.{version.asOf && /^\d{4}-\d{2}-\d{2}$/.test(version.asOf) && ` 이 버전은 ${dateLabel(version.asOf)}에 조사했어요.`}
            </li>
          )}
        </ul>
      </section>
    </div>
  )
}
