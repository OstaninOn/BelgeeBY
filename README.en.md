<div align="center">

# AA-FreeTUGA

### More freedom. More possibilities.

Android Auto • QDLink • CarbitLink

![Android](https://img.shields.io/badge/Android-11%2B-3DDC84)
![Version](https://img.shields.io/badge/Version-1.6.5-blue)
![License](https://img.shields.io/badge/License-AGPL--3.0-orange)
![Open Source](https://img.shields.io/badge/Open-Source-green)

[![Download APK](https://img.shields.io/badge/DOWNLOAD-APK-E53935?style=for-the-badge)](https://github.com/OstaninOn/bby-release-7294/releases)

[Русский](README.md) | English

</div>

---

## About

**AA-FreeTUGA** is a free and open-source application designed to extend vehicle infotainment capabilities.

## Features

- Android Auto and QDLink.
- Experimental CarbitLink support.
- Customizable dashboard, icons and wallpapers.
- Music player, browser and YouTube.
- Digital and analog clocks.
- Weather and speed widgets.
- Volume and brightness controls.
- Day and night themes.
- Phone preview.
- OTA updates.

## Requirements and installation

Android 11 or later, a compatible head unit and a USB data cable. Android Auto requires the Android Auto application. Bluetooth may be required for audio.

Download the APK from [GitHub Releases](https://github.com/OstaninOn/bby-release-7294/releases), install it and follow the in-app instructions. Compatibility depends on the head unit.

## Build

Android SDK 36, Gradle Wrapper 8.14.4. Preliminary build command (to be verified before publication):

```bash
./gradlew :app:assembleGithubDebug
```

## Development and credits

AA-FreeTUGA development — **OstaninOn**. An independent modified project based on:

- [OvertakeLink](https://github.com/queryParams/OvertakeLink)
- [Open Headunit — Andre Rinas and contributors](https://github.com/andreknieriem/headunit-revived)
- [Headunit — Michael A. Reid](https://github.com/mikereidis/headunit)
- [AuroLink](https://github.com/ErmolinSA/AuroLink)
- [CarAALink](https://github.com/JObersi10/CarAALink)

Original authors retain their rights.

## License

GNU Affero General Public License v3.0. Third-party components retain their respective licenses.

- [AGPL-3.0](LICENSE)
- [Additional terms](ADDITIONAL-TERMS.md)
- [Original copyright notice](COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt)
- [Open Headunit documentation](README.OpenHeadunit.md)
- [AuroLink GPL-3.0](third_party/AuroLink/LICENSE)
- [AuroLink notices](third_party/AuroLink/NOTICE.txt)
- [FFmpeg notices](app/src/main/cpp/ffmpeg/FFMPEG_LICENSE.md)

## Disclaimer

Unofficial project. Provided without warranty to the extent permitted by law. Configure the application only while parked.

---

**AA-FreeTUGA — Free. Open source.**
