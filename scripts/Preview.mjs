// q preview — batches of real Compose screens, with persistent PNGs under .tools.
import fs from 'node:fs'
import { basename, delimiter, dirname, join, resolve, sep } from 'node:path'
import { spawnSync } from 'node:child_process'
import { writeGallery } from './PreviewGallery.mjs'
import { createHash } from 'node:crypto'
import { parseArgs } from 'node:util'

const started = performance.now()
const root = resolve('.tools/preview')
const log = join(root, 'preview.log')
const runtime = join(root, 'runtime.txt')
const utf8 = file => fs.readFileSync(file, 'utf8').replace(/^\uFEFF/, '')
const hash = data => createHash('sha256').update(data).digest('hex').slice(0, 24)
const split = text => [...new Set(text.trim().split(/[,\s]+/).filter(Boolean))]
function readPng(file) {
  if (!fs.existsSync(file)) return null
  const bytes = fs.readFileSync(file)
  return bytes.length > 44 && bytes.toString('hex', 0, 8) === '89504e470d0a1a0a' &&
    bytes.toString('ascii', 12, 16) === 'IHDR' &&
    bytes.toString('ascii', bytes.length - 8, bytes.length - 4) === 'IEND' ? bytes : null
}

function files(path) {
  if (!fs.statSync(path).isDirectory()) return [path]
  return fs.readdirSync(path, {recursive:true, withFileTypes:true})
    .filter(entry => entry.isFile()).map(entry => join(entry.parentPath, entry.name)).sort()
}

// Use contents (including untracked files), not just HEAD or file dates.
function sources() {
  const inputs = ['app/src', 'app/build.gradle.kts', 'settings.gradle.kts', 'gradle.properties', 'gradle',
    'scripts/Integration.ps1', 'scripts/Dev.ps1', 'tests/relay.mjs']
  const all = inputs.flatMap(files).map(file => [file, hash(fs.readFileSync(file))])
  all.push(['cache schema','1'])
  // A card-only change needs a new overlay but the underlying screen is still usable.
  const background = all.filter(([file]) => !file.endsWith('GuideOverlay.kt'))
  return { code:hash(JSON.stringify(all)), scene:hash(JSON.stringify(background)) }
}

function guideList() {
  const tips = new Map()
  const counts = new Map()
  const source = utf8('app/src/main/java/app/questhold/Guides.kt')
  for (const [, id, place] of source.matchAll(/^\s*(\w+)\s*\(\s*GuidePlace\.(\w+)\s*,/gm)) {
    const number = (counts.get(place) || 0) + 1
    counts.set(place, number)
    const group = place.toLowerCase()
    const label = id.toLowerCase().replaceAll('_', ' ')
    tips.set(id, {id, name:place[0]+group.slice(1)+' '+number+' · '+label, file:group+'-'+number})
  }
  if (!tips.size) throw Error('Cannot read tutorial IDs from Guides.kt')
  return tips
}

function run(exe, args, env, cwd='.') {
  const fd = fs.openSync(log, 'a')
  try {
    const task = spawnSync(exe, args, {cwd, env, windowsHide:true, stdio:['ignore',fd,fd]})
    if (task.error) throw task.error
    return task.status === 0
  } finally { fs.closeSync(fd) }
}

// Reuse only the Gradle runtime that built exactly this code. A clean or another
// build replacing the app or test classes invalidates direct JUnit invocation.
function runnerKey(code) {
  const paths = utf8(runtime).split('\n')[1].split(delimiter)
  const outputs = paths.filter(file => file.startsWith(resolve('app/build')+sep))
  const classes = outputs.filter(file => fs.existsSync(file)).flatMap(files)
  if (!classes.length) return null
  return hash(code + utf8(runtime) + JSON.stringify(classes.map(file => [file, hash(fs.readFileSync(file))])))
}

function runCached(code, env, stage) {
  try {
    if (!fs.existsSync(runtime+'.key') || utf8(runtime+'.key') !== runnerKey(code)) return false
    const [java, classpath] = utf8(runtime).split('\n')
    const argfile = join(stage, 'runtime.args')
    fs.writeFileSync(argfile, '-cp "'+classpath.replaceAll('\\','/')+'"')
    return run(java, ['-Xmx3g', '--add-opens=java.base/java.io=ALL-UNNAMED', '-Drobolectric.graphicsMode=NATIVE', '-Dfile.encoding=UTF-8',
      '@'+argfile, 'app.questhold.GuidePreviewsKt'], env, 'app')
  } catch (error) {
    fs.appendFileSync(log, String(error)+'\n')
    return false
  }
}

function render(code, stage, variant, mode, env) {
  const screen = mode === 'screen'
  const method = screen ? 'look' : 'renderGuidePreviews'
  if (mode === 'cached' && runCached(code, env, stage)) return 'JUnit'
  const runner = mode === 'cached' ? 'scripts/Dev.ps1' : 'scripts/Integration.ps1'
  const args = ['-NoProfile', '-NonInteractive', '-File', runner,
    '-Screens', variant, '-Tests', '*ScreenTest.'+method]
  if (!run('pwsh', args, env)) {
    const details = utf8(log)
    if (screen && /ScreenTest.*look.* FAILED/.test(details)) {
      const xml = 'app/build/test-results/testDebugUnitTest/TEST-app.questhold.ScreenTest.xml'
      const path = fs.existsSync(xml) && utf8(xml).match(/LOOK [^"<\r\n]+/)
      if (path) throw Error(path[0].replaceAll('&gt;', '>').replaceAll('&lt;', '<')
        .replaceAll('&quot;', '"').replaceAll('&apos;', "'").replaceAll('&amp;', '&')+' failed. See '+log)
    }
    const failure = details.split(/\r?\n/).filter(line => /^e: | FAILED$|^FAILURE:|Exception:/.test(line)).slice(-3)
    throw Error(failure.join(' ')+' See '+log)
  }
  if (sources().code !== code) throw Error('Sources changed during rendering. Rerun the preview.')
  if (!screen && fs.existsSync(runtime)) {
    const key = runnerKey(code)
    if (key) fs.writeFileSync(runtime+'.key', key)
  }
  return 'Gradle'
}

function requestedScreens(request) {
  const paths = request.split(';').map(path => path.trim()).filter(Boolean)
  const roots = 'board chat holds newHold profile hold role members roles createRole notices settings invites invite join create'.split(' ')
  for (const path of paths) {
    const [name] = path.split('>')
    if (!roots.includes(name.trim())) throw Error('Unknown screen. Choose '+roots.join(', '))
  }
  if (!paths.length) throw Error('Specify a screen')
  return [...new Set(paths)].map(name => ({name, file:hash(name)}))
}

function options() {
  const {values, positionals} = parseArgs({allowPositionals:true, options:{
    variants:{type:'string', default:'en-dark'}, refresh:{type:'boolean'}, copy:{type:'string'}, inline:{type:'string'}
  }})
  if (positionals.length !== 1) throw Error('Quote the screen names together')
  const request = positionals[0].trim()
  const guide = /^guide(?:\s+|$)/i.test(request)
  const variants = [...new Set(split(values.variants.toLowerCase()).map(variant =>
    variant.replace(/^(en|pl)(?!-dark)/, '$1-dark')))]
  if (!variants.length) throw Error('Specify a variant')
  for (const variant of variants) {
    if (!/^(en|pl)(-dark)?(-large)?(-narrow)?$/.test(variant)) throw Error('Invalid variant '+variant)
  }
  let shots
  if (guide) {
    const tips = guideList()
    const selection = request.slice(5).trim().toUpperCase()
    if (selection === 'LIST') { console.log([...tips.keys()].join(' ')); return }
    const ids = selection === 'ALL' ? [...tips.keys()] : split(selection)
    if (!ids.length || ids.some(id => !tips.has(id))) throw Error('Unknown tip. Run .\\q preview "guide list"')
    shots = ids.map(id => tips.get(id))
  } else shots = requestedScreens(request)
  let copy = {}
  if (values.copy) {
    if (!guide || new Set(variants.map(v => v.slice(0, 2))).size !== 1) throw Error('-Copy needs a guide selection and one language')
    copy = JSON.parse(utf8(values.copy))
    if (!copy || !Object.keys(copy).length) throw Error('Empty copy overrides')
    for (const [id, text] of Object.entries(copy)) {
      if (!shots.some(shot => shot.id === id) || typeof text !== 'string' || !text.trim())
        throw Error('Expected non-empty text for a selected tip. Check '+id)
    }
  }
  return {...values, shots, guide, variants, copy}
}

function outputEntry(item, variant, path) {
  const label = variant.startsWith('pl') ? 'Polish' : 'English'
  return { name:item.name, path,
    variant:label+(variant.includes('large') ? ' · 200%' : '')+(variant.includes('narrow') ? ' · 320 dp' : '') }
}

function environment() {
  const env = {...process.env}
  for (const key of Object.keys(env)) {
    if (key.startsWith('QH_GUIDE_PREVIEW_') || key.startsWith('QH_LOOK')) delete env[key]
  }
  return env
}

function screens(config, source, stage, report) {
  const results = join(root, 'results', source.scene)
  fs.mkdirSync(results, {recursive:true})
  const entries = []
  const pending = new Map()
  let cost = 0
  function flush() {
    if (!pending.size) return
    const out = fs.mkdtempSync(join(stage, 'batch-'))
    const plan = Object.fromEntries([...pending].map(([variant, jobs]) =>
      [variant, jobs.map(job => job.name).join(';')]))
    const env = environment()
    env.QH_LOOK_PLAN = join(out, 'plan.json')
    env.QH_LOOK_OUT = out
    fs.writeFileSync(env.QH_LOOK_PLAN, JSON.stringify(plan))
    if (!report.length) fs.writeFileSync(log, '')
    const engine = render(source.code, out, [...pending.keys()].join('_'), 'screen', env)
    let count = 0
    for (const [variant, jobs] of pending) {
      for (const [index, job] of jobs.entries()) {
        const file = join(out, variant+'-'+(index+1)+'.png')
        job.png = readPng(file)
        if (!job.png) throw Error('Missing or incomplete '+job.name+' '+variant)
        fs.renameSync(file, job.path)
        count++
      }
    }
    report.push(engine+' screen '+count)
    pending.clear()
    cost = 0
  }
  for (const variant of config.variants) {
    for (const item of config.shots) {
      const job = outputEntry(item, variant, join(results, item.file+'-'+variant+'.png'))
      entries.push(job)
      if (!config.refresh && (job.png = readPng(job.path))) continue
      // Keep batches below ScreenTest's two-minute timeout. Each variant seeds and
      // launches a new app. Each navigation step also needs time to settle.
      const weight = 1 + item.name.split('>').length
      if (cost + weight + (pending.has(variant) ? 0 : 4) > 40) flush()
      if (!pending.has(variant)) { pending.set(variant, []); cost += 4 }
      pending.get(variant).push(job)
      cost += weight
    }
  }
  flush()
  return entries
}

function guides(config, source, variant, stage, report) {
  const {shots, copy, refresh} = config
  const frames = join(root, 'frames', source.scene)
  const frame = item => join(frames, variant, item.id)
  const results = join(root, 'results', source.code)
  fs.mkdirSync(results, {recursive:true})
  const signatures = new Map()
  function readFrame(item) {
    const bytes = readPng(frame(item)+'.png')
    if (!bytes || !fs.existsSync(frame(item)+'.json')) return false
    try {
      const raw = utf8(frame(item)+'.json')
      const data = JSON.parse(raw)
      if (data.version !== 1 || data.name !== item.file+'-'+variant || data.run?.[data.at] !== item.id ||
          data.mark?.length !== 4 || data.window?.length !== 4) return false
      signatures.set(item, hash(bytes)+raw)
      return true
    } catch { return false }
  }
  const target = (item, text) => join(results, item.file+'-'+variant+'-'+hash((text || '')+signatures.get(item))+'.png')
  function batch(mode, selected) {
    if (!selected.length) return
    const out = fs.mkdtempSync(join(stage, 'batch-'))
    const env = environment()
    const capturing = mode === 'capture'
    const cache = capturing ? join(out, 'frames') : frames
    env.QH_GUIDE_PREVIEW_MODE = mode
    env.QH_GUIDE_PREVIEW_VARIANT = variant
    env.QH_GUIDE_PREVIEW_STEPS = selected.map(item => item.id).join(',')
    env.QH_GUIDE_PREVIEW_OUT = out
    env.QH_GUIDE_PREVIEW_CACHE = cache
    if (selected.some(item => copy[item.id])) {
      env.QH_GUIDE_PREVIEW_COPY = join(out, 'text.json')
      const overrides = selected.filter(item => copy[item.id]).map(item => [item.id, copy[item.id]])
      fs.writeFileSync(env.QH_GUIDE_PREVIEW_COPY, JSON.stringify(Object.fromEntries(overrides)))
    }
    if (!report.length) fs.writeFileSync(log, '')
    const engine = render(source.code, out, variant, mode, env)
    if (engine === 'JUnit' && sources().code !== source.code) throw Error('Sources changed during rendering. Rerun the preview.')
    for (const item of selected) {
      const file = join(out, item.file+'-'+variant+'.png')
      if (capturing) {
        const captured = join(cache, variant, item.id)
        fs.mkdirSync(dirname(frame(item)), {recursive:true})
        for (const ext of ['.png','.json']) fs.renameSync(captured+ext, frame(item)+ext)
        if (!readFrame(item)) throw Error('Invalid background for '+item.id)
        if (copy[item.id]) {
          if (!readPng(file)) throw Error('Missing original for '+item.name)
          fs.renameSync(file, target(item))
        }
      }
      const result = capturing && copy[item.id] ? join(out, 'overrides', basename(file)) : file
      const job = jobs.get(item)
      job.png = readPng(result)
      if (!job.png) throw Error('Missing or incomplete '+item.name)
      job.path = target(item, copy[item.id])
      fs.renameSync(result, job.path)
    }
    report.push(engine+' '+mode+' '+selected.length)
  }
  const jobs = new Map()
  const capture = [], cached = []
  for (const item of shots) {
    const job = outputEntry(item, variant)
    jobs.set(item, job)
    if (refresh || !readFrame(item)) { capture.push(item); continue }
    job.path = target(item, copy[item.id])
    job.png = readPng(job.path)
    if (!job.png) cached.push(item)
  }
  batch('capture', capture)
  batch('cached', cached)
  return [...jobs.values()]
}

function publish(config, entries) {
  if (entries.length === 1 && !config.inline) return entries[0].path
  const manifest = entries.map(({name, path, variant}) => ({name, path, variant}))
  const id = hash(JSON.stringify(manifest.map((entry, i) => [entry, hash(entries[i].png)])))
  const folder = join(root, 'results', id)
  fs.mkdirSync(folder, {recursive:true})
  fs.writeFileSync(join(folder, 'manifest.json'), JSON.stringify(manifest))
  const output = config.inline ? resolve(config.inline, 'ganek-'+id+'.html') : join(folder, 'review.html')
  writeGallery(entries, output, !config.inline)
  return output
}

function preview() {
  const config = options()
  if (!config) return
  const source = sources()
  fs.mkdirSync(root, {recursive:true})
  const stage = fs.mkdtempSync(join(root, 'run-'))
  const report = []
  try {
    const entries = config.guide
      ? config.variants.flatMap(variant => guides(config, source, variant, stage, report))
      : screens(config, source, stage, report)
    const path = publish(config, entries)
    const seconds = ((performance.now()-started)/1000).toFixed(1)
    console.log(entries.length+' image(s) · '+(report.join(', ') || 'PNG cache')+' · '+seconds+'s')
    console.log(path)
  } finally {
    if (dirname(stage) === root && basename(stage).startsWith('run-'))
      fs.rmSync(stage, {recursive:true, force:true})
  }
}

try { preview() } catch (error) {
  console.error(error.message)
  process.exitCode = 1
}
