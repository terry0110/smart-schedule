package com.terry.smartschedule

import com.terry.smartschedule.data.Event
import com.terry.smartschedule.notify.TextFilter
import com.terry.smartschedule.parse.DateTimeParser
import com.terry.smartschedule.parse.Revise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 匹配机制全量复查（2026-12-17 第二轮）。
 *
 * 覆盖这一轮读源码 + 复现验证出的六类问题：
 * 1. 时段词取全文第一个 → 前面出现别的「下午/晚上」就把时间改错 12 小时；
 * 2. 普通通知里的「提前入场/提前到教室/不能取消」被改期分支吞掉或误判取消；
 * 3. 「不用改到后天」这类否定句被当成改期；
 * 4. 没写「原定」的改期（「明天下午3点的会改到4点」）只抽出钟点被漏掉；
 * 5. 无锚点取消按单字重合认领 →「我取消了」误伤「取快递」；
 * 6. 数量/时长（2.5小时、3-5个）被当日期；「明天见」「明天来不了了」被当日程。
 */
class MatchingAuditTest {

    private val now = LocalDateTime.of(2026, 12, 17, 10, 0)

    private fun parse(text: String) = DateTimeParser.parse(text, now)

    private fun ev(id: Long, title: String, day: Int, hour: Int) = Event(
        id = id,
        title = title,
        startAt = LocalDateTime.of(2026, 12, day, hour, 0)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        hasTime = true
    )

    // ---------- 1. 时段词必须就近 ----------

    @Test
    fun `前面的下午不会污染后面的上午`() {
        val r = parse("下午有讲座，明天上午9点开会")
        assertNotNull(r)
        assertEquals(9, r!!.start.hour)
        assertEquals(0, r.start.minute)
    }

    @Test
    fun `明早的 晚会 不会被当成晚上`() {
        val r = parse("明早7点在晚会排练室集合")
        assertNotNull(r)
        assertEquals(7, r!!.start.hour)
    }

    @Test
    fun `紧邻时间前的晚上仍然是晚上`() {
        assertEquals(20, parse("明天晚上8点开会")!!.start.hour)
        assertEquals(15, parse("明天下午3点开会")!!.start.hour)
        assertEquals(7, parse("明天早上7点集合")!!.start.hour)
    }

    // ---------- 2. 普通通知不能进改期分支 ----------

    @Test
    fun `提前入场 提前报名 提前到教室 都不是改期`() {
        val cases = listOf(
            "明天下午2点在A101开会，请提前入场",
            "请提前报名，明天下午3点在A101开会",
            "明天下午3点开会，请提前到教室",
            "明天下午3点开会，请提前到场"
        )
        for (text in cases) {
            val v = Revise.detect(text, now)
            assertTrue("不该判成改期：$text 实际 $v", v is Revise.Verdict.None)
            val r = parse(text)
            assertNotNull("普通通知必须还能解析：$text", r)
        }
    }

    @Test
    fun `不能取消 没有取消 不算取消`() {
        val text = "明天下午3点开会，不能取消报名"
        assertTrue(Revise.detect(text, now) is Revise.Verdict.None)
        val r = parse(text)
        assertNotNull("不能因为出现「取消」二字就把整条日程丢掉", r)
        assertEquals(15, r!!.start.hour)
        assertTrue(Revise.detect("会议没有取消", now) is Revise.Verdict.None)
        assertTrue(parse("明天下午3点开会，请勿取消") != null)
    }

    // ---------- 3. 否定句不是改期指令 ----------

    @Test
    fun `不用改到 不是改期`() {
        assertTrue(Revise.detect("原定明天的会取消了，不用改到后天", now) is Revise.Verdict.Cancel)
        assertTrue(Revise.detect("不要推迟到后天", now) is Revise.Verdict.None)
        assertTrue(Revise.detect("不用提前到3点", now) is Revise.Verdict.None)
    }

    // ---------- 4. 没写「原定」的改期也要认旧时间 ----------

    @Test
    fun `明天下午3点的会改到4点 旧时间取动词前的小句`() {
        val v = Revise.detect("明天下午3点的会改到4点", now)
        assertTrue("应该判成改期，实际 $v", v is Revise.Verdict.Move)
        v as Revise.Verdict.Move
        assertEquals(LocalDateTime.of(2026, 12, 18, 15, 0), dt(v.oldStartAt!!))
        assertEquals(LocalDateTime.of(2026, 12, 18, 16, 0), dt(v.newStartAt))
    }

    @Test
    fun `前面几个原定 取离动词最近的那个`() {
        val v = Revise.detect("原来不知道，原定明天下午四点的会改到上午十点", now)
        assertTrue(v is Revise.Verdict.Move)
        v as Revise.Verdict.Move
        assertEquals(LocalDateTime.of(2026, 12, 18, 16, 0), dt(v.oldStartAt!!))
        assertEquals(LocalDateTime.of(2026, 12, 18, 10, 0), dt(v.newStartAt))
    }

    // ---------- 5. 无锚点取消不能按单字认领 ----------

    @Test
    fun `我取消了 不会因为一个取字命中取快递`() {
        val kuaidi = ev(1, "取快递", 18, 19)
        assertNull(Revise.pickByContent(listOf(kuaidi), "我取消了", minOverlap = 1))
        // 有锚点、时间窗只在那半小时里时，still 可以按标题里同一个字定位
        assertNotNull(Revise.pick(listOf(kuaidi), "原定明天晚上七点的快递取了"))
    }

    @Test
    fun `会议取消了 能匹配同词的部门会议 但不匹配无关日程`() {
        val meeting = ev(1, "部门会议", 18, 15)
        val kuaidi = ev(2, "取快递", 18, 19)
        assertEquals(meeting, Revise.pickByContent(listOf(meeting, kuaidi), "会议取消了", minOverlap = 1))
        assertNull(Revise.pickByContent(listOf(kuaidi), "会议取消了", minOverlap = 1))
    }

    @Test
    fun `两条都含会议 分不清就不猜`() {
        val a = ev(1, "部门会议", 18, 15)
        val b = ev(2, "班级会议", 18, 16)
        assertNull(Revise.pickByContent(listOf(a, b), "会议取消了", minOverlap = 1))
    }

    // ---------- 6. 数量/时长不是日期，寒暄不是日程 ----------

    @Test
    fun `数量与时长不被当成日期`() {
        assertNull(parse("帮我带3-5个苹果"))
        assertNull(parse("2.5小时以后再说"))
        assertNull(parse("优惠3.5折"))
        val r = parse("明天跑2.5小时")
        assertNotNull(r)
        assertEquals(12, r!!.start.monthValue)
        assertEquals(18, r.start.dayOfMonth)
        // 正常区间日期写法不能一起被误伤
        val d = parse("12-25号开会")
        assertNotNull(d)
        assertEquals(12, d!!.start.monthValue)
        assertEquals(25, d.start.dayOfMonth)
    }

    @Test
    fun `明天见 明天来不了了 是闲聊`() {
        assertTrue(TextFilter.isSmallTalk("明天见"))
        assertTrue(TextFilter.isSmallTalk("明天来不了了"))
        assertTrue(TextFilter.isSmallTalk("明天去不了了"))
        // 真正的安排不能被误杀
        assertFalse(TextFilter.isSmallTalk("明天去北京"))
        assertFalse(TextFilter.isSmallTalk("明天见面聊"))
        // 带闲聊词但明确说了事件的，不能当闲聊丢掉
        assertFalse(TextFilter.isSmallTalk("明天开会，具体时间回头再说"))
        assertFalse(TextFilter.isSmallTalk("明天开会，不知道几点结束"))
        assertFalse(TextFilter.isSmallTalk("明天考试，大家随便坐"))
    }

    @Test
    fun `只给日期的取消 同一天有取快递也不搅局`() {
        // 19 号那天既有期末考又有取快递：「19号的期末考取消了」不该被「取」字带偏
        val exam = ev(1, "期末考试", 19, 9)
        val kuaidi = ev(2, "取快递", 19, 19)
        assertEquals(exam, Revise.pickByContent(listOf(exam, kuaidi), "19号的期末考取消了", minOverlap = 1))
        // 同一天只有一条无关日程时不能认领
        assertNull(Revise.pickByContent(listOf(kuaidi), "19号的期末考取消了", minOverlap = 1))
    }

    @Test
    fun `改为线上举行 抽出的地点不带举行`() {
        val v = Revise.detect("原定明天下午3点的会议改为线上举行", now)
        assertTrue("应该判成换地点，实际 $v", v is Revise.Verdict.Relocate)
        v as Revise.Verdict.Relocate
        assertEquals("线上", v.newLocation)
    }

    private fun dt(ms: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
}
