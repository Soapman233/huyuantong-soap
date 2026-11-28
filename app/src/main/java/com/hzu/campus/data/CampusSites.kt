package com.hzu.campus.data

/**
 * 校内网站清单。
 * 全部经 2026-11-25 实测：能 200 返回真实页面（不是 aTrust 的 404 页）。
 *
 * 🔴 判断「站点是否真实存在」的方法：请求后看 <title>，
 *    如果 title 是 "aTrust 2.0" 且状态 404，说明这个域名并未在校内发布，
 *    只是被 aTrust 的通配 DNS 兜住了 —— 写进清单会让用户点开一片空白。
 */
object CampusSites {

    data class Site(
        val name: String,
        val url: String,
        val desc: String,
        val emoji: String,
        val needLogin: Boolean = true
    )

    /** 实测可用的站点（顺序 = 显示顺序，用户指定高频站置顶） */
    val verified = listOf(
        Site(
            name = "学工系统",
            url = "https://xsgz.zjhzu.edu.cn/app/",
            desc = "请假 / 假期去向",
            emoji = "🎓"
        ),
        Site(
            name = "湖院录播",
            url = "https://hylb.zjhzu.edu.cn/",
            desc = "课程录像回放",
            emoji = "🎬"
        ),
        Site(
            name = "教务系统",
            url = "https://zfjw.zjhzu.edu.cn/jwglxt/xtgl/index_initMenu.html",
            desc = "正方 · 网页版",
            emoji = "🖥"
        ),
        Site(
            name = "图书馆座位预约",
            url = "https://oneseat.zjhzu.edu.cn/",
            desc = "Information Commons · 选座/预约",
            emoji = "🪑"
        ),
        Site(
            name = "一键教评",
            url = "https://zfjw.zjhzu.edu.cn/jwglxt/xspjgl/xspj_cxXspjIndex.html?doType=details&gnmkdm=N401605",
            desc = "学生评价 · 未评可一键提交",
            emoji = "⭐"
        ),
        Site(
            name = "图书馆",
            url = "https://lib.zjhzu.edu.cn/",
            desc = "馆藏查询 / 电子资源",
            emoji = "📚",
            needLogin = false
        ),
        Site(
            name = "体测查看",
            url = "https://tyqc.zjhzu.edu.cn/",
            desc = "体测成绩查询 · 仅体测期间开放",
            emoji = "🏃",
            needLogin = false
        ),
        Site(
            name = "财务预约",
            url = "https://cwyy.zjhzu.edu.cn/",
            desc = "缴费 / 报销",
            emoji = "💰"
        ),
        Site(
            name = "教务处",
            url = "https://jwc.zjhzu.edu.cn/",
            desc = "通知 / 校历 / 考试安排",
            emoji = "📋",
            needLogin = false
        ),
        Site(
            name = "学工部",
            url = "https://xgb.zjhzu.edu.cn/",
            desc = "学生处 / 招就处",
            emoji = "📢",
            needLogin = false
        )
    )

    /**
     * 已确认**不存在**的域名（会被 aTrust 通配 DNS 兜成 404 页）。
     * 留档防止以后又加回去。
     */
    val knownDead = listOf(
        "ty.zjhzu.edu.cn",    // 体育/体测 —— 未单独发布站点
        "job.zjhzu.edu.cn",   // 就业
        "tsg.zjhzu.edu.cn",   // 图书馆别名（真实站点是 lib）
        "libopac.zjhzu.edu.cn" // 403，需登录且路径未知
    )

    /** aTrust 网页版入口，用于在容器里完成认证后再访问资源 */
    const val ATRUST_PORTAL = "https://at.zjhzu.edu.cn"
}
