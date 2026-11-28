package com.example.tftoverlay

data class Comp(val name: String, val champs: List<String>, val tier: String)

// Nguồn: OP.GG, Set 18 (Enchanted Wilds), patch 18.7, ngày 27/11/2026.
// Hạng: S = hạng TB <= 4.05, A = <= 4.30, B = còn lại (tự quy đổi từ hạng trung bình).
// Set 19 (Prismatic Tour) ra mắt ngày 1-2/12/2026, danh sách này sẽ lỗi thời từ lúc đó.
var COMPS: List<Comp> = listOf(
    Comp("Eclipse Aphelios (lên 8)", listOf("Aphelios", "Sejuani", "Alune", "Diana", "Kayle", "Leona", "Sentinel", "Lillia", "Amumu"), "S"),
    Comp("Rapidfire Mama Beak (reroll 7)", listOf("Mama Beak", "Hecarim", "Krug", "Sentinel", "Aphelios", "Zyra", "Alistar", "Xayah"), "S"),
    Comp("Vệ Quân Alune/Elder Dragon (lên 9)", listOf("Alune", "Elder Dragon", "Morgana", "Sentinel", "Taric", "Diana", "Cassiopeia", "Elise"), "S"),
    Comp("Juggernaut Zyra/Sivir (lên 8)", listOf("Zyra", "Sivir", "Amumu", "Maokai", "Ashe", "Vi", "Scuttlecrab", "Sejuani", "Yorick"), "A"),
    Comp("Juggernaut Ashe (lên 9)", listOf("Ashe", "Sivir", "Maokai", "Kennen", "Amumu", "Vi", "Rakan", "Ivern", "Taric"), "A"),
    Comp("Đao Phủ Azir (reroll 7)", listOf("Azir", "Rammus", "Zyra", "Soraka", "Fiddlesticks", "Teemo", "Veigar"), "A"),
    Comp("Thần Rừng Draven (lên 9)", listOf("Draven", "Ezreal", "Maokai", "Ivern", "Kennen", "Taric", "Amumu", "Alistar", "Gnar"), "A"),
    Comp("Thích Nghi Master Yi (reroll 7)", listOf("Master Yi", "Vi", "Nidalee", "Rengar", "Kog'Maw", "Sett", "Krug", "Yorick"), "A"),
    Comp("Vệ Quân Alune (lên 9)", listOf("Alune", "Morgana", "Sentinel", "Fiddlesticks", "Taric", "Ivern", "Lillia", "Diana", "Rakan"), "A"),
    Comp("Quái Thú Hư Không Brambleback (lên 8)", listOf("Brambleback", "Krug", "Elder Dragon", "Taric", "Sentinel", "Murkwolf", "Pebbles", "Gnar", "Scuttlecrab"), "A"),
    Comp("Linh Thú Teemo (reroll 6)", listOf("Teemo", "Alistar", "LeBlanc", "Kobuko", "Veigar", "Sentinel", "Morgana", "Hecarim"), "A"),
    Comp("Rapidfire Kayle (reroll 6)", listOf("Kayle", "Sejuani", "Aphelios", "Shen", "Leona", "Varus", "Diana", "Amumu"), "B"),
    Comp("Gai Đen Warwick (reroll 6)", listOf("Warwick", "Murkwolf", "Malphite", "Brambleback", "Diana", "Krug", "Azir", "Rek'Sai"), "B"),
    Comp("Hỏa Draven (lên 9)", listOf("Draven", "Elder Dragon", "Maokai", "Ivern", "Kennen", "Taric", "Sentinel", "Amumu"), "B"),
    Comp("Thần Rừng Aphelios (lên 8)", listOf("Aphelios", "Lillia", "Ezreal", "Hecarim", "LeBlanc", "Alistar", "Ornn", "Xayah", "Gnar"), "B"),
)

private val TIER = mapOf("S" to 20, "A" to 14, "B" to 8, "C" to 4)

fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

enum class Style { FAST, REROLL }
data class Plan(val style: Style, val level: Int)

fun planOf(c: Comp): Plan {
    val lvl = Regex("(\\d)\\)").find(c.name)?.groupValues?.get(1)?.toInt() ?: 8
    return Plan(if (c.name.contains("reroll")) Style.REROLL else Style.FAST, lvl)
}

private fun weight(k: String, bought: Set<String>, seen: Map<String, Int>): Double =
    if (k in bought) 1.0 else minOf(seen[k] ?: 0, 3) * 0.12

fun rank(bought: Set<String>, seen: Map<String, Int>, stage: Int): List<Pair<Comp, Int>> =
    COMPS.map { c ->
        val sum = c.champs.sumOf { weight(norm(it), bought, seen) }
        val s = sum / c.champs.size * (if (stage >= 4) 75 else 60) + (TIER[c.tier] ?: 0)
        c to s.toInt()
    }.sortedByDescending { it.second }

fun matchShop(ocrText: String): List<String> {
    val t = norm(ocrText)
    return COMPS.flatMap { it.champs }.distinct().filter { t.contains(norm(it)) }
}

// Nạp đội hình từ JSON: mảng [...] hoặc {"set": "...", "comps": [...]}
fun parseComps(json: String): List<Comp>? = try {
    val t = json.trim()
    val arr = if (t.startsWith("[")) org.json.JSONArray(t) else org.json.JSONObject(t).getJSONArray("comps")
    val out = (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val cs = o.getJSONArray("champs")
        Comp(o.getString("name"), (0 until cs.length()).map { cs.getString(it) }, o.optString("tier", "B"))
    }
    if (out.size >= 2 && out.all { it.champs.size >= 2 }) out else null
} catch (e: Exception) { null }
