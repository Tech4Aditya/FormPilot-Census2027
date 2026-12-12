# FormPilot Census V6 Vision Backend

This backend keeps the provider API key off the Android APK. It receives the selected image, sends it to Gemini Vision, and returns 8 separate member records as structured JSON.

## Windows setup

```powershell
cd backend
py -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r requirements.txt
copy .env.example .env
notepad .env
```

Set `GEMINI_API_KEY` in `.env` and set `GEMINI_MODEL=gemini-3.5-flash-lite`. If you already created `.env` using an older ZIP, edit that existing file too; copying `.env.example` again will not overwrite it. Keep `.env` private and never commit it.

Start the server so your phone can reach it over the same Wi-Fi:

```powershell
uvicorn app:app --host 0.0.0.0 --port 8765
```

Find the PC's LAN IPv4 address with `ipconfig`. In FormPilot, set AI backend URL to `http://YOUR_PC_LAN_IP:8765` (example `http://192.168.1.10:8765`). Allow Python/port 8765 through Windows Firewall on Private networks only. Test `http://YOUR_PC_LAN_IP:8765/health` from the phone browser.

For use outside your LAN, deploy behind HTTPS with authentication and rate limiting. Do not expose this development server directly to the public internet.

## Privacy and accuracy

The selected image is sent to this backend and then to Google's Gemini API. Use only where you have authority and appropriate consent to process the household data. Avoid retaining images; this API does not write uploaded files to disk. Review every returned field against the paper. The model can misread handwriting; uncertain values should be blank and must be corrected by a human. This tool does not submit census forms or bypass CAPTCHA/OTP/security controls.
