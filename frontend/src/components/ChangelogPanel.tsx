import { CHANGE_LABEL, CHANGELOG } from '../changelog'
import { dateLabel } from '../time'
import './ChangelogPanel.css'

/** 업데이트 기록: 날짜별로 바뀐 것 (최근 것이 위) */
export function ChangelogPanel() {
  const years = new Set(CHANGELOG.map((day) => day.date.slice(0, 4)))
  return (
    <section className="card changelog" aria-label="업데이트 기록">
      <ol className="changelog-days">
        {CHANGELOG.map((day) => (
          <li key={day.date} className="changelog-day">
            <h2 className="changelog-date">
              <time dateTime={day.date}>
                {years.size > 1 && `${day.date.slice(0, 4)}년 `}
                {dateLabel(day.date)}
              </time>
            </h2>
            <ul className="changelog-items">
              {day.items.map((item) => (
                <li key={item.text} className="changelog-item">
                  <span className={`changelog-kind ${item.kind}`}>{CHANGE_LABEL[item.kind]}</span>
                  <span className="changelog-text">{item.text}</span>
                </li>
              ))}
            </ul>
          </li>
        ))}
      </ol>
    </section>
  )
}
