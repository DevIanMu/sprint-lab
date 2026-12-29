package com.sprint.core.measurement

data class TimingConfig(
    val prepSeconds: Int = 60,
    val windowSeconds: Int = 60,
) {
    init {
        require(prepSeconds >= 5) { "prepSeconds must be at least 5" }
        require(windowSeconds >= 10) { "windowSeconds must be at least 10" }
    }

    fun forSite(site: TimingConfig): TimingConfig = site

    fun forSession(session: TimingConfig): TimingConfig = session
}
