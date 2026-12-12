# Hindi to English conversion

After OCR extraction, review the editable JSON and tap **Convert Hindi values to English**.

- Personal names and place names are transliterated into Latin/English script (for example, राम -> Ram); they are not semantically translated.
- Common census choices and relationships are translated using a small built-in dictionary (for example, पुरुष -> Male, पुत्र -> Son).
- Unknown Hindi text is transliterated, not guessed.
- Always verify names, spellings, dates, and official category wording before queuing autofill.
- The conversion runs on-device using Android ICU transliteration (Android 10+); no data is uploaded.
