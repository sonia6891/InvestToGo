package com.sonia.etftogo.account

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.sync.SyncPayload
import com.sonia.etftogo.core.sync.SyncSettings
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.data.AppSettings

/** [SyncLocal] over the app's records and settings (iPhone `CloudSync.localPayload` and `write`). */
class AppDataSyncLocal(private val data: AppData) : SyncLocal {
    override val readable: Boolean get() = !data.readFailure

    override fun payload(): SyncPayload =
        SyncPayload.make(data.portfolio.value, data.alerts.value, SyncSettings.read(data.settings))

    override fun write(payload: SyncPayload) {
        data.replaceFromCloud(payload.records)
        SyncSettings.write(payload.settings, data.settings)
        data.reloadSkin()
    }

    override fun saveRecoveryCopy(records: Portfolio, label: String) = data.saveRecoveryCopy(records, label)

    /** 從空白開始 on the first sign-in (another account's records not wanted): as [clearPhone]. */
    override fun clear() = clearPhone()

    /**
     * 「清除這支手機的資料」 (CLEAR-ON-SIGNOUT): the records, the alerts and the synced settings, except that onboarding
     * stays done (the sign-in screen follows). The 外觀主題 goes back to the default with them.
     */
    fun clearPhone() {
        runCatching { data.clearAll() }
        for (setting in SyncSettings.all) if (setting.key != AppSettings.Keys.onboarded) data.settings.remove(setting.key)
        data.reloadSkin()
    }
}
