# The Tripper Dash link

Not affiliated with, approved or supported by Royal Enfield. Use it at your own risk, on your own bike. Set it up while parked and never operate it while riding.

## Where the knowledge came from

The maker has not published how the dash talks. What is written here was learned from other riders' open-source work:

- [REau](https://github.com/Murkiriel/reau) (AGPL-3.0). Its source was read and turned into a description of the messages.
- [better-dash](https://github.com/OpenMotoDash/better-dash) (Apache-2.0), which REau builds on.

The code in `dash/` was then written from that description. It uses the same message numbers and timings, because the dash accepts nothing else. No code was copied from either project.

The maker's app was not taken apart for this project, and the repository holds no key, certificate, picture or code from it. The dash sends its own public key each time a phone connects, and the app makes a fresh session key for it. The projects above say their facts come mostly from watching the traffic between phone and dash. One better-dash file, `tripper_app_like_nav.py`, also names a decompiled copy of the maker's app as its source for some message values, so a few of the numbers used here may trace back to that. Decide for yourself whether that matters where you live before you publish a build.

## How it works

1. The phone joins the dash's Wi-Fi. Mobile data keeps working beside it.
2. `DashSession` asks the dash for its public key, and answers with the dash's Wi-Fi name and a random key, encrypted with it.
3. It opens a navigation session, because the dash shows video only then, and repeats its messages every two seconds so the dash does not hang up.
4. `DashRenderer` draws a page of 528 x 304 points. `DashCanvas` puts it into the phone's video encoder four times a second.
5. `DashVideo` (in `Rtp.kt`) cuts the video into the packets the dash's decoder takes.
6. Joystick presses come back as single codes, listed in `Joy`. `DashLink.onButton` decides what they do.

`K1G.kt` packs and unpacks the messages.

## Try it without a bike

`DashTest` runs the whole handshake against a stand-in dash, on your computer.

To see the picture, run the other stand-in and start an emulator. Type `bench@10.0.2.2` as the dash's Wi-Fi name in the app, after letting the answers in with `adb emu redir add udp:2002:2002`:

```bash
python3 tools/fakedash.py /tmp/dash
ffplay /tmp/dash/out.h264
```

Write a code such as `0x13` into `/tmp/dash/press` to press the joystick.

The stand-in listens only on your own computer. For a phone on the same Wi-Fi, add `--on` with the computer's address, and type `bench@` and that address in the app. If the phone cannot reach the computer over Wi-Fi, `tools/usbrelay/UsbRelay.java` carries the packets over USB.

The stand-ins were written from the same description as the app. They prove that the two agree, not that every real dash does.

## Another bike's dash

- Same round dash: try it as it is. The app writes each joystick code to `buttons.log` in its own folder on the phone, which helps when a button sends something new.
- A different dash: keep `DashRenderer`, change its size, and write a new session in place of `DashSession`. Use only what you learned from your own bike or from work whose licence lets you, and keep keys and certificates you do not own out of the repository.
