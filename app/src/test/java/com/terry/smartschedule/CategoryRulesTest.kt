package com.terry.smartschedule

import com.terry.smartschedule.data.Category
import com.terry.smartschedule.parse.CategoryRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本地分类规则。
 *
 * 这是一组"猜"的规则，错了不会崩，但会把用户的日程分错堆、让筛选变得不可信。
 * 所以边界要钉死：命中优先、歧义时归谁、没命中时归"其他"（不许硬凑）。
 * 语料取自 NotificationCorpusTest 里的真实群通知风格。
 */
class CategoryRulesTest {

    @Test
    fun `课业类关键词归到学习`() {
        assertEquals(Category.STUDY, CategoryRules.classify("明天下午3点交高数作业"))
        assertEquals(Category.STUDY, CategoryRules.classify("周五上午期末考试"))
        assertEquals(Category.STUDY, CategoryRules.classify("晚上7点听讲座"))
        assertEquals(Category.STUDY, CategoryRules.classify("毕业论文答辩"))
    }

    @Test
    fun `工作类关键词归到工作`() {
        assertEquals(Category.WORK, CategoryRules.classify("周一上午部门开会"))
        assertEquals(Category.WORK, CategoryRules.classify("下午三点客户汇报"))
        assertEquals(Category.WORK, CategoryRules.classify("周五前交周报"))
    }

    @Test
    fun `社团类关键词归到社团`() {
        assertEquals(Category.CLUB, CategoryRules.classify("宣传部例会，晚上八点"))
        assertEquals(Category.CLUB, CategoryRules.classify("学生会招新，周六上午"))
    }

    @Test
    fun `生活类关键词归到生活`() {
        assertEquals(Category.LIFE, CategoryRules.classify("晚上七点聚餐"))
        assertEquals(Category.LIFE, CategoryRules.classify("下午去取快递"))
        assertEquals(Category.LIFE, CategoryRules.classify("周三上午体检"))
    }

    @Test
    fun `社团颁奖典礼通知归到社团`() {
        // 真机反馈样本：旧词表一个都不沾，整条归到「其他」
        val title = "家人们本学期颁奖典礼来啦"
        val body = "家人们本学期颁奖典礼来啦 🎬\n时间：12月20日下午2:00-5:30\n地点：知产楼703\n" +
            "本次大会将集中表彰这一学期在微电影活动中表现突出的组别和同学"
        val input = "$title 知产楼703 $body"
        assertEquals(Category.CLUB, CategoryRules.classify(input))
        assertEquals("微电影", CategoryRules.reason(input))
    }

    @Test
    fun `大学生社团活动各类说法都归到社团`() {
        val samples = listOf(
            "周六上午篮球比赛", "周五晚上文艺汇演彩排", "周日微电影展映分享会",
            "优秀志愿者表彰大会", "社团招新宣讲会", "学生会换届大会", "班会通知",
            "团日活动", "十佳歌手大赛", "校园歌手大赛决赛", "话剧社演出",
            "校运动会开幕式", "图书馆志愿者招募", "支教义工招募", "义卖募捐活动",
            "迎新晚会", "社团文化节", "辩论赛初赛", "羽毛球赛", "读书会沙龙"
        )
        for (s in samples) assertEquals("应归社团：$s", Category.CLUB, CategoryRules.classify(s))
    }

    @Test
    fun `大学生学习考试各类说法都归到学习`() {
        val samples = listOf(
            "明天下午3点交高数作业", "周五上午期末考试", "晚上7点听讲座", "毕业论文答辩",
            "教务系统选课", "退课截止时间", "四六级报名", "考研讲座", "保研经验分享会",
            "实验报告提交", "周五下午组会", "调课通知", "体育课集合", "摄影课作业",
            "奖学金评定", "综合测评材料", "党课培训", "计算机二级考试", "缓考申请",
            "毕业论文开题", "课程设计答辩"
        )
        for (s in samples) assertEquals("应归学习：$s", Category.STUDY, CategoryRules.classify(s))
    }

    @Test
    fun `大学生实习求职与职场事务都归到工作`() {
        val samples = listOf(
            "周一上午部门开会", "下午三点客户汇报", "周五前交周报", "暑假实习面试",
            "校招宣讲会", "招聘宣讲会", "校园双选会", "简历投递截止", "兼职家教",
            "实习入职报到", "转正答辩", "加班到九点", "值班安排", "报销发票提交",
            "项目需求评审", "出差订票", "办公室盖章"
        )
        for (s in samples) assertEquals("应归工作：$s", Category.WORK, CategoryRules.classify(s))
    }

    @Test
    fun `大学生生活与校园事务都归到生活`() {
        val samples = listOf(
            "晚上七点聚餐", "下午去取快递", "周三上午体检", "宿舍查寝", "校园卡充值",
            "食堂二楼吃饭", "校医院挂号", "疫苗接种", "电费缴费", "学费缴纳",
            "菜鸟驿站取件", "寝室熄灯", "校园网断网", "高铁票预订", "理发店预约",
            "体测通知", "快递点取件", "身份证办理", "演唱会门票", "搬家租房"
        )
        for (s in samples) assertEquals("应归生活：$s", Category.LIFE, CategoryRules.classify(s))
    }

    @Test
    fun `地点词和跨类别泛词不能带偏分类`() {
        // 地点不代表事情性质：「在图书馆开会」是工作，不是学习
        assertEquals(Category.WORK, CategoryRules.classify("在图书馆三楼开会"))
        assertEquals(Category.WORK, CategoryRules.classify("明天下午在实验楼开会"))
        // 同一类泛词（宣讲会）靠领域词分流
        assertEquals(Category.WORK, CategoryRules.classify("招聘宣讲会"))
        assertEquals(Category.STUDY, CategoryRules.classify("保研宣讲会"))
        assertEquals(Category.CLUB, CategoryRules.classify("社团招新宣讲会"))
        // 学生会面试是社团，不是工作面试
        assertEquals(Category.CLUB, CategoryRules.classify("学生会面试"))
        // 只有泛词、没有领域词时老实留在「其他」，不硬猜
        assertEquals(Category.OTHER, CategoryRules.classify("明天下午经验分享会"))
    }

    @Test
    fun `活动词不抢学习和工作的基本盘`() {
        assertEquals(Category.STUDY, CategoryRules.classify("周五前交高数作业"))
        assertEquals(Category.STUDY, CategoryRules.classify("新员工培训"))
        assertEquals(Category.WORK, CategoryRules.classify("周一上午部门开会"))
        assertEquals(Category.OTHER, CategoryRules.classify("明天下午三点"))
    }

    @Test
    fun `没有关键词就归其他，不硬凑`() {
        // 硬猜一类比留在"其他"更糟：用户会以为分类坏了
        assertEquals(Category.OTHER, CategoryRules.classify("明天下午三点"))
        assertEquals(Category.OTHER, CategoryRules.classify(""))
        assertEquals(Category.OTHER, CategoryRules.classify("     "))
    }

    @Test
    fun `两边都沾时社团优先于工作`() {
        // "社团例会"对当事人是社团的事，不是工作 —— 这是真实的歧义样本
        assertEquals(Category.CLUB, CategoryRules.classify("社团例会，晚上八点"))
    }

    @Test
    fun `具体词压过泛化词`() {
        // "宣传部"（3 分）比"培训"（2 分）更能说明这是社团的事
        assertEquals(Category.CLUB, CategoryRules.classify("宣传部培训"))
        // 反过来，没有社团词时"培训"仍然是学习
        assertEquals(Category.STUDY, CategoryRules.classify("新员工培训"))
    }

    @Test
    fun `reason 说得出凭什么这么分`() {
        // 用户问"为什么这是学习"时得答得上来，不能只说"算法判的"
        assertEquals("答辩", CategoryRules.reason("下午答辩"))
        assertEquals("宣传部", CategoryRules.reason("宣传部开会"))
        assertNull("没命中就该明说没有依据", CategoryRules.reason("明天下午三点"))
    }

    @Test
    fun `分类 key 稳定`() {
        // 存进数据库的是这些字符串，改名等于把老用户的分类洗掉
        assertEquals("study", Category.STUDY.key)
        assertEquals("work", Category.WORK.key)
        assertEquals("life", Category.LIFE.key)
        assertEquals("club", Category.CLUB.key)
        assertEquals("other", Category.OTHER.key)
    }

    @Test
    fun `未知 key 退回其他`() {
        assertEquals(Category.OTHER, Category.of("不存在的分类"))
        assertEquals(Category.OTHER, Category.of(null))
        assertEquals(Category.STUDY, Category.of("study"))
    }

    @Test
    fun `每一类都有展示名和颜色`() {
        // 少一个资源，界面上就是空白标签
        for (c in Category.entries) {
            assertTrue("${c.key} 缺展示名", c.labelRes != 0)
            assertTrue("${c.key} 缺颜色", c.colorRes != 0)
        }
    }
}
