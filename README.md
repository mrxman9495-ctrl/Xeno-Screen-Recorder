# XENO Screen Recorder 🎥

**XENO Technology**-র Android screen recorder — **internal audio + microphone একসাথে** রেকর্ড হয়।

## Features / ফিচার
- 🎮 **Internal Audio** — গেম/ভিডিওর ভিতরের শব্দ (Android 10+, `AudioPlaybackCaptureConfiguration`)
- 🎙️ **Microphone** — আপনার গলা, internal audio-র সাথে mix হয়ে একটাই MP4
- 🔴 বড় RECORD/STOP বাটন, notification থেকে STOP
- 📺 Quality: 1080p / 720p, 30 / 60 FPS, bitrate 4–16 Mbps, Landscape/Portrait
- ✨ Premium dark UI (v1.3): glassmorphism cards, splash screen, pulsing record button, shimmer XENO PRO banner, animated bottom sheet, Help / Fix sound issues
- 🎬 Recent recordings with thumbnails, duration/size, tap to play, share, delete
- 🔵 Floating button (optional) — অন্য app-এর উপর থেকে STOP, long-press = বন্ধ
- ⏱️ Countdown 0 / 3 / 5 সেকেন্ড, battery optimization shortcut
- 🔜 Coming soon (এখনো হয়নি): Replay last 60s, Livestream, Camera overlay, XENO PRO
- 💾 ভিডিও সেভ: `Movies/XenoRecorder/`
- 🔓 **Root Mode (optional, default OFF)** — KernelSU root থাকলে HAL audio আলাদা WAV ফাইলে capture করার চেষ্টা করে (experimental, সব ফোনে কাজ নাও করতে পারে)

## How to use / ব্যবহার
1. APK install করুন (Galaxy A07 / Infinix NOTE 50S 5G — Android 10+ লাগবে)
2. **Start Recorder** → **Record** চাপুন
3. Set-up-এ Video/Audio ঠিক করে **Launch recorder** → permission দিন → screen capture allow করুন
4. শেষ হলে app বা notification থেকে **STOP** চাপুন
5. ভিডিও পাবেন Gallery / `Movies/XenoRecorder`-এ

## Important notes / জরুরি কথা
- কিছু app (banking, Netflix/DRM video, কিছু call app) Android-এর নিয়মে internal audio **block** করে — ওই app-এর শব্দ আসবে না, এটা app-এর দোষ না।
- **Root Mode**: শুধু তখনই চালু করুন যখন normal internal audio কাজ করে না। KernelSU temporary root phone **restart দিলে চলে যায়**, তখন root mode কাজ করবে না — normal mode ঠিকই চলবে, root লাগে না।
- Root mode-এর WAV ফাইল: app-এর external files folder-এ `xeno_root_audio.wav` (experimental fallback)।

## Build
GitHub Actions দিয়ে APK build হয় (`.github/workflows/android.yml`), অথবা local:
```bash
gradle assembleDebug
```
- Kotlin, single module, no AndroidX dependency
- minSdk 29, targetSdk 34, package `com.xeno.screenrecorder`
- MediaProjection + VirtualDisplay + MediaCodec (H.264 + AAC) + MediaMuxer
- Internal + mic PCM mix করে AAC encode করা হয়

Made by **XENO Technology** 🇧🇩
