# FormPilot Census – 8-member column-wise review build

## What's changed
- The household schedule is represented as household details plus **8 separate member records**.
- Each member has an independent review card and Previous/Next navigation.
- Autofill queues **only the currently selected member**, not all eight at once.
- Labels follow the bilingual column headings visible on the supplied Page 1/2 photo: member name, relationship to head, sex, date of birth, age, marital status, relative name, nationality, religion, caste, father/mother name, disability, mother tongue, other language, and highest education.
- Hindi common values are translated (e.g. पुरुष → Male); names and other Hindi text are transliterated to Latin script. Review spelling and official option values.
- OCR tries four orientations with ML Kit Latin and Devanagari models and exposes raw OCR text.

## Important accuracy boundary
This is not a 100%-accurate handwriting/table OCR system. The uploaded photo has perspective distortion, handwritten entries, and dense cells. ML Kit can read some text but cannot reliably infer every cell's row/column. This build intentionally does **not** silently assign uncertain OCR text to a person's fields. Review each member and correct values before queueing.

## Build
Open the outer `FormPilotCensus` folder in Android Studio, sync Gradle, then Build > Build APK(s). Select Embedded JDK if Android Studio reports an invalid Gradle JDK.

The app does not bypass OTP/CAPTCHA or submit the government form. The user reviews and completes all final actions.
