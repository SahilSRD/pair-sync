package com.pairsync.app.service

/**
 * Legacy component name kept on purpose: Android stores notification-listener grants per
 * component, so keeping the original class name means users who already granted PairSync
 * notification access do not have to grant it again after the rename.
 */
class SyncNotificationListenerService : PairNotificationListenerService()
