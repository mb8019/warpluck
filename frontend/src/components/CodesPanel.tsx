import { useEffect, useState } from 'react'
import { fetchCodes } from '../api'
import { josa } from '../format'
import type { RedeemCodes, SiteGame } from '../types'
import { loginHref, relink, useAuth } from '../account'
import { isUsed, toggleUsed, useUsedCodes } from '../usedCodes'
import './CodesPanel.css'
import { CheckedBadge } from './CheckedBadge'
import { KST } from '../time'

interface Props {
  game: SiteGame
  label: string
}

/**
 * "10월 30일까지". 날짜만 아는 목록은 서버가 그날 끝(UTC)으로 바꿔 주므로 1ms 앞의 UTC 날짜를 보여 준다
 * (한국 시간으로 바꾸면 다음 날로 보인다)
 */
function expiryLabel(expiresAt: string): string {
  const date = new Date(new Date(expiresAt).getTime() - 1)
  return `${date.toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', timeZone: 'UTC' })}까지`
}

/**
 * "11월 9일 오후 11:59까지". 공지에서 시각까지 읽은 목록(블루 아카이브)과, 시각까지 아는 코드(UTC 0시가 아닌 값, 예: 명조 방송 코드)는
 * 한국 시간으로 그 분까지 보여 준다 (디스코드 알림과 같은 규칙)
 */
function preciseExpiryLabel(expiresAt: string): string {
  const date = new Date(new Date(expiresAt).getTime() - 1)
  return `${date.toLocaleString('ko-KR', { month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit', timeZone: KST })}까지`
}

/** 날짜만 아는 목록의 기한인지 (서버가 그날 끝을 UTC 0시로 준 값) */
function dateOnly(expiresAt: string): boolean {
  const time = new Date(expiresAt).getTime()
  return time % 86_400_000 === 0
}

type CodeRowProps = RedeemCodes['codes'][number] & { precise: boolean; redeemLabel: string; used: boolean; onUsed: (used: boolean) => void }

function CodeRow({ code, rewards, redeemUrl, expiresAt, noticeUrl, precise, redeemLabel, used, onUsed }: CodeRowProps) {
  const [copied, setCopied] = useState(false)
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(code)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      setCopied(false)
    }
  }
  return (
    <li className={used ? 'code-row used' : 'code-row'}>
      <div className="code-main">
        <code className="code-value">{code}</code>
        {rewards.length > 0 && <span className="code-rewards">{rewards.join(' · ')}</span>}
        {expiresAt && <span className="code-expiry">{precise || !dateOnly(expiresAt) ? preciseExpiryLabel(expiresAt) : expiryLabel(expiresAt)}</span>}
      </div>
      {/* 이미 쓴 코드를 표시해 둔다 (이 브라우저에, 로그인해 있으면 계정에도). 이름에 코드를 넣어 화면 낭독기에서 어느 코드인지 들리게 한다 */}
      <label className="code-used">
        <input type="checkbox" checked={used} onChange={(event) => onUsed(event.target.checked)} aria-label={`${code} 사용완료`} />
        <span aria-hidden="true">사용완료</span>
      </label>
      <div className="code-actions">
        {/* 이름에 코드를 넣되, 복사한 뒤에는 화면 낭독기에서도 "복사됨"이 들리게 이름도 바꾼다 */}
        <button type="button" className="ghost" onClick={copy} aria-label={`${code} ${copied ? '복사됨' : '복사'}`}>
          {copied ? '복사됨' : '복사'}
        </button>
        {noticeUrl && (
          <a className="code-notice" href={noticeUrl} target="_blank" rel="noreferrer" aria-label={`${code} 공지 보기 (새 창)`}>
            공지
          </a>
        )}
        {redeemUrl && (
          <a className="code-redeem" href={redeemUrl} target="_blank" rel="noreferrer" aria-label={`${code} ${redeemLabel} (새 창)`}>
            {redeemLabel}
          </a>
        )}
      </div>
    </li>
  )
}

/**
 * 리딤코드 목록. 서버가 목록을 30분마다 다시 받아서, 새 코드는 들어오고 만료된 코드는 빠진다.
 * 블루 아카이브는 "쿠폰"이라 부르고 공식 공지에서 읽는다
 */
export function CodesPanel({ game, label }: Props) {
  // 명조(쿠로 게임즈)는 웹 교환 페이지가 없어서 게임 안에서 입력한다
  const inGame = game === 'wuwa'
  const blueArchive = game === 'bluearchive'
  // 이터널 리턴도 "쿠폰"이라 부르고 공식 공지(스팀 한국어판)에서 읽는다. 게임 안에서만 입력한다
  const eternalReturn = game === 'eternalreturn'
  // 트릭컬도 "쿠폰"이라 부르고 공식 유튜브 게시물에서 읽는다. 게시물에 적힌 쿠폰 페이지에서 입력한다. 날짜만 적힌 쿠폰이 있을 수 있어서 기한은 목록의 규칙대로 보여 준다
  const trickcal = game === 'trickcal'
  const coupon = blueArchive || eternalReturn || trickcal
  // 실버 팰리스는 공식 사이트의 교환 코드 페이지에서 로그인한 뒤 코드를 직접 넣는다 (코드가 채워진 채로 열리지 않는다)
  const silverPalace = game === 'silverpalace'
  const term = coupon ? '쿠폰' : '코드'
  const [data, setData] = useState<RedeemCodes | null>(null)
  const [error, setError] = useState<string | null>(null)
  // 쓴 코드 표시 (이 브라우저에 저장하고, 디스코드로 로그인해 있으면 계정에도 저장한다)
  const used = useUsedCodes()
  const auth = useAuth()
  /** 체크를 계정에 저장하지 못한 까닭 */
  const [saveError, setSaveError] = useState<string | null>(null)
  const mark = (code: string, on: boolean) => {
    setSaveError(null)
    toggleUsed(game, code, on)
      // 계정의 자료를 아직 못 받은 채였으면 이참에 다시 맞춘다 (방금 한 체크도 그때 계정에 더해진다)
      .then(relink)
      .catch((e: Error) => setSaveError(e.message))
  }

  useEffect(() => {
    let current = true
    setData(null)
    setError(null)
    setSaveError(null)
    fetchCodes(game)
      .then((result) => current && setData(result))
      .catch((e: Error) => current && setError(e.message))
    return () => {
      current = false
    }
  }, [game])

  const usedCount = data ? data.codes.filter((item) => isUsed(used, game, item.code)).length : 0

  return (
    <section className="card codes" aria-labelledby="codes-title">
      <div className="card-head">
        <h2 id="codes-title">
          {label} {coupon ? '쿠폰' : '리딤코드'}
        </h2>
        {/* 실버 팰리스는 서버가 어디서 받아 오는 목록이 아니라서 "방금 확인"을 붙이지 않는다 (직접 확인해 넣은 목록) */}
        <CheckedBadge at={silverPalace ? null : data?.checkedAt} />
      </div>
      {!data && !error && <p className="muted">{term} 목록을 불러오는 중이에요…</p>}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {data && !data.checkedAt && <p className="muted">지금은 {term} 목록을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>}
      {data?.checkedAt && data.stale && (
        <p className="hint">최근 확인에 실패해서 예전에 받아 둔 목록을 보여 주고 있어요. 그 사이 만료된 {josa(term, '이', '가')} 있을 수 있어요.</p>
      )}
      {data?.checkedAt && data.codes.length === 0 && <p className="muted">지금 쓸 수 있는 {josa(term, '이', '가')} 없어요.</p>}
      {data && usedCount > 0 && (
        <p className="code-summary" aria-live="polite">
          안 쓴 {term} <b>{data.codes.length - usedCount}개</b> · 사용완료 {usedCount}개
        </p>
      )}
      {data && data.codes.length > 0 && (
        <ul className="code-list">
          {data.codes.map((item) => (
            <CodeRow
              key={item.code}
              {...item}
              precise={(coupon && !trickcal) || silverPalace}
              redeemLabel={blueArchive ? '쿠폰 등록' : silverPalace ? '교환 페이지' : trickcal ? '쿠폰 입력' : '교환하기'}
              used={isUsed(used, game, item.code)}
              onUsed={(on) => mark(item.code, on)}
            />
          ))}
        </ul>
      )}
      {saveError && (
        <p className="error" role="alert">
          체크를 계정에 저장하지 못했어요. {saveError}
        </p>
      )}
      {data && data.codes.length > 0 && (
        <p className="hint code-used-note">
          이미 쓴 {josa(term, '은', '는')} <b>사용완료</b>에 체크해 두면 흐리게 보여요.{' '}
          {auth.user && !auth.linked && auth.error ? (
            <>지금은 디스코드 계정에 닿지 않아서 체크를 이 브라우저에 저장해요. 다시 닿으면 계정에 더해요.</>
          ) : auth.user ? (
            <>체크는 디스코드 계정({auth.user.name})에 저장돼서 다른 기기에서도 보여요.</>
          ) : auth.enabled ? (
            <>
              체크는 이 브라우저에만 저장돼요. <a href={loginHref()}>디스코드로 로그인</a>하면 계정에 저장돼서 다른 기기에서도 보여요.
            </>
          ) : (
            <>체크는 이 브라우저에만 저장돼요.</>
          )}
        </p>
      )}
      {blueArchive ? (
        <p className="hint">
          안드로이드·스팀은 <b>복사</b>한 뒤 게임 안 <b>계정 → 쿠폰 선택</b>에서 입력해요. iOS는 <b>쿠폰 등록</b>을 눌러 넥슨 쿠폰 페이지에서
          서버와 회원 코드, 쿠폰 번호를 입력해요. 계정당 한 번만 쓸 수 있어요. 목록은{' '}
          <a href="https://forum.nexon.com/bluearchive" target="_blank" rel="noreferrer">
            블루 아카이브 공식 커뮤니티
          </a>{' '}
          공지에서 쿠폰 번호와 사용 기한을 자동으로 찾아 모아요 (한국 서버).
        </p>
      ) : eternalReturn ? (
        <p className="hint">
          <b>복사</b>한 뒤 게임 안 <b>옵션 → 서비스 → 쿠폰</b>에 입력해요. 계정당 한 번만 쓸 수 있어요. 목록은 님블뉴런이{' '}
          <a href="https://store.steampowered.com/news/app/1049590" target="_blank" rel="noreferrer">
            스팀
          </a>
          과{' '}
          <a href="https://playeternalreturn.com/posts/news" target="_blank" rel="noreferrer">
            공식 사이트
          </a>
          에 올린 공지에서 쿠폰 번호와 유효 기간을 찾아 모아요.
        </p>
      ) : trickcal ? (
        <p className="hint">
          <b>복사</b>한 뒤 <b>쿠폰 입력</b>을 눌러 트릭컬 공식 쿠폰 페이지에 붙여넣어요. 적힌 그대로 넣어야 하니 복사해서 붙여넣는 게 안전해요.
          목록은{' '}
          <a href="https://www.youtube.com/@epidgames6350/posts" target="_blank" rel="noreferrer">
            에피드게임즈 공식 유튜브
          </a>{' '}
          게시물에서 쿠폰 코드와 보상, 기한을 자동으로 찾아 모아요. 게시물에 올라오지 않은 쿠폰은 없을 수 있어요.
        </p>
      ) : silverPalace ? (
        <p className="hint">
          <b>복사</b>한 뒤 <b>교환 페이지</b>를 눌러 실버 팰리스 공식 사이트에서 로그인하고 코드를 붙여넣어요. 캐릭터당 한 번만 쓸 수 있고, 보상은
          게임 안 우편으로 와요(우편은 30일 동안 받을 수 있어요). 목록은{' '}
          <a href="https://silverpalace.elementagames.com/ko-kr/news" target="_blank" rel="noreferrer">
            실버 팰리스 공식 공지
          </a>
          에서 확인한 코드만 올려요. 공지에 코드가 그림으로만 실려서 올라오는 데 시간이 걸릴 수 있어요.
        </p>
      ) : inGame ? (
        <p className="hint">
          명조 코드는 웹에서 교환할 수 없어요. <b>복사</b>한 뒤 게임 안 <b>설정 → 기타 설정 → 리딤 코드</b>에 붙여넣어 교환해요.
          대소문자를 구분하니 복사해서 붙여넣는 게 안전해요. 목록은{' '}
          <a href="https://github.com/thomasttrr/wuwa-today" target="_blank" rel="noreferrer">
            wuwa-today
          </a>
          와{' '}
          <a href="https://wutheringwaves.fandom.com/wiki/Redemption_Code" target="_blank" rel="noreferrer">
            명조 팬 위키
          </a>
          에서 모아요.
        </p>
      ) : (
        <p className="hint">
          <b>교환하기</b>를 누르면 호요버스 공식 교환 페이지가 코드가 채워진 채로 열려요. 로그인하고 서버를 고른 뒤 교환하면 돼요.
          일부 코드는 특정 서버(예: 아시아)에서만 쓸 수 있어요. 목록은{' '}
          <a href="https://github.com/seriaati/hoyo-codes" target="_blank" rel="noreferrer">
            hoyo-codes
          </a>
          와{' '}
          <a href="https://github.com/torikushiii/hoyoverse-api" target="_blank" rel="noreferrer">
            hoyoverse-api
          </a>
          에서 모아요.
        </p>
      )}
    </section>
  )
}
