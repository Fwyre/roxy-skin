# Roxy voice skin for Kiosk Satellite (test version)

Shows Roxy's avatar while you talk to the assistant. Each Voice Satellite state plays a looping clip:

| State | Clip |
| --- | --- |
| Idle (overlay showing, nothing happening) | `idle.mp4` |
| Listening | `listening.mp4` |
| Thinking | `thinking.mp4` |
| Speaking | `speaking.mp4` |

Clips are streamed from the **Clip folder URL** setting, by default `http://192.168.0.187:8123/local/roxy/` (Home Assistant's `config/www/roxy/` folder). Use H.264 MP4s. Their sound is muted.

## Build

Push this repository to GitHub, then publish a release (for example `v0.1.0`). The Release workflow builds the plugin and attaches it to the release. In Kiosk Satellite: **Settings > Plugin Manager > Enable Plugins > Add plugin**, paste the repository URL, **Preview**, **Trust and install**. Then pick **Roxy** in **Voice Satellite > Appearance > Assistant 1 skin**.

To build locally instead: install JDK 17+ and an Android SDK with `platforms;android-35` and `build-tools;35.0.0`, set `ANDROID_HOME`, then run `python3 tools/build.py`. The ZIP lands in `dist/`.

Built from the Kiosk Satellite plugin SDK template (Apache-2.0).
