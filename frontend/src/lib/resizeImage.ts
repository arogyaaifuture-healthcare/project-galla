/** Shrinks a chosen picture to at most 640 px on the long side and re-saves it as JPEG, so uploads stay small (well under the 400 KB limit). */
export async function shrinkToJpeg(file: Blob, maxSide = 640, quality = 0.82): Promise<Blob> {
  const bmp = await createImageBitmap(file)
  try {
    const scale = Math.min(1, maxSide / Math.max(bmp.width, bmp.height))
    const w = Math.max(1, Math.round(bmp.width * scale)), h = Math.max(1, Math.round(bmp.height * scale))
    const canvas = document.createElement('canvas'); canvas.width = w; canvas.height = h
    const ctx = canvas.getContext('2d'); if (!ctx) throw new Error('no canvas')
    ctx.fillStyle = '#ffffff'; ctx.fillRect(0, 0, w, h); ctx.drawImage(bmp, 0, 0, w, h)
    return await new Promise<Blob>((resolve, reject) => canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('could not shrink the picture'))), 'image/jpeg', quality))
  } finally { bmp.close() }
}
