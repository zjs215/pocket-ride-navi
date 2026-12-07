package com.pocket.ridenavi.parser

import com.pocket.ridenavi.model.TurnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AmapNotificationParserTest {

    @Test
    fun parseCyclingLeftTurn() {
        val res = AmapNotificationParser.parse(
            listOf("120米 后左转", "进入中关村大街", "剩余3.2公里 14分钟")
        )
        assertNotNull(res)
        assertEquals(TurnType.LEFT, res!!.turn)
        assertEquals("120米", res.dist)
        assertEquals(120, res.distM)
        assertEquals("进入中关村大街", res.road)
        assertEquals("剩余3.2公里 14分钟", res.remain)
    }

    @Test
    fun parseKmDistanceSlightRight() {
        val res = AmapNotificationParser.parse(
            listOf("1.5公里 后右前方行驶", "沿北四环西路", "剩余8.1公里 32分钟")
        )
        assertNotNull(res)
        assertEquals(TurnType.SLIGHT_RIGHT, res!!.turn)
        assertEquals(1500, res.distM)
    }

    @Test
    fun parseRerouteAndRoundabout() {
        val reroute = AmapNotificationParser.parse(listOf("您已偏航，正在重新规划路线"))
        assertNotNull(reroute)
        assertEquals(TurnType.REROUTE, reroute!!.turn)

        val rb = AmapNotificationParser.parse(listOf("80米 进入环岛", "剩余1.1公里 5分钟"))
        assertNotNull(rb)
        assertEquals(TurnType.ROUNDABOUT, rb!!.turn)
        assertEquals(80, rb.distM)
    }

    @Test
    fun ignoreNonNavigationPromo() {
        val res = AmapNotificationParser.parse(listOf("高德打车优惠券", "立减10元"))
        assertNull(res)
    }
}
