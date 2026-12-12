# FormPilot Census V6 — AI Vision

## What changed
- Added an AI Vision extraction action to the Android app while retaining local ML Kit OCR as a fallback/reference.
- Android sends the selected photo to a configurable backend URL.
- FastAPI backend calls Gemini Vision using a server-side `GEMINI_API_KEY` environment variable. The key is never packaged in the APK.
- Backend requests exactly 8 member rows and a bilingual Census-specific schema. Unreadable values should remain blank.
- AI suggestions fill only empty member fields; manually entered values are not overwritten.
- Existing one-person-at-a-time Accessibility autofill remains. It does not submit the form.

## Build Android app
Open the outer `FormPilotCensus-V6` folder in Android Studio, sync Gradle, then Build > Build APK(s). Set Gradle JDK to Android Studio Embedded JDK if prompted.

## Start backend
Follow `backend/README.md`. A phone cannot use `localhost` to reach your PC; use the PC's LAN IPv4 address when both devices are on the same Wi-Fi.

## Important
This is a development integration, not a guaranteed-accuracy system. Gemini may misread handwritten Hindi, digits, or table cells. The user must verify every value. Image is transmitted to the configured backend and onward to the AI provider. Use only with authorization and appropriate consent. Keep API key on the backend, not in Android resources, BuildConfig, or APK.
