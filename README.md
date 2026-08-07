# DC34 Imbadginator

An Android app for sending 128x128 B&W images to the **DEFCON 34 (DC34) Badge** over USB Serial.

Developed by **itseyesack** (development assisted by **Gemini 3.6 Flash**).

## Features

- **USB Serial Support**: Connects directly to DC34 badge serial endpoints (CDC ACM, FTDI, CP210x, CH340) over USB OTG at 1,000,000 baud.
- **Image Cropping & Zooming**: Built-in 1:1 square crop tool with pinch-to-zoom, pan, reset, and 90° rotation.
- **Grayscaling Options**:
  - Luminance (ITU-R BT.601)
  - Average
  - Desaturation
  - Red / Green / Blue Channel selection
- **Dithering Algorithms**:
  - Floyd-Steinberg
  - Atkinson
  - Burkes
  - Stucki
  - Bayer Ordered 4x4
  - Threshold (50%)
- **Protocol Parity**: 100% wire-format compatible with `send_image.py` (2048-byte packed payload in 32 x 70-byte CRC32 chunks).
- **Android 14+ Ready**: Fully compatible with API 34+ permission models.

## Building

```bash
./gradlew assembleRelease
```

The APK will be generated at `app/build/outputs/apk/release/app-release-unsigned.apk`.

## License

MIT
