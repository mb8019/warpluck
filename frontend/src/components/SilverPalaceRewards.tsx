import { useEffect, useState } from 'react'
import { fetchSilverPalaceRewards } from '../api'
import { dayLabel, httpsUrl, untilLabel } from '../time'
import type { SilverPalaceReward, SilverPalaceRewardList } from '../types'
import { CheckedBadge } from './CheckedBadge'
import './SilverPalaceRewards.css'

const KIND: Record<SilverPalaceReward['kind'], string> = { mail: '우편 보상', event: '이벤트 보상', code: '리딤코드', giveaway: '추첨' }

const timeOf = (iso: string | null) => {
  const time = Date.parse(iso ?? '')
  return Number.isNaN(time) ? null : time
}

/** 실버 팰리스 공식 유튜브 게시물의 보상 소식 (새 글부터). 기한이 지난 것은 화면에서도 뺀다 */
export function SilverPalaceRewards() {
  const [data, setData] = useState<SilverPalaceRewardList | null>(null)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    fetchSilverPalaceRewards(controller.signal)
      .then(setData)
      .catch(() => {
        if (!controller.signal.aborted) setFailed(true)
      })
    return () => controller.abort()
  }, [])

  const now = Date.now()
  const open = (data?.rewards ?? []).filter((reward) => (timeOf(reward.until) ?? Infinity) > now)
  return (
    <section className="card" aria-labelledby="sp-rewards-title">
      <div className="card-head">
        <h2 id="sp-rewards-title">보상 소식</h2>
        <CheckedBadge at={data?.checkedAt} />
      </div>
      {!data && !failed && <p className="muted">보상 소식을 불러오는 중이에요…</p>}
      {(failed || (data && !data.checkedAt)) && <p className="muted">지금은 보상 소식을 받아 오지 못했어요. 잠시 후 다시 확인해 주세요.</p>}
      {data?.checkedAt && data.stale && <p className="hint">최근 확인에 실패해서 예전에 받아 둔 소식을 보여 주고 있어요.</p>}
      {data?.checkedAt && open.length === 0 && <p className="muted">지금 받을 수 있는 보상 소식이 없어요.</p>}
      {open.length > 0 && (
        <ul className="limbus-list">
          {open.map((reward) => {
            const until = timeOf(reward.until)
            const from = timeOf(reward.from)
            const url = httpsUrl(reward.url)
            return (
              <li key={reward.id} className="limbus-item">
                <p className="limbus-meta">
                  <span className="limbus-tag walpurgis">{KIND[reward.kind] ?? '보상'}</span>
                  {from !== null && from > now && <span>{dayLabel(reward.from!)}부터</span>}
                  <span>{until !== null ? untilLabel(reward.until!) : '기한은 글에 없어요'}</span>
                </p>
                {reward.codes.length > 0 && <p className="limbus-title">코드 {reward.codes.join(', ')}</p>}
                {reward.items.length > 0 && <p className="limbus-title">{reward.items.join(' · ')}</p>}
                <p className="sp-reward-note">
                  <span lang="en">{reward.title}</span>
                  {timeOf(reward.postedAt) !== null && ` · ${dayLabel(reward.postedAt!)}쯤 올라옴`}
                </p>
                {url && (
                  <p className="sp-reward-note">
                    <a href={url} target="_blank" rel="noreferrer" aria-label={`${reward.title} 게시물 보기 (새 창)`}>
                      게시물 보기
                    </a>
                  </p>
                )}
              </li>
            )
          })}
        </ul>
      )}
      <p className="hint">
        실버 팰리스{' '}
        <a href="https://www.youtube.com/@SilverPalace-Official/posts" target="_blank" rel="noreferrer">
          공식 유튜브 게시물
        </a>
        (영어)에서 보상이 적힌 글을 자동으로 찾아 모아요. 자동으로 읽은 것이라 받는 조건은 게시물에서 확인해 주세요.
      </p>
    </section>
  )
}
