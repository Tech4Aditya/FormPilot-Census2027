# V6 model compatibility fix

The previous backend defaulted to `gemini-2.5-flash`, which your Gemini API response reports as unavailable to new users. This version changes the default and `.env.example` to `gemini-3.5-flash-lite`.

## Important: update an existing backend `.env`

Open `backend/.env` and set:

```env
GEMINI_MODEL=gemini-3.5-flash-lite
```

Keep your existing `GEMINI_API_KEY` value. Save, stop the old Uvicorn process with Ctrl+C, then restart from the `backend` folder:

```powershell
uvicorn app:app --host 0.0.0.0 --port 8765
```

The `/health` response should now report `gemini-3.5-flash-lite`. Then retry extraction. This fixes the exact 404 model error shown in the screenshot; it does not guarantee extraction accuracy.
