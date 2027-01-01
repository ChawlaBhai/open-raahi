// Rides an emulator up a public mountain road, one GPS fix a second, slowing for the bends.
//   emulator -avd NAME -grpc 8556
//   node tools/media/ride.mjs 8556 16 540      gRPC port, from kilometre 16, for 540 seconds
// `adb emu geo fix` would be simpler, but it always says the bike is heading north.
import http2 from 'node:http2'
import { at, course } from './road.mjs'

const [port, km, secs] = process.argv.slice(2).map(Number)
const emulator = http2.connect(`http://127.0.0.1:${port}`)
emulator.on('error', e => { console.error(`No emulator on gRPC port ${port}: ${e.message}`); process.exit(1) })

/** GpsState from the emulator's own emulator_controller.proto: fields 2 to 6 are doubles, 7 is a whole number.
 *  It says metres a second, but the emulator reads the speed as knots. */
function fix(x, speed) {
  const [lat, lon] = at(x), body = Buffer.alloc(47)
  ;[lat, lon, speed * 1.943844, course(x), 3500 + x / 33].forEach((v, i) => { body[i * 9] = (i + 2) << 3 | 1; body.writeDoubleLE(v, i * 9 + 1) })
  body[45] = 7 << 3; body[46] = 10
  const head = Buffer.alloc(5); head.writeUInt32BE(body.length, 1)
  const call = emulator.request({ ':method': 'POST', ':path': '/android.emulation.control.EmulatorController/setGps', 'content-type': 'application/grpc', te: 'trailers' })
  const check = h => { if (h['grpc-status'] && h['grpc-status'] !== '0') { console.error(h['grpc-message'] || `gRPC status ${h['grpc-status']}`); process.exit(1) } }
  call.on('response', check); call.on('trailers', check); call.on('error', () => {})
  call.resume(); call.end(Buffer.concat([head, body]))
}

let x = km * 1000, v = 0, t = 0
const go = () => {
  if (t >= secs) { console.log(`rode ${(x / 1000 - km).toFixed(2)} km`); process.exit() }
  const bend = Math.abs((course(x + 35, 20) - course(x + 7, 15) + 540) % 360 - 180) * Math.PI / 180
  const want = t < 4 || t > secs - 10 ? 0 : Math.max(6, 19 - 11 * bend) + 1.2 * Math.sin(t / 9)
  v = Math.max(0, v + Math.max(-3, Math.min(2.2, want - v)))
  x += v; t++
  fix(x, v)
}
go(); setInterval(go, 1000)
