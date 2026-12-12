# FormPilot Census V5 — recalibrated page-1 table extraction

This version replaces the V4 approximate/equal-row coordinate map with a calibration based on the latest front-facing page-1 photo supplied in chat.

Changes:
- Uses measured horizontal cell boundaries for the photographed form instead of the old incorrect column ranges.
- Uses the printed row-rule positions (eight unequal bands) instead of dividing the body into eight equal-height rows.
- Handles stacked sub-fields in Q4 (DOB/age), Q5 (marital status/age at marriage), Q13 (disability/type), Q14 (mother tongue/language 1/language 2), Q15 (literacy/digital literacy), and Q17 (education/subject).
- Filters number-only OCR fragments out of member names to reduce phone numbers/page numbers entering the name field.
- Still requires review; handwriting recognition can be wrong. This calibration is for the photographed page-1 layout and may need adjustment for differently cropped, rotated, or perspective-distorted images.

Open the outer `FormPilotCensus` folder in Android Studio. Build independently on the user's Android Studio installation; no device build test is claimed.
