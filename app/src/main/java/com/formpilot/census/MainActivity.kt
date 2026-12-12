package com.formpilot.census

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.icu.text.Transliterator
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { CensusScreen() } }
}

private data class OcrLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

private val memberFields = listOf(
    "full_name" to "परिवार के सदस्य का नाम / Member name",
    "relationship_to_head" to "मुखिया से संबंध / Relationship to head",
    "gender" to "लिंग / Sex",
    "date_of_birth" to "जन्म तिथि (DD/MM/YYYY)",
    "age" to "आयु (वर्ष) / Age in years",
    "age_at_marriage" to "विवाह के समय आयु / Age at marriage",
    "marital_status" to "वैवाहिक स्थिति / Marital status",
    "relative_name" to "पिता / पति / पत्नी का नाम",
    "nationality" to "राष्ट्रीयता / Nationality",
    "religion" to "धर्म / Religion",
    "caste" to "जाति का नाम / Caste",
    "father_name" to "पिता का नाम / Father's name",
    "mother_name" to "माता का नाम / Mother's name",
    "disability" to "कोई दिव्यांगता / Disability",
    "disability_type" to "दिव्यांगता का प्रकार / Disability type",
    "mother_tongue" to "मातृभाषा / Mother tongue",
    "language_1" to "भाषा 1 / Language 1",
    "language_2" to "भाषा 2 / Language 2",
    "literacy" to "साक्षरता की स्थिति / Literacy",
    "digital_literacy" to "डिजिटल रूप से साक्षर / Digital literacy",
    "educational_attendance" to "शैक्षणिक संस्थान में उपस्थिति / Educational attendance",
    "education" to "उच्चतम शैक्षिक स्तर / Highest education",
    "education_subject" to "विषय / शैक्षिक शाखा / Subject or stream"
)
private fun blankMember(i: Int) = JSONObject().apply { put("member_number", i.toString()); memberFields.forEach { put(it.first, "") } }
private fun initialData() = JSONObject().apply {
    put("household", JSONObject().apply { put("house_number", ""); put("building_number", ""); put("family_number", "") })
    put("members", JSONArray().apply { for (i in 1..8) put(blankMember(i)) })
}

@Composable
private fun CensusScreen() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("formpilot", 0) }
    var dataText by remember { mutableStateOf(prefs.getString("census_data", initialData().toString()) ?: initialData().toString()) }
    var data by remember { mutableStateOf(runCatching { JSONObject(dataText) }.getOrElse { initialData() }) }
    var selected by remember { mutableIntStateOf(0) }
    var rawOcr by remember { mutableStateOf("") }
    var ocrLines by remember { mutableStateOf<List<OcrLine>>(emptyList()) }
    var status by remember { mutableStateOf("Upload the filled household schedule. Each row is handled as a separate person.") }
    var busy by remember { mutableStateOf(false) }
    var showRaw by remember { mutableStateOf(false) }
    var selectedImageUri by remember { mutableStateOf<String?>(null) }
    var backendUrl by remember { mutableStateOf(prefs.getString("backend_url", "http://192.168.29.91:8765") ?: "http://192.168.29.91:8765") }

    fun save() {
        // Publish a fresh JSONObject reference so Jetpack Compose recomposes.
        data = JSONObject(data.toString())
        dataText = data.toString(2)
        prefs.edit().putString("census_data", data.toString()).apply()
    }
    fun updateMember(index: Int, key: String, value: String) {
        val arr = data.optJSONArray("members") ?: JSONArray()
        while (arr.length() < 8) arr.put(blankMember(arr.length()+1))
        arr.getJSONObject(index).put(key, value); data.put("members", arr); save()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            selectedImageUri = uri.toString()
            busy = true; status = "Enhancing image and reading Hindi + English…"
            Thread {
                try {
                    val source = ctx.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) } ?: error("Image decode failed")
                    val scaled = resize(source, 2600)
                    val tries = mutableListOf<Triple<Int,String,List<OcrLine>>>()
                    for (deg in listOf(0,90,180,270)) {
                        val bmp = rotate(scaled, deg)
                        val image = InputImage.fromBitmap(bmp, 0)
                        val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                        val hindi = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                        try {
                            val a = latin.process(image); val b = hindi.process(image)
                            Tasks.await(Tasks.whenAllComplete(a,b), 45, TimeUnit.SECONDS)
                            val combined = buildString { if(a.isSuccessful) append(a.result?.text.orEmpty()); if(b.isSuccessful) append("\n\n[Hindi OCR]\n").append(b.result?.text.orEmpty()) }
                            val lines = mutableListOf<OcrLine>()
                            if (b.isSuccessful) b.result?.textBlocks?.forEach { block -> block.lines.forEach { line ->
                                val box = line.boundingBox
                                if (box != null) lines += OcrLine(line.text, box.left.toFloat()/bmp.width, box.top.toFloat()/bmp.height, box.right.toFloat()/bmp.width, box.bottom.toFloat()/bmp.height)
                            } }
                            if (a.isSuccessful) a.result?.textBlocks?.forEach { block -> block.lines.forEach { line ->
                                val box = line.boundingBox
                                if (box != null) lines += OcrLine(line.text, box.left.toFloat()/bmp.width, box.top.toFloat()/bmp.height, box.right.toFloat()/bmp.width, box.bottom.toFloat()/bmp.height)
                            } }
                            tries += Triple(combined.length, "[Orientation ${deg}°]\n$combined", lines)
                        } finally { latin.close(); hindi.close() }
                    }
                    val bestTry = tries.maxByOrNull { it.first }
                    val best = bestTry?.second.orEmpty()
                    val bestLines = bestTry?.third.orEmpty()
                    (ctx as android.app.Activity).runOnUiThread {
                        rawOcr = best; ocrLines = bestLines; showRaw = true
                        status = "OCR captured ${best.length} characters. It is shown for review; it will NOT guess which handwritten text belongs to which column/person. Fill or correct each person's card below."
                        busy = false
                    }
                } catch(e: Exception) { (ctx as android.app.Activity).runOnUiThread { status = "OCR error: ${e.localizedMessage}"; busy = false } }
            }.start()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary=Color(0xFFFFA64D), background=Color(0xFF0B1119), surface=Color(0xFF17212D))) {
        Surface(Modifier.fillMaxSize(), color=Color(0xFF0B1119)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("FORMPILOT CENSUS", color=MaterialTheme.colorScheme.primary, style=MaterialTheme.typography.labelLarge)
                Text("Household schedule · Page 1/2", color=Color.White, style=MaterialTheme.typography.headlineSmall)
                Text("Bilingual column-wise review · 8 independent members", color=Color.LightGray)
                Spacer(Modifier.height(12.dp))
                Button(onClick={ picker.launch("image/*") }, enabled=!busy, modifier=Modifier.fillMaxWidth()) { Text(if(busy) "Reading image…" else "Upload / scan filled page") }
                Text("Local OCR is retained as fallback. AI Vision sends the selected image to your configured backend.", color=Color.LightGray, style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(value=backendUrl, onValueChange={ backendUrl=it; prefs.edit().putString("backend_url",it).apply() }, modifier=Modifier.fillMaxWidth(), label={ Text("AI backend URL (e.g. http://192.168.29.91:8765)") }, singleLine=true)
                Button(onClick={
                    val imageUri = selectedImageUri
                    if (imageUri == null) {
                        status = "Upload an image first."
                    } else {
                        busy = true
                        status = "Sending image to AI Vision backend…"

                        // Capture Compose state on the UI thread. The worker thread
                        // must not read or mutate the Compose state directly.
                        val startingDataJson = data.toString()
                        val apiUrl = backendUrl.trim().trimEnd('/') + "/extract"

                        Thread {
                            try {
                                val imageUriParsed = Uri.parse(imageUri)
                                val bytes = ctx.contentResolver.openInputStream(imageUriParsed)
                                    .use { it?.readBytes() }
                                    ?: error("Could not read selected image")

                                val client = okhttp3.OkHttpClient.Builder()
                                    .connectTimeout(30, TimeUnit.SECONDS)
                                    .readTimeout(300, TimeUnit.SECONDS)
                                    .writeTimeout(120, TimeUnit.SECONDS)
                                    .callTimeout(360, TimeUnit.SECONDS)
                                    .build()

                                val mime = ctx.contentResolver.getType(imageUriParsed) ?: "image/jpeg"
                                val ext = when (mime) {
                                    "image/png" -> "png"
                                    "image/webp" -> "webp"
                                    else -> "jpg"
                                }

                                val body = okhttp3.MultipartBody.Builder()
                                    .setType(okhttp3.MultipartBody.FORM)
                                    .addFormDataPart(
                                        "image",
                                        "census-page.$ext",
                                        bytes.toRequestBody(mime.toMediaType())
                                    )
                                    .build()

                                val request = okhttp3.Request.Builder()
                                    .url(apiUrl)
                                    .post(body)
                                    .build()

                                val responseText = client.newCall(request).execute().use { response ->
                                    val bodyText = response.body?.string().orEmpty()
                                    android.util.Log.d("FORMPILOT_AI", "Backend HTTP ${response.code}")
                                    android.util.Log.d("FORMPILOT_AI", "Backend response: ${bodyText.take(4000)}")
                                    if (!response.isSuccessful) {
                                        error("Backend ${response.code}: $bodyText")
                                    }
                                    bodyText
                                }

                                val result = JSONObject(responseText)
                                val extracted = result.optJSONObject("data")
                                    ?: error("Backend response missing 'data'. Response: ${responseText.take(1000)}")
                                val incoming = extracted.optJSONArray("members")
                                    ?: error("Backend response missing 'data.members'")

                                // Work on a private copy, not the Compose state object.
                                val updatedData = JSONObject(startingDataJson)
                                val currentMembers = updatedData.optJSONArray("members") ?: JSONArray()
                                while (currentMembers.length() < 8) {
                                    currentMembers.put(blankMember(currentMembers.length() + 1))
                                }

                                var changed = 0
                                for (i in 0 until minOf(8, incoming.length())) {
                                    val src = incoming.optJSONObject(i) ?: continue
                                    val dst = currentMembers.getJSONObject(i)

                                    for ((key, _) in memberFields) {
                                        val value = src.opt(key)
                                        val textValue = when (value) {
                                            null, JSONObject.NULL -> ""
                                            is String -> value
                                            else -> value.toString()
                                        }.trim()

                                        // Preserve values the user has already entered.
                                        if (textValue.isNotBlank() && dst.optString(key).isBlank()) {
                                            dst.put(key, textValue)
                                            changed++
                                        }
                                    }
                                }
                                updatedData.put("members", currentMembers)

                                val householdIn = extracted.optJSONObject("household")
                                if (householdIn != null) {
                                    val householdOut = updatedData.optJSONObject("household") ?: JSONObject()
                                    for (key in listOf("house_number", "building_number", "family_number")) {
                                        val value = householdIn.optString(key, "").trim()
                                        if (value.isNotBlank() && householdOut.optString(key).isBlank()) {
                                            householdOut.put(key, value)
                                        }
                                    }
                                    updatedData.put("household", householdOut)
                                }

                                val warningCount = result.optJSONArray("warnings")?.length() ?: 0
                                val receivedCount = incoming.length()

                                (ctx as android.app.Activity).runOnUiThread {
                                    // This new reference is what triggers Compose recomposition.
                                    data = updatedData
                                    save()
                                    status = "AI Vision returned $receivedCount member slots; $changed fields suggested. $warningCount warnings. Review every field before use."
                                    busy = false
                                }
                            } catch (e: Exception) {
                                android.util.Log.e("FORMPILOT_AI", "AI Vision request failed", e)
                                (ctx as android.app.Activity).runOnUiThread {
                                    status = "AI Vision failed: ${e.localizedMessage ?: e.javaClass.simpleName}. Check Logcat tag FORMPILOT_AI."
                                    busy = false
                                }
                            }
                        }.start()
                    }
                }, enabled = !busy && selectedImageUri != null, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "AI Vision processing…" else "Extract with AI Vision (8 members)")
                }
                Text("Privacy: this sends the selected photo to the backend and configured AI provider. Use only with authorization and review all extracted data.", color=Color(0xFFFFC58A), style=MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(14.dp))
                Text("HOUSEHOLD DETAILS / परिवार विवरण", color=MaterialTheme.colorScheme.primary)
                val household = data.optJSONObject("household") ?: JSONObject()
                listOf("house_number" to "मकान संख्या / House number", "building_number" to "भवन संख्या / Building number", "family_number" to "परिवार संख्या / Family number").forEach { (key,label) ->
                    OutlinedTextField(household.optString(key), { household.put(key,it); data.put("household",household); save() }, Modifier.fillMaxWidth(), label={Text(label)}, singleLine=true)
                }
                Spacer(Modifier.height(16.dp))
                Text("MEMBERS / परिवार के सदस्य", color=MaterialTheme.colorScheme.primary)
                Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    (0..7).forEach { i ->
                        FilterChip(selected=selected==i, onClick={selected=i}, label={Text("${i+1}")})
                    }
                }
                val arr = data.optJSONArray("members") ?: JSONArray()
                while(arr.length()<8) arr.put(blankMember(arr.length()+1))
                val person = arr.getJSONObject(selected)
                Text("PERSON ${selected+1} OF 8 / सदस्य ${selected+1}", color=Color.White, style=MaterialTheme.typography.titleMedium)
                memberFields.forEach { (key,label) ->
                    OutlinedTextField(value=person.optString(key), onValueChange={updateMember(selected,key,it)}, modifier=Modifier.fillMaxWidth(), label={Text(label)}, singleLine=false)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={ if(selected>0) selected-- }, modifier=Modifier.weight(1f)) { Text("Previous") }
                    OutlinedButton(onClick={ if(selected<7) selected++ }, modifier=Modifier.weight(1f)) { Text("Next person") }
                }
                Button(onClick={
                    val flat=JSONObject().apply {
                        put("house_number",household.optString("house_number")); put("building_number",household.optString("building_number"))
                        memberFields.forEach { (k,_) -> put(k,person.optString(k)) }
                        put("_selected_member",selected+1)
                    }
                    prefs.edit().putString("profile_json",flat.toString()).putBoolean("fill_requested",true).putString("last_result","Queued person ${selected+1}. Switch to Census app.").apply()
                    status="Person ${selected+1} queued. Switch to Census app; inspect every value before saving/submitting."
                }, modifier=Modifier.fillMaxWidth()) { Text("Queue ONLY person ${selected+1} for autofill") }
                Button(onClick={
                    val extracted = extractMembersFromLines(ocrLines)
                    var filled = 0
                    for (i in 0 until 8) {
                        val row = extracted.getOrNull(i) ?: continue
                        val p = arr.getJSONObject(i)
                        row.forEach { (k,v) -> if (v.isNotBlank() && p.optString(k).isBlank()) { p.put(k, v); filled++ } }
                    }
                    data.put("members", arr); save()
                    status = "Coordinate-based table pass completed. $filled fields suggested across 8 rows. Review every value; OCR may misread handwriting."
                }, modifier=Modifier.fillMaxWidth(), enabled=ocrLines.isNotEmpty()) { Text("Extract table into 8 member cards") }
                Text("Extraction uses OCR bounding-box positions and the printed row/column layout. It only fills empty fields; it never overwrites edits.", color=Color.LightGray, style=MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick={
                    for(i in 0 until 8) { val p=arr.getJSONObject(i); for((k,_) in memberFields) p.put(k,englishValue(p.optString(k))) }
                    data.put("members",arr); save(); status="Hindi values converted where supported. Names transliterated; check spellings and official dropdown values."
                }, modifier=Modifier.fillMaxWidth()) { Text("Convert all 8 members: Hindi → English") }
                OutlinedButton(onClick={ showRaw=!showRaw }, modifier=Modifier.fillMaxWidth()) { Text(if(showRaw) "Hide OCR text" else "Show / correct OCR text") }
                if(showRaw) OutlinedTextField(rawOcr,{rawOcr=it},Modifier.fillMaxWidth().height(280.dp),label={Text("Raw OCR output")})
                OutlinedButton(onClick={ ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier=Modifier.fillMaxWidth()) { Text("Enable FormPilot Accessibility") }
                Text("STATUS", color=MaterialTheme.colorScheme.primary); Text(status,color=Color.White)
                Text("Important: this paper contains 8 member rows and many narrow columns. Handwriting OCR cannot guarantee 100% accuracy. FormPilot deliberately does not auto-assign uncertain OCR words to fields. Review each member separately. Autofill queues one person at a time; no final submission is performed.", color=Color(0xFFFFC58A), style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * First-pass fixed-form parser. The sheet has eight horizontal member bands.
 * X ranges are normalized to the photographed page. This is deliberately a
 * suggestion engine: values remain editable and uncertain handwriting is not
 * treated as verified data.
 */
private fun extractMembersFromLines(lines: List<OcrLine>): List<Map<String,String>> {
    val result = MutableList(8) { linkedMapOf<String,String>() }
    if (lines.isEmpty()) return result

    // Calibration measured from the user's latest, front-facing page-1 photo.
    // Coordinates are normalized to the OCR bitmap (0..1).
    // The eight printed member bands are NOT equal-height: use the actual
    // horizontal rules instead of dividing the page body into eighths.
    val rowEdges = floatArrayOf(
        0.260f, 0.349f, 0.434f, 0.517f, 0.600f,
        0.685f, 0.771f, 0.854f, 0.940f
    )

    data class Cell(val left: Float, val right: Float, val key: String)
    val cells = listOf(
        Cell(0.037f, 0.114f, "full_name"),
        Cell(0.114f, 0.147f, "relationship_to_head"),
        Cell(0.147f, 0.166f, "gender"),
        Cell(0.166f, 0.239f, "dob_age"),
        Cell(0.239f, 0.300f, "marital_age"),
        Cell(0.300f, 0.371f, "relative_name"),
        Cell(0.371f, 0.400f, "nationality"),
        Cell(0.400f, 0.424f, "religion"),
        Cell(0.424f, 0.471f, "caste"),
        Cell(0.471f, 0.670f, "father_name"),
        Cell(0.670f, 0.782f, "mother_name"),
        Cell(0.782f, 0.851f, "disability_block"),
        Cell(0.851f, 0.889f, "language_block"),
        Cell(0.889f, 0.928f, "literacy_block"),
        Cell(0.928f, 0.978f, "attendance"),
        Cell(0.978f, 1.001f, "education_block")
    )

    val buckets = Array(8) { mutableMapOf<String, MutableList<Pair<Float,String>>>() }
    lines.forEach { line ->
        val cx = (line.left + line.right) / 2f
        val cy = (line.top + line.bottom) / 2f
        if (cx < 0.025f || cx > 1.001f) return@forEach
        val row = (0..7).firstOrNull { cy >= rowEdges[it] && cy < rowEdges[it + 1] } ?: return@forEach
        val cell = cells.firstOrNull { cx >= it.left && cx < it.right } ?: return@forEach
        val clean = line.text.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank() || clean.length > 100) return@forEach
        // Discard repeated overlapping Hindi/Latin OCR detections.
        val list = buckets[row].getOrPut(cell.key) { mutableListOf() }
        if (list.none { kotlin.math.abs(it.first - cy) < 0.012f && it.second.equals(clean, true) }) {
            list += cy to clean
        }
    }

    fun text(row: Int, key: String): List<Pair<Float,String>> =
        buckets[row][key].orEmpty().sortedBy { it.first }
    fun joined(row: Int, key: String): String =
        text(row, key).map { it.second }.distinct().joinToString(" ").trim()
    fun put(row: Int, key: String, value: String) {
        val v = value.trim()
        if (v.isNotBlank()) result[row][key] = normalizeCensusValue(v)
    }
    fun hasScript(s: String) = s.any { it in '\u0900'..'\u097F' || it in 'A'..'Z' || it in 'a'..'z' }

    for (r in 0..7) {
        // Main one-value-per-cell columns.
        listOf(
            "full_name", "relationship_to_head", "gender", "relative_name",
            "nationality", "religion", "caste", "father_name", "mother_name", "attendance"
        ).forEach { key ->
            val v = if (key == "full_name") {
                text(r, key).map { it.second }.filter { hasScript(it) }.distinct().joinToString(" ")
            } else joined(r, key)
            put(r, key, v)
        }

        // DOB and age are printed in the same question cell, on separate sub-lines.
        val dobLines = text(r, "dob_age")
        val dobRaw = dobLines.joinToString(" ") { it.second }
        Regex("\\b\\d{1,2}[./-]\\d{1,2}[./-]\\d{2,4}\\b").find(dobRaw)?.value?.let { put(r, "date_of_birth", it) }
        val ageCandidate = dobLines.map { it.second }.firstOrNull {
            Regex("(?:\\d{1,3}\\s*(?:वर्ष|साल|yr|year)|(?:आयु|age)\\s*[:：]?\\s*\\d{1,3})", RegexOption.IGNORE_CASE).containsMatchIn(it)
        } ?: dobLines.lastOrNull()?.second.orEmpty()
        Regex("(?:आयु|age)?\\s*[:：]?\\s*(\\d{1,3})\\s*(?:वर्ष|साल|yr|year)?", RegexOption.IGNORE_CASE)
            .find(ageCandidate)?.groupValues?.getOrNull(1)?.let { value -> value.toIntOrNull()?.takeIf { n -> n in 0..120 }?.toString() }?.let { put(r, "age", it) }

        // Marital status and age-at-marriage occupy the upper/lower parts of Q5.
        val marriage = text(r, "marital_age")
        val marriageText = marriage.joinToString(" ") { it.second }
        val status = listOf("विवाहित" to "Married", "अविवाहित" to "Unmarried", "विधवा" to "Widowed",
            "विधुर" to "Widowed", "तलाकशुदा" to "Divorced", "Married" to "Married", "Unmarried" to "Unmarried")
            .firstOrNull { marriageText.contains(it.first, true) }?.second
        if (status != null) put(r, "marital_status", status)
        val marriageAge = Regex("(\\d{1,2})\\s*(?:वर्ष|साल|yr|year)", RegexOption.IGNORE_CASE)
            .find(marriageText)?.groupValues?.getOrNull(1)
        if (marriageAge != null) put(r, "age_at_marriage", marriageAge)

        // Q13: yes/no in upper sub-cell, disability type in lower sub-cell.
        val dis = text(r, "disability_block")
        val disText = dis.joinToString(" ") { it.second }
        listOf("नहीं" to "No", "नही" to "No", "नहीं है" to "No", "हाँ" to "Yes", "हां" to "Yes", "Yes" to "Yes", "No" to "No")
            .firstOrNull { disText.contains(it.first, true) }?.second?.let { put(r, "disability", it) }
        if (dis.size > 1) put(r, "disability_type", dis.drop(1).joinToString(" ") { it.second })

        // Q14: three vertically stacked sub-answers: mother tongue, language 1, language 2.
        val langs = text(r, "language_block")
        if (langs.isNotEmpty()) {
            val top = rowEdges[r]; val h = rowEdges[r + 1] - top
            langs.forEach { (y, value) ->
                val frac = (y - top) / h
                when {
                    frac < 0.38f -> put(r, "mother_tongue", value)
                    frac < 0.70f -> put(r, "language_1", value)
                    else -> put(r, "language_2", value)
                }
            }
        }

        // Q15: literacy and digital literacy are stacked.
        val literacy = text(r, "literacy_block")
        if (literacy.isNotEmpty()) {
            val mid = (rowEdges[r] + rowEdges[r + 1]) / 2f
            literacy.forEach { (y, value) ->
                if (y < mid) put(r, "literacy", value) else put(r, "digital_literacy", value)
            }
        }

        // Q17: highest education and subject/stream are stacked.
        val education = text(r, "education_block")
        if (education.isNotEmpty()) {
            val mid = (rowEdges[r] + rowEdges[r + 1]) / 2f
            education.forEach { (y, value) ->
                if (y < mid) put(r, "education", value) else put(r, "education_subject", value)
            }
        }
    }
    return result
}

private fun normalizeCensusValue(value: String): String {
    val v = value.trim().replace(Regex("^[|।:;\\s]+|[|।:;\\s]+$"), "")
    val exact = mapOf("पुरुष" to "Male", "महिला" to "Female", "विवाहित" to "Married", "अविवाहित" to "Unmarried", "विधवा" to "Widowed", "विधुर" to "Widowed", "तलाकशुदा" to "Divorced", "पुत्र" to "Son", "पुत्री" to "Daughter", "पत्नी" to "Wife", "पति" to "Husband", "भारतीय" to "Indian", "हाँ" to "Yes", "नहीं" to "No", "हिन्दू" to "Hindu", "हिंदू" to "Hindu", "मुस्लिम" to "Muslim", "सिख" to "Sikh", "ईसाई" to "Christian")
    return exact[v] ?: v
}

private fun resize(b:Bitmap,max:Int):Bitmap { val m=maxOf(b.width,b.height); if(m<=max)return b; val r=max.toFloat()/m; return Bitmap.createScaledBitmap(b,(b.width*r).toInt(),(b.height*r).toInt(),true) }
private fun rotate(b:Bitmap,d:Int):Bitmap { if(d==0)return b; val m=Matrix().apply{postRotate(d.toFloat())}; return Bitmap.createBitmap(b,0,0,b.width,b.height,m,true) }
private val terms = mapOf("पुरुष" to "Male","महिला" to "Female","अन्य" to "Other","विवाहित" to "Married","अविवाहित" to "Unmarried","विधवा" to "Widowed","विधुर" to "Widowed","तलाकशुदा" to "Divorced","हाँ" to "Yes","नहीं" to "No","पुत्र" to "Son","पुत्री" to "Daughter","पत्नी" to "Wife","पति" to "Husband","माता" to "Mother","पिता" to "Father","मुखिया" to "Head of household","हिन्दू" to "Hindu","हिंदू" to "Hindu","मुस्लिम" to "Muslim","ईसाई" to "Christian","सिख" to "Sikh","बौद्ध" to "Buddhist","जैन" to "Jain","भारतीय" to "Indian")
private fun englishValue(s:String):String { val t=s.trim(); terms[t]?.let{return it}; if(t.none{it in '\u0900'..'\u097F'}) return s; return if(Build.VERSION.SDK_INT>=29) Transliterator.getInstance("Devanagari-Latin; Latin-ASCII").transliterate(s) else s }
