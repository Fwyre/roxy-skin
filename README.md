# Roxy for Kiosk Satellite

Shows Roxy's avatar while you talk to the assistant. Each Voice Satellite state plays a looping clip:

| State | Clip |
| --- | --- |
| Idle (overlay showing, nothing happening) | `idle.mp4` |
| Listening | `listening.mp4` |
| Thinking | `thinking.mp4` |
| Speaking | `speaking.mp4` |

**Screensaver:** pick **Roxy (Roxy)** in **Screensaver > Screensaver mode** and she plays her idle clips while the kiosk is idle.

**Several idle clips:** set **Number of idle clips** to how many you have and name them `idle1.mp4`, `idle2.mp4` and so on. They play in random order, never the same one twice running. Clips crossfade into each other.

**Several clips for the other states:** the same works for listening, thinking and speaking. Set **Number of listening clips** (and so on) and name them `listening1.mp4`, `listening2.mp4`... One is picked at random each time she changes state.

Clips are streamed from the **Clip folder URL** setting, by default `http://192.168.0.187/local/roxy/` (Home Assistant's `config/www/roxy/` folder). Use H.264 MP4s. Their sound is muted.

## Build

Push this repository to GitHub, then publish a release (for example `v0.1.0`). The Release workflow builds the plugin and attaches it to the release. In Kiosk Satellite: **Settings > Plugin Manager > Enable Plugins > Add plugin**, paste the repository URL, **Preview**, **Trust and install**. Then pick **Roxy** in **Voice Satellite > Appearance > Assistant 1 skin**.

To build locally instead: install JDK 17+ and an Android SDK with `platforms;android-35` and `build-tools;35.0.0`, set `ANDROID_HOME`, then run `python3 tools/build.py`. The ZIP lands in `dist/`.

Built from the Kiosk Satellite plugin SDK template (Apache-2.0).

**The look:** full-screen clips get Roxy's HUD: feathered dark edges, faint scanlines, a slow light sweep, glowing teal corner brackets and a status line (LISTENING, THINKING, SPEAKING or ONLINE) with a pulsing dot. Subtitles sit in a dark frosted box with a teal edge.

**Wake chime:** a short rising two-note chime plays the moment she starts listening, so you know when to talk. Turn it off or set its volume under Sound.

**Keep TV audio awake:** TVs and Bluetooth speakers put their audio to sleep after a few seconds of quiet, which cuts off the chime and the start of Roxy's replies. With this on, the plugin plays silence on a loop so the audio stays awake.
