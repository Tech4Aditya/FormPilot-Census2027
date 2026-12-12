package com.formpilot.census

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject
import java.util.Locale

class FormFillAccessibilityService : AccessibilityService() {
    private val targetPackage = "com.census.peproduction"
    private val aliases = mapOf(
        "full_name" to listOf("full name", "name", "head of household", "applicant name"),
        "house_number" to listOf("house number", "house no"),
        "building_number" to listOf("building number", "building no"),
        "date_of_birth" to listOf("date of birth", "dob", "birth date"),
        "gender" to listOf("gender", "sex"),
        "relationship_to_head" to listOf("relationship to head", "relationship"),
        "father_name" to listOf("father name", "father's name", "father"),
        "mother_name" to listOf("mother name", "mother's name", "mother"),
        "spouse_name" to listOf("spouse name", "husband name", "wife name"),
        "relative_name" to listOf("father / husband / wife name", "father name", "husband name", "wife name", "relative name"),
        "nationality" to listOf("nationality"), "caste" to listOf("caste"),
        "disability" to listOf("disability", "differently abled"), "mother_tongue" to listOf("mother tongue"),
        "other_language" to listOf("other language"), "age" to listOf("age", "age in years"),
        "religion" to listOf("religion"), "occupation" to listOf("occupation"),
        "education" to listOf("education", "highest education"),
        "marital_status" to listOf("marital status"),
        "birthplace" to listOf("birthplace", "place of birth"),
        "address" to listOf("address"),
        "mobile_number" to listOf("mobile number", "mobile", "phone number")
    )

    override fun onServiceConnected() {
        getSharedPreferences("formpilot", MODE_PRIVATE).edit().putString("last_result", "Accessibility service connected.").apply()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val prefs = getSharedPreferences("formpilot", MODE_PRIVATE)
        if (!prefs.getBoolean("fill_requested", false)) return
        if (rootInActiveWindow?.packageName?.toString() != targetPackage) return
        prefs.edit().putBoolean("fill_requested", false).apply()
        val json = prefs.getString("profile_json", "{}") ?: "{}"
        val result = runCatching { fillVisibleFields(JSONObject(json)) }.getOrElse { "Fill failed: ${it.localizedMessage}" }
        prefs.edit().putString("last_result", result).apply()
    }

    private fun fillVisibleFields(data: JSONObject): String {
        val root = rootInActiveWindow ?: return "No active screen tree."
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        collect(root, nodes)
        val editable = nodes.filter { it.isEditable && it.isEnabled && it.isVisibleToUser }
        val used = mutableSetOf<Int>()
        val filled = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        data.keys().asSequence().filterNot { it.startsWith("_") }.forEach { key ->
            val value = data.optString(key, "").trim()
            if (value.isBlank()) return@forEach
            val names = aliases[key] ?: listOf(key.replace('_', ' '))
            val candidate = editable.mapIndexedNotNull { index, node ->
                if (index in used) null else {
                    val ctx = nodeContext(node)
                    val score = names.maxOfOrNull { alias -> if (ctx == norm(alias) || ctx.contains(norm(alias))) 90 else 0 } ?: 0
                    if (score >= 90) Triple(index, node, score) else null
                }
            }.maxByOrNull { it.third }
            if (candidate == null) skipped += "$key: no exact accessible label match"
            else {
                val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
                if (candidate.second.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    used += candidate.first
                    filled += key
                } else skipped += "$key: field rejected text"
            }
        }
        return "Filled ${filled.size}: ${filled.joinToString().ifBlank { "none" }}\nSkipped ${skipped.size}: ${skipped.joinToString("; ").ifBlank { "none" }}\nNo buttons were clicked. Review manually."
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        out += node
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, out) }
    }

    private fun nodeContext(node: AccessibilityNodeInfo): String {
        val parts = mutableListOf<String>()
        node.hintText?.toString()?.let(parts::add)
        node.contentDescription?.toString()?.let(parts::add)
        node.text?.toString()?.let(parts::add)
        node.parent?.let { parent ->
            parent.text?.toString()?.let(parts::add)
            parent.contentDescription?.toString()?.let(parts::add)
            for (i in 0 until parent.childCount) {
                val child = parent.getChild(i) ?: continue
                if (child !== node) {
                    child.text?.toString()?.let(parts::add)
                    child.contentDescription?.toString()?.let(parts::add)
                }
            }
        }
        return norm(parts.joinToString(" "))
    }
    private fun norm(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
    override fun onInterrupt() {}
}
