// Three invented riders for a convoy on an emulator, sending the same sealed messages a phone would.
//   adb emu redir add udp:47474:47474
//   node tools/media/riders.mjs XXXX-XXXX-XXXX 20.5 14.6 120     group code, kilometre, metres a second, seconds
import crypto from 'node:crypto'
import dgram from 'node:dgram'
import { at } from './road.mjs'

const [code, km, speed, secs] = [process.argv[2].replace(/[^A-Z0-9]/g, ''), ...process.argv.slice(3).map(Number)]
const sha = (...b) => { const h = crypto.createHash('sha256'); b.forEach(x => h.update(x)); return h.digest() }
const master = crypto.pbkdf2Sync(code, 'raahi-convoy-v2', 60000, 32, 'sha256')      // the same steps as Seal in convoy/Wire.kt
const key = sha('key', master), room = sha('room', master).subarray(0, 12).toString('hex')
const riders = [['Meera', -380], ['Arjun', 320], ['Tara', -760]].map(([name, gap], i) =>
  ({ name, gap, id: sha(`${room}/demo${i}`).subarray(0, 6), seq: BigInt(Date.now()) * 1000n, head: crypto.randomBytes(4) }))

const long = n => { const b = Buffer.alloc(8); b.writeBigInt64BE(n); return b }

const socket = dgram.createSocket('udp4'), t0 = Date.now()
const tick = () => {
  const s = (Date.now() - t0) / 1000
  if (s > secs) process.exit()
  for (const r of riders) {
    const [lat, lon] = at(km * 1000 + s * speed + r.gap + 40 * Math.sin(s / 11 + r.gap))
    const body = JSON.stringify({ n: r.name, a: lat, o: lon, k: Math.round(speed * 3.6 + 4 * Math.sin(s / 7 + r.gap)), f: 1 })
    const seq = long(++r.seq), nonce = Buffer.concat([r.head, seq]), c = crypto.createCipheriv('aes-256-gcm', key, nonce)
    socket.send(Buffer.concat([nonce, c.update(Buffer.concat([Buffer.from('B'), r.id, seq, long(BigInt(Date.now())), Buffer.from(body)])), c.final(), c.getAuthTag()]), 47474, '127.0.0.1')
  }
}
tick(); setInterval(tick, 1000)
