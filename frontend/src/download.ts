/** 브라우저 안에서 만든 자료를 파일로 내려받는다 (서버로 보내지 않는다) */
export function saveBlob(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob)
  saveUrl(url, name)
  // 내려받기가 시작된 뒤에 지운다
  window.setTimeout(() => URL.revokeObjectURL(url), 10_000)
}

/** 이미 만들어 둔 주소(blob:)를 파일로 내려받는다 */
export function saveUrl(url: string, name: string) {
  const link = document.createElement('a')
  link.href = url
  link.download = name
  document.body.appendChild(link)
  link.click()
  link.remove()
}
