import { useState } from 'react'
import { askInstall, useInstall } from '../install'

/** 맨 아래 한 줄. 넣을 수 있을 때(버튼)와 아이폰·아이패드(방법 안내)에서만 보이고, 홈 화면에서 연 화면에는 없다 */
export function InstallLine() {
  const state = useInstall()
  if (state === 'ready') {
    return (
      <p className="footer-install">
        <button type="button" className="text-button" onClick={() => void askInstall()}>
          홈 화면에 추가
        </button>
        <span>앱처럼 주소창 없이 바로 열 수 있어요.</span>
      </p>
    )
  }
  if (state === 'ios') {
    return (
      <p className="footer-install">
        <span>
          아이폰·아이패드는 공유 버튼에서 <b>홈 화면에 추가</b>를 고르면 앱처럼 바로 열 수 있어요.
        </span>
      </p>
    )
  }
  return null
}

/** 개인정보·안내 화면의 설명: 무엇인지, 기기마다 넣는 방법 */
export function InstallSection() {
  const state = useInstall()
  const [cancelled, setCancelled] = useState(false)

  const add = async () => {
    setCancelled(!(await askInstall()))
  }

  return (
    <section className="card privacy-section" aria-labelledby="privacy-install">
      <h2 id="privacy-install">홈 화면에 추가</h2>
      <p>
        휴대폰 홈 화면(PC는 바탕 화면이나 작업 표시줄)에 워프럭 아이콘을 두면 주소창 없이 앱처럼 열려요. 이 사이트로 가는 바로 가기라서 따로
        업데이트할 것이 없고, 지울 때는 아이콘만 지우면 돼요.
      </p>
      {state === 'ready' && (
        <div className="privacy-actions">
          <button type="button" className="ghost" onClick={() => void add()}>
            홈 화면에 추가
          </button>
        </div>
      )}
      <div className="privacy-status" aria-live="polite">
        {state === 'installed' && <p className="privacy-done">지금 홈 화면에서 연 화면이에요.</p>}
        {state === 'added' && <p className="privacy-done">홈 화면에 넣었어요.</p>}
        {cancelled && state !== 'installed' && state !== 'added' && <p className="muted">넣지 않았어요. 아래 방법으로 언제든 넣을 수 있어요.</p>}
      </div>
      <ul>
        <li>
          <b>안드로이드 (크롬·삼성 인터넷)</b>: 브라우저 메뉴에서 <b>홈 화면에 추가</b>(또는 앱 설치)를 골라요. 넣은 아이콘을 길게 누르면 오늘
          한눈에·리딤코드·일퀘 체크로 바로 갈 수 있어요.
        </li>
        <li>
          <b>아이폰·아이패드 (사파리)</b>: 공유 버튼을 누르고 <b>홈 화면에 추가</b>를 골라요. 홈 화면에서 연 화면은 사파리와 저장 공간이 달라서,
          일퀘 체크나 블루 아카이브 모집 기록은 위의 <b>이 브라우저 자료 백업</b>으로 옮겨 주세요.
        </li>
        <li>
          <b>PC (크롬·엣지)</b>: 주소창 오른쪽의 설치 아이콘을 눌러요.
        </li>
      </ul>
    </section>
  )
}
