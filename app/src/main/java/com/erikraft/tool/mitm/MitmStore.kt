package com.erikraft.tool.mitm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object MitmStore {
    private const val PREFS = "mitm_lab_prefs"
    private const val KEY_RULES = "rules"
    private const val KEY_PORT = "port"
    private const val KEY_INTERCEPT = "intercept_all"

    fun loadRules(context: Context): List<MitmRule> {
        val raw = preferences(context).getString(KEY_RULES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    add(
                        MitmRule(
                            id = item.optLong("id", index + 1L),
                            name = item.optString("name", "Rule ${index + 1}"),
                            enabled = item.optBoolean("enabled", true),
                            intercept = item.optBoolean("intercept", false),
                            hostContains = item.optString("hostContains"),
                            pathContains = item.optString("pathContains"),
                            setHeaderName = item.optString("setHeaderName"),
                            setHeaderValue = item.optString("setHeaderValue"),
                            removeHeaderName = item.optString("removeHeaderName"),
                            bodySearch = item.optString("bodySearch"),
                            bodyReplace = item.optString("bodyReplace"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveRules(context: Context, rules: List<MitmRule>) {
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("name", rule.name)
                    put("enabled", rule.enabled)
                    put("intercept", rule.intercept)
                    put("hostContains", rule.hostContains)
                    put("pathContains", rule.pathContains)
                    put("setHeaderName", rule.setHeaderName)
                    put("setHeaderValue", rule.setHeaderValue)
                    put("removeHeaderName", rule.removeHeaderName)
                    put("bodySearch", rule.bodySearch)
                    put("bodyReplace", rule.bodyReplace)
                }
            )
        }
        preferences(context).edit().putString(KEY_RULES, array.toString()).apply()
        MitmProxyEngine.setRules(rules)
    }

    fun loadPort(context: Context): Int =
        preferences(context).getInt(KEY_PORT, 8888).coerceIn(1024, 65535)

    fun savePort(context: Context, port: Int) {
        preferences(context).edit().putInt(KEY_PORT, port.coerceIn(1024, 65535)).apply()
    }

    fun loadInterceptAll(context: Context): Boolean =
        preferences(context).getBoolean(KEY_INTERCEPT, false)

    fun saveInterceptAll(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_INTERCEPT, enabled).apply()
        MitmProxyEngine.setInterceptAll(enabled)
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
