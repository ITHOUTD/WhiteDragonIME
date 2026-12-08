package com.whale.ime.agent

internal enum class PhoneCapability(val description: String) {
    OFF("手机操作开关已关闭"),
    UNAUTHORIZED("手机操作已开启，Android 无障碍尚未授权"),
    CONNECTING("Android 无障碍已授权，服务正在等待连接"),
    BUSY("手机任务正在执行"),
    READY("手机操作已开启，Android 无障碍服务已连接"),
}

/** Imperative screen and messaging requests can go directly to the phone executor. */
internal object PhoneTaskRouting {
    private val prefix = Regex("^(?:(?:请|帮我|替我|麻烦|现在|先|直接|给我)[，,、：:\\s]*)+")
    private val readScreen = Regex("^(?:读|读取|查看|看看|看一下|看下)(?:一下)?(?:当前|这个|手机的?)?(?:屏幕|界面|页面)")
    private val sendMessage = Regex(
        "^(?:(?:用|通过|在)(?:微信|QQ|短信|钉钉|飞书|Telegram|WhatsApp)[里中]?[，,：:\\s]*)?" +
            "(?:(?:给|向)[^\\n，,。；;：:]{1,40})?" +
            "(?:发送|发)(?:一下|一条|一则|个)?(?:微信|短信|消息|私信|留言)",
        RegexOption.IGNORE_CASE,
    )
    private val formOnly = Regex("^(?:在|往|向)?(?:当前|这个|该)?(?:输入框|编辑框|草稿|文本框)")
    private val informational = Regex(
        "[吗嘛呢][？?]?$|(?:能做什么|怎么做|怎么用|如何操作|的(?:步骤|功能|例子)(?:是什么)?)[？?。]?$",
    )
    private val messageContent = Regex("^[：:「『“]|^(?:说|问|告诉他|告诉她|内容(?:是|为)?)")

    fun isExplicitPhoneTask(text: String): Boolean {
        val instruction = text.trim().replaceFirst(prefix, "")
        if (formOnly.containsMatchIn(instruction)) return false
        val send = sendMessage.find(instruction)
        if (send != null && messageContent.containsMatchIn(instruction.substring(send.range.last + 1).trimStart())) {
            return true
        }
        if (informational.containsMatchIn(instruction)) return false
        return readScreen.containsMatchIn(instruction) || send != null
    }
}
