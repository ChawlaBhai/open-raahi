// The public road from Leh up to Khardung La, fetched once from the public Valhalla server and kept in
// route.json beside this file (map data © OpenStreetMap contributors, not committed).
import fs from 'node:fs'

const file = new URL('route.json', import.meta.url), M = 111195, rad = d => d * Math.PI / 180

async function load() {
  if (fs.existsSync(file)) return JSON.parse(fs.readFileSync(file))
  const body = JSON.stringify({ locations: [{ lat: 34.1660, lon: 77.5850 }, { lat: 34.2787, lon: 77.6047 }], costing: 'motorcycle' })
  const r = await fetch('https://valhalla1.openstreetmap.de/route', { method: 'POST', body, headers: { 'User-Agent': 'open-raahi', 'Content-Type': 'application/json' } })
  if (!r.ok) throw new Error(`The route server answered ${r.status}`)
  const shape = (await r.json()).trip.legs[0].shape, out = [], at = [0, 0]
  for (let i = 0; i < shape.length;) {
    for (const k of [0, 1]) {
      let bits = 0, n = 0, c
      do { c = shape.charCodeAt(i++) - 63; n |= (c & 31) << bits; bits += 5 } while (c >= 32)
      at[k] += n & 1 ? ~(n >> 1) : n >> 1
    }
    out.push(at.map(v => v / 1e6))
  }
  fs.writeFileSync(file, JSON.stringify(out))
  return out
}

const line = await load(), far = [0]
for (let i = 1; i < line.length; i++) far.push(far[i - 1] + Math.hypot((line[i][0] - line[i - 1][0]) * M, (line[i][1] - line[i - 1][1]) * M * Math.cos(rad(line[i][0]))))

/** Latitude and longitude at so many metres from Leh. */
export function at(x) {
  const j = Math.max(1, far.findIndex(f => f > x)), f = (x - far[j - 1]) / (far[j] - far[j - 1])
  return [0, 1].map(k => line[j - 1][k] + (line[j][k] - line[j - 1][k]) * f)
}

/** Degrees from north, over the few metres around a place. */
export function course(x, reach = 8) {
  const a = at(x - reach / 2), b = at(x + reach / 2)
  return (Math.atan2((b[1] - a[1]) * Math.cos(rad(a[0])), b[0] - a[0]) * 180 / Math.PI + 360) % 360
}
