# FormPilot Census V4 — coordinate-based extraction pass

This version keeps the existing on-device ML Kit Latin + Devanagari OCR and Accessibility autofill. It additionally retains OCR line bounding boxes (normalized coordinates) and adds an explicit **Extract table into 8 member cards** action.

## Test
1. Open the outer `FormPilotCensus` folder in Android Studio.
2. Sync Gradle and build the debug APK.
3. Upload a clear, full-page photo of page 1/2.
4. Tap **Extract table into 8 member cards**.
5. Review each person card. Correct names, dates, relationships, and all uncertain values manually.
6. Convert supported Hindi values to English if needed; queue one person at a time.

## Important limitations
- The parser is a fixed-layout first pass using normalized OCR line coordinates and approximate row/column bands for the supplied page-1 form. It is not a trained table detector and may misplace text if the page is heavily skewed, cropped, photographed at a different aspect ratio, or the form layout changes.
- The DOB/age cell is split only when recognizable patterns are present.
- Long father/mother detail subfields are stored as OCR text in their respective field; they are not semantically parsed into name/date/place/religion/address subfields yet.
- OCR and handwriting recognition are not 100% accurate. Review every field before autofill. No final submission is performed.
- No cloud service is used; OCR is performed on-device by ML Kit.
