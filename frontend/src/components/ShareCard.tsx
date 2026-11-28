import { fileDate } from '../cardCanvas'
import type { IconIndex } from '../icons'
import { renderShareCard, shareData } from '../shareCard'
import type { AnalysisReport, GameInfo } from '../types'
import { CardMaker } from './CardMaker'

interface Props {
  game: GameInfo
  report: AnalysisReport
  icons: IconIndex | null
  /** 샘플 체험 결과인지 */
  demo: boolean
}

/** 결과 공유 카드: 운 분석 결과를 그림 한 장으로 만들어 저장·복사·공유한다. UID 같은 계정 정보는 넣지 않는다 */
export function ShareCard({ game, report, icons, demo }: Props) {
  const data = shareData(game, report, icons, demo)
  if (!data) return null
  return (
    <CardMaker
      id="share-title"
      title="결과 공유 카드"
      hint="이 결과를 그림 한 장으로 만들어 저장하거나 복사해요. UID 같은 계정 정보는 들어가지 않아요."
      readyHint="지금 보는 밝기와 게임 색으로 만들었어요. UID 같은 계정 정보는 들어가지 않아요."
      fileName={`warpluck-${game.slug}-${fileDate()}.png`}
      alt={`${data.gameLabel} 운 분석 결과 카드: ${data.percentText}, ${data.gradeLabel}. ${data.stats.map((stat) => `${stat.label} ${stat.value}`).join(', ')}`}
      shareTitle={`${data.gameLabel} 운 분석`}
      shareText={`${data.gameLabel} ${data.percentText}`}
      render={() => renderShareCard(data)}
    />
  )
}
