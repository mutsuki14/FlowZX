package com.flowzx.android.data

/** 从节点名称识别地区。英文代码必须是独立单词，否则 "Node" 会被认成德国、"Russia" 会被认成美国。 */
object RegionDetector {
    private class Region(val code: String, words: String, val keywords: List<String>) {
        val pattern = Regex("(?<![A-Z])($words)(?![A-Z])")
    }

    private val REGIONS = listOf(
        Region("HK", "HK|HKG|HONG ?KONG", listOf("香港")),
        Region("TW", "TW|TWN|TAIWAN|TAIPEI", listOf("台湾", "台灣", "台北", "新北")),
        Region("JP", "JP|JPN|JAPAN|TOKYO|OSAKA", listOf("日本", "东京", "東京", "大阪")),
        Region("SG", "SG|SGP|SINGAPORE", listOf("新加坡", "狮城", "獅城")),
        Region("KR", "KR|KOR|KOREA|SEOUL", listOf("韩国", "韓國", "首尔", "首爾")),
        Region(
            "US", "US|USA|UNITED STATES|AMERICA|LOS ANGELES|SAN JOSE|SAN FRANCISCO|SEATTLE|DALLAS|NEW YORK|CHICAGO|MIAMI",
            listOf("美国", "美國", "洛杉矶", "圣何塞", "硅谷", "西雅图", "纽约")
        ),
        Region("GB", "UK|GB|GBR|LONDON|UNITED KINGDOM|ENGLAND", listOf("英国", "英國", "伦敦")),
        Region("DE", "DE|DEU|GERMANY|FRANKFURT", listOf("德国", "德國", "法兰克福")),
        Region("FR", "FR|FRA|FRANCE|PARIS", listOf("法国", "法國", "巴黎")),
        Region("NL", "NL|NLD|NETHERLANDS|AMSTERDAM", listOf("荷兰", "荷蘭", "阿姆斯特丹")),
        Region("CA", "CA|CAN|CANADA|TORONTO|VANCOUVER|MONTREAL", listOf("加拿大", "多伦多")),
        Region("AU", "AU|AUS|AUSTRALIA|SYDNEY|MELBOURNE", listOf("澳大利亚", "澳洲", "悉尼")),
        Region("RU", "RU|RUS|RUSSIA|MOSCOW", listOf("俄罗斯", "俄羅斯", "莫斯科")),
        Region("TR", "TR|TUR|TURKEY|TURKIYE|ISTANBUL", listOf("土耳其")),
        Region("ID", "IDN|INDONESIA|JAKARTA", listOf("印度尼西亚", "印尼")),
        Region("IN", "IND|INDIA|MUMBAI", listOf("印度")),
        Region("VN", "VN|VNM|VIETNAM", listOf("越南")),
        Region("TH", "TH|THA|THAILAND|BANGKOK", listOf("泰国", "泰國")),
        Region("MY", "MY|MYS|MALAYSIA", listOf("马来西亚", "馬來西亞")),
        Region("PH", "PH|PHL|PHILIPPINES", listOf("菲律宾", "菲律賓")),
        Region("CH", "CHE|SWITZERLAND|ZURICH", listOf("瑞士")),
        Region("AE", "UAE|DUBAI", listOf("阿联酋", "迪拜")),
        Region("BR", "BR|BRA|BRAZIL", listOf("巴西"))
    )

    /** 两位地区代码；认不出返回 null。节点名自带的国旗最可信，优先采用。 */
    fun code(name: String): String? {
        flagCode(name)?.let { return it }
        val upper = name.uppercase()
        return REGIONS.firstOrNull { r -> r.keywords.any { it in name } || r.pattern.containsMatchIn(upper) }?.code
    }

    private fun flagCode(name: String): String? {
        val points = name.codePoints().toArray()
        for (i in 0 until points.size - 1) {
            val a = points[i] - 0x1F1E6
            val b = points[i + 1] - 0x1F1E6
            if (a in 0..25 && b in 0..25) return "${'A' + a}${'A' + b}"
        }
        return null
    }

    fun badge(name: String): String? = code(name)?.let { code ->
        val flag = code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
        "$flag ${if (code == "GB") "UK" else code}"
    }
}
