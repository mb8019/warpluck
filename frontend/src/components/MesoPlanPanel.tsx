import { useEffect, useId, useMemo, useRef, useState } from 'react'
import { CLEARS, clearKey, PRICES_AS_OF, type Clear, type Period } from '../mapleBosses'
import { income, MAX_CHARACTERS, MAX_MESO, MAX_NAME, MAX_PARTY, priceKey, priceOf, WEEKLY_KILLS, WEEKLY_SALES, type Character, type MesoPlan, type Pick } from '../mesoPlan'
import { loadMesoPlan, newId, saveMesoPlan, tidyName } from '../mesoStore'
import { meso } from '../starforce'
import './MesoPlanPanel.css'

/** 칸에 적은 글에서 숫자만 남긴다 */
const digits = (text: string) => {
  const value = Number(text.replace(/[^0-9]/g, ''))
  return Number.isFinite(value) ? Math.min(MAX_MESO, value) : 0
}

const PERIODS: { period: Period; title: string; short: string; note: string }[] = [
  { period: 'week', title: '주간 보스', short: '주간', note: `캐릭터마다 일주일에 ${WEEKLY_KILLS}마리까지 잡을 수 있어요.` },
  { period: 'month', title: '월간 보스', short: '월간', note: '한 달에 한 번이에요. 주간 수입과 따로 보여 줘요.' },
  { period: 'day', title: '일일 보스', short: '일일', note: '값이 작아요. 일주일에 며칠 잡는지 골라요.' },
]

interface MesoFieldProps {
  id: string
  label: string
  note?: string
  value: number
  onChange: (value: number) => void
}

/** 메소를 적는 칸: 고치기 시작하면 적은 그대로, 떠나면 쉼표 (칸에 들어올 때는 글을 바꾸지 않는다: 스타포스 계산의 같은 칸 참고). 아래에 읽기 쉽게 다시 보여 준다 */
function MesoField({ id, label, note, value, onChange }: MesoFieldProps) {
  const [typing, setTyping] = useState<string | null>(null)
  return (
    <div className="plan-field">
      <label className="field-label" htmlFor={id}>
        {label}
      </label>
      <input
        id={id}
        className="text-input number-input meso-field"
        type="text"
        inputMode="numeric"
        autoComplete="off"
        placeholder="0"
        value={typing ?? (value === 0 ? '' : value.toLocaleString('ko-KR'))}
        aria-describedby={`${id}-note`}
        onChange={(event) => {
          const next = digits(event.target.value)
          // 한도를 넘겨 적으면 적힌 수도 한도로 바꾼다 (보이는 수와 계산에 쓰는 수가 달라지지 않게)
          setTyping(next === MAX_MESO && event.target.value.replace(/[^0-9]/g, '').length > String(MAX_MESO).length ? String(MAX_MESO) : event.target.value)
          onChange(next)
        }}
        onBlur={() => setTyping(null)}
      />
      <span className="plan-note" id={`${id}-note`}>
        {value > 0 ? `${meso(value)} 메소` : ''}
        {value > 0 && note ? ' · ' : ''}
        {note}
      </span>
    </div>
  )
}

interface PriceInputProps {
  label: string
  value: number
  onChange: (value: number) => void
}

/** 공식 글에 값이 없는 결정의 값을 적는 칸: 고치는 동안에는 적은 그대로, 떠나면 쉼표 */
function PriceInput({ label, value, onChange }: PriceInputProps) {
  const [typing, setTyping] = useState<string | null>(null)
  return (
    <input
      className="text-input number-input meso-price"
      type="text"
      inputMode="numeric"
      autoComplete="off"
      placeholder="게임에서 본 값"
      aria-label={label}
      value={typing ?? (value === 0 ? '' : value.toLocaleString('ko-KR'))}
      onChange={(event) => {
        setTyping(event.target.value)
        onChange(digits(event.target.value))
      }}
      onBlur={() => setTyping(null)}
    />
  )
}

interface BossRowProps {
  clear: Clear
  pick: Pick | undefined
  prices: Record<string, number>
  /** 캐릭터 이름 (칸의 이름표에 쓴다) */
  label: string
  /** 주간·월간·일일 (자쿰처럼 주간과 일일에 다 있는 보스의 칸을 가려 부른다) */
  period: string
  onPick: (pick: Pick | null) => void
  onPrice: (tier: string, price: number) => void
}

/** 보스 한 줄: 난이도를 누르면 고르고, 고른 난이도를 다시 누르면 뺀다 */
function BossRow({ clear, pick, prices, label, period, onPick, onPrice }: BossRowProps) {
  const id = useId()
  const chosen = pick ? clear.tiers.find((tier) => tier.name === pick.tier) : undefined
  const value = pick ? Math.floor(priceOf(clear, pick.tier, prices) / pick.party) : 0
  return (
    <li className="meso-boss">
      <span className="meso-boss-name" id={`${id}-name`}>
        {clear.boss}
      </span>
      <div className="chip-row" role="group" aria-label={`${period} ${clear.boss}`}>
        {clear.tiers.map((tier) => (
          <button
            key={tier.name}
            type="button"
            className="chip"
            aria-pressed={pick?.tier === tier.name}
            onClick={() => onPick(pick?.tier === tier.name ? null : { tier: tier.name, party: pick?.party ?? 1, days: pick?.days ?? 7 })}
          >
            {tier.name}
            <span className="chip-count">{tier.price === null ? (prices[priceKey(clear, tier.name)] ? meso(prices[priceKey(clear, tier.name)]) : '값 모름') : meso(tier.price)}</span>
          </button>
        ))}
      </div>
      {pick && (
        <div className="meso-boss-more">
          <label className="meso-inline">
            <span>파티</span>
            <select className="plan-select" value={pick.party} aria-label={`${label} ${period} ${clear.boss} 파티원 수`} onChange={(event) => onPick({ ...pick, party: Number(event.target.value) })}>
              {Array.from({ length: MAX_PARTY }, (_, index) => index + 1).map((count) => (
                <option key={count} value={count}>
                  {count === 1 ? '혼자' : `${count}명`}
                </option>
              ))}
            </select>
          </label>
          {clear.period === 'day' && (
            <label className="meso-inline">
              <span>일주일에</span>
              <select className="plan-select" value={pick.days} aria-label={`${label} ${period} ${clear.boss} 일주일에 며칠`} onChange={(event) => onPick({ ...pick, days: Number(event.target.value) })}>
                {Array.from({ length: 7 }, (_, index) => index + 1).map((count) => (
                  <option key={count} value={count}>
                    {count}일
                  </option>
                ))}
              </select>
            </label>
          )}
          {chosen && chosen.price === null && (
            <label className="meso-inline">
              <span>결정 값</span>
              <PriceInput label={`${period} ${clear.boss} ${chosen.name} 결정 값 (메소)`} value={prices[priceKey(clear, chosen.name)] ?? 0} onChange={(price) => onPrice(chosen.name, price)} />
            </label>
          )}
          <span className="meso-boss-value">
            {clear.period === 'day' ? `${meso(value)} × ${pick.days}` : meso(value)}
            {chosen && chosen.price === null && value === 0 && ' (값을 적어 주세요)'}
          </span>
        </div>
      )}
    </li>
  )
}

/**
 * 메이플스토리 주간 메소 계획: 캐릭터마다 잡는 보스를 고르면 결정을 팔아 일주일에 버는 메소와, 목표까지 걸리는 주를 보여 준다.
 * 계산은 브라우저 안에서만 하고 고른 것은 이 브라우저에 남긴다
 */
export function MesoPlanPanel() {
  const [plan, setPlan] = useState<MesoPlan>(loadMesoPlan)
  /** 펼쳐 둔 캐릭터 */
  const [open, setOpen] = useState<string | null>(() => plan.characters[0]?.id ?? null)
  const id = useId()
  const touched = useRef(false)
  useEffect(() => {
    if (touched.current) saveMesoPlan(plan)
  }, [plan])

  const result = useMemo(() => income(plan), [plan])
  const change = (next: (current: MesoPlan) => MesoPlan) => {
    touched.current = true
    setPlan(next)
  }
  const patchCharacter = (target: string, patch: (character: Character) => Character) =>
    change((current) => ({ ...current, characters: current.characters.map((character) => (character.id === target ? patch(character) : character)) }))

  /** 다음에 그린 뒤 초점을 둘 캐릭터 (더하거나 지운 뒤 초점이 사라지지 않게) */
  const focusNext = useRef<string | null>(null)
  const list = useRef<HTMLElement>(null)
  useEffect(() => {
    const target = focusNext.current
    if (!target) return
    focusNext.current = null
    const toggle = list.current?.querySelector<HTMLElement>(`[data-character="${target}"] .meso-toggle`)
    toggle?.focus()
    toggle?.scrollIntoView({ block: 'nearest' })
  })

  /** 캐릭터를 더한다. from이 있으면 그 캐릭터의 보스를 그대로 가져와 바로 아래에 둔다 */
  const add = (from?: Character) => {
    if (plan.characters.length >= MAX_CHARACTERS) return
    const character: Character = { id: newId(), name: '', picks: from ? { ...from.picks } : {} }
    change((current) => {
      const at = from ? current.characters.findIndex((candidate) => candidate.id === from.id) : -1
      const characters = [...current.characters]
      characters.splice(at < 0 ? characters.length : at + 1, 0, character)
      return { ...current, characters }
    })
    setOpen(character.id)
    focusNext.current = character.id
  }
  /** 캐릭터를 지우고, 그 자리의 이웃(다음 것, 없으면 앞의 것)으로 초점을 옮긴다 */
  const remove = (target: string) => {
    const at = plan.characters.findIndex((character) => character.id === target)
    const neighbour = plan.characters[at + 1] ?? plan.characters[at - 1] ?? null
    change((current) => ({ ...current, characters: current.characters.filter((character) => character.id !== target) }))
    setOpen(null)
    focusNext.current = neighbour?.id ?? null
  }

  const largest = Math.max(1, ...result.characters.map((row) => row.weekly))
  const full = plan.characters.length >= MAX_CHARACTERS

  return (
    <div className="plan meso">
      <section className="card plan-result" aria-labelledby={`${id}-result`}>
        <div className="card-head">
          <h2 id={`${id}-result`}>일주일에 버는 메소</h2>
          <span className="badge subtle">결정 값 {PRICES_AS_OF} 공지까지</span>
        </div>
        <p className="plan-hero" aria-live="polite">
          <span className="plan-hero-label">보스 결정을 팔아서</span>
          <strong className="plan-hero-value">{meso(result.weekly)}</strong>
        </p>
        <dl className="stats">
          <div>
            <dt>파는 결정</dt>
            <dd>
              {Math.min(result.crystals, WEEKLY_SALES)}개<span className="sub">계정에 일주일 {WEEKLY_SALES}개까지</span>
            </dd>
          </div>
          <div>
            <dt>월간 보스 (한 달에 한 번)</dt>
            <dd>{meso(result.monthly)}</dd>
          </div>
          <div>
            <dt>4주 동안</dt>
            <dd>{meso(result.weekly * 4 + result.monthly)}</dd>
          </div>
        </dl>
        {result.unsold > 0 && (
          <p className="hint" role="status">
            결정이 {result.crystals}개라서 {result.unsold}개는 팔 수 없어요. 값이 큰 것부터 {WEEKLY_SALES}개만 셌어요.
          </p>
        )}
        <div className="plan-fields">
          <MesoField id={`${id}-have`} label="지금 가진 메소" value={plan.have} onChange={(have) => change((current) => ({ ...current, have }))} />
          <MesoField id={`${id}-goal`} label="모으려는 메소" value={plan.goal} onChange={(goal) => change((current) => ({ ...current, goal }))} />
        </div>
        {plan.goal > 0 && (
          <p className="meso-goal" aria-live="polite">
            {result.weeks === 0 ? (
              <b>이미 모았어요.</b>
            ) : result.weeks === null ? (
              <b>일주일에 버는 메소가 있어야 몇 주 걸리는지 알 수 있어요.</b>
            ) : (
              <>
                <b>약 {result.weeks.toLocaleString('ko-KR')}주</b> 걸려요 ({meso(plan.goal - plan.have)} 더 필요하고, 한 주 평균 {meso(result.average)}
                {result.monthly > 0 ? ': 월간 보스를 주 단위로 나눠 넣은 값' : ''}).
              </>
            )}
          </p>
        )}
      </section>

      {result.characters.length > 1 && (
        <section className="card" aria-labelledby={`${id}-by`}>
          <div className="card-head">
            <h2 id={`${id}-by`}>캐릭터마다</h2>
          </div>
          <div className="starforce-scroll" tabIndex={0} role="region" aria-label="캐릭터마다의 표 (옆으로 밀어서 봐요)">
            <table className="cost-table meso-table">
              <thead>
                <tr>
                  <th scope="col">캐릭터</th>
                  <th scope="col">주간 보스</th>
                  <th scope="col">일주일에</th>
                  <th scope="col">월간 보스</th>
                </tr>
              </thead>
              <tbody>
                {result.characters.map((row, index) => (
                  <tr key={row.id}>
                    <th scope="row">{row.name.trim() || `캐릭터 ${index + 1}`}</th>
                    <td>
                      {Math.min(row.weeklyBosses, WEEKLY_KILLS)}마리
                      {row.overKills > 0 && <span className="sub">{row.overKills}마리는 못 잡아요</span>}
                    </td>
                    <td className="cost-value starforce-bar-cell">
                      {meso(row.weekly)}
                      {row.unsold > 0 && <span className="sub">{row.unsold}개는 못 팔아요</span>}
                      <span className="starforce-bar" aria-hidden="true">
                        <span style={{ width: `${Math.max(1, (row.weekly / largest) * 100)}%` }} />
                      </span>
                    </td>
                    <td>{row.monthly > 0 ? meso(row.monthly) : '-'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      <section className="card meso-characters" aria-labelledby={`${id}-characters`} ref={list}>
        <div className="card-head">
          <h2 id={`${id}-characters`}>캐릭터와 잡는 보스</h2>
          <span className="badge subtle">
            {plan.characters.length}/{MAX_CHARACTERS}
          </span>
        </div>
        {plan.characters.length === 0 && <p className="muted">보스를 도는 캐릭터를 더해 주세요. 캐릭터 이름은 적지 않아도 돼요.</p>}
        {plan.characters.map((character, index) => {
          const row = result.characters.find((candidate) => candidate.id === character.id)
          const label = character.name.trim() || `캐릭터 ${index + 1}`
          const expanded = open === character.id
          return (
            <div key={character.id} className="meso-character" data-character={character.id} data-open={expanded ? '' : undefined}>
              <div className="meso-character-head">
                <button type="button" className="meso-toggle" aria-expanded={expanded} aria-controls={expanded ? `${id}-${character.id}` : undefined} onClick={() => setOpen(expanded ? null : character.id)}>
                  <span className="meso-character-name">{label}</span>
                  <span className="meso-character-sum">
                    일주일에 {meso(row?.weekly ?? 0)} · 주간 보스 {Math.min(row?.weeklyBosses ?? 0, WEEKLY_KILLS)}/{WEEKLY_KILLS}
                  </span>
                </button>
              </div>
              {expanded && (
                <div className="meso-character-body" id={`${id}-${character.id}`}>
                  <div className="plan-fields">
                    <div className="plan-field">
                      <label className="field-label" htmlFor={`${id}-${character.id}-name`}>
                        이름 (적지 않아도 돼요)
                      </label>
                      <input
                        id={`${id}-${character.id}-name`}
                        className="text-input"
                        type="text"
                        maxLength={MAX_NAME}
                        autoComplete="off"
                        value={character.name}
                        onChange={(event) => patchCharacter(character.id, (current) => ({ ...current, name: tidyName(event.target.value) }))}
                      />
                    </div>
                    <div className="meso-actions">
                      <button type="button" className="ghost" disabled={full} onClick={() => add(character)}>
                        같은 보스로 하나 더
                      </button>
                      <button type="button" className="ghost" onClick={() => remove(character.id)}>
                        {label} 지우기
                      </button>
                    </div>
                  </div>
                  {row && row.overKills > 0 && (
                    <p className="hint" role="status">
                      주간 보스를 {row.weeklyBosses}마리 골랐어요. 일주일에 {WEEKLY_KILLS}마리까지만 잡을 수 있어서 값이 큰 {WEEKLY_KILLS}마리만 셌어요.
                    </p>
                  )}
                  {PERIODS.map(({ period, title, short, note }) => (
                    <div key={period} className="meso-group">
                      <h3>
                        {title}
                        <span className="sub">{note}</span>
                      </h3>
                      <ul className="meso-bosses">
                        {CLEARS.filter((clear) => clear.period === period).map((clear) => (
                          <BossRow
                            key={clearKey(clear)}
                            clear={clear}
                            label={label}
                            period={short}
                            pick={character.picks[clearKey(clear)]}
                            prices={plan.prices}
                            onPick={(pick) =>
                              patchCharacter(character.id, (current) => {
                                const picks = { ...current.picks }
                                if (pick) picks[clearKey(clear)] = pick
                                else delete picks[clearKey(clear)]
                                return { ...current, picks }
                              })
                            }
                            onPrice={(tier, price) =>
                              change((current) => {
                                const prices = { ...current.prices }
                                if (price > 0) prices[priceKey(clear, tier)] = price
                                else delete prices[priceKey(clear, tier)]
                                return { ...current, prices }
                              })
                            }
                          />
                        ))}
                      </ul>
                    </div>
                  ))}
                </div>
              )}
            </div>
          )
        })}
        <div className="meso-actions">
          <button type="button" className="primary" disabled={full} onClick={() => add()}>
            캐릭터 추가
          </button>
        </div>
        <p className="hint">
          결정 값은 넥슨 업데이트 공지의 표 기준이에요 ({PRICES_AS_OF} 공지까지). 공지에 값이 적힌 적이 없는 칸(낮은 일일 보스, 벨로나 하드, 림보·발드릭스 익스트림)은 "값
          모름"으로 두었어요: 게임에서 본 값을 적으면 계산에 들어가요. 적은 값은 모든 캐릭터에 같이 쓰이고, 값을 모르는 결정은 세지 않아요.
        </p>
        <p className="hint">
          공식 글에 없어서 이렇게 봤어요: 파티로 잡으면 값을 파티원 수로 나눠요. 일일 보스의 결정도 계정의 {WEEKLY_SALES}개에 들어가요. 월간 보스(검은 마법사)는{' '}
          {WEEKLY_KILLS}마리·{WEEKLY_SALES}개와 따로 세요. 챌린저스·스페셜 월드는 판매 수가 따로라서 다루지 않아요.
        </p>
      </section>
    </div>
  )
}
