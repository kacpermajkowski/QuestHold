// node scripts/PreviewGallery.mjs ordered.json gallery.html [--full]
// Each entry is {name, path, variant?}. Relative PNG paths start at the repo root.
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
const cache = join(root, '.tools', 'preview', 'gallery')
const template = new URL('PreviewGallery.html', import.meta.url)
const hash = data => createHash('sha256').update(data).digest('hex')

function save(path, data) {
  mkdirSync(dirname(path), { recursive: true })
  const temp = path + '.' + process.pid + '.tmp'
  writeFileSync(temp, data)
  renameSync(temp, path)
}

function readScreens(entries) {
  if (!Array.isArray(entries) || !entries.length) throw Error('Expected a non-empty screen list')
  const screens = new Map()
  const images = []
  const indices = new Map()
  for (const entry of entries) {
    const { name, path, variant = '' } = entry
    if (!name?.trim() || typeof variant !== 'string' || !path?.trim()) throw Error('Expected {name, path, variant?}')
    if (!screens.has(name)) screens.set(name, { name, views: [] })
    const { views } = screens.get(name)
    if (views.some(view => view.label === variant)) throw Error('Duplicate screen ' + name + ' ' + variant)
    const png = entry.png ?? readFileSync(resolve(root, path))
    if (!Buffer.isBuffer(png) || png.length < 45 || png.toString('hex', 0, 8) !== '89504e470d0a1a0a' ||
        png.toString('ascii', 12, 16) !== 'IHDR' || png.toString('ascii', png.length - 8, png.length - 4) !== 'IEND') {
      throw Error('Invalid PNG ' + path)
    }
    // Different paths or labels can yield exactly the same screenshot.
    const key = entry.png && entry.key ? entry.key : hash(png)
    if (!indices.has(key)) {
      indices.set(key, images.length)
      images.push({ png, key, width: png.readUInt32BE(16) })
    }
    views.push({ label: variant, index: indices.get(key) })
  }
  return { screens: [...screens.values()], images }
}

function webpFrame(data, offset = 0) {
  if (data.toString('ascii', offset, offset + 4) !== 'RIFF' ||
      data.toString('ascii', offset + 8, offset + 12) !== 'WEBP') return null
  const end = offset + data.readUInt32LE(offset + 4) + 8
  if (end > data.length || end < offset + 24) return null
  return data.subarray(offset, end)
}

// One ffmpeg process per batch of matching PNG sizes and pixel formats.
function encode(batch, width) {
  const input = Buffer.concat(batch.map(item => item.png))
  const output = execFileSync('ffmpeg', [
    '-hide_banner', '-loglevel', 'error', '-xerror', '-f', 'image2pipe', '-c:v', 'png', '-i', 'pipe:0',
    '-vf', 'scale=' + width + ':-2', '-c:v', 'libwebp', '-quality', '52', '-f', 'image2pipe', 'pipe:1'
  ], { input, maxBuffer: 64 * 1024 * 1024, windowsHide: true })
  let offset = 0
  for (const item of batch) {
    const frame = webpFrame(output, offset)
    if (!frame) throw Error('Missing WebP frame in ffmpeg output')
    offset += frame.length
    item.webp = frame
  }
  if (offset !== output.length) throw Error('Unexpected extra ffmpeg frames')
  for (const item of batch) save(item.file, item.webp)
}

function thumbnails(views, width) {
  const batches = new Map()
  for (const view of views) {
    view.file = join(cache, view.key + '-' + width + '-q52.webp')
    try {
      const bytes = readFileSync(view.file)
      if (webpFrame(bytes)?.length === bytes.length) {
        view.webp = bytes
        continue
      }
    } catch (error) {
      if (error.code !== 'ENOENT') throw error
    }
    const format = view.png.toString('hex', 16, 29)
    if (!batches.has(format)) batches.set(format, [])
    batches.get(format).push(view)
  }
  for (const batch of batches.values()) {
    for (let i = 0; i < batch.length; i += 64) encode(batch.slice(i, i + 64), width)
  }
}

function fragment({ screens, images }, width = 0) {
  const format = width ? 'webp' : 'png'
  const data = images.map(image => ({
    width: image.width,
    src: 'data:image/' + format + ';base64,' + image[format].toString('base64')
  }))
  const maxWidth = Math.max(...images.map(image => image.width))
  const json = JSON.stringify({ screens, images: data, thumbnailWidth: width, maxWidth }).replaceAll('<', '\\u003c')
  const id = hash(JSON.stringify([screens, images.map(image => image.key), width])).slice(0, 16)
  return readFileSync(template, 'utf8').replaceAll('__ID__', id).replace('__SCREENS__', () => json)
}

function inline(gallery) {
  const limit = 1_000_000
  const fits = format => gallery.images.reduce((sum, image) => sum + image[format].length, 0) < limit * 0.75
  if (fits('png')) {
    const original = fragment(gallery)
    if (Buffer.byteLength(original) < limit) return original
  }
  for (const width of [340, 280, 220]) {
    thumbnails(gallery.images, width)
    if (!fits('webp')) continue
    const result = fragment(gallery, width)
    if (Buffer.byteLength(result) < limit) return result
  }
  throw Error('Gallery exceeds 1 MB. Select fewer screens or save the full version with --full.')
}

const standalone = width => `<!doctype html>
<html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Ganek previews</title>
<style>
  :root { color-scheme: dark; background: #120e12; --preview-width: ${width}px; font: 16px system-ui; }
  body { max-width: calc(var(--preview-width) + 1.6rem); margin: auto; padding: 1rem; }
  button, select { font: inherit; padding: .5rem; border-radius: .4rem; }
  select { display: block; margin-top: .3rem; }
</style>
<body>`

export function writeGallery(entries, path, full = false) {
  const gallery = readScreens(entries)
  const html = full ? standalone(Math.max(...gallery.images.map(image => image.width))) + fragment(gallery) + '</body></html>' : inline(gallery)
  save(path, html)
  return Buffer.byteLength(html)
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    const [manifest, path, option, extra] = process.argv.slice(2)
    if (!manifest || !path?.endsWith('.html') || extra || (option && option !== '--full')) {
      throw Error('Usage: node scripts/PreviewGallery.mjs manifest.json output.html [--full]')
    }
    const entries = JSON.parse(readFileSync(manifest, 'utf8').replace(/^\uFEFF/, ''))
    const bytes = writeGallery(entries, path, option === '--full')
    console.log(path + ' (' + entries.length + ' images, ' + Math.ceil(bytes / 1000) + ' kB)')
  } catch (error) {
    console.error(error.message)
    process.exitCode = 1
  }
}
