package com.whale.ime.ui.deepseek

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import com.whale.ime.vendor.pinyin4j.PinyinHelper
import com.whale.ime.vendor.pinyin4j.format.HanyuPinyinOutputFormat

enum class AiCandidateStatus(val label: String) {
    WAITING("正在获取 AI 候选"),
    READY("有新的 AI 候选"),
    NO_ADDITIONS("没有额外候选"),
    UNAVAILABLE("AI 候选请求未完成，请检查 API Key、额度或网络"),
}

internal object AiCandidates {
    private const val name = "candidate_ai_consent"
    const val disclosure = "仅在你允许的应用里，停顿后将当前拼音编码发送给 DeepSeek，可能产生 API 费用。不会发送输入框正文、光标上下文或聊天记录。"
    private val hanText = Regex("[\\p{sc=Han}，。！？、；：]{1,32}")
    private val codePattern = Regex("[a-z']{3,70}")
    private var lastRequestMs = -2_000L

    private fun prefs(context: Context) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun apps(context: Context): Set<String> = prefs(context).getStringSet("apps", emptySet()).orEmpty().toSet()

    fun allowed(context: Context, pkg: String): Boolean = prefs(context).getStringSet("apps", emptySet())?.contains(pkg) == true

    fun change(context: Context, pkg: String, allow: Boolean) {
        val current = apps(context)
        prefs(context).edit().putStringSet("apps", if (allow) current + pkg else current - pkg).apply()
    }

    fun code(raw: String): String? = raw.trim().takeIf { codePattern.matches(it) && it.count(Char::isLetter) >= 3 }

    suspend fun request(context: Context, code: String, stillValid: () -> Boolean): List<String>? {
        val key = withContext(Dispatchers.IO) { runCatching { DeepSeekSettings(context).readKey() }.getOrNull() }
        if (key.isNullOrBlank() || !stillValid()) return null
        val now = android.os.SystemClock.elapsedRealtime()
        val wait = (lastRequestMs + 1_100 - now).coerceAtLeast(0)
        if (wait > 0) kotlinx.coroutines.delay(wait)
        if (!stillValid()) return null
        lastRequestMs = android.os.SystemClock.elapsedRealtime()
        return withTimeoutOrNull(4_500) {
            try {
                withContext(Dispatchers.IO) {
                    val answer = StringBuilder()
                    DeepSeekClient.stream(
                        key, DeepSeekModel.FLASH, DeepSeekEffort.OFF,
                        listOf(ChatMessage(
                            "你是拼音输入法候选生成器。根据这段全拼、简拼或混合编码给出至多三个符合读音的中文候选；" +
                                "允许纠正常见一键拼写误差。仅输出 JSON 对象 {\"candidates\":[\"候选\"]}，无说明。\n编码：" + code,
                        )),
                        imageFile = { error("候选请求无附件") }, tokenLimit = 120,
                    ).collect { event ->
                        if (event is ChatEvent.Answer) {
                            check(answer.length + event.text.length < 2_048)
                            answer.append(event.text)
                        }
                    }
                    if (answer.isBlank()) null else parse(code, answer.toString())
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }

    internal fun parse(code: String, answer: String): List<String> = runCatching {
        val tokenizer = JSONTokener(answer.trim())
        val json = tokenizer.nextValue() as? JSONObject ?: return emptyList()
        if (tokenizer.nextClean() != '\u0000' || json.length() != 1) return emptyList()
        val candidates = json.optJSONArray("candidates") ?: return emptyList()
        val letters = code.count(Char::isLetter)
        buildList<String> {
            for (index in 0 until minOf(candidates.length(), 6)) {
                val word = (candidates.opt(index) as? String)?.trim() ?: continue
                val han = word.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
                if (hanText.matches(word) && han in ((letters + 5) / 6)..(letters + 1) && word !in this &&
                    compatible(code.replace("'", ""), word)) add(word)
                if (size == 3) break
            }
        }
    }.getOrDefault(emptyList())

    private fun compatible(code: String, word: String): Boolean {
        val format = HanyuPinyinOutputFormat()
        var offsets = setOf(0)
        var corrected = emptySet<Int>()
        for (character in word) {
            if (Character.UnicodeScript.of(character.code) != Character.UnicodeScript.HAN) continue
            val readings = PinyinHelper.toHanYuPinyinMulti(character.toString(), format, ",").split(',').map {
                it.trimEnd { char -> char in '0'..'9' }.replace("u:", "v")
            }.filter(String::isNotEmpty).distinct()
            if (readings.isEmpty()) return false
            val next = mutableSetOf<Int>()
            val nextCorrected = mutableSetOf<Int>()
            for (reading in readings) {
                val initial = if (reading.startsWith("zh") || reading.startsWith("ch") || reading.startsWith("sh")) {
                    reading.substring(0, 2)
                } else reading.substring(0, 1)
                for (form in setOf(reading.substring(0, 1), initial, reading)) {
                    for (offset in offsets) {
                        if (code.startsWith(form, offset)) next.add(offset + form.length)
                        else if (form.length >= 3) {
                            for (width in form.length - 1..form.length + 1) {
                                val end = offset + width
                                if (end <= code.length && withinOneEdit(code.substring(offset, end), form)) nextCorrected.add(end)
                            }
                        }
                    }
                    for (offset in corrected) if (code.startsWith(form, offset)) nextCorrected.add(offset + form.length)
                }
            }
            if (next.isEmpty() && nextCorrected.isEmpty()) return false
            offsets = next
            corrected = nextCorrected
        }
        return code.length in offsets || code.length in corrected
    }

    private fun withinOneEdit(first: String, second: String): Boolean {
        val shorter = if (first.length <= second.length) first else second
        val longer = if (first.length <= second.length) second else first
        val diff = longer.length - shorter.length
        val mismatch = shorter.indices.firstOrNull { shorter[it] != longer[it] } ?: return true
        return shorter.substring(mismatch + if (diff == 0) 1 else 0) == longer.substring(mismatch + 1)
    }
}
