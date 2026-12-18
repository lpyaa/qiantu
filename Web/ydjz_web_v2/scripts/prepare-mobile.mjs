import { copyFile, mkdir, readFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(fileURLToPath(new URL('.', import.meta.url)), '..')
const dist = resolve(root, 'dist')
await mkdir(dist, { recursive: true })
await copyFile(resolve(dist, 'mobile.html'), resolve(dist, 'index.html'))

// Capacitor serves the built site from /; the browser build keeps /m/ for the
// existing Vite mobile entry. The router selects the correct base at runtime.
const router = resolve(root, 'src/mobile/router.ts')
const source = await readFile(router, 'utf8')
if (!source.includes("window.location.pathname.startsWith('/m')")) {
  throw new Error('mobile router base detection is missing')
}
