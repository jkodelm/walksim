package com.walksim.app.core.tabs

enum class TabId { MAP, SOUVENIRS, STATS, SETTINGS }

enum class Page(val tab: TabId, val sub: Int) {
    MAP(TabId.MAP, 0),
    SOUVENIRS_PHOTOS(TabId.SOUVENIRS, 0),
    SOUVENIRS_DESTINATIONS(TabId.SOUVENIRS, 1),
    SOUVENIRS_PINS(TabId.SOUVENIRS, 2),
    STATS_GENERAL(TabId.STATS, 0),
    STATS_DAILY(TabId.STATS, 1),
    SETTINGS(TabId.SETTINGS, 0);

    companion object {
        fun of(tab: TabId): List<Page> = entries.filter { it.tab == tab }
    }
}

data class TabConfig(val order: List<TabId> = DEFAULT_ORDER, val hidden: Set<TabId> = emptySet()) {
    val visible: List<TabId> get() = order.filter { it !in hidden }

    val startPage: Page get() = if (TabId.MAP in visible) Page.MAP else Page.of(visible.first()).first()

    fun moveUp(tab: TabId): TabConfig = move(tab, -1)
    fun moveDown(tab: TabId): TabConfig = move(tab, +1)

    private fun move(tab: TabId, delta: Int): TabConfig {
        val i = order.indexOf(tab)
        val j = i + delta
        if (i < 0 || j !in order.indices) return this
        val list = order.toMutableList()
        list[i] = list[j]
        list[j] = tab
        return copy(order = list)
    }

    fun setHidden(tab: TabId, hide: Boolean): TabConfig = when {
        tab == TabId.SETTINGS -> this
        hide -> copy(hidden = hidden + tab)
        else -> copy(hidden = hidden - tab)
    }

    companion object {
        val DEFAULT_ORDER = listOf(TabId.MAP, TabId.SOUVENIRS, TabId.STATS, TabId.SETTINGS)
        val DEFAULT = TabConfig()

        fun normalized(order: List<TabId>, hidden: Set<TabId>): TabConfig {
            val clean = order.distinct().toMutableList()
            for (t in DEFAULT_ORDER) if (t !in clean) clean += t
            return TabConfig(clean, hidden - TabId.SETTINGS)
        }

        fun parse(orderCsv: String?, hiddenCsv: String?): TabConfig {
            fun list(csv: String?) = csv.orEmpty().split(',').mapNotNull { n -> TabId.entries.firstOrNull { it.name == n.trim() } }
            return normalized(list(orderCsv), list(hiddenCsv).toSet())
        }

        fun TabConfig.orderCsv(): String = order.joinToString(",") { it.name }
        fun TabConfig.hiddenCsv(): String = hidden.joinToString(",") { it.name }
    }
}
