package com.example.tftoverlay

data class Step(val s: Int, val r: Int, val text: String)

// Nguyên tắc chung của TFT, mốc vòng chỉ mang tính tham khảo (thường).
val STEPS = listOf(
    Step(1, 1, "Đấu quái, nhặt đồ rơi. Mua tướng rẻ để ghép lên 2 sao. Ở vòng chọn chung, ưu tiên thành phần trang bị dùng được cho nhiều tướng."),
    Step(2, 1, "Bắt đầu đấu người. Nếu có lượt chọn lõi nâng cấp: ưu tiên lõi kinh tế hoặc lõi hợp tướng đang có. Chưa cần chốt đội hình."),
    Step(2, 2, "Lên lãi: giữ vàng lên 10, rồi 20, 30... mỗi 10 vàng cho thêm 1 vàng lãi cuối vòng (tối đa 5). Chỉ mua tướng đôi hoặc tướng hợp nhiều đội hình."),
    Step(2, 4, "Vòng chọn chung: lấy trang bị hợp carry của bạn. Chuỗi thắng hoặc thua cũng cho thêm vàng, đừng phá chuỗi chỉ vì 1 trận."),
    Step(2, 5, "Chuẩn bị lên cấp 5 khi đủ vàng mà vẫn giữ được lãi. Gom tướng cho hướng bạn đang nghiêng tới."),
    Step(3, 1, "Giữ khoảng 30-50 vàng. Ghép trang bị hoàn chỉnh cho MỘT carry, đừng chia đều. Mất máu nhanh thì bắt đầu roll để mạnh lên."),
    Step(3, 2, "Thường có lõi nâng cấp thứ 2 và lên cấp 6. Thu hẹp còn 1-2 hướng dựa trên lõi, trang bị và tướng đang có."),
    Step(3, 4, "Vòng chọn chung: ưu tiên trang bị cho carry chính."),
    Step(3, 5, "Chuẩn bị lên cấp 7 ở vòng 4-1. Nếu máu thấp thì lên sớm hơn và roll để giữ mạng."),
    Step(4, 1, "Chốt đội hình chính. Lên cấp 7. Thay dần tướng yếu bằng tướng 3-4 tiền của đội hình."),
    Step(4, 2, "Thường có lõi nâng cấp thứ 3: chọn lõi tăng sức mạnh cho carry hoặc đội hình. Xem đối thủ vòng sau để chỉnh vị trí."),
    Step(4, 5, "Đến lúc lên cấp 8 (nếu theo hướng lên 8 hoặc 9). Sau đó roll, nhưng giữ lại khoảng 20-30 vàng để tìm tướng 4 tiền, và nâng carry lên 2 sao."),
    Step(5, 1, "Tối ưu đội hình: trang bị đúng carry, carry đứng góc xa đối thủ, tướng đỡ đòn đứng hàng đầu. Lên 9 nếu máu ổn."),
    Step(5, 5, "Đang trong top 4 thì có thể lên cấp 9. Dồn vàng để nâng chất lượng đội hình, không giữ tiền nữa."),
    Step(6, 1, "Giai đoạn cuối: dùng hết vàng để nâng sức mạnh, quan sát đối thủ còn lại để xếp vị trí."),
)

fun stepNow(s: Int, r: Int): Step? = STEPS.lastOrNull { it.s * 10 + it.r <= s * 10 + r }
fun stepNext(s: Int, r: Int): Step? = STEPS.firstOrNull { it.s * 10 + it.r > s * 10 + r }

fun planTip(p: Plan): String = when {
    p.style == Style.REROLL ->
        "Kế hoạch reroll cấp ${p.level}: giữ cấp ${p.level}, tích khoảng 50 vàng rồi roll khi có tướng chính, mục tiêu 2-3 sao cho carry."
    p.level >= 9 ->
        "Kế hoạch lên 9: giữ lãi lâu, chấp nhận thua nhẹ giữa ván, lên 8 rồi lên 9 khoảng vòng 5-1 đến 5-5."
    else ->
        "Kế hoạch lên 8: lên 8 khoảng vòng 4-2 đến 4-5, rồi roll tìm tướng 4 tiền cho carry."
}

const val GENERAL = "Máu dưới khoảng 40: ưu tiên roll để giữ mạng, không giữ lãi nữa."

fun expectedLevel(stage: Int, round: Int, plan: Plan?): Int {
    val k = stage * 10 + round
    val base = when {
        k < 25 -> 4
        k < 32 -> 5
        k < 41 -> 6
        k < 45 -> 7
        k < 55 -> 8
        else -> if ((plan?.level ?: 8) >= 9) 9 else 8
    }
    return if (plan?.style == Style.REROLL) minOf(base, plan.level) else base
}

// Lời khuyên dựa trên số liệu thật đọc được từ màn hình (gold, cấp, máu); -1 là chưa đọc được
fun liveTips(stage: Int, round: Int, gold: Int, level: Int, hp: Int, plan: Plan?): List<String> {
    val t = mutableListOf<String>()
    if (hp in 1..100) {
        when {
            hp <= 30 -> t.add("Máu rất thấp ($hp): dùng vàng để mạnh lên ngay (roll hoặc lên cấp), đừng giữ lãi.")
            hp <= 50 -> t.add("Máu thấp ($hp): hạn chế giữ lãi quá mức, ưu tiên ổn định bàn cờ.")
            hp >= 70 && stage <= 3 -> t.add("Máu tốt ($hp): có thể giữ lãi.")
        }
    }
    if (gold >= 0 && stage >= 2) {
        val interest = minOf(gold / 10, 5)
        if (gold < 50) {
            val need = (gold / 10 + 1) * 10 - gold
            t.add("Vàng $gold (lãi +$interest): thêm $need vàng nữa thì lên mốc lãi kế tiếp.")
        } else {
            t.add("Vàng $gold: đã đủ lãi tối đa, từ đây nên tiêu bớt để mạnh lên.")
        }
    }
    if (level in 1..10) {
        val exp = expectedLevel(stage, round, plan)
        if (level < exp) t.add("Cấp $level thấp hơn mốc thường ($exp) ở vòng này, cân nhắc lên cấp nếu đủ vàng.")
    }
    return t
}
