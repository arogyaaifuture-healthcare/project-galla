/** A PDF menu becomes pictures of its first pages, so the menu reader can look at it like a photo. The PDF code loads only when a PDF is chosen. */
export const MAX_PDF_PAGES = 8

export async function pdfToJpegPages(file: Blob, maxSide = 2000, quality = 0.82): Promise<Blob[]> {
  const pdfjs = await import('pdfjs-dist')
  const worker = await import('pdfjs-dist/build/pdf.worker.min.mjs?url')
  pdfjs.GlobalWorkerOptions.workerSrc = worker.default
  const task = pdfjs.getDocument({ data: new Uint8Array(await file.arrayBuffer()) })
  const doc = await task.promise
  const out: Blob[] = []
  try {
    for (let n = 1; n <= Math.min(doc.numPages, MAX_PDF_PAGES); n++) {
      const page = await doc.getPage(n)
      const base = page.getViewport({ scale: 1 })
      const viewport = page.getViewport({ scale: Math.min(3, maxSide / Math.max(base.width, base.height)) })
      const canvas = document.createElement('canvas'); canvas.width = Math.round(viewport.width); canvas.height = Math.round(viewport.height)
      const ctx = canvas.getContext('2d'); if (!ctx) throw new Error('no canvas')
      ctx.fillStyle = '#ffffff'; ctx.fillRect(0, 0, canvas.width, canvas.height)
      await page.render({ canvasContext: ctx, viewport, canvas }).promise
      out.push(await new Promise<Blob>((res, rej) => canvas.toBlob((b) => (b ? res(b) : rej(new Error('page'))), 'image/jpeg', quality)))
      page.cleanup()
    }
  } finally { void task.destroy() }
  return out
}
