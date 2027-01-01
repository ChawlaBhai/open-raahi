# Changelog

Versions follow [semantic versioning](https://semver.org).

## Unreleased

- The stand-in dash in `tools/` listens only on your own computer unless you give it an address with `--on`
- Restoring a zip checks once more, before writing, that every file stays inside the app's folder

## 1.0.0 (2027-01-01)

First open release.

- Ride recording with auto pause, a ride card, GPX export, and recovery after the app is killed
- Map, search, motorcycle routes with stops, and turn by turn guidance with voice
- Garage: bikes, service by distance, mileage from full tanks, papers with expiry dates
- Trips with a packing list
- Convoy over shared Wi-Fi, a hotspot, or a relay you run, encrypted on the phones
- Trip, map, directions and convoy pages for the round Tripper Dash
- A screen for Android Auto
- `relay/`, a convoy relay for Cloudflare Workers
- `ios/`, a starting point for iPhone with a tested core package
