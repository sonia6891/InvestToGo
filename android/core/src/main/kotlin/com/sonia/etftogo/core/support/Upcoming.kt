package com.sonia.etftogo.core.support

/**
 * Things written for a later version that do nothing yet (券商連結設定, 外部整合 and achievements no feature counts
 * toward). Same switch as iPhone: none is on screen while this is false.
 */
object Upcoming {
    const val visible = false

    /**
     * 會員＋AI came back: its tools are in the app, so the plan is sold and no longer 「即將推出」, whatever [visible]
     * says. Only this plan: the broker-link placeholders stay behind [visible].
     */
    const val aiPlan = true
}
