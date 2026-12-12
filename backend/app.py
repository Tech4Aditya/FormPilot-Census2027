from __future__ import annotations

import base64
import json
import logging
import os
import re
import time
from typing import Any

import requests

from dotenv import load_dotenv
from fastapi import FastAPI, File, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.concurrency import run_in_threadpool


# ==================================================
# CONFIGURATION
# ==================================================

load_dotenv()

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s | %(levelname)s | %(message)s"
)

logger = logging.getLogger("formpilot")

app = FastAPI(
    title="FormPilot Census Vision API",
    version="6.2.0"
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["GET", "POST"],
    allow_headers=["*"]
)

GEMINI_API_KEY = os.getenv("GEMINI_API_KEY", "").strip()

GEMINI_MODEL = os.getenv(
    "GEMINI_MODEL",
    "gemini-3.8-flash"
).strip()

MAX_IMAGE_SIZE = 15 * 1024 * 1024

CONNECT_TIMEOUT = 30
READ_TIMEOUT = 240

RETRY_DELAYS = [3, 8, 15]


# ==================================================
# CENSUS FIELDS
# ==================================================

FIELDS = [
    "full_name",
    "relationship_to_head",
    "gender",
    "date_of_birth",
    "age",
    "age_at_marriage",
    "marital_status",
    "relative_name",
    "nationality",
    "religion",
    "caste",
    "father_name",
    "mother_name",
    "disability",
    "disability_type",
    "mother_tongue",
    "language_1",
    "language_2",
    "literacy",
    "digital_literacy",
    "educational_attendance",
    "education",
    "education_subject"
]


# ==================================================
# GEMINI VISION PROMPT
# ==================================================

PROMPT = """
You are an expert document vision and data extraction
system specializing in Indian bilingual census forms.

DOCUMENT:
A photographed page 1/2 of an Indian household census
schedule containing exactly 8 numbered person rows.

The document contains:
- Printed Hindi headings.
- Printed English headings.
- Handwritten blue-ink entries.
- Multiple columns and subcolumns.
- Household and individual information.

YOUR TASK:

Read the complete page visually.

Understand the printed table structure first.
Identify all column headings.
Identify the 8 individual member rows.
Extract handwritten values into their correct fields.

Never mix values between different members.

RETURN ONLY VALID JSON:

{
  "household": {
    "house_number": "",
    "building_number": "",
    "family_number": ""
  },
  "members": [
    {
      "member_number": 1,
      "full_name": "",
      "relationship_to_head": "",
      "gender": "",
      "date_of_birth": "",
      "age": "",
      "age_at_marriage": "",
      "marital_status": "",
      "relative_name": "",
      "nationality": "",
      "religion": "",
      "caste": "",
      "father_name": "",
      "mother_name": "",
      "disability": "",
      "disability_type": "",
      "mother_tongue": "",
      "language_1": "",
      "language_2": "",
      "literacy": "",
      "digital_literacy": "",
      "educational_attendance": "",
      "education": "",
      "education_subject": ""
    }
  ],
  "warnings": []
}

EXACT FIELD MAPPING:

Q1: Person/member name.
Q2: Relationship with household head.
Q3: Gender.
Q4: Date of birth and age.
Q5: Current marital status.
Q6: Age at marriage.
Q7: Husband/wife/partner name.
Q8: Nationality.
Q9: Religion.
Q10: Caste category and caste name.
Q11: Father's name/details.
Q12: Mother's name/details.
Q13a: Disability yes/no.
Q13b: Disability type.
Q14a: Mother tongue.
Q14b: Language 1.
Q14c: Language 2.
Q15a: Literacy status.
Q15b: Digital literacy.
Q16: Educational institution attendance.
Q17a: Highest educational level.
Q17b: Subject/educational stream.

STRICT EXTRACTION RULES:

1. Return exactly 8 member objects.
2. Preserve printed row order.
3. Each person must have an independent record.
4. Preserve original Hindi text for personal names.
5. Never translate personal names.
6. Normalize clearly readable categories:

पुरुष = Male
महिला = Female
विवाहित = Married
अविवाहित = Unmarried
भारतीय = Indian
हिन्दू = Hindu
हिंदू = Hindu
नहीं = No
हाँ = Yes
पुत्र = Son
पुत्री = Daughter
पत्नी = Wife
पति = Husband

7. DOB must use DD/MM/YYYY when legible.
8. Age must come from the correct age subfield.
9. Never confuse Q5 marital status with Q6 age at marriage.
10. Q7 is spouse/partner name.
11. Q11 is father details.
12. Q12 is mother details.
13. Q13a and Q13b are separate fields.
14. Q14a, Q14b and Q14c are separate fields.
15. Q15a and Q15b are separate fields.
16. Q17a and Q17b are separate fields.
17. Never copy printed question numbers into values.
18. Never copy row numbers into names.
19. Never guess unclear digits, dates or names.
20. Use empty strings for unreadable values.
21. Add warnings for uncertain fields.
22. Do not invent household values.

All field values must be strings.
"""


# ==================================================
# JSON PARSER
# ==================================================

def extract_json(text: str) -> dict[str, Any]:

    text = text.strip()

    text = re.sub(
        r"^```(?:json)?\s*|\s*```$",
        "",
        text,
        flags=re.IGNORECASE
    )

    start = text.find("{")
    end = text.rfind("}")

    if start == -1 or end <= start:
        raise ValueError(
            "Gemini did not return a JSON object"
        )

    result = json.loads(text[start:end + 1])

    if not isinstance(result, dict):
        raise ValueError("Invalid JSON root")

    return result


# ==================================================
# GEMINI API REQUEST WITH RETRIES
# ==================================================

def call_gemini(
    url: str,
    payload: dict[str, Any]
) -> requests.Response:

    for attempt in range(4):

        try:

            logger.info(
                "Gemini %s request attempt %s/4",
                GEMINI_MODEL,
                attempt + 1
            )

            response = requests.post(
                url,
                json=payload,
                timeout=(
                    CONNECT_TIMEOUT,
                    READ_TIMEOUT
                )
            )

            if response.status_code in (
                429, 500, 502, 503, 504
            ):

                if attempt < 3:

                    delay = RETRY_DELAYS[attempt]

                    logger.warning(
                        "Gemini HTTP %s. Retrying in %s seconds.",
                        response.status_code,
                        delay
                    )

                    time.sleep(delay)
                    continue

            return response

        except requests.Timeout:

            logger.warning(
                "Gemini request timed out: attempt %s",
                attempt + 1
            )

            if attempt == 3:
                raise

            time.sleep(RETRY_DELAYS[attempt])

        except requests.ConnectionError:

            logger.exception(
                "Gemini connection error"
            )

            if attempt == 3:
                raise

            time.sleep(RETRY_DELAYS[attempt])

    raise RuntimeError(
        "Gemini failed after all retry attempts"
    )


# ==================================================
# GEMINI RESPONSE PARSER
# ==================================================

def parse_gemini_response(
    response: requests.Response
) -> dict[str, Any]:

    result = response.json()

    candidates = result.get("candidates", [])

    if not candidates:

        feedback = result.get("promptFeedback", {})

        raise ValueError(
            f"No Gemini candidates returned: {feedback}"
        )

    candidate = candidates[0]

    content = candidate.get("content", {})

    parts = content.get("parts", [])

    text_parts = []

    for part in parts:

        if isinstance(part, dict):

            text = part.get("text", "")

            if text:
                text_parts.append(text)

    response_text = "\n".join(text_parts).strip()

    if not response_text:

        raise ValueError(
            "Gemini returned empty response text"
        )

    return extract_json(response_text)


# ==================================================
# NORMALIZE OUTPUT
# ==================================================

def normalize_output(
    data: dict[str, Any]
) -> dict[str, Any]:

    members = data.get("members", [])

    if not isinstance(members, list):
        members = []

    normalized_members = []

    for index in range(8):

        source = (
            members[index]
            if index < len(members)
            and isinstance(members[index], dict)
            else {}
        )

        row = {
            "member_number": str(index + 1)
        }

        for field in FIELDS:

            value = source.get(field, "")

            if isinstance(value, str):

                row[field] = value.strip()

            elif isinstance(value, (int, float)):

                row[field] = str(value)

            else:

                row[field] = ""

        normalized_members.append(row)

    household_source = data.get("household", {})

    if not isinstance(household_source, dict):
        household_source = {}

    household = {
        key: str(household_source.get(key, "") or "")
        for key in (
            "house_number",
            "building_number",
            "family_number"
        )
    }

    warnings = data.get("warnings", [])

    if not isinstance(warnings, list):
        warnings = []

    return {
        "data": {
            "household": household,
            "members": normalized_members
        },
        "warnings": [
            str(item)[:240]
            for item in warnings[:40]
        ],
        "model": GEMINI_MODEL,
        "review_required": True
    }


# ==================================================
# HEALTH ENDPOINT
# ==================================================

@app.get("/")
def root():

    return {
        "service": "FormPilot Census Vision API",
        "version": "6.2.0",
        "status": "running"
    }


@app.get("/health")
def health():

    return {
        "ok": True,
        "service": "FormPilot Census Vision API",
        "version": "6.2.0",
        "model": GEMINI_MODEL,
        "api_key_configured": bool(GEMINI_API_KEY)
    }


# ==================================================
# AI VISION EXTRACTION
# ==================================================

@app.post("/extract")
async def extract(
    image: UploadFile = File(...)
):

    logger.info(
        "Received image: %s",
        image.filename
    )

    if not GEMINI_API_KEY:

        raise HTTPException(
            status_code=500,
            detail="GEMINI_API_KEY is missing"
        )

    content = await image.read()

    if not content:

        raise HTTPException(
            status_code=400,
            detail="Uploaded image is empty"
        )

    if len(content) > MAX_IMAGE_SIZE:

        raise HTTPException(
            status_code=413,
            detail="Image exceeds 15 MB limit"
        )

    mime = image.content_type or "image/jpeg"

    if mime not in (
        "image/jpeg",
        "image/png",
        "image/webp"
    ):

        raise HTTPException(
            status_code=415,
            detail="Unsupported image format"
        )

    # Gemini API endpoint

    url = (
        "https://generativelanguage.googleapis.com/"
        f"v1beta/models/{GEMINI_MODEL}:generateContent"
    )

    url += f"?key={GEMINI_API_KEY}"

    # Image + prompt

    payload = {

        "contents": [
            {
                "parts": [
                    {
                        "text": PROMPT
                    },
                    {
                        "inline_data": {
                            "mime_type": mime,
                            "data": base64.b64encode(
                                content
                            ).decode("ascii")
                        }
                    }
                ]
            }
        ],

        "generationConfig": {
            "responseMimeType": "application/json",
            "maxOutputTokens": 12000
        }
    }

    try:

        logger.info(
            "Sending image to %s",
            GEMINI_MODEL
        )

        response = await run_in_threadpool(
            call_gemini,
            url,
            payload
        )

        if response.status_code >= 400:

            logger.error(
                "Gemini API error %s: %s",
                response.status_code,
                response.text[:1500]
            )

            raise HTTPException(
                status_code=502,
                detail=(
                    f"Gemini error {response.status_code}: "
                    f"{response.text[:1000]}"
                )
            )

        data = parse_gemini_response(response)

        output = normalize_output(data)

        logger.info(
            "Extraction successful. Members: %s",
            len(output["data"]["members"])
        )

        return output

    except HTTPException:
        raise

    except requests.Timeout:

        logger.exception(
            "Gemini timeout"
        )

        raise HTTPException(
            status_code=504,
            detail="Gemini vision request timed out. Retry later."
        )

    except requests.RequestException:

        logger.exception(
            "Gemini connection failure"
        )

        raise HTTPException(
            status_code=502,
            detail="Gemini API connection failed"
        )

    except (ValueError, json.JSONDecodeError) as error:

        logger.exception(
            "Invalid Gemini response"
        )

        raise HTTPException(
            status_code=502,
            detail=str(error)
        )

    except Exception:

        logger.exception(
            "Unexpected backend error"
        )

        raise HTTPException(
            status_code=500,
            detail="Unexpected extraction error"
        )