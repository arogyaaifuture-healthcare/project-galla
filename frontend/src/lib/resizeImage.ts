/** Shrinks a chosen picture to at most 640 px on the long side and re-saves it as JPEG, so uploads stay small (well under the 400 KB limit). */
export async function shrinkToJpeg(file: Blob, maxSide = 640, quality = 0.82, enhance = false): Promise<Blob> {
  const bmp = await createImageBitmap(file, { imageOrientation: 'from-image' })
  try {
    const scale = Math.min(1, maxSide / Math.max(bmp.width, bmp.height))
    const w = Math.max(1, Math.round(bmp.width * scale)), h = Math.max(1, Math.round(bmp.height * scale))
    const canvas = document.createElement('canvas'); canvas.width = w; canvas.height = h
    const ctx = canvas.getContext('2d'); if (!ctx) throw new Error('no canvas')
    ctx.fillStyle = '#ffffff'; ctx.fillRect(0, 0, w, h)
    // Printed text in dim light: a little more contrast helps the reader. Browsers that do not know canvas filters simply skip it.
    if (enhance) ctx.filter = 'contrast(1.15) brightness(1.04)'
    ctx.drawImage(bmp, 0, 0, w, h)
    return await new Promise<Blob>((resolve, reject) => canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('could not shrink the picture'))), 'image/jpeg', quality))
  } finally { bmp.close() }
}

/** Turns a picture a quarter turn clockwise (once, twice or three times) and re-saves it as JPEG, for a photo taken sideways or upside down. */
export async function turnJpeg(file: Blob, quarterTurns = 1, quality = 0.72): Promise<Blob> {
  const bmp = await createImageBitmap(file, { imageOrientation: 'from-image' })
  try {
    const t = ((quarterTurns % 4) + 4) % 4, sideways = t % 2 === 1
    const w = sideways ? bmp.height : bmp.width, h = sideways ? bmp.width : bmp.height
    const canvas = document.createElement('canvas'); canvas.width = w; canvas.height = h
    const ctx = canvas.getContext('2d'); if (!ctx) throw new Error('no canvas')
    ctx.fillStyle = '#ffffff'; ctx.fillRect(0, 0, w, h)
    ctx.translate(w / 2, h / 2); ctx.rotate((t * Math.PI) / 2); ctx.drawImage(bmp, -bmp.width / 2, -bmp.height / 2)
    return await new Promise<Blob>((resolve, reject) => canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('could not turn the picture'))), 'image/jpeg', quality))
  } finally { bmp.close() }
}
