package com.terry.smartschedule

import com.terry.smartschedule.parse.DateTimeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * 标题抽取回归（2026-12-18，面向大学生日常通知）。
 *
 * 真机上撞到的几类问题：
 * 1. 通知正文里带 `&#13;&#10;` 字面量换行 → 整条变一行，标题变成「&#13;&#10;」；
 * 2. 单行通知「家人们本学期颁奖典礼来啦 时间：… 地点：… 本次大会将…」
 *    → 标题吞掉地点和下一段正文（列表里就是「家人们本学期颁奖典礼来啦知产楼703 本次大会将」）；
 * 3. 【活动预告】【WPS表单】【群公告】这类栏目标签被当成标题；
 * 4. 「各位同学：」「各位老师和同学大家好！」这类问候被当成标题；
 * 5. 「主题：xxx」这种字段行没有被用起来；
 * 6. 标题尾部带「请准时参加」「请家长准时参加」「不见不散」；
 * 7. 长活动名（宣讲会）被截到半个词。
 */
class TitleExtractionTest {

    /** 2026-12-18 周五 22:50 */
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 18, 22, 50)

    private fun title(raw: String): String {
        val r = DateTimeParser.parse(raw, now)
        assertNotNull("应该能解析：$raw", r)
        return r!!.title
    }

    @Test
    fun `社团颁奖通知多行 标题只取第一句事件`() {
        val raw = "家人们本学期颁奖典礼来啦 🎬\n" +
            "时间：12月20日下午2:00-5:30\n" +
            "地点：知产楼703\n" +
            "本次大会将集中表彰这一学期在微电影活动中表现突出的组别和同学，也会和大家一起回顾本学期的创作成果。\n" +
            "请大家提前预留好时间，准时到场参加，我们12月20日下午知产楼703不见不散！🎉"
        assertEquals("本学期颁奖典礼来啦", title(raw))
    }

    @Test
    fun `社团颁奖通知被压成一行 标题不吞地点和正文`() {
        // 模拟器实测的形态：通知正文没有换行，时间/地点/正文挤在一行
        val raw = "家人们本学期颁奖典礼来啦 时间：12月20日下午2:00-5:30 地点：知产楼703 " +
            "本次大会将集中表彰这一学期在微电影活动中表现突出的组别和同学"
        val r = DateTimeParser.parse(raw, now)!!
        assertEquals("本学期颁奖典礼来啦", r.title)
        assertEquals("知产楼703", r.location)
    }

    @Test
    fun `HTML实体换行要解开 标题不能是实体残渣`() {
        val raw = "‼️请提前15分钟到场！&#13;&#10;【2026年防诈反诈教育主题活动】&#13;&#10;" +
            "时间：12月9日（周三）下午15:00，预计时长1.5h&#13;&#10;地点：知产楼316&#13;&#10;" +
            "为提高2026级新生的防诈意识，强化防诈反诈意识增加应对经验，现邀请番禺校区全体新生参加。"
        val r = DateTimeParser.parse(raw, now)!!
        assertEquals("2026年防诈反诈教育主题活动", r.title)
        assertEquals("知产楼316", r.location)
        assertFalse(r.title.contains("&#"))
        assertFalse(r.title.contains("知产楼316"))
    }

    @Test
    fun `br标签也当换行`() {
        val raw = "【期末复习讲座】<br>时间：12月22日下午2点<br>地点：教学楼A101"
        assertEquals("期末复习讲座", title(raw))
    }

    @Test
    fun `活动预告栏目标签不当标题`() {
        val raw = "【活动预告】暨南大学“益海嘉里杯”赢在创新大赛（第二十四季总决赛）\n" +
            "时间：2026年12月17日（今天）14：30\n地点：石牌校区学术报告厅\n" +
            "请提前15分钟微信签到入场，活动结束后签离。"
        assertEquals("暨南大学“益海嘉里杯”赢在创新大赛", title(raw))
    }

    @Test
    fun `WPS表单标签不当标题 取表单名`() {
        val raw = "【WPS表单】邀你填写「2026年度网安学院累计获奖情况统计」\n" +
            "https://f.wps.cn/g/cabzP4Lk/\n" +
            "年底将至，现需要对同学们【2026年】的获奖情况进行统计。\n" +
            "请大家拔冗填写，ddl为12月18日（本周五）中午12点。"
        val r = DateTimeParser.parse(raw, now)!!
        assertEquals("2026年度网安学院累计获奖情况统计", r.title)
    }

    @Test
    fun `宣讲会通知 问候语和召开前缀不進标题 长活动名不被截半`() {
        val raw = "各位老师和同学大家好！学院定在明天（周五，18号）晚上19：00-20：00线上召开" +
            "中国网安协会2026-2027开源安全奖励计划宣讲会，将详细介绍报名方式、参赛注意事项、" +
            "协会奖励政策、往届获奖同学经验分享等，欢迎大家参加！@全体成员"
        assertEquals("中国网安协会2026-2027开源安全奖励计划宣讲会", title(raw))
    }

    @Test
    fun `主题字段行用来当标题`() {
        val raw = "时间：12月20日下午2:00\n地点：知产楼703\n主题：微电影颁奖典礼\n请准时参加"
        assertEquals("主题：微电影颁奖典礼", title(raw))
    }

    @Test
    fun `问候语开头的单行通知 标题不含各位同学和请准时参加`() {
        assertEquals("在A302开班会", title("各位同学，明天下午2点在A302开班会，请准时参加。"))
    }

    @Test
    fun `请家长准时参加不算标题`() {
        assertEquals("家长会", title("明天下午3点 家长会 请家长准时参加"))
    }

    @Test
    fun `地点字段前的标题干净`() {
        assertEquals("学长学姐保研经验分享会", title("周五晚上7点 学长学姐保研经验分享会 地点：教二201"))
        assertEquals("元旦文艺晚会", title("12月31日晚上7点 元旦文艺晚会 地点：大礼堂"))
        assertEquals("开会", title("明天下午3点开会 地点：腾讯会议 https://meeting.tencent.com/xxx"))
    }

    @Test
    fun `群公告标签单独一行时跳过取下一行`() {
        assertEquals("在A302开班会", title("【群公告】\n明天下午3点在A302开班会\n请准时参加"))
    }

    @Test
    fun `第一行只有称呼时取下一行`() {
        assertEquals("在302开会", title("各位同学：\n明天下午3点在302开会"))
    }

    @Test
    fun `单行活动标题不带家人们和请准时参加`() {
        val t = title("家人们 明天下午2:00-5:30 在知产楼703 举行颁奖典礼 请大家准时参加")
        assertTrue("实际：$t", t.contains("举行颁奖典礼"))
        assertFalse("实际：$t", t.contains("家人们"))
        assertFalse("实际：$t", t.contains("请"))
    }

    @Test
    fun `大家好 和 各位同学大家好 都不进标题`() {
        assertEquals("在教学楼开会", title("大家好，明天下午3点在教学楼开会"))
        assertEquals("在A302开班会", title("各位同学大家好，明天下午2点在A302开班会"))
        assertEquals("在A302开班会", title("同学们好，明天下午2点在A302开班会"))
    }

    @Test
    fun `栏目角标单独一行不挡下一行的方括号标题`() {
        val raw = "【提醒】\n【期末复习讲座】\n时间：12月22日下午2点\n地点：教学楼A101"
        assertEquals("期末复习讲座", title(raw))
        val raw2 = "【通知】\n【摄影大赛颁奖典礼】\n12月22日下午2点 知产楼703"
        assertEquals("摄影大赛颁奖典礼", title(raw2))
    }

    @Test
    fun `在X举办的活动 标题只留活动名`() {
        assertEquals("元旦文艺晚会", title("学院定于12月20日晚上7点在礼堂举办元旦文艺晚会"))
        assertEquals("元旦文艺晚会", title("12月20日晚上7点在礼堂举行元旦文艺晚会"))
    }

    @Test
    fun `请提前入场 请提前签到 不算标题尾巴`() {
        assertEquals("开会", title("明天下午3点开会，请提前入场"))
        assertEquals("开会", title("明天下午3点开会，请提前签到"))
    }

    @Test
    fun `活动预告竖线前缀不当标题`() {
        assertEquals("摄影大赛颁奖典礼", title("活动预告|明天下午3点 摄影大赛颁奖典礼 地点：知产楼703"))
    }
}
