package com.pocket.ridenavi.parser

import com.pocket.ridenavi.model.NavPayload
import com.pocket.ridenavi.model.TurnType

object AmapNotificationParser {

    private val DIST_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*(公里|千米|km|米|m)", RegexOption.IGNORE_CASE)
    private val REMAIN_HINT_REGEX = Regex("剩余|分钟|小时|预计|到达时间")
    private val ROAD_HINT_REGEX = Regex("进入|沿|路|街|道|桥|巷|口|大道|环线|辅路|天桥|通道")
    private val PROMO_BLOCKLIST = listOf("优惠券", "立减", "打车券", "签到", "红包", "活动", "扫街榜")

    /**
     * 解析高德地图通知栏提取的文本行，输出标准化的 NavPayload。
     * 返回 null 表示非导航通知（如营销推送、打车广告等）。
     */
    fun parse(lines: List<String>): NavPayload? {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return null

        val joined = cleaned.joinToString(" ")
        if (PROMO_BLOCKLIST.any { joined.contains(it) }) return null

        val turn = detectTurn(joined)
        val distInfo = extractPrimaryDistance(cleaned)

        // 既没有转向/导航状态关键词，也没有距离信息，则忽略
        if (turn == TurnType.UNKNOWN && distInfo == null) return null

        val remainLine = cleaned.firstOrNull { REMAIN_HINT_REGEX.containsMatchIn(it) }.orEmpty()
        val roadLine = extractRoadName(cleaned, remainLine)

        return NavPayload(
            state = 1,
            turn = turn,
            dist = distInfo?.first ?: if (turn == TurnType.DEST) "到达" else "--",
            distM = distInfo?.second ?: -1,
            road = roadLine.take(24),
            remain = remainLine.take(26)
        )
    }

    private fun extractPrimaryDistance(lines: List<String>): Pair<String, Int>? {
        val ordered = lines.sortedBy { if (REMAIN_HINT_REGEX.containsMatchIn(it)) 1 else 0 }
        for (line in ordered) {
            val match = DIST_REGEX.find(line) ?: continue
            val rawNum = match.groupValues[1]
            val value = rawNum.toDoubleOrNull() ?: continue
            val unit = match.groupValues[2].lowercase()
            val isKm = unit == "公里" || unit == "千米" || unit == "km"
            val meters = if (isKm) (value * 1000).toInt() else value.toInt()
            val formatted = if (isKm) "${rawNum}公里" else "${meters}米"
            return formatted to meters
        }
        return null
    }

    private fun extractRoadName(lines: List<String>, remainLine: String): String {
        val candidates = lines.filter { it != remainLine }
        val roadMatch = candidates.firstOrNull { ROAD_HINT_REGEX.containsMatchIn(it) }
        if (roadMatch != null) return roadMatch

        return candidates.firstOrNull { line ->
            !DIST_REGEX.matches(line) && line.length >= 2
        }.orEmpty()
    }

    private fun detectTurn(text: String): TurnType {
        return when {
            text.contains("偏航") || text.contains("重新规划") -> TurnType.REROUTE
            text.contains("环岛") -> TurnType.ROUNDABOUT
            text.contains("掉头") || text.contains("调头") -> TurnType.UTURN
            text.contains("左前方") || text.contains("稍向左") || text.contains("靠左") || text.contains("向左前方") -> TurnType.SLIGHT_LEFT
            text.contains("右前方") || text.contains("稍向右") || text.contains("靠右") || text.contains("向右前方") -> TurnType.SLIGHT_RIGHT
            text.contains("左转") || text.contains("向左") -> TurnType.LEFT
            text.contains("右转") || text.contains("向右") -> TurnType.RIGHT
            text.contains("到达目的地") || text.contains("到达终点") || text.contains("已到达") -> TurnType.DEST
            text.contains("直行") || text.contains("继续沿") || text.contains("前方") || text.contains("骑行") -> TurnType.STRAIGHT
            else -> TurnType.UNKNOWN
        }
    }
}
