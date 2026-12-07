package com.friday.app

import android.content.Context
import android.content.Intent

data class AppEntry(val label: String, val packageName: String)

/**
 * फोन में इंस्टॉल हर ऐप को नाम से खोलता है (YouTube, WhatsApp, Camera...)।
 * ऐप की लिस्ट फोन से ही उठाई जाती है, इसलिए बाद में नया ऐप डालने पर भी वो खुल जाएगा।
 * हिंदी/बंगाली नाम (जैसे "यूट्यूब", "ইউটিউব") नीचे aliases में हैं, और ज़रूरत हो तो जोड़ सकते हैं।
 */
class AppLauncher(private val context: Context) {

    companion object {
        private val openWords = listOf(
            "open", "launch",
            "ओपन", "खोलो", "खोलिए", "खोलें", "खोल", "लॉन्च", "उघडा", "उघड",
            "ওপেন", "খোলো", "খুলো", "খুলুন", "খুল", "খোল", "লঞ্চ"
        )

        private val fillerWords = listOf(
            "please", "app", "application", "ऐप", "एप", "अप्प", "करो", "कर दो", "करें", "कीजिए",
            "करा", "দাও", "করো", "কর", "অ্যাপ", "একটু", "जरा", "ज़रा", "my", "the"
        )

        // अंग्रेज़ी नाम (ऐप के लेबल में जो शब्द हो) -> बोले जाने वाले दूसरे नाम
        private val aliases: List<Pair<String, List<String>>> = listOf(
            "youtube" to listOf("यूट्यूब", "युट्यूब", "युटुब", "यूटयूब", "यू ट्यूब", "ইউটিউব", "ইউটুব", "you tube"),
            "whatsapp" to listOf("व्हाट्सएप", "व्हाट्सऐप", "वॉट्सऐप", "वाट्सएप", "व्हाट्स एप", "হোয়াটসঅ্যাপ", "হোয়াটসএপ", "whats app"),
            "instagram" to listOf("इंस्टाग्राम", "इन्स्टाग्राम", "इंस्टा", "ইনস্টাগ্রাম", "ইন্সটাগ্রাম", "insta"),
            "facebook" to listOf("फेसबुक", "फेसबूक", "ফেসবুক", "ফেইসবুক"),
            "chrome" to listOf("क्रोम", "ক্রোম"),
            "camera" to listOf("कैमरा", "ক্যামেরা"),
            "calculator" to listOf("कैलकुलेटर", "कैल्कुलेटर", "ক্যালকুলেটর"),
            "calendar" to listOf("कैलेंडर", "ক্যালেন্ডার"),
            "settings" to listOf("सेटिंग्स", "सेटिंग", "সেটিংস", "সেটিং"),
            "telegram" to listOf("टेलीग्राम", "টেলিগ্রাম"),
            "gmail" to listOf("जीमेल", "জিমেইল", "জিমেল"),
            "maps" to listOf("मैप्स", "मैप", "ম্যাপ", "ম্যাপস"),
            "photos" to listOf("फोटोज", "फोटो", "ফটো", "ফটোস"),
            "play store" to listOf("प्ले स्टोर", "प्लेस्टोर", "প্লে স্টোর", "প্লেস্টোর"),
            "phone" to listOf("फोन", "डायलर", "ফোন"),
            "contacts" to listOf("कॉन्टैक्ट्स", "कांटेक्ट", "कॉन्टैक्ट", "কন্টাক্ট", "কন্টাক্টস"),
            "clock" to listOf("घड़ी", "क्लॉक", "ক্লক", "ঘড়ি"),
            "messages" to listOf("मैसेज", "मैसेजेस", "মেসেজ"),
            "notes" to listOf("नोट्स", "नोट", "নোটস", "নোট"),
            "weather" to listOf("मौसम", "वेदर", "আবহাওয়া", "ওয়েদার"),
            "discord" to listOf("डिस्कॉर्ड", "डिसकॉर्ड", "ডিসকর্ড"),
            "minecraft" to listOf("माइनक्राफ्ट", "मिनीक्राफ्ट", "মাইনক্রাফট", "মাইনক্র্যাফট"),
            "capcut" to listOf("कैपकट", "कैप कट", "ক্যাপকাট"),
            "termux" to listOf("टर्मक्स", "टर्मक्सू", "টার্মাক্স"),
            "free fire" to listOf("फ्री फायर", "फ्रीफायर", "ফ্রি ফায়ার", "ফ্রিফায়ার"),
            "fire x" to listOf("फायर एक्स", "ফায়ার এক্স"),
            "flipaclip" to listOf("फ्लिपाक्लिप", "ফ্লিপাক্লিপ"),
            "subway" to listOf("सबवे सर्फ", "सबवे", "সাবওয়ে সার্ফ", "সাবওয়ে"),
            "tradingview" to listOf("ट्रेडिंग व्यू", "ट्रेडिंगव्यू", "ট্রেডিং ভিউ"),
            "google" to listOf("गूगल", "गुगल", "গুগল"),
            "meet" to listOf("मीट", "মিট"),
            "file manager" to listOf("फाइल मैनेजर", "फ़ाइल मैनेजर", "ফাইল ম্যানেজার"),
            "recorder" to listOf("रिकॉर्डर", "রেকর্ডার"),
            "compass" to listOf("कंपास", "कम्पास", "কম্পাস"),
            "netmirror" to listOf("नेटमिरर", "নেটমিরর"),
            "zarchiver" to listOf("ज़ेडआर्काइवर", "जेड आर्काइवर", "জেডআর্কাইভার"),
            "themes" to listOf("थीम्स", "थीम", "থিমস"),
            "video" to listOf("वीडियो", "ভিডিও"),
            "vivo store" to listOf("विवो स्टोर", "ভিভো স্টোর"),
            "vivo cloud" to listOf("विवो क्लाउड", "ভিভো ক্লাউড"),
            "browser" to listOf("ब्राउज़र", "ब्राउजर", "ব্রাউজার"),
            "supabase" to listOf("सुपाबेस", "সুপাবেস"),
            "shizuku" to listOf("शिज़ुकु", "शिजुकु", "শিজুকু"),
            "aadhaar" to listOf("आधार", "আধার"),
            "chess" to listOf("शतरंज", "चेस", "চেস"),
            "auto clicker" to listOf("ऑटो क्लिकर", "অটো ক্লিকার"),
            "easyshare" to listOf("ईज़ी शेयर", "ईजी शेयर", "ইজি শেয়ার")
        )
    }

    fun normalize(text: String): String =
        text.lowercase().replace(Regex("[,.!?।\\-_']"), " ").replace(Regex("\\s+"), " ").trim()

    private fun squash(s: String) = s.replace(" ", "")

    fun isOpenIntent(text: String): Boolean {
        val t = normalize(text)
        return openWords.any { t.contains(it) }
    }

    fun listApps(): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
    }

    /** बोले गए टेक्स्ट से ऐप ढूँढता है। "खोलो/open" जैसा शब्द न हो तो null लौटाता है। */
    fun findApp(spoken: String): AppEntry? {
        val text = normalize(spoken)
        if (!openWords.any { text.contains(it) }) return null

        val named = listApps().map { app ->
            val label = normalize(app.label)
            val names = mutableSetOf(label)
            aliases.forEach { (key, list) ->
                if (label.contains(key)) {
                    names.add(normalize(key))
                    names.addAll(list.map { normalize(it) })
                }
            }
            app to names.filter { it.isNotEmpty() }
        }

        // 1) पूरा नाम बोले गए वाक्य में मिल जाए (सबसे लंबा नाम जीतता है)
        val flat = squash(text)
        var best: AppEntry? = null
        var bestLen = 0
        for ((app, names) in named) {
            for (n in names) {
                val s = squash(n)
                if (s.length >= 2 && flat.contains(s) && s.length > bestLen) {
                    best = app
                    bestLen = s.length
                }
            }
        }
        if (best != null) return best

        // 2) थोड़ी गलत सुनाई दी हो तो मिलते-जुलते नाम से
        var query = text
        (openWords + fillerWords).sortedByDescending { it.length }.forEach { query = query.replace(it, " ") }
        query = squash(query.replace(Regex("\\s+"), " ").trim())
        if (query.length < 3) return null

        var bestApp: AppEntry? = null
        var bestDist = Int.MAX_VALUE
        for ((app, names) in named) {
            for (n in names) {
                val s = squash(n)
                if (s.length < 3) continue
                val d = levenshtein(query, s)
                if (d <= maxOf(1, s.length / 4) && d < bestDist) {
                    bestApp = app
                    bestDist = d
                }
            }
        }
        return bestApp
    }

    fun launch(app: AppEntry): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }
}
