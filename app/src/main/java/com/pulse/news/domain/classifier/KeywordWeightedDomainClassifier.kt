package com.pulse.news.domain.classifier

import com.pulse.news.domain.model.NewsDomain

/**
 * Weighted bilingual keyword + RSS category + URL channel classifier.
 * Always yields a non-null [NewsDomain], falling back to [NewsDomain.GENERAL].
 */
class KeywordWeightedDomainClassifier : DomainClassifier {

    override fun classify(
        title: String,
        summary: String,
        rawCategories: List<String>,
        sourceHint: String,
        articleUrl: String
    ): NewsDomain {
        val scores = EnumMapScore()
        val normTitle = title.lowercase()
        val normSummary = summary.lowercase()
        val normCategories = rawCategories.joinToString(" ").lowercase()
        val normSource = sourceHint.lowercase()
        val normUrl = articleUrl.lowercase()

        urlChannelHints.forEach { (pattern, domain) ->
            if (normUrl.contains(pattern)) {
                scores.add(domain, 3.5)
            }
        }

        sourceDomainHints.forEach { (hint, domain) ->
            if (normSource.contains(hint)) {
                scores.add(domain, 1.5)
            }
        }

        domainKeywords.forEach { (domain, keywords) ->
            keywords.forEach { kw ->
                val weight = if (kw.length <= 3) 1.6 else 2.2
                if (normCategories.contains(kw)) {
                    scores.add(domain, 3.0)
                }
                if (normTitle.contains(kw)) {
                    scores.add(domain, weight * 1.4)
                }
                if (normSummary.contains(kw)) {
                    scores.add(domain, weight * 0.6)
                }
            }
        }

        return scores.bestDomainOr(NewsDomain.GENERAL)
    }

    private class EnumMapScore {
        private val map = LinkedHashMap<NewsDomain, Double>()

        fun add(domain: NewsDomain, delta: Double) {
            map[domain] = (map[domain] ?: 0.0) + delta
        }

        fun bestDomainOr(fallback: NewsDomain): NewsDomain {
            var best: NewsDomain = fallback
            var maxScore = 0.0
            for ((domain, score) in map) {
                if (score > maxScore) {
                    maxScore = score
                    best = domain
                }
            }
            return best
        }
    }

    private companion object {
        val urlChannelHints = listOf(
            "/finance" to NewsDomain.FINANCE,
            "/business" to NewsDomain.FINANCE,
            "/markets" to NewsDomain.FINANCE,
            "/world" to NewsDomain.WORLD,
            "/sports" to NewsDomain.SPORTS,
            "/sport/" to NewsDomain.SPORTS,
            "/entertainment" to NewsDomain.ENTERTAINMENT,
            "/games" to NewsDomain.ENTERTAINMENT,
            "/auto" to NewsDomain.AUTO,
            "/cars" to NewsDomain.AUTO,
            "/tech" to NewsDomain.TECH_AI,
            "/ai" to NewsDomain.TECH_AI,
            "/science" to NewsDomain.TECH_AI,
            "/health" to NewsDomain.HEALTH,
            "/defense" to NewsDomain.MILITARY,
            "/military" to NewsDomain.MILITARY
        )

        val sourceDomainHints = listOf(
            "techcrunch" to NewsDomain.TECH_AI,
            "the verge" to NewsDomain.TECH_AI,
            "ars technica" to NewsDomain.TECH_AI,
            "wired" to NewsDomain.TECH_AI,
            "mit tech review" to NewsDomain.TECH_AI,
            "venturebeat" to NewsDomain.TECH_AI,
            "openai" to NewsDomain.TECH_AI,
            "deepmind" to NewsDomain.TECH_AI,
            "anthropic" to NewsDomain.TECH_AI,
            "nvidia" to NewsDomain.TECH_AI,
            "meta ai" to NewsDomain.TECH_AI,
            "deepseek" to NewsDomain.TECH_AI,
            "通义千问" to NewsDomain.TECH_AI,
            "qwen" to NewsDomain.TECH_AI,
            "hacker news" to NewsDomain.TECH_AI,
            "github" to NewsDomain.TECH_AI,
            "hugging face" to NewsDomain.TECH_AI,
            "localllama" to NewsDomain.TECH_AI,
            "bbc tech" to NewsDomain.TECH_AI,
            "bbc business" to NewsDomain.FINANCE,
            "cnbc" to NewsDomain.FINANCE,
            "bloomberg" to NewsDomain.FINANCE,
            "reuters" to NewsDomain.WORLD,
            "bbc world" to NewsDomain.WORLD,
            "bbc 中文" to NewsDomain.WORLD,
            "纽约时报" to NewsDomain.WORLD,
            "德国之声" to NewsDomain.WORLD,
            "联合国新闻" to NewsDomain.WORLD,
            "al jazeera" to NewsDomain.WORLD,
            "france 24" to NewsDomain.WORLD,
            "un news" to NewsDomain.WORLD,
            "espn" to NewsDomain.SPORTS
        )

        val domainKeywords: Map<NewsDomain, List<String>> = mapOf(
            NewsDomain.TECH_AI to listOf(
                "ai", "aigc", "llm", "gpt", "openai", "gemini", "claude", "deepseek", "qwen",
                "artificial intelligence", "machine learning", "silicon valley", "semiconductor",
                "chip", "nvidia", "microsoft", "apple", "google", "meta", "anthropic", "spacex",
                "nasa", "software", "cyber", "startup", "robotics", "robot", "agent", "cloud",
                "iphone", "android", "quantum", "大模型", "人工智能", "算力", "芯片", "半导体",
                "英伟达", "微软", "苹果", "华为", "算法", "机器人", "智能体", "科技", "开源"
            ),
            NewsDomain.FINANCE to listOf(
                "wall street", "stock", "market", "economy", "economic", "fed", "federal reserve",
                "interest rate", "inflation", "gdp", "cpi", "bank", "banking", "tariff", "trade",
                "billion", "million", "auction", "revenue", "profit", "earnings", "investor",
                "ipo", "merger", "crypto", "bitcoin", "oil", "gold", "treasury", "nasdaq", "dow",
                "财经", "股市", "a股", "港股", "美股", "纳斯达克", "央行", "降息", "加息", "美联储",
                "汇率", "黄金", "原油", "融资", "财报", "经济", "银行", "投资", "关税", "金融"
            ),
            NewsDomain.WORLD to listOf(
                "world", "global", "foreign", "summit", "treaty", "diplomat", "diplomatic",
                "united nations", "un ", "israel", "gaza", "ukraine", "russia", "europe",
                "european", "eu ", "nato", "china", "iran", "middle east", "president",
                "prime minister", "minister", "parliament", "coalition", "election", "london",
                "paris", "washington", "tokyo", "seoul", "syria", "国际", "联合国", "美国", "白宫",
                "欧洲", "欧盟", "俄罗斯", "乌克兰", "中东", "以色列", "伊朗", "外交", "峰会"
            ),
            NewsDomain.SOCIETY to listOf(
                "police", "court", "lawsuit", "judge", "crime", "storm", "flood", "earthquake",
                "weather", "climate", "school", "university", "student", "worker", "union",
                "housing", "transit", "subway", "airline", "immigration", "community", "public",
                "社会", "民生", "警方", "法院", "判决", "救援", "地铁", "高铁", "地震", "校园"
            ),
            NewsDomain.ENTERTAINMENT to listOf(
                "movie", "film", "cinema", "box office", "netflix", "disney", "actor", "actress",
                "director", "music", "album", "concert", "celebrity", "award", "oscar", "grammy",
                "fashion", "auction", "dress", "xbox", "playstation", "nintendo", "gaming", "game",
                "娱乐", "电影", "票房", "电视剧", "明星", "导演", "歌手", "演唱会", "游戏"
            ),
            NewsDomain.SPORTS to listOf(
                "sport", "sports", "olympic", "championship", "league", "football", "soccer",
                "basketball", "tennis", "golf", "f1", "marathon", "nba", "nfl", "mlb", "nhl",
                "fifa", "premier league", "champions league", "coach", "player", "tournament",
                "体育", "男篮", "女篮", "国足", "英超", "西甲", "欧冠", "世界杯", "奥运", "冠军"
            ),
            NewsDomain.AUTO to listOf(
                "electric vehicle", "ev", "tesla", "byd", "ford", "toyota", "bmw", "mercedes",
                "volkswagen", "rivian", "autonomous", "self-driving", "robotaxi", "automotive",
                "car", "suv", "battery", "charging", "汽车", "新能源车", "电动车", "智驾", "自动驾驶"
            ),
            NewsDomain.HEALTH to listOf(
                "health", "medical", "hospital", "doctor", "patient", "vaccine", "virus", "flu",
                "cancer", "disease", "drug", "fda", "who", "clinical", "mental health", "surgery",
                "健康", "医疗", "医院", "医生", "疫苗", "病毒", "临床试验", "制药", "心血管"
            ),
            NewsDomain.MILITARY to listOf(
                "military", "defense", "defence", "pentagon", "army", "navy", "air force",
                "troops", "strike", "missile", "drone", "warship", "fighter jet", "aircraft carrier",
                "ceasefire", "weapon", "nuclear", "军事", "航展", "战机", "航母", "导弹", "无人机", "国防"
            )
        )
    }
}
