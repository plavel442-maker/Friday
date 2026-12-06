package com.friday.app

enum class Command { TORCH_ON, TORCH_OFF, NONE }

/**
 * बोले गए टेक्स्ट से वेक वर्ड और कमांड पहचानता है।
 * हिंदी, अंग्रेज़ी, बंगाली और मराठी के शब्द शामिल हैं।
 * नया कमांड जोड़ना हो तो नीचे की लिस्ट में शब्द जोड़ दें।
 */
object CommandParser {

    private val wakeWords = listOf(
        "friday", "fraiday", "फ्राइडे", "फ्रायडे", "फ्राईडे", "फ्राइडै", "ফ্রাইডে", "ফ্রাইডে"
    )

    // टॉर्च / फ्लैशलाइट के नाम
    private val torchWords = listOf(
        "torch", "tourch", "flashlight", "flash light", "flash", "light",
        "टॉर्च", "टार्च", "टोर्च", "टॉर्च", "लाइट", "लाईट", "फ्लैश", "फ्लॅश", "बत्ती",
        "টর্চ", "লাইট", "ফ্ল্যাশ", "ফ্ল্যাশলাইট", "আলো"
    )

    // बंद करने वाले शब्द (पहले इन्हें जाँचते हैं)
    private val offWords = listOf(
        "off", "band", "close", "stop",
        "ऑफ", "बंद", "बन्द", "बुझा", "बंध",
        "অফ", "বন্ধ", "নিভাও", "নেভাও", "নিভিয়ে"
    )

    // चालू करने वाले शब्द
    private val onWords = listOf(
        "on", "start", "chalu", "shuru",
        "ऑन", "अन", "चालू", "सुरू", "शुरू", "जला", "चला",
        "অন", "চালু", "জ্বালা", "জ্বালাও", "চালাও", "শুরু"
    )

    fun normalize(text: String): String =
        text.lowercase().replace(Regex("[,.!?।]"), " ").replace(Regex("\\s+"), " ").trim()

    fun isWakeUp(text: String): Boolean {
        val t = normalize(text)
        return wakeWords.any { t.contains(it) }
    }

    fun parse(text: String): Command {
        val t = normalize(text)
        if (t.isEmpty()) return Command.NONE
        if (torchWords.none { t.contains(it) }) return Command.NONE

        val tokens = t.split(" ")
        if (offWords.any { w -> matches(t, tokens, w) }) return Command.TORCH_OFF
        if (onWords.any { w -> matches(t, tokens, w) }) return Command.TORCH_ON
        return Command.NONE
    }

    // छोटे अंग्रेज़ी शब्द (on, off) पूरे शब्द की तरह मिलने चाहिए, बाकी substring चलेगा
    private fun matches(text: String, tokens: List<String>, word: String): Boolean {
        val isShortLatin = word.all { it in 'a'..'z' } && word.length <= 5
        return if (isShortLatin) tokens.contains(word) else text.contains(word)
    }
}
