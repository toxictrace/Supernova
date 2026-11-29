package com.supernova.launcher.data

// A backup's widget ids mean something only on the install that wrote it, and
// then only while they are still bound: any other is cleared, so it can't show
// someone else's widget. The provider stays, for WidgetController to bind a
// new id to.
internal object RestoredWidgets {

    // What the import's message counts: widgets and widget cards with no id.
    fun needingRebind(model: LauncherModel): Int =
        model.items.count { it.itemType == ItemType.WIDGET && it.appWidgetId == null } +
            model.feedCards.count { it.widgetProvider != null && it.appWidgetId == null }

    // Android's host restore supplies a map of old ids to live new ids.
    // Adopt only ids still bound to the saved provider.
    fun withRemappedIds(
        model: LauncherModel,
        oldToNew: Map<Int, Int>,
        widgetBound: (appWidgetId: Int, provider: String?) -> Boolean
    ): LauncherModel {
        if (oldToNew.isEmpty()) return model
        fun remap(id: Int?, provider: String?): Int? {
            val moved = id?.let(oldToNew::get) ?: return id
            return if (widgetBound(moved, provider)) moved else id
        }
        return model.copy(
            items = model.items.map { item ->
                if (item.itemType != ItemType.WIDGET) item
                else item.copy(appWidgetId = remap(item.appWidgetId, item.widgetProvider))
            },
            feedCards = model.feedCards.map { card ->
                card.copy(appWidgetId = remap(card.appWidgetId, card.widgetProvider))
            }
        )
    }

    fun withStaleCleared(
        model: LauncherModel,
        widgetBound: (appWidgetId: Int, provider: String?) -> Boolean
    ): LauncherModel = model.copy(
        items = model.items.map { item ->
            val id = item.appWidgetId
            if (item.itemType == ItemType.WIDGET && id != null && !widgetBound(id, item.widgetProvider)) {
                item.copy(appWidgetId = null)
            } else {
                item
            }
        },
        feedCards = model.feedCards.map { card ->
            val id = card.appWidgetId
            if (id != null && !widgetBound(id, card.widgetProvider)) card.copy(appWidgetId = null) else card
        }
    )
}
