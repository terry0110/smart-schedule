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
 * 真机反馈的一轮问题（2026-12-17）：
 *
 * 1. 「活动预告」被"请提前15分钟签到"误判成换地点，整条读不到；
 * 2. 「19号的期末考取消了」把两天里唯一一条不相干的宣讲会标成了取消；
 * 3. 群里闲聊（带「[3条] / 26网安…」前缀）被判成"看懂了是条日程"；
 *    「4号位」被当成 4 号，建出一条待确认。
 */
class FieldReportedTest {

    private val now = LocalDateTime.of(2026, 12, 17, 21, 40)

    private fun dt(ms: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

    private val activity = "【活动预告】暨南大学“益海嘉里杯”赢在创新大赛（第二十四季总决赛）\n" +
        "时间：2026年12月17日（今天）14：30\n" +
        "地点：石牌校区学术报告厅\n" +
        "请提前15分钟微信签到入场，活动结束后签离。2022级及以后年级本科生观看比赛满10次计两个创新学分。总决赛根据学时可抵2次。\n" +
        "活动通知：https://www.jnu.edu.cn/2026/1215/c2619a869014/page.psp\n" +
        "番禺校区图书馆门前将安排一辆接送大巴（车牌号：粤A05828D）到会场，发车时间为13:40，番禺校区学生可乘坐班车到场观看，班车座位有限，先到先得，坐满即止。"

    private val wpsForm = "【WPS表单】邀你填写「2026年度网安学院累计获奖情况统计」\n" +
        "https://f.wps.cn/g/cabzP4Lk/\n" +
        "年底将至，现需要对同学们【2026年】的获奖情况进行统计。获奖项包括但不限于学科竞赛获奖、校级及以上奖学金和荣誉称号、论文发表情况、专利/著作权申请获授权情况等。\n" +
        "请大家拔冗填写，ddl为12月18日（本周五）中午12点。"

    private val talk = "明天（周五，18号）晚上19：00-20：00线上召开中国网安协会2026-2027开源安全奖励计划宣讲会"

    // ---------- 1. 两条读不到 ----------

    @Test
    fun `活动预告里的提前15分钟不是改期`() {
        val v = Revise.detect(activity, now)
        assertTrue("应该是普通通知，实际 $v", v is Revise.Verdict.None)
    }

    @Test
    fun `活动预告能正常解析`() {
        val r = DateTimeParser.parse(activity, now)
        assertNotNull("活动预告必须能解析", r)
        r!!
        assertEquals(12, r.start.monthValue)
        assertEquals(17, r.start.dayOfMonth)
        assertEquals(14, r.start.hour)
        assertEquals(30, r.start.minute)
        assertTrue("置信度应该够自动入库：${r.confidence}", r.confidence >= 85)
        assertEquals("石牌校区学术报告厅", r.location)
    }

    @Test
    fun `WPS表单通知按 ddl 解析`() {
        val r = DateTimeParser.parse(wpsForm, now)
        assertNotNull("WPS 表单通知必须能解析", r)
        r!!
        assertEquals(12, r.start.monthValue)
        assertEquals(18, r.start.dayOfMonth)
        assertEquals(12, r.start.hour)
        assertTrue(r.confidence >= 85)
    }

    // ---------- 2. 取消误伤 ----------

    @Test
    fun `19号的期末考只锚定到 19 号 不会命中 18 号的宣讲会`() {
        val v = Revise.detect("（19号的期末考取消了）", now)
        assertTrue("应该判成取消，实际 $v", v is Revise.Verdict.Cancel)
        v as Revise.Verdict.Cancel
        assertNotNull("必须从「19号」里抽出旧时间锚点", v.oldStartAt)
        assertEquals(LocalDateTime.of(2026, 12, 19, 9, 0), dt(v.oldStartAt!!))
        assertTrue("只给了日期，候选窗口要按整天算", v.oldDateOnly)

        // 当天唯一一条不相干的宣讲会：不能匹配
        val decoy = ev(1, "明天线上召开中国网安协会开源安全奖励计划宣讲会", 12, 18, 19, 0)
        assertNull(Revise.pick(listOf(decoy), "（19号的期末考取消了）"))

        // 19 号真有一场期末考：字面对得上才对
        val exam = ev(2, "19号的期末考", 12, 19, 14, 0)
        assertEquals(exam, Revise.pick(listOf(exam), "（19号的期末考取消了）"))
    }

    @Test
    fun `取消没提时间时 单条不相干日程也不硬认`() {
        val decoy = ev(1, "买洗衣液", 12, 18, 19, 0)
        assertNull(Revise.pick(listOf(decoy), "会议取消了"))
    }

    // ---------- 3. 闲聊误报 ----------

    @Test
    fun `群里带条数前缀的闲聊不再被当成日程线索`() {
        val chats = listOf(
            "[3条]26网安王语宣: 不知道谁买的",
            "[2条]26网安王语宣: 我到了个快递",
            "快递代拿2r到楼下",
            "[4条]26网安王语宣: 回去吃泡面",
            "[3条]26网安王语宣: 算了，学校的雪糕有点不知道吃什么",
            "[2条]26网安王语宣: [动画表情] 纵火嫌疑",
            "[2条]26网安王语宣: 感觉25能买好几斤土豆子",
            "一个薯条六块钱是不是有点贵了",
            "[3条]温: 他卡在这里，起码卡住了一个4号位，再加一个优质3D的工资"
        )
        for (c in chats) {
            assertFalse("不该被当成日程线索：$c", TextFilter.looksLikeSchedule(c))
            assertNull("不该解析出日期：$c", DateTimeParser.parse(c, now))
        }
    }

    @Test
    fun `4号位不是4号`() {
        assertNull(DateTimeParser.parse("他卡在这里，起码卡住了一个4号位，再加一个优质3D的工资", now))
        assertNull(DateTimeParser.parse("3号线地铁站见面", now))
        assertNull(DateTimeParser.parse("2号座靠窗", now))
    }

    @Test
    fun `真正的日程线索仍然认`() {
        assertTrue(TextFilter.looksLikeSchedule("明天下午四点在教学楼开会"))
        assertTrue(TextFilter.looksLikeSchedule(activity))
        assertTrue(TextFilter.looksLikeSchedule(wpsForm))
        assertTrue(TextFilter.looksLikeSchedule(talk))
    }

    private fun ev(id: Long, title: String, month: Int, day: Int, hour: Int, min: Int) = Event(
        id = id,
        title = title,
        startAt = LocalDateTime.of(2026, month, day, hour, min)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        hasTime = true
    )
}
