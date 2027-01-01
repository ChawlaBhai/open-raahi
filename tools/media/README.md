# The pictures in docs/media

Everything there is the app itself on an Android emulator, with an invented rider, bike and group on a public road. To make them again you need Node 20, Python 3, ffmpeg, libwebp, Chrome and an emulator of 1080 x 2340. Work from the root of the repository.

```bash
emulator -avd NAME -grpc 8556                          # the gRPC port lets ride.mjs give the bike a direction
./gradlew :app:installDebug
SERIAL=emulator-5554 sh tools/media/setup.sh           # rider, bike, trip, fuel
node tools/media/ride.mjs 8556 18.1 780                # a ride up towards Khardung La, in real time
SERIAL=emulator-5554 OUT=shots python3 tools/media/phone.py clean rec nav 60 stop
python3 tools/media/scenes.py shots                    # all pictures, or name one: hero
```

- `phone.py` taps, types and films. Its first lines list the steps.
- `riders.mjs` adds three riders to a convoy. Let them in first with `adb emu redir add udp:47474:47474`.
- `tools/fakedash.py` receives what the app draws for the dash. `docs/DASH.md` says how to connect it. Turn its `out.h264` into a film with `ffmpeg -r 4 -i out.h264 -c copy dash1.mp4`.
- `scenes.py` lists the recordings it expects, and puts them into plain frames.

Map data in the pictures is © OpenStreetMap contributors, OpenFreeMap, OpenMapTiles. Keep that line beside them.
