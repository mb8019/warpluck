import { useEffect, useMemo, useState } from 'react'
import { useAuth } from '../account'
import { fetchEndgame, fetchFutures, fetchLimbusRewards } from '../api'
import {
  CHECKLIST_GAMES,
  CHECKLIST_NAMES,
  GAME_DEFS,
  MAX_CHECKLIST_ITEMS,
  MAX_CHECKLIST_LABEL,
  currentMail,
  currentSeasons,
  cycle,
  dateOf,
  endgameCycle,
  entryKey,
  VERSION_ITEMS,
  gameDay,
  loadChecklist,
  newItemId,
  saveChecklist,
  sectionsOf,
  type ChecklistGame,
  type ChecklistItem,
  type ChecklistState,
  type GameState,
  type SectionDef,
  type SeasonItem,
} from '../checklist'
import type { EndgameSeason, FutureSchedule, LimbusReward } from '../types'
import './ChecklistPanel.css'
import { KST } from '../time'

/** 초기화를 화면에 바로 반영하는 간격 */
const TICK_MS = 30 * 1000

/** "11월 9일 (월) 오전 5:00" (한국 시간) */
const when = (ms: number) =>
  new Date(ms).toLocaleString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', hour: 'numeric', minute: '2-digit', timeZone: KST })

/** 이상 중재처럼 다음 버전 날짜를 아직 모를 때 */
const NEXT_VERSION = '다음 버전 업데이트 때 초기화'

/** 다음 초기화 안내: 오늘·내일이면 시각만 */
function resetLabel(next: number, now: number): string {
  const time = new Date(next).toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit', timeZone: KST })
  const days = gameDay(next, 0) - gameDay(now, 0)
  if (days === 0) return `오늘 ${time} 초기화`
  if (days === 1) return `내일 ${time} 초기화`
  return `${when(next)} 초기화`
}

/** 블루 아카이브 시즌 항목에 쓰는 미래시 일정 (받지 못하면 시즌 항목 없이) */
function useSchedule(): FutureSchedule | null {
  const [schedule, setSchedule] = useState<FutureSchedule | null>(null)
  useEffect(() => {
    let alive = true
    const load = () =>
      fetchFutures()
        .then((next) => {
          if (alive) setSchedule(next)
        })
        .catch(() => undefined)
    void load()
    const timer = window.setInterval(() => void load(), 30 * 60 * 1000)
    return () => {
      alive = false
      window.clearInterval(timer)
    }
  }, [])
  return schedule
}

/** 스타레일 고난이도 콘텐츠 기수 일정 (받지 못하면 null: 2주 기준일로 계산한다) */
function useEndgame(): EndgameSeason[] | null {
  const [seasons, setSeasons] = useState<EndgameSeason[] | null>(null)
  useEffect(() => {
    let alive = true
    const load = () =>
      fetchEndgame('starrail')
        .then((next) => {
          if (alive) setSeasons(next.seasons)
        })
        .catch(() => undefined)
    void load()
    const timer = window.setInterval(() => void load(), 30 * 60 * 1000)
    return () => {
      alive = false
      window.clearInterval(timer)
    }
  }, [])
  return seasons
}

/** 림버스 컴퍼니 게임 내 우편 보상 (받지 못하면 null: 우편 보상 항목 없이) */
function useLimbusMail(): LimbusReward[] | null {
  const [rewards, setRewards] = useState<LimbusReward[] | null>(null)
  useEffect(() => {
    let alive = true
    const load = () =>
      fetchLimbusRewards()
        .then((next) => {
          if (alive) setRewards(next.rewards)
        })
        .catch(() => undefined)
    void load()
    const timer = window.setInterval(() => void load(), 30 * 60 * 1000)
    return () => {
      alive = false
      window.clearInterval(timer)
    }
  }, [])
  return rewards
}

/** 요일 이름 (weekly의 weekday: 0 월요일 … 6 일요일) */
const WEEKDAY = ['월', '화', '수', '목', '금', '토', '일']

/** 일퀘 체크리스트: 게임마다 일일·주간·고난이도 콘텐츠(블아는 시즌) 할 일. 이 브라우저에만 저장한다 */
export function ChecklistPanel() {
  const { linked } = useAuth()
  const [state, setState] = useState<ChecklistState>(loadChecklist)
  const [now, setNow] = useState(() => Date.now())
  const schedule = useSchedule()
  const endgame = useEndgame()
  const limbusRewards = useLimbusMail()

  useEffect(() => saveChecklist(state), [state])
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), TICK_MS)
    return () => window.clearInterval(timer)
  }, [])

  const updateGame = (game: ChecklistGame, change: (current: GameState) => GameState) =>
    setState((all) => ({ ...all, games: { ...all.games, [game]: change(all.games[game] ?? { checks: {} }) } }))

  const toggleVisible = (game: ChecklistGame) =>
    setState((all) => ({
      ...all,
      visible: all.visible.includes(game) ? all.visible.filter((g) => g !== game) : CHECKLIST_GAMES.filter((g) => g === game || all.visible.includes(g)),
    }))

  const seasons = useMemo(() => currentSeasons(schedule, now), [schedule, now])
  const mail = useMemo(() => currentMail(limbusRewards, now), [limbusRewards, now])

  return (
    <div className="checklist">
      <section className="card checklist-games" aria-labelledby="checklist-games-title">
        <h2 id="checklist-games-title">보는 게임</h2>
        <div className="checklist-chips">
          {CHECKLIST_GAMES.map((game) => (
            <label key={game} className={state.visible.includes(game) ? 'chip on' : 'chip'}>
              <input type="checkbox" checked={state.visible.includes(game)} onChange={() => toggleVisible(game)} />
              {CHECKLIST_NAMES[game]}
            </label>
          ))}
        </div>
        <p className="hint">
          {linked ? '체크는 내 계정에도 저장돼서 로그인한 다른 기기에서 같이 봐요.' : '체크는 이 브라우저에만 저장돼요.'} 초기화 시각이 되면 저절로 비워져요 (호요버스 게임·명조·실버 팰리스는 오전 5시, 블루 아카이브·트릭컬 리바이브는 오전 4시, 림버스 컴퍼니·로스트아크는 오전 6시, 메이플스토리는 자정).
        </p>
      </section>
      {state.visible.length === 0 && <p className="card muted">위에서 볼 게임을 골라 주세요.</p>}
      {state.visible.map((game) => (
        <GameCard
          key={game}
          game={game}
          state={state.games[game]}
          now={now}
          seasons={game === 'bluearchive' ? seasons : game === 'limbus' ? mail : []}
          endgame={game === 'starrail' ? endgame : null}
          onChange={(change) => updateGame(game, change)}
        />
      ))}
    </div>
  )
}

interface CardProps {
  game: ChecklistGame
  state: GameState | undefined
  now: number
  seasons: SeasonItem[]
  /** 공식 기수 일정 (스타레일만, 받지 못하면 null) */
  endgame: EndgameSeason[] | null
  onChange: (change: (current: GameState) => GameState) => void
}

function GameCard({ game, state, now, seasons, endgame, onChange }: CardProps) {
  const [editing, setEditing] = useState(false)
  const def = GAME_DEFS[game]
  const sections = sectionsOf(game, state)
  const checks = state?.checks ?? {}

  const isChecked = (id: string, key: string) => checks[id] === key
  const toggle = (id: string, key: string) =>
    onChange((current) => {
      const next = { ...current.checks }
      if (next[id] === key) delete next[id]
      else next[id] = key
      return { ...current, checks: next }
    })

  // 기간 한정 항목(시즌·우편 보상): 끝난 항목의 체크는 지운다 (항목마다 새 id라 쌓이지 않게)
  const prefix = def.extra?.prefix
  const toggleSeason = (id: string) =>
    onChange((current) => {
      const next = Object.fromEntries(
        Object.entries(current.checks).filter(([other]) => !prefix || !other.startsWith(prefix) || seasons.some((season) => season.id === other)),
      )
      if (next[id] === id) delete next[id]
      else next[id] = id
      return { ...current, checks: next }
    })

  // 진행: 지금 주기에 체크한 수 / 전체
  let done = 0
  let total = 0
  for (const section of sections) {
    total += section.items.length
    done += section.items.filter((entry) => isChecked(entry.id, entryKey(entry.id, section.period, now, def.resetHour, endgame, checks[entry.id]))).length
  }
  total += seasons.length
  done += seasons.filter((season) => isChecked(season.id, season.id)).length

  const titleId = `checklist-${game}`
  return (
    <section className="card checklist-game" aria-labelledby={titleId}>
      <div className="card-head">
        <h2 id={titleId}>{CHECKLIST_NAMES[game]}</h2>
        <span className="badge subtle" aria-label={`${total}개 중 ${done}개 완료`}>
          {done}/{total}
        </span>
        <button type="button" className="ghost small checklist-edit" aria-pressed={editing} onClick={() => setEditing((value) => !value)}>
          {editing ? '편집 끝' : '편집'}
        </button>
      </div>
      {sections.map((section) => (
        <ChecklistSection
          key={section.id}
          game={game}
          section={section}
          now={now}
          resetHour={def.resetHour}
          endgame={endgame}
          editing={editing}
          customized={Boolean(state?.sections?.[section.id]) || (section.period.kind === 'biweekly' && Boolean(state?.anchor))}
          isChecked={isChecked}
          keyOf={(id) => entryKey(id, section.period, now, def.resetHour, endgame, checks[id])}
          onToggle={toggle}
          onItems={(items) => onChange((current) => ({ ...current, sections: { ...current.sections, [section.id]: items } }))}
          onAnchor={(anchor) => onChange((current) => ({ ...current, anchor }))}
          onRestore={() =>
            onChange((current) => {
              const restSections = { ...current.sections }
              delete restSections[section.id]
              const next: GameState = { ...current, sections: restSections }
              if (section.id === 'endgame') delete next.anchor
              return next
            })
          }
        />
      ))}
      {def.extra && (
        <div className="checklist-section">
          <h3 className="checklist-section-head">
            <span>{def.extra.title}</span>
            <span className="muted">{def.extra.note}</span>
          </h3>
          {seasons.length === 0 ? (
            <p className="muted checklist-empty">{def.extra.empty}</p>
          ) : (
            <ul className="checklist-items">
              {seasons.map((season) => (
                <li key={season.id}>
                  <label className="checklist-item">
                    <input type="checkbox" checked={isChecked(season.id, season.id)} onChange={() => toggleSeason(season.id)} />
                    <span>
                      {season.label}
                      {season.until && <span className="checklist-note">{when(Date.parse(season.until))}까지</span>}
                    </span>
                  </label>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </section>
  )
}

interface SectionProps {
  game: ChecklistGame
  section: SectionDef
  now: number
  resetHour: number
  endgame: EndgameSeason[] | null
  editing: boolean
  customized: boolean
  isChecked: (id: string, key: string) => boolean
  /** 항목의 지금 주기 열쇠 (공식 기수 일정이 있으면 기수마다) */
  keyOf: (id: string) => string
  onToggle: (id: string, key: string) => void
  onItems: (items: ChecklistItem[]) => void
  onAnchor: (anchor: string) => void
  onRestore: () => void
}

function ChecklistSection({ game, section, now, resetHour, endgame, editing, customized, isChecked, keyOf, onToggle, onItems, onAnchor, onRestore }: SectionProps) {
  const [draft, setDraft] = useState('')
  const sectionCycle = cycle(section.period, now, resetHour)
  // 공식 기수 일정이 있는 항목(스타레일 혼돈·허구·종말)은 항목마다 자기 기수가 바뀔 때 비워진다
  const own = new Map(
    section.items.flatMap((entry) => {
      const found = endgameCycle(entry.id, endgame, now)
      return found ? [[entry.id, found] as const] : []
    }),
  )
  // 구역의 주기를 따르지 않는 항목: 공식 일정이 있는 것과 버전마다 바뀌는 것(이상 중재)
  const ownCycle = (id: string) => own.has(id) || VERSION_ITEMS.has(id)
  const allScheduled = own.size > 0 && section.items.every((entry) => ownCycle(entry.id))
  // 머리글의 초기화: 가장 먼저 비워지는 때 (아는 것 중에서. 하나도 모르면 다음 버전 업데이트 때)
  const nexts = [...own.values()].flatMap((found) => (found.next === null ? [] : [found.next]))
  if (!allScheduled) nexts.push(sectionCycle.next)
  const next = nexts.length > 0 ? Math.min(...nexts) : null
  const nextLabel = (at: number | null) => (at === null ? NEXT_VERSION : resetLabel(at, now))
  const done = section.items.filter((entry) => isChecked(entry.id, keyOf(entry.id))).length
  const periodNote = allScheduled
    ? '공식 일정'
    : section.period.kind === 'biweekly'
      ? '2주마다'
      : section.period.kind === 'semimonthly'
        ? `매달 ${section.period.days.join('·')}일`
        : section.period.kind === 'weekly' && section.period.weekday
          ? `매주 ${WEEKDAY[section.period.weekday] ?? '월'}요일`
          : null
  const full = section.items.length >= MAX_CHECKLIST_ITEMS

  const add = () => {
    const label = draft.trim().slice(0, MAX_CHECKLIST_LABEL)
    if (!label || full) return
    onItems([...section.items, { id: newItemId(), label }])
    setDraft('')
  }

  return (
    <div className="checklist-section">
      <h3 className="checklist-section-head">
        <span>
          {section.title} <span className="checklist-count">{done}/{section.items.length}</span>
        </span>
        <span className="muted">
          {periodNote && `${periodNote} · `}
          {nextLabel(next)}
        </span>
      </h3>
      {section.items.length === 0 && <p className="muted checklist-empty">항목이 없어요. 편집에서 더할 수 있어요.</p>}
      <ul className="checklist-items">
        {section.items.map((entry) => (
          <li key={entry.id} className="checklist-row">
            <label className="checklist-item">
              <input type="checkbox" checked={isChecked(entry.id, keyOf(entry.id))} onChange={() => onToggle(entry.id, keyOf(entry.id))} />
              <span>
                {entry.label}
                {own.has(entry.id) ? (
                  <span className="checklist-note">
                    {own.get(entry.id)?.name} · {nextLabel(own.get(entry.id)?.next ?? null)}
                  </span>
                ) : (
                  VERSION_ITEMS.has(entry.id) && <span className="checklist-note">버전마다 초기화</span>
                )}
              </span>
            </label>
            {editing && (
              <button
                type="button"
                className="ghost small"
                aria-label={`${entry.label} 항목 지우기`}
                onClick={() => onItems(section.items.filter((other) => other.id !== entry.id))}
              >
                지우기
              </button>
            )}
          </li>
        ))}
      </ul>
      {editing && (
        <div className="checklist-editor">
          <form
            className="checklist-add"
            onSubmit={(event) => {
              event.preventDefault()
              add()
            }}
          >
            <input
              className="text-input checklist-input"
              type="text"
              value={draft}
              maxLength={MAX_CHECKLIST_LABEL}
              placeholder="할 일 더하기"
              aria-label={`${section.title} 할 일 더하기`}
              disabled={full}
              onChange={(event) => setDraft(event.target.value)}
            />
            <button type="submit" className="ghost small" disabled={!draft.trim() || full}>
              더하기
            </button>
          </form>
          {section.period.kind === 'biweekly' && !allScheduled && (
            <label className="checklist-anchor">
              <span>다음 초기화 날짜</span>
              <input
                type="date"
                className="text-input checklist-date"
                value={dateOf(gameDay(sectionCycle.next, resetHour))}
                aria-describedby={`${game}-anchor-note`}
                onChange={(event) => {
                  if (/^\d{4}-\d{2}-\d{2}$/.test(event.target.value)) onAnchor(event.target.value)
                }}
              />
              <span id={`${game}-anchor-note`} className="checklist-note">
                게임 안의 다음 갱신일로 맞추면 그날부터 2주마다 비워져요.
              </span>
            </label>
          )}
          {customized && (
            <button type="button" className="ghost small" onClick={onRestore}>
              기본으로 되돌리기
            </button>
          )}
        </div>
      )}
    </div>
  )
}
