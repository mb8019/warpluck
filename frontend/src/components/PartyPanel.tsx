import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { loginHref, syncAccount, useAuth } from '../account'
import { ApiError } from '../api'
import { bossIcon } from '../bossIcons'
import { josa } from '../format'
import {
  addBoss,
  bossChoices,
  bossOf,
  createEtcParty,
  createParty,
  deleteParty,
  editEtcParty,
  ETC,
  fetchParties,
  inOrder,
  joinParty,
  PARTY_GAMES,
  partyGameName,
  periodOf,
  removeBoss,
  removeMember,
  renameParty,
  resetText,
  setCleared,
  setGoing,
} from '../party'
import type { BossChoice, EtcNote, OpenParty, Parties, Party, PartyBoss, PartyMember } from '../party'
import { dayLabel, httpsUrl } from '../time'
import type { SiteGame } from '../types'
import './PartyPanel.css'

/** 다른 사람이 만든 파티와 체크를 이만큼마다 다시 받는다 (화면을 보고 있는 동안만) */
const REFRESH_MS = 30_000

/** 서버에 시키는 일: 답으로 온 파티 전부로 화면을 바꾼다. 됐으면 true */
type Act = (action: () => Promise<Parties>, now?: (data: Parties) => Parties) => Promise<boolean>

/**
 * 보스 파티: 디스코드로 로그인한 사람끼리 파티를 만들어 이번 주에 갈 보스를 체크하고 같이 본다.
 * 체크는 게임마다 정한 요일·시각(한국 시간)에 서버가 비운다. 어느 게임의 화면에서 열어도 내 파티가 모두 보인다
 */
export function PartyPanel({ game }: { game: SiteGame }) {
  const auth = useAuth()
  if (!auth.ready) {
    return (
      <section className="card party" aria-labelledby="party-title">
        <h2 id="party-title">보스 파티</h2>
        <p className="muted" role="status">
          로그인했는지 확인하는 중이에요…
        </p>
      </section>
    )
  }
  if (!auth.enabled) {
    return (
      <section className="card party" aria-labelledby="party-title">
        <h2 id="party-title">보스 파티</h2>
        <p className="muted">디스코드 로그인이 아직 준비 중이라, 켜지면 파티를 만들 수 있어요.</p>
        <Points />
      </section>
    )
  }
  if (!auth.user) {
    return (
      <section className="card party" aria-labelledby="party-title">
        <h2 id="party-title">보스 파티</h2>
        <Points />
        <a className="party-login" href={loginHref(`#${game}/party`)}>
          디스코드로 로그인
        </a>
        <p className="hint">디스코드에서 받는 것은 계정 번호, 이름, 아이디, 프로필 사진뿐이에요. 파티를 만들거나 참가하면 이름·아이디·사진이 로그인한 사람들에게 보여요.</p>
      </section>
    )
  }
  return <Joined game={game} />
}

function Points() {
  return (
    <ul className="party-points">
      <li>로그인하면 보스 아이콘을 눌러 그 보스에 가는 파티를 찾고, 참가 버튼으로 바로 들어가요. 탈퇴도 언제든 할 수 있어요.</li>
      <li>메이플스토리·로스트아크는 같이 잡을 보스를 넣고, 이번 주에 갈 보스에 각자 체크해요. 누가 가는지 파티원 모두에게 보여요.</li>
      <li>체크는 매주 저절로 비워져요. 메이플스토리는 목요일 0시, 로스트아크는 수요일 오전 6시예요.</li>
      <li>다른 게임은 종합게임으로 만들어요. 게임 이름과 시간, 메모를 적으면 돼요.</li>
    </ul>
  )
}

function Joined({ game }: { game: SiteGame }) {
  const [data, setData] = useState<Parties | null>(null)
  const [error, setError] = useState<string | null>(null)
  /** 파티 기능을 모르는 예전 서버 */
  const [missing, setMissing] = useState(false)
  /** 보낸 순서대로 하나씩: 먼저 보낸 요청의 답이 나중 것을 덮지 않게 */
  const queue = useRef<Promise<unknown>>(Promise.resolve())
  const waiting = useRef(0)
  /** 서버가 마지막으로 준 것: 실패하면 이것으로 되돌린다 */
  const known = useRef<Parties | null>(null)

  const act = useCallback<Act>((action, now) => {
    if (now) setData((current) => current && now(current))
    waiting.current++
    const run = queue.current.then(async () => {
      try {
        const next = await action()
        known.current = next
        // 뒤에 기다리는 일이 있으면 그 답까지 기다린다 (방금 누른 체크가 잠깐 풀려 보이지 않게)
        if (waiting.current === 1) setData(next)
        setError(null)
        setMissing(false)
        return true
      } catch (e) {
        if (e instanceof ApiError && e.status === 401) void syncAccount()
        setError((e as Error).message)
        // 미리 바꿔 그린 것을 되돌린다 (다시 받지도 못하면 마지막으로 받은 것으로). 뒤에 기다리는 일이 있으면 그 답에 맡긴다
        if (now)
          await fetchParties()
            .then((fresh) => (known.current = fresh))
            .catch(() => undefined)
        if (waiting.current === 1) setData(known.current)
        return false
      } finally {
        waiting.current--
      }
    })
    queue.current = run
    return run
  }, [])

  const refresh = useCallback(
    () =>
      act(() =>
        fetchParties().catch((e) => {
          if (e instanceof ApiError && e.status === 404) setMissing(true)
          throw e
        }),
      ),
    [act],
  )

  useEffect(() => {
    void refresh()
  }, [refresh])

  useEffect(() => {
    // 기다리는 일이 있으면 그 답에 새 자료가 온다
    const look = () => {
      if (document.visibilityState === 'visible' && waiting.current === 0) void refresh()
    }
    const timer = window.setInterval(look, REFRESH_MS)
    document.addEventListener('visibilitychange', look)
    return () => {
      window.clearInterval(timer)
      document.removeEventListener('visibilitychange', look)
    }
  }, [refresh])

  if (missing) {
    return (
      <section className="card party" aria-labelledby="party-title">
        <h2 id="party-title">보스 파티</h2>
        <p className="muted">보스 파티는 아직 준비 중이에요. 잠시 후 다시 열어 주세요.</p>
      </section>
    )
  }
  return (
    <>
      {error && (
        <div className="card party-error error" role="alert">
          <p>{error}</p>
          <button type="button" className="ghost" onClick={() => void refresh()}>
            다시 받기
          </button>
        </div>
      )}
      {!data && !error && (
        <p className="card muted" role="status">
          파티를 받는 중이에요…
        </p>
      )}
      {data?.parties.map((party) => <PartyCard key={party.id} party={party} act={act} />)}
      {data && <FindCard key={game} data={data} current={game} act={act} error={error} />}
    </>
  )
}

/** 파티를 나누어 보이는 게임: 메이플·로아가 아니면 모두 종합게임 쪽에 */
const kindOf = (game: string) => (PARTY_GAMES.includes(game) ? game : ETC)

function BossIcon({ boss }: { boss: string | null }) {
  const [color, path] = bossIcon(boss)
  return (
    <svg className="party-icon" viewBox="-6 -6 36 36" aria-hidden="true">
      <rect x="-6" y="-6" width="36" height="36" rx="9" fill={color} />
      <path d={path} fill="none" stroke="#fff" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  )
}

/** 보스 아이콘들: 누르면 그 보스에 가는 파티가 아래에 뜨고, 다시 누르면 모두 */
function BossGrid({ choices, chosen, countOf, onChoose, disabled }: { choices: BossChoice[]; chosen: string | null; countOf: (boss: string) => number; onChoose: (boss: string | null) => void; disabled: boolean }) {
  const groups = [...new Set(choices.map((choice) => choice.group))]
  return groups.map((group) => (
    <div key={group ?? ''} className="party-group">
      {group && <h4>{group}</h4>}
      <ul className="party-grid">
        {choices
          .filter((choice) => choice.group === group)
          .map(({ boss }) => {
            const count = countOf(boss)
            return (
              <li key={boss}>
                <button type="button" disabled={disabled} aria-pressed={chosen === boss} onClick={() => onChoose(chosen === boss ? null : boss)}>
                  <BossIcon boss={boss} />
                  <span>{boss}</span>
                  {count > 0 && <small>파티 {count}</small>}
                </button>
              </li>
            )
          })}
      </ul>
    </div>
  ))
}

/**
 * 파티 구하기: 게임을 고르고, 보스 아이콘을 누르면 그 보스에 가는 파티(참가)와 파티 만들기가 나온다.
 * current: 지금 보고 있는 게임 (처음에 골라져 있다. 메이플·로아가 아니면 종합게임)
 */
function FindCard({ data, current, act, error }: { data: Parties; current: SiteGame; act: Act; error: string | null }) {
  const [game, setGame] = useState(kindOf(current))
  const [boss, setBoss] = useState<string | null>(null)
  const [making, setMaking] = useState(false)
  const [busy, setBusy] = useState(false)
  /** 만들 파티에 적던 것: 아이콘이나 게임을 바꿔도 남는다 */
  const [draft, setDraft] = useState(EMPTY_DRAFT)
  /** 여기서 누른 것이 안 됐다: 맨 위의 안내는 화면 밖일 수 있어서 여기에도 적는다 */
  const [failed, setFailed] = useState(false)
  const results = useRef<HTMLDivElement>(null)
  const open = data.open ?? []
  const choices = bossChoices(game)
  const chosen = choices.find((choice) => choice.boss === boss)
  const has = (names: string[], wanted: string) => names.some((name) => bossOf(name) === wanted)
  const namesOf = (party: Party) => party.bosses.map((each) => each.name)
  const shown = open.filter((party) => kindOf(party.game) === game)
  const found = boss ? shown.filter((party) => has(party.bosses, boss)) : shown
  const mine = boss ? data.parties.filter((party) => party.game === game && has(namesOf(party), boss)) : []
  const what = game === ETC ? '종합게임' : game === 'maplestory' ? '메이플 보스' : '로아 레이드'

  useEffect(() => {
    // 휴대폰에서는 아이콘이 여러 줄이라, 누른 뒤에 뜬 것이 화면 밖일 수 있다
    if (boss) results.current?.scrollIntoView({ block: 'nearest' })
  }, [boss])

  const join = async (party: OpenParty) => {
    setBusy(true)
    // 둘째 값은 바꾸는 것이 없다: 참가하지 못하면(그 사이 없어졌거나 꽉 찼으면) 목록을 다시 받게 한다
    const joined = await act(
      () => joinParty(party.id),
      (now) => now,
    )
    setFailed(!joined)
    setBusy(false)
  }
  const create = async (send: () => Promise<Parties>) => {
    setBusy(true)
    const made = await act(send)
    setFailed(!made)
    setBusy(false)
    if (!made) return
    setDraft(EMPTY_DRAFT)
    setMaking(false)
  }
  return (
    <section className="card party" aria-labelledby="party-find">
      <h2 id="party-find">파티 구하기</h2>
      {data.parties.length === 0 && <Points />}
      <div className="party-form">
        <label htmlFor="party-game">게임</label>
        <select
          id="party-game"
          className="party-input"
          value={game}
          disabled={busy}
          onChange={(event) => {
            setGame(event.target.value)
            setBoss(null)
          }}
        >
          {PARTY_GAMES.map((slug) => {
            const count = open.filter((party) => kindOf(party.game) === slug).length
            return (
              <option key={slug} value={slug}>
                {partyGameName(slug)}
                {count > 0 && ` · 파티 ${count}`}
              </option>
            )
          })}
        </select>
      </div>
      {choices.length > 0 && (
        <>
          <h3>{what}</h3>
          <p className="hint">아이콘을 누르면 그 보스에 가는 파티가 아래에 나와요.</p>
          <BossGrid choices={choices} chosen={boss} countOf={(each) => shown.filter((party) => has(party.bosses, each)).length} onChoose={setBoss} disabled={busy} />
        </>
      )}
      <div className="party-box" ref={results}>
        <h3>{chosen ? `${chosen.boss} 파티` : `참가할 수 있는 ${game === ETC ? '종합게임' : partyGameName(game)} 파티`}</h3>
        {mine.length > 0 && <p className="hint">내 파티 {mine.map((party) => party.name).join(', ')}에 이미 들어 있는 보스예요.</p>}
        {found.length === 0 ? (
          <p className="muted">{chosen ? `지금은 ${chosen.boss}에 가는 다른 파티가 없어요.` : '지금은 다른 파티가 없어요.'} 파티를 만들면 로그인한 사람들에게 보여요.</p>
        ) : (
          <>
            <p className="hint">참가하면 내 디스코드 이름·아이디·사진이 로그인한 사람들에게 보여요.</p>
            <ul className="party-open">
              {found.map((party) => (
                <li key={party.id}>
                  <div>
                    <h4>
                      {party.name}
                      {party.game !== game && <span className="tag">{partyGameName(party.game)}</span>}
                    </h4>
                    <ul className="party-members" aria-label={`${party.name} 파티원`}>
                      {party.members.map((member) => (
                        <li key={member.id}>
                          <Who member={member} />
                        </li>
                      ))}
                    </ul>
                    {party.game === ETC ? <Note party={party} /> : <p className="hint">{party.bosses.length > 0 ? party.bosses.join(' · ') : '아직 넣은 보스가 없어요'}</p>}
                  </div>
                  <button type="button" className="primary" disabled={busy || party.full} aria-label={party.full ? undefined : `${party.name} 참가`} onClick={() => void join(party)}>
                    {party.full ? '자리 없음' : '참가'}
                  </button>
                </li>
              ))}
            </ul>
          </>
        )}
        {chosen && found.length === 0 && shown.length > 0 && (
          <p className="hint">보스 이름을 직접 적은 파티는 여기에 안 나올 수 있어요. 아이콘을 한 번 더 누르면 {partyGameName(game)} 파티 {shown.length}개가 모두 나와요.</p>
        )}
        {failed && error && <p className="error party-failed">{error}</p>}
        <div className="party-actions">
          <button type="button" className="ghost" aria-expanded={making} disabled={busy} onClick={() => setMaking(!making)}>
            {making ? '만들기 닫기' : chosen ? `${chosen.boss} 파티 만들기` : '파티 만들기'}
          </button>
        </div>
        {making && <CreateForm key={`${game}:${boss ?? ''}`} game={game} choice={chosen} draft={draft} onDraft={setDraft} busy={busy} onCreate={(send) => void create(send)} />}
      </div>
    </section>
  )
}

interface Draft {
  name: string
  note: EtcNote
}
const EMPTY_DRAFT: Draft = { name: '', note: { name: '', time: '', memo: '' } }

/** choice: 아이콘으로 고른 보스. 난이도를 골라 파티에 같이 넣고, 이름을 안 적으면 보스 이름으로 짓는다 */
function CreateForm({ game, choice, draft, onDraft, busy, onCreate }: { game: string; choice?: BossChoice; draft: Draft; onDraft: (draft: Draft) => void; busy: boolean; onCreate: (send: () => Promise<Parties>) => void }) {
  const [tier, setTier] = useState(choice?.tiers[0].name ?? '')
  const { name, note } = draft
  const etc = game === ETC
  const fallback = choice ? `${tier} 파티` : ''
  const submit = (event: FormEvent) => {
    event.preventDefault()
    onCreate(() => (etc ? createEtcParty(note) : createParty(game, name.trim() || fallback, choice && { name: tier, period: choice.period })))
  }
  return (
    <form className="party-form" onSubmit={submit}>
      {etc ? (
        <NoteFields id="party-etc" note={note} onChange={(next) => onDraft({ ...draft, note: next })} />
      ) : (
        <>
          {choice && (
            <div className="party-tiers" role="group" aria-label="난이도">
              {choice.tiers.map((each) => (
                <button key={each.name} type="button" className="chip" aria-pressed={tier === each.name} onClick={() => setTier(each.name)}>
                  {each.label}
                </button>
              ))}
            </div>
          )}
          <label htmlFor="party-name">파티 이름{choice && ' (안 적어도 돼요)'}</label>
          <input id="party-name" className="party-input" value={name} maxLength={20} placeholder={fallback || '예: 주말 파티'} autoComplete="off" onChange={(event) => onDraft({ ...draft, name: event.target.value })} />
        </>
      )}
      <button type="submit" className="primary" disabled={busy || !(etc ? note.name.trim() : name.trim() || fallback)}>
        만들기
      </button>
      <p className="hint party-form-note">
        {etc ? '게임 이름·시간·메모와 파티원은 로그인한 사람 모두에게 보이고, 누구나 참가할 수 있어요.' : `파티 이름·보스·파티원은 로그인한 사람 모두에게 보이고, 누구나 참가할 수 있어요. 체크는 파티원에게만 보이고 매주 ${resetText(game)}에 비워져요.`} 한
        파티에 12명까지, 파티는 10개까지 들어갈 수 있어요.
      </p>
    </form>
  )
}

/** 종합게임 파티에 적은 시간과 메모 */
function Note({ party }: { party: Pick<Party, 'time' | 'memo'> }) {
  if (!party.time && !party.memo) return null
  return (
    <dl className="party-note">
      {party.time && (
        <div>
          <dt>시간</dt>
          <dd>{party.time}</dd>
        </div>
      )}
      {party.memo && (
        <div>
          <dt>메모</dt>
          <dd>{party.memo}</dd>
        </div>
      )}
    </dl>
  )
}

/** 종합게임 파티에 적는 칸: 게임 이름만 꼭 적는다 */
function NoteFields({ id, note, onChange }: { id: string; note: EtcNote; onChange: (note: EtcNote) => void }) {
  return (
    <>
      <label htmlFor={`${id}-game`}>게임 이름</label>
      <input id={`${id}-game`} className="party-input" value={note.name} maxLength={30} placeholder="예: 리그 오브 레전드" autoComplete="off" onChange={(event) => onChange({ ...note, name: event.target.value })} />
      <label htmlFor={`${id}-time`}>시간 (안 적어도 돼요)</label>
      <input id={`${id}-time`} className="party-input" value={note.time} maxLength={30} placeholder="예: 토요일 밤 9시" autoComplete="off" onChange={(event) => onChange({ ...note, time: event.target.value })} />
      <label htmlFor={`${id}-memo`}>메모 (안 적어도 돼요)</label>
      <input id={`${id}-memo`} className="party-input party-memo" value={note.memo} maxLength={100} placeholder="예: 초보 환영, 음성 채팅 해요" autoComplete="off" onChange={(event) => onChange({ ...note, memo: event.target.value })} />
    </>
  )
}

/** "1월 6일 (수) 오전 6시", 자정이면 "1월 7일 (목) 0시" (한국 시간) */
const resetAt = (iso: string) => {
  const hour = (Date.parse(iso) / 3_600_000 + 9) % 24
  return `${dayLabel(iso)} ${hour === 0 ? '0시' : `${hour < 12 ? '오전' : '오후'} ${hour % 12 || 12}시`}`
}

/** 프로필 사진. 없거나 못 받으면(사진을 바꿔 예전 주소가 사라진 때) 이름의 첫 글자 */
function Face({ member }: { member: PartyMember }) {
  const [broken, setBroken] = useState<string | null>(null)
  const url = httpsUrl(member.avatar)
  return url && url !== broken ? (
    <img className="party-face" src={url} alt="" width="24" height="24" loading="lazy" referrerPolicy="no-referrer" onError={() => setBroken(url)} />
  ) : (
    <span className="party-face" aria-hidden="true" data-initial={[...member.name][0]} />
  )
}

/** 누구인지: 사진, 이름, 디스코드 아이디 (이름은 남과 똑같이 바꿀 수 있어서 하나뿐인 아이디를 같이 보인다) */
function Who({ member }: { member: PartyMember }) {
  return (
    <span className="party-who">
      <Face member={member} />
      <span>
        {member.name}
        {member.me && ' (나)'} {member.username && <small>@{member.username}</small>}
      </span>
    </span>
  )
}

function PartyCard({ party, act }: { party: Party; act: Act }) {
  const [adding, setAdding] = useState(false)
  const [managing, setManaging] = useState(false)
  const [leaving, setLeaving] = useState(false)
  const id = `party-${party.id}`
  const bosses = inOrder(party.bosses)
  const cleared = bosses.filter((boss) => boss.cleared).length
  // 레이드를 "마리"로 세면 어색하다
  const unit = party.game === 'maplestory' ? '마리' : '개'
  const monthly = bosses.some((boss) => boss.period === 'month')
  const me = party.members.find((member) => member.me)
  const leader = party.members[0]?.me === true
  const etc = party.game === ETC
  const mine = me ? bosses.filter((boss) => boss.going.includes(me.id)).length : 0
  return (
    <section className="card party" aria-labelledby={id}>
      <div className="party-head">
        <h2 id={id}>
          {party.name} <span className="tag">{partyGameName(party.game)}</span>
        </h2>
        <ul className="party-members" aria-label="파티원">
          {party.members.map((member) => (
            <li key={member.id}>
              <Who member={member} />
            </li>
          ))}
        </ul>
      </div>
      {etc ? (
        <Note party={party} />
      ) : bosses.length === 0 ? (
        <p className="muted">아직 넣은 보스가 없어요. 아래 "보스 넣기·빼기"에서 같이 잡을 보스를 골라 주세요.</p>
      ) : (
        <>
          <p className="party-sum">
            <b>
              {bosses.length}
              {unit} 중 {cleared}
              {unit}
            </b>{' '}
            잡았고, 나는 {mine}
            {unit}에 가요.
          </p>
          <ul className="party-bosses">
            {bosses.map((boss) => (
              <BossRow key={boss.id} party={party} boss={boss} me={me?.id ?? ''} removable={adding} act={act} />
            ))}
          </ul>
          <p className="hint">
            체크는 {resetAt(party.weekEnds)}에 비워져요.{monthly && ` 월간 보스는 ${resetAt(party.monthEnds)}예요.`}
          </p>
        </>
      )}
      <div className="party-actions">
        {!etc && (
          <button type="button" className="ghost" aria-expanded={adding} onClick={() => setAdding(!adding)}>
            {adding ? '보스 넣기 닫기' : '보스 넣기·빼기'}
          </button>
        )}
        {leader && (
          <button type="button" className="ghost" aria-expanded={managing} onClick={() => setManaging(!managing)}>
            {managing ? '파티 관리 닫기' : '파티 관리'}
          </button>
        )}
        {me && !leaving && (
          <button type="button" className="ghost" aria-label={`${party.name} 탈퇴`} onClick={() => setLeaving(true)}>
            탈퇴
          </button>
        )}
      </div>
      {me && leaving && (
        <Confirm
          text={
            party.members.length === 1
              ? '탈퇴하면 아무도 없어서 파티가 없어져요. 탈퇴할까요?'
              : `${josa(party.name, '을', '를')} 탈퇴할까요?${etc ? '' : ' 내 체크가 지워져요.'}${leader ? ' 다음으로 들어온 사람이 파티장이 돼요.' : ''}`
          }
          button="탈퇴하기"
          onYes={() => {
            setLeaving(false)
            void act(() => removeMember(party.id, me.id))
          }}
          onNo={() => setLeaving(false)}
        />
      )}
      {adding && <BossPicker party={party} act={act} />}
      {managing && leader && <Manage party={party} act={act} />}
      {party.members.length === 1 && !managing && <p className="hint">지금은 혼자예요. 디스코드로 로그인한 사람은 누구나 이 화면에서 참가할 수 있어요.</p>}
    </section>
  )
}

/** 화면의 파티 자료에서 보스 하나만 바꾼 것 (누르자마자 보이게) */
const patched = (data: Parties, partyId: string, bossId: string, change: (boss: PartyBoss) => PartyBoss): Parties => ({
  ...data,
  parties: data.parties.map((party) => (party.id === partyId ? { ...party, bosses: party.bosses.map((boss) => (boss.id === bossId ? change(boss) : boss)) } : party)),
})

function BossRow({ party, boss, me, removable, act }: { party: Party; boss: PartyBoss; me: string; removable: boolean; act: Act }) {
  const going = boss.going.includes(me)
  const goers = party.members.filter((member) => boss.going.includes(member.id))
  return (
    <li data-cleared={boss.cleared || undefined}>
      <div className="party-boss">
        <BossIcon boss={bossOf(boss.name)} />
        <b>{boss.name}</b>
        {boss.period === 'month' && <span className="tag">월간</span>}
        {boss.cleared && <span className="tag party-done">잡았어요</span>}
        {goers.length === 0 ? (
          <span className="party-going">아직 간다는 사람이 없어요</span>
        ) : (
          <span className="party-going">
            {goers.length}명
            {goers.map((member) => (
              <span key={member.id} className="party-who" title={member.username ? `@${member.username}` : undefined}>
                <Face member={member} />
                <span>{member.name}</span>
              </span>
            ))}
          </span>
        )}
      </div>
      <div className="party-checks">
        <label>
          <input
            type="checkbox"
            checked={going}
            onChange={() =>
              void act(
                () => setGoing(party.id, boss.id, !going),
                (data) => patched(data, party.id, boss.id, (b) => ({ ...b, going: going ? b.going.filter((id) => id !== me) : [...b.going, me] })),
              )
            }
          />
          <span>
            <span className="visually-hidden">{boss.name} </span>갈게요
          </span>
        </label>
        <label>
          <input
            type="checkbox"
            checked={boss.cleared}
            onChange={() =>
              void act(
                () => setCleared(party.id, boss.id, !boss.cleared),
                (data) => patched(data, party.id, boss.id, (b) => ({ ...b, cleared: !boss.cleared })),
              )
            }
          />
          <span>
            <span className="visually-hidden">{boss.name} </span>잡음
          </span>
        </label>
        {removable && (
          <button type="button" className="ghost small" onClick={() => void act(() => removeBoss(party.id, boss.id))} aria-label={`${boss.name} 빼기`}>
            빼기
          </button>
        )}
      </div>
    </li>
  )
}

function BossPicker({ party, act }: { party: Party; act: Act }) {
  const [name, setName] = useState('')
  // 보스 표가 없는 게임은 이름을 직접 적는다
  const choices = bossChoices(party.game)
  const listed = choices.length > 0
  const added = new Map(party.bosses.map((boss) => [boss.name, boss.id]))
  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (await act(() => addBoss(party.id, name, listed ? periodOf(name) : 'week'))) setName('')
  }
  return (
    <div className="party-box">
      <h3>{listed ? '보스 고르기' : '보스·레이드 넣기'}</h3>
      {listed && <p className="hint">난이도를 누르면 파티에 들어가고, 다시 누르면 빠져요.</p>}
      {listed && (
      <ul className="party-choices">
        {choices.map((choice) => (
          <li key={choice.boss}>
            <span className="party-who">
              <BossIcon boss={choice.boss} />
              <span>
                {choice.boss}
                {choice.period === 'month' && ' (월간)'}
              </span>
            </span>
            <span className="party-tiers">
              {choice.tiers.map((tier) => {
                const id = added.get(tier.name)
                return (
                  <button
                    key={tier.name}
                    type="button"
                    className="chip"
                    aria-pressed={id !== undefined}
                    aria-label={tier.name}
                    onClick={() => void act(() => (id === undefined ? addBoss(party.id, tier.name, choice.period) : removeBoss(party.id, id)))}
                  >
                    {tier.label}
                  </button>
                )
              })}
            </span>
          </li>
        ))}
      </ul>
      )}
      <form className="party-form" onSubmit={(event) => void submit(event)}>
        <label htmlFor={`party-custom-${party.id}`}>{listed ? '목록에 없으면 직접 적기' : '보스나 레이드 이름'}</label>
        <input
          id={`party-custom-${party.id}`}
          className="party-input"
          value={name}
          maxLength={30}
          placeholder="예: 길드 레이드"
          autoComplete="off"
          onChange={(event) => setName(event.target.value)}
        />
        <button type="submit" className="ghost" disabled={!name.trim()}>
          넣기
        </button>
      </form>
    </div>
  )
}

/** 묻고 나서 하는 일 */
interface Ask {
  text: string
  button: string
  action: () => Promise<Parties>
}

/** 되돌릴 수 없는 일을 하기 전에 한 번 더 묻는다 */
function Confirm({ text, button, onYes, onNo }: { text: string; button: string; onYes: () => void; onNo: () => void }) {
  return (
    <div className="confirm" role="group" aria-label="확인">
      <span>{text}</span>
      <button type="button" className="danger" onClick={onYes}>
        {button}
      </button>
      <button type="button" className="ghost" onClick={onNo}>
        취소
      </button>
    </div>
  )
}

/** 파티장만 보는 것: 내보내기, 이름 바꾸기, 없애기 */
function Manage({ party, act }: { party: Party; act: Act }) {
  const etc = party.game === ETC
  const [name, setName] = useState(party.name)
  const [note, setNote] = useState<EtcNote>({ name: party.name, time: party.time ?? '', memo: party.memo ?? '' })
  const same = etc ? note.name.trim() === party.name && note.time.trim() === (party.time ?? '') && note.memo.trim() === (party.memo ?? '') : name.trim() === party.name
  const [ask, setAsk] = useState<Ask | null>(null)
  const submit = (event: FormEvent) => {
    event.preventDefault()
    void act(() => (etc ? editEtcParty(party.id, note) : renameParty(party.id, name)))
  }
  return (
    <div className="party-box">
      <h3>파티원 {party.members.length}명</h3>
      <ul className="party-people">
        {party.members.map((member, index) => (
          <li key={member.id}>
            <span className="party-person">
              <Who member={member} />
              {index === 0 && <span className="tag">파티장</span>}
            </span>
            {!member.me && (
              <button
                type="button"
                className="ghost small"
                aria-label={`${member.name} 내보내기`}
                onClick={() => setAsk({ text: `${member.name}${member.username ? `(@${member.username})` : ''} 님을 내보낼까요? 이 파티에는 다시 들어올 수 없어요.`, button: '내보내기', action: () => removeMember(party.id, member.id) })}
              >
                내보내기
              </button>
            )}
          </li>
        ))}
      </ul>

      <form className="party-form" onSubmit={submit}>
        {etc ? (
          <NoteFields id={`party-edit-${party.id}`} note={note} onChange={setNote} />
        ) : (
          <>
            <label htmlFor={`party-rename-${party.id}`}>파티 이름</label>
            <input id={`party-rename-${party.id}`} className="party-input" value={name} maxLength={20} autoComplete="off" onChange={(event) => setName(event.target.value)} />
          </>
        )}
        <button type="submit" className="ghost" disabled={!(etc ? note.name : name).trim() || same}>
          {etc ? '고치기' : '이름 바꾸기'}
        </button>
      </form>

      {ask ? (
        <Confirm
          text={ask.text}
          button={ask.button}
          onYes={() => {
            setAsk(null)
            void act(ask.action)
          }}
          onNo={() => setAsk(null)}
        />
      ) : (
        party.members.length > 1 && (
          <div className="party-actions">
            <button
              type="button"
              className="danger"
              onClick={() => setAsk({ text: '파티를 지울까요? 모든 파티원에게서 사라지고 되돌릴 수 없어요.', button: '없애기', action: () => deleteParty(party.id) })}
            >
              파티 없애기
            </button>
          </div>
        )
      )}
    </div>
  )
}
