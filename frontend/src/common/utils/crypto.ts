/** 使用浏览器 WebCrypto API 计算本地文件 SHA-256 摘要 */
export async function computeFileSha256(file: File): Promise<string> {
  const buffer = await file.arrayBuffer()

  // 调用 SubtleCrypto 执行 SHA-256 哈希计算
  const digest = await crypto.subtle.digest("SHA-256", buffer)
  const hashArray = Array.from(new Uint8Array(digest))
  return hashArray.map(byte => byte.toString(16).padStart(2, "0")).join("")
}

/** 将长哈希值截断为便于阅读的前后缩略格式 */
export function formatShortHash(hash?: string, head = 10, tail = 8): string {
  if (!hash) {
    return "-"
  }
  if (hash.length <= head + tail + 3) {
    return hash
  }
  return `${hash.slice(0, head)}...${hash.slice(-tail)}`
}

/** 复制指定文本到系统剪贴板并给出反馈 */
export async function copyToClipboard(text: string, label = "内容") {
  if (!text) {
    return
  }
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(`已复制${label}`)
  } catch {
    ElMessage.warning("剪贴板复制受限，请手动选择复制")
  }
}
