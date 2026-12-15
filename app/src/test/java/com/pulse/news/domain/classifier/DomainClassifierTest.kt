package com.pulse.news.domain.classifier

import com.pulse.news.domain.model.NewsDomain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class DomainClassifierTest {

    private val classifier: DomainClassifier = KeywordWeightedDomainClassifier()

    @Test
    fun `classifies all specialized domains accurately from Chinese and English headlines`() {
        assertEquals(
            NewsDomain.TECH_AI,
            classifier.classify("OpenAI 发布多模态大模型与智能体新工具")
        )
        assertEquals(
            NewsDomain.FINANCE,
            classifier.classify("央行降息预期升温，A股与港股午后震荡走强")
        )
        assertEquals(
            NewsDomain.WORLD,
            classifier.classify("联合国气候峰会在欧洲开幕，多国外长发表联合声明")
        )
        assertEquals(
            NewsDomain.SOCIETY,
            classifier.classify("京津冀社保一卡通新增地铁与社区医保刷卡服务")
        )
        assertEquals(
            NewsDomain.ENTERTAINMENT,
            classifier.classify("贺岁档电影总票房破30亿，导演路演回应续集安排")
        )
        assertEquals(
            NewsDomain.SPORTS,
            classifier.classify("CBA常规赛：广东男篮击败四川队，国足明日迎战强敌")
        )
        assertEquals(
            NewsDomain.AUTO,
            classifier.classify("比亚迪与特斯拉发布新一代高阶智驾新能源电动车")
        )
        assertEquals(
            NewsDomain.HEALTH,
            classifier.classify("冬季流感高发，三甲医院专家提醒关注心血管健康与疫苗接种")
        )
        assertEquals(
            NewsDomain.MILITARY,
            classifier.classify("中国航展多款新型隐身战机与无人舰艇编队亮相国防展区")
        )
    }

    @Test
    fun `uses category tags and url channel hints when title is brief`() {
        assertEquals(
            NewsDomain.FINANCE,
            classifier.classify(
                title = "Latest Market Update",
                articleUrl = "https://www.cnbc.com/business/2026/12/10/market-update.html"
            )
        )
        assertEquals(
            NewsDomain.SPORTS,
            classifier.classify(
                title = "巅峰对决即将打响",
                rawCategories = listOf("体育", "赛事")
            )
        )
    }

    @Test
    fun `never returns null and falls back to GENERAL when unclassifiable`() {
        val domain = classifier.classify("今日要闻速览与各地动态汇总")
        assertNotNull(domain)
        assertEquals(NewsDomain.GENERAL, domain)
    }
}
