import { useState } from 'react'
import { dropPlayer, loginHref, removeAccount, signOut, syncAccount, useAuth, viewLater } from '../account'
import { formatDate, josa } from '../format'
import { GUIDES, SITE_GAME_ORDER, extraGame } from '../games'
import type { GameSlug, SiteGame } from '../types'
import { useUsedCodes } from '../usedCodes'
import { pageHash } from './Navigation'
import './AccountPanel.css'

interface Props {
  game: SiteGame
}

const gameLabel = (slug: string) => (slug in GUIDES ? GUIDES[slug as GameSlug].short : (extraGame(slug as SiteGame)?.short ?? slug))

/**
 * 내 계정: 디스코드로 로그인하고, 넣어 둔 UID와 사용완료 체크, 같이 저장되는 화면 자료를 보고, 로그아웃하거나 계정을 지운다.
 * 서버에 로그인 설정이 없으면 준비 중이라고만 알린다
 */
export function AccountPanel({ game }: Props) {
  const auth = useAuth()
  const used = useUsedCodes()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  /** "뺄까요?"를 묻는 중인 UID (게임/UID) */
  const [dropping, setDropping] = useState<string | null>(null)
  const [deleting, setDeleting] = useState(false)

  const act = async (action: () => Promise<void>, done: string | null) => {
    setBusy(true)
    setError(null)
    setNotice(null)
    try {
      await action()
      setNotice(done)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
      setDropping(null)
      setDeleting(false)
    }
  }

  if (!auth.ready) {
    return (
      <section className="card account" aria-labelledby="account-title">
        <h2 id="account-title">내 계정</h2>
        <p className="muted" role="status">
          로그인했는지 확인하는 중이에요…
        </p>
      </section>
    )
  }
  if (!auth.enabled) {
    return (
      <section className="card account" aria-labelledby="account-title">
        <h2 id="account-title">내 계정</h2>
        <p className="muted">디스코드 로그인은 아직 준비 중이에요. 사용완료 체크는 지금처럼 이 브라우저에 저장돼요.</p>
      </section>
    )
  }
  if (!auth.user) {
    return (
      <section className="card account" aria-labelledby="account-title">
        <h2 id="account-title">디스코드로 로그인</h2>
        {/* 로그아웃하거나 계정을 지운 바로 뒤의 안내 */}
        {notice && (
          <p className="privacy-done" role="status">
            {notice}
          </p>
        )}
        <p>로그인하면 이 브라우저에만 있던 것을 내 계정에 두고, 다른 기기에서도 같이 볼 수 있어요.</p>
        <ul className="account-points">
          <li>
            리딤코드·쿠폰의 <b>사용완료</b> 체크가 계정에 저장돼요. 지금 이 브라우저에 있는 체크도 계정에 합쳐져요.
          </li>
          <li>
            <b>일퀘 체크</b>, 버전 재화에서 고른 것, 직접 적는 계획·기록(블루 아카이브·실버 팰리스·메이플스토리)도 계정에 저장돼요.
          </li>
          <li>
            메이플스토리 <a href={pageHash('maplestory', 'party')}>보스 파티</a>에서 이번 주에 갈 보스를 친구와 같이 체크할 수 있어요.
          </li>
          <li>
            로그인한 채로 <b>UID로 저장</b>하면 그 UID가 내 계정에도 들어가서, 다음부터 "UID로 보기"에서 골라서 볼 수 있어요.
          </li>
        </ul>
        <a className="account-login" href={loginHref()}>
          디스코드로 로그인
        </a>
        <p className="hint">
          디스코드에서 받는 것은 계정 번호, 이름, 아이디, 프로필 사진뿐이에요. 이메일, 들어가 있는 서버, 메시지는 받지 않고 대신 글을 쓰지도 않아요. 자세한 것은{' '}
          <a href={pageHash(game, 'privacy')}>개인정보·안내</a>에 있어요.
        </p>
      </section>
    )
  }

  const usedGames = SITE_GAME_ORDER.filter((slug) => (used[slug]?.length ?? 0) > 0)
  return (
    <>
      <section className="card account" aria-labelledby="account-title">
        <h2 id="account-title">로그인</h2>
        <div className="account-who">
          <p>
            디스코드 <b>{auth.user.name}</b> 님으로 로그인해 있어요.
          </p>
          <button type="button" className="ghost" disabled={busy} onClick={() => act(signOut, '로그아웃했어요. 이 브라우저에 있는 것(사용완료 체크, 일퀘 체크 등)은 그대로 남아 있어요.')}>
            로그아웃
          </button>
        </div>
        {auth.error && (
          <p className="error" role="alert">
            계정의 자료를 받지 못했어요. {auth.error}{' '}
            <button type="button" className="ghost" onClick={() => void syncAccount()}>
              다시 받기
            </button>
          </p>
        )}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        {notice && (
          <p className="privacy-done" role="status">
            {notice}
          </p>
        )}
      </section>

      <section className="card account" aria-labelledby="account-uids">
        <h2 id="account-uids">내 UID</h2>
        {auth.players.length === 0 ? (
          <p className="muted">
            아직 넣어 둔 UID가 없어요. 로그인한 채로 기록 URL로 불러온 뒤 <b>UID로 저장하기</b>를 누르면 여기에 들어와요.
          </p>
        ) : (
          <ul className="account-list">
            {auth.players.map((player) => {
              const id = `${player.game}/${player.uid}`
              return (
                <li key={id}>
                  <span className="account-uid">
                    <b>
                      {gameLabel(player.game)} {player.uid}
                    </b>
                    <span>
                      {player.memo ? `${player.memo} · ` : ''}기록 {player.records.toLocaleString()}개
                      {Number.isNaN(Date.parse(player.updatedAt)) ? '' : ` · 마지막 저장 ${formatDate(player.updatedAt)}`}
                    </span>
                  </span>
                  {dropping === id ? (
                    <span className="confirm">
                      <span>내 계정에서 뺄까요?</span>
                      <button type="button" className="danger" disabled={busy} onClick={() => act(() => dropPlayer(player.game, player.uid), `${gameLabel(player.game)} UID ${josa(player.uid, '을', '를')} 내 계정에서 뺐어요.`)}>
                        빼기
                      </button>
                      <button type="button" className="ghost" onClick={() => setDropping(null)}>
                        취소
                      </button>
                    </span>
                  ) : (
                    <>
                      <a className="account-view" href={pageHash(player.game, 'luck')} onClick={() => viewLater(player.game, player.uid)} aria-label={`${gameLabel(player.game)} UID ${player.uid} 운 분석 보기`}>
                        보기
                      </a>
                      <button type="button" className="ghost" disabled={busy} onClick={() => setDropping(id)} aria-label={`${gameLabel(player.game)} UID ${player.uid} 내 계정에서 빼기`}>
                        빼기
                      </button>
                    </>
                  )}
                </li>
              )
            })}
          </ul>
        )}
        <p className="hint">
          계정에서 빼도 UID로 저장한 기록은 그대로 남아요. 저장한 기록을 지우려면 <a href={pageHash(game, 'privacy')}>개인정보·안내</a>의 "저장한 기록
          지우기"를 써 주세요. UID는 50개까지 넣을 수 있어요.
        </p>
      </section>

      <section className="card account" aria-labelledby="account-codes">
        <h2 id="account-codes">사용완료 체크</h2>
        {usedGames.length === 0 ? (
          <p className="muted">아직 체크한 코드가 없어요. 리딤코드·쿠폰 화면에서 쓴 코드에 체크하면 계정에 저장돼요.</p>
        ) : (
          <p className="account-used">
            {usedGames.map((slug, index) => (
              <span key={slug}>
                {index > 0 && ' · '}
                <a href={pageHash(slug, 'codes')}>{gameLabel(slug)}</a> {used[slug].length}개
              </span>
            ))}
          </p>
        )}
        <p className="hint">체크는 계정에 저장돼서, 같은 디스코드 계정으로 로그인한 다른 기기에서도 보여요. 게임마다 최근 200개까지 기억해요.</p>
      </section>

      <section className="card account" aria-labelledby="account-data">
        <h2 id="account-data">같이 저장되는 것</h2>
        <p>
          <a href={pageHash(game, 'checklist')}>일퀘 체크</a>, 버전 재화에서 고른 것, 블루 아카이브 모집 기록·청휘석 계획, 실버 팰리스 개막 기록, 메이플스토리 스타포스 계산·메소
          계획, 오늘 한눈에서 감춘 게임이 계정에 저장돼요.
        </p>
        <p className="hint">
          고치면 잠깐 뒤에 계정에 저장되고, 다른 기기에서는 사이트를 열거나 화면으로 돌아올 때 받아 와요. 계정에 이미 저장된 것이 있으면 처음 로그인한 기기의 것은 계정
          것으로 바뀌어요. 두 기기에서 같은 것을 따로 고쳤으면 먼저 저장된 쪽이 남아요.
        </p>
      </section>

      <section className="card account" aria-labelledby="account-delete">
        <h2 id="account-delete">계정 지우기</h2>
        <p>
          내 계정을 지우면 서버에 있는 사용완료 체크와 내 UID 목록, 같이 저장한 것(일퀘 체크 등)이 지워지고, 메이플스토리 보스 파티에서도 빠지고, 모든 기기에서 로그아웃돼요. UID로 저장한 기록은 지워지지 않아요.
        </p>
        {deleting ? (
          <div className="confirm">
            <span>정말 지울까요? 되돌릴 수 없어요.</span>
            <button type="button" className="danger" disabled={busy} onClick={() => act(removeAccount, '계정을 지웠어요. 이 브라우저에 있는 것(사용완료 체크, 일퀘 체크 등)은 그대로 남아 있어요.')}>
              계정 지우기
            </button>
            <button type="button" className="ghost" onClick={() => setDeleting(false)}>
              취소
            </button>
          </div>
        ) : (
          <div className="privacy-actions">
            <button type="button" className="ghost" disabled={busy} onClick={() => setDeleting(true)}>
              계정 지우기
            </button>
          </div>
        )}
      </section>
    </>
  )
}
